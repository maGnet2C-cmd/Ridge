package app.ridge;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.security.keystore.*;
import android.util.Base64;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class Coach {
    static final String[] PROVIDERS={"OpenAI","Claude · Anthropic","DeepSeek"};
    static final String[] MODELS={"gpt-4.1-mini","claude-haiku-4-5","deepseek-v4-flash"};
    static final String[] URLS={"https://api.openai.com/v1/chat/completions",
        "https://api.anthropic.com/v1/messages","https://api.deepseek.com/chat/completions"};
    static final String PROMPT="你是谨慎的中文运动教练。只写一段简体中文，60至90字，含标点最多100字，不写标题、列表或Markdown。"
        +"结合一到两个真实指标，简述运动强度、偏有氧或无氧及可能的主要训练收益。优先参考设备记录的两项训练效果。"
        +"优先对照佳明分区时长和本次骑行FTP评价强度。当前分区仅作参考，不能假定与历史设置相同。平均功率不等于标准化功率。本次峰值心率不等于个人最大心率。没有阈值或证据不足时说明倾向难判断，不编造心率区间、阈值、热量、成绩或确定性收益。"
        +"不做医疗诊断，避免空泛鼓励。如有余量给一条与数据相关的恢复建议。";
    static final ExecutorService workers=Executors.newFixedThreadPool(2);
    private static final Map<String,CompletableFuture<Result>> jobs=new HashMap<>();
    static final String ALIAS="ridge-ai-";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("coach",0);}
    static KeyStore keys()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;
    }
    static synchronized void save(Context c,int provider,String model,String raw)throws Exception{
        SharedPreferences p=prefs(c);
        String old=p.getString("alias",""),alias=ALIAS+UUID.randomUUID();
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build());
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey());
        byte[] encoded=cipher.doFinal(raw.getBytes(StandardCharsets.UTF_8));
        if(!p.edit().putString("alias",alias).putInt("provider",provider).putString("model",model)
            .putString("iv",Base64.encodeToString(cipher.getIV(),2)).putString("key",Base64.encodeToString(encoded,2)).commit())
            throw new IOException();
        if(!old.isEmpty())keys().deleteEntry(old);
    }
    static synchronized void remove(Context c)throws Exception{
        SharedPreferences p=prefs(c);
        String alias=p.getString("alias","");
        if(!p.edit().clear().commit())throw new IOException();
        if(!alias.isEmpty())keys().deleteEntry(alias);
    }
    static synchronized String read(Context c,String alias)throws Exception{
        SharedPreferences p=prefs(c);
        if(!alias.equals(p.getString("alias","")))throw new IOException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,keys().getKey(alias,null),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),2)));
        return new String(cipher.doFinal(Base64.decode(p.getString("key",""),2)),StandardCharsets.UTF_8);
    }
    static String metrics(Track t,Analysis a){
        StringBuilder s=new StringBuilder(Track.SPORTS[t.sport]);
        if(t.secs>0)s.append(" 计时秒 ").append(t.secs);
        if(t.meters>0)s.append(" 距离米 ").append(Math.round(t.meters));
        if(t.ascent>0)s.append(" 爬升米 ").append(t.ascent);
        if(t.hr>0)s.append(" 平均心率 ").append(t.hr);
        if(a.peakHr>0)s.append(" 本次峰值心率 ").append(a.peakHr);
        if(a.avgPower>0)s.append(" 平均功率W ").append(a.avgPower);
        if(a.peakPower>0)s.append(" 峰值功率W ").append(a.peakPower);
        if(a.avgCad>0&&t.sport<=2)s.append(t.sport==2?" 踏频rpm ":" 步频spm ").append(a.avgCad);
        if(t.aerobic>=0&&t.aerobic<=5)s.append(" 有氧训练效果 ").append(t.aerobic);
        if(t.anaerobic>=0&&t.anaerobic<=5)s.append(" 无氧训练效果 ").append(t.anaerobic);
        return s.toString();
    }
    static JSONObject message(String role,String content)throws JSONException{
        return new JSONObject().put("role",role).put("content",content);
    }
    static JSONObject payload(int provider,String model,String data)throws JSONException{
        return payload(provider,model,data,PROMPT);
    }
    static JSONObject payload(int provider,String model,String data,String prompt)throws JSONException{
        JSONObject obj=new JSONObject().put("model",model);
        JSONArray messages=new JSONArray();
        if(data!=null){
            if(provider==1)obj.put("system",prompt);
            else messages.put(message("system",prompt));
        }
        messages.put(message("user",data==null?"Reply only OK":data));
        obj.put("messages",messages).put(provider==0?"max_completion_tokens":"max_tokens",data==null?32:320);
        if(provider==2&&model.startsWith("deepseek-v4"))obj.put("thinking",new JSONObject().put("type","disabled"));
        return obj;
    }
    static String summary(int provider,JSONObject obj)throws Exception{
        String text="";
        if(provider==1){
            JSONArray blocks=obj.getJSONArray("content");
            for(int i=0;i<blocks.length();i++){
                JSONObject block=blocks.getJSONObject(i);
                if("text".equals(block.optString("type")))text+=block.getString("text");
            }
        }else{
            JSONObject msg=obj.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
            if(!msg.isNull("content")&&msg.isNull("refusal"))text=msg.getString("content");
        }
        text=text.replaceAll("\\s+"," ").trim();
        if(text.isEmpty())throw new Failure("模型未返回文字，请检查模型设置");
        if(text.codePointCount(0,text.length())<=100)return text;
        String head=text.substring(0,text.offsetByCodePoints(0,99));
        int end=Math.max(head.lastIndexOf('。'),Math.max(head.lastIndexOf('！'),head.lastIndexOf('？')));
        return end>=25?head.substring(0,end+1):head+"…";
    }
    static final class Failure extends IOException{Failure(String msg){super(msg);}}
    static String request(int provider,String model,String key,String data)throws Exception{
        return request(provider,model,key,data,PROMPT);
    }
    static String request(int provider,String model,String key,String data,String prompt)throws Exception{
        HttpsURLConnection h=(HttpsURLConnection)new URL(URLS[provider]).openConnection();
        try{
            h.setConnectTimeout(12000);h.setReadTimeout(45000);
            h.setInstanceFollowRedirects(false);h.setUseCaches(false);h.setRequestMethod("POST");
            h.setRequestProperty("Content-Type","application/json; charset=utf-8");
            if(provider==1){
                h.setRequestProperty("x-api-key",key);h.setRequestProperty("anthropic-version","2023-06-01");
            }else h.setRequestProperty("Authorization","Bearer "+key);
            byte[] bytes=payload(provider,model,data,prompt).toString().getBytes(StandardCharsets.UTF_8);
            h.setDoOutput(true);h.setFixedLengthStreamingMode(bytes.length);
            try(OutputStream out=h.getOutputStream()){out.write(bytes);}
            int code=h.getResponseCode();
            if(code!=200)throw new Failure(switch(code){
                case 401,403->"请检查 API 密钥、区域或模型权限";
                case 402,429->"请检查账户额度或稍后重试";
                case 400,404->"请检查模型名称和接口兼容性";
                default->"服务暂不可用（"+code+"）";
            });
            try(InputStream in=h.getInputStream()){
                return summary(provider,new JSONObject(new String(FilesIO.bytes(in,262144),StandardCharsets.UTF_8)));
            }
        }finally{h.disconnect();}
    }
    static final class Result{
        final String text,source;
        final boolean failed;
        Result(String text,String source,boolean failed){this.text=text;this.source=source;this.failed=failed;}
    }
    interface Generate{String get()throws Exception;}
    // Claim the row before sending. An interrupted generation requires an explicit retry.
    static Result cached(SQLiteDatabase db,String id,boolean retry,String source,Generate generate)throws Exception{
        String ticket=UUID.randomUUID().toString();
        db.beginTransaction();
        try{
            try(Cursor c=db.rawQuery("SELECT ai_text,ai_source,ai_ticket FROM tracks WHERE id=?",new String[]{id})){
                if(!c.moveToFirst())return null;
                if(!retry&&!c.isNull(0))return new Result(c.getString(0),c.getString(1),false);
                if(!retry&&!c.isNull(2))return new Result("上次分析未完成，可手动重试。",source,true);
            }
            ContentValues v=new ContentValues();v.put("ai_ticket",ticket);
            db.update("tracks",v,"id=?",new String[]{id});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        String text=generate.get();
        ContentValues v=new ContentValues();v.put("ai_text",text);v.put("ai_source",source);
        if(db.update("tracks",v,"id=? AND ai_ticket=?",new String[]{id,ticket})==0)return null;
        return new Result(text,source,false);
    }
    static synchronized CompletableFuture<Result> run(String id,Callable<Result> job){
        CompletableFuture<Result> active=jobs.get(id);
        if(active!=null)return active;
        CompletableFuture<Result> future=new CompletableFuture<>();
        jobs.put(id,future);
        workers.execute(()->{
            try{future.complete(job.call());}
            catch(Exception e){
                String msg=e instanceof Failure?e.getMessage():e instanceof java.security.GeneralSecurityException?
                    "本机密钥不可用，请重新配置":"分析失败，请检查网络或模型设置";
                future.complete(new Result(msg,"",true));
            }finally{synchronized(Coach.class){jobs.remove(id);}}
        });
        return future;
    }
    static CompletableFuture<Result> analyze(Context context,String id,String data,boolean retry){
        Context c=context.getApplicationContext();
        SharedPreferences p=prefs(c);
        int provider=p.getInt("provider",0);
        String model=p.getString("model",""),alias=p.getString("alias","");
        return run(id,()->cached(Store.get(c).getWritableDatabase(),id,retry,PROVIDERS[provider],
            ()->request(provider,model,read(c,alias),data)));
    }
}
