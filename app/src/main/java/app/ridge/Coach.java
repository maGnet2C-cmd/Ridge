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
    static final String NAME_PROMPT="你是迹野内置的路线命名助手。输入是若干条私人路线的 GPS 关键点、爬升与海拔、附近 OSM 地名。为每条路线起一个简短、具体、有辨识度的简体中文名称。\n"
        +"规则：每个名称 2–10 个字符，不能含数字、距离、日期、标点、表情或“路线/路段/我的”等泛称；优先使用输入中真实出现的道路、社区、山水、公园等地名，例如“灵隐路上山”“西湖环湖”“北山街”。\n"
        +"起点低、终点高且高差明显时可称“××上山”；起点高、终点低可称“××下山”；高差很小时不要据此推断。没有依据时不要编造具体地名，可用谨慎的方向或地形特征。\n"
        +"输入中的“已用名称”不要重复；同一地点不同路线可用方向或特征区分。\n"
        +"输出规则：每条路线恰好一行，行数与输入条目数一致且顺序一致；只输出名称，不要编号、引号、解释或 Markdown。";
    static final String COMPARE_PROMPT="你是迹野内置的运动分析教练。输入是同一条路线本次与历史一次的对比摘要。只根据输入数值，用三行简体中文解释这次变化。\n"
        +"规则：变化行必须引用具体数值；单次对比不能推断天气、睡眠、恢复或能力等因果，只能写“可能相关”；不编造缺失数据，不写“缺少××”；不做医疗诊断。\n"
        +"输出规则：只输出三行，依次以“变化｜”“解读｜”“建议｜”开头，每行一句话；整段含标点最多150字，不写标题、列表符号、Markdown或推理过程。";
    static final String PROMPT="你是迹野内置的运动分析教练，熟悉耐力运动训练。根据输入的单次运动记录与个人能力档案，完成专业、克制的中文分析。\n"
        +"分析步骤：先判断运动类型、时长与强度（骑行优先参考FTP/功率和心率分区，跑步等优先参考配速/速度与心率分区）；再找出1–2个最重要的数据特征或变化，用具体数值支持；最后给1条与数据直接相关的恢复或下一次训练建议。\n"
        +"数据规则：只使用输入中给出的数值，不编造、不推测缺失指标；输入没有的字段（包括最大心率、FTP等）不要提及，也不要输出“缺少××”“无法判断”之类的话，直接用已有数据完成分析。标注“已过期”或“仅参考”的档案只能作为参考。本次峰值心率不是个人最大心率，平均功率不是标准化功率，训练效果只作参考。\n"
        +"输出规则：只输出三行简体中文，依次以“强度｜”“观察｜”“建议｜”开头，每行一句话；整段含标点最多100字，不写标题、列表符号、Markdown或推理过程。语气专业、具体、自然，避免空泛鼓励和医疗诊断。";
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
        return payload(provider,model,data,prompt,320);
    }
    static JSONObject payload(int provider,String model,String data,String prompt,int maxTokens)throws JSONException{
        JSONObject obj=new JSONObject().put("model",model);
        JSONArray messages=new JSONArray();
        if(data!=null){
            if(provider==1)obj.put("system",prompt);
            else messages.put(message("system",prompt));
        }
        messages.put(message("user",data==null?"Reply only OK":data));
        obj.put("messages",messages).put(provider==0?"max_completion_tokens":"max_tokens",data==null?32:maxTokens);
        if(provider==2&&model.startsWith("deepseek-v4"))obj.put("thinking",new JSONObject().put("type","disabled"));
        return obj;
    }
    static String extract(int provider,JSONObject obj)throws Exception{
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
        return text;
    }
    static String tidy(String text)throws Exception{
        text=text.replace("\r","").replaceAll("[\\t ]+"," ").trim();
        text=text.replaceAll(" *\\n+ *","\n").trim();
        if(text.isEmpty())throw new Failure("模型未返回文字，请检查模型设置");
        return text;
    }
    static String clampSummary(String text){
        int limit=text.startsWith("强度｜")||text.startsWith("变化｜")?160:100;
        if(text.codePointCount(0,text.length())<=limit)return text;
        String head=text.substring(0,text.offsetByCodePoints(0,limit-1));
        int end=Math.max(head.lastIndexOf('。'),Math.max(head.lastIndexOf('！'),head.lastIndexOf('？')));
        return end>=25?head.substring(0,end+1):head+"…";
    }
    static String summary(int provider,JSONObject obj)throws Exception{
        return clampSummary(tidy(extract(provider,obj)));
    }
    static final class Failure extends IOException{Failure(String msg){super(msg);}}
    static String request(int provider,String model,String key,String data)throws Exception{
        return request(provider,model,key,data,PROMPT);
    }
    static String compare(Context context,String data)throws Exception{
        SharedPreferences p=prefs(context);
        int provider=p.getInt("provider",0);
        String model=p.getString("model",""),alias=p.getString("alias","");
        return request(provider,model,read(context,alias),data,COMPARE_PROMPT);
    }
    static String nameRoutes(Context context,String data)throws Exception{
        SharedPreferences p=prefs(context);
        int provider=p.getInt("provider",0);
        String model=p.getString("model",""),alias=p.getString("alias","");
        return tidy(send(provider,model,read(context,alias),data,NAME_PROMPT,700));
    }
    static String request(int provider,String model,String key,String data,String prompt)throws Exception{
        return clampSummary(tidy(send(provider,model,key,data,prompt,320)));
    }
    static String send(int provider,String model,String key,String data,String prompt,int maxTokens)throws Exception{
        HttpsURLConnection h=(HttpsURLConnection)new URL(URLS[provider]).openConnection();
        try{
            h.setConnectTimeout(12000);h.setReadTimeout(45000);
            h.setInstanceFollowRedirects(false);h.setUseCaches(false);h.setRequestMethod("POST");
            h.setRequestProperty("Content-Type","application/json; charset=utf-8");
            if(provider==1){
                h.setRequestProperty("x-api-key",key);h.setRequestProperty("anthropic-version","2023-06-01");
            }else h.setRequestProperty("Authorization","Bearer "+key);
            byte[] bytes=payload(provider,model,data,prompt,maxTokens).toString().getBytes(StandardCharsets.UTF_8);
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
                return extract(provider,new JSONObject(new String(FilesIO.bytes(in,262144),StandardCharsets.UTF_8)));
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
    // The old signature keeps its cache-forever behavior; a stored "*" fingerprint marks
    // results created through it as always current.
    static Result cached(SQLiteDatabase db,String id,boolean retry,String source,Generate generate)throws Exception{
        return cached(db,id,retry,source,null,generate);
    }
    static Result cached(SQLiteDatabase db,String id,boolean retry,String source,String fingerprint,Generate generate)throws Exception{
        String ticket=UUID.randomUUID().toString();
        db.beginTransaction();
        try{
            try(Cursor c=db.rawQuery("SELECT ai_text,ai_source,ai_ticket,ai_fp FROM tracks WHERE id=?",new String[]{id})){
                if(!c.moveToFirst())return null;
                boolean valid=!retry&&!c.isNull(0);
                if(valid&&fingerprint!=null){
                    String stored=c.isNull(3)?null:c.getString(3);
                    if(!("*".equals(stored)||fingerprint.equals(stored)))valid=false;
                }
                if(valid)return new Result(c.getString(0),c.getString(1),false);
                if(!retry&&!c.isNull(2))return new Result("上次分析未完成，可手动重试。",source,true);
            }
            ContentValues v=new ContentValues();v.put("ai_ticket",ticket);
            db.update("tracks",v,"id=?",new String[]{id});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        String text=generate.get();
        ContentValues v=new ContentValues();v.put("ai_text",text);v.put("ai_source",source);
        v.put("ai_fp",fingerprint==null?"*":fingerprint);v.putNull("ai_ticket");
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
        return analyze(context,id,data,null,retry);
    }
    static CompletableFuture<Result> analyze(Context context,String id,String data,String fingerprint,boolean retry){
        Context c=context.getApplicationContext();
        SharedPreferences p=prefs(c);
        int provider=p.getInt("provider",0);
        String model=p.getString("model",""),alias=p.getString("alias","");
        return run(id,()->cached(Store.get(c).getWritableDatabase(),id,retry,PROVIDERS[provider],fingerprint,
            ()->request(provider,model,read(c,alias),data)));
    }
}
