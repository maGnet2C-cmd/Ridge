package app.ridge;
import android.app.job.JobScheduler;
import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

public class Sync {
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    static final String ALIAS="ridge-garmin";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("private",0);}
    static void key(Context c,String raw,boolean cn)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(raw.isEmpty()){
            Fitness.clear(c);setLaunchAuto(c,false);prefs(c).edit().remove("key").remove("iv").remove("last").remove("status").apply();
            ks.deleteEntry(ALIAS);return;
        }
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build());
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey());
        byte[] enc=cipher.doFinal(raw.getBytes(StandardCharsets.UTF_8));
        Fitness.clear(c);
        prefs(c).edit().putBoolean("cn",cn).putString("iv",Base64.encodeToString(cipher.getIV(),2))
            .putString("key",Base64.encodeToString(enc,2)).remove("last").remove("status").apply();
    }
    static String readKey(SharedPreferences p)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,ks.getKey(ALIAS,null),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),2)));
        return new String(cipher.doFinal(Base64.decode(p.getString("key",""),2)),StandardCharsets.UTF_8);
    }
    private static final int LEGACY_JOB=111;
    static void cancelLegacy(Context c){
        JobScheduler j=c.getSystemService(JobScheduler.class);
        if(j!=null)try{j.cancel(LEGACY_JOB);}catch(Exception ignored){}
    }
    static void setLaunchAuto(Context c,boolean on){
        cancelLegacy(c);
        prefs(c).edit().remove("auto").putBoolean("launchAuto",on).apply();
    }
    static boolean launchAutoOn(Context c){
        return prefs(c).getBoolean("launchAuto",false);
    }
    /** Kept for old call sites; background JobScheduler syncing has been removed. */
    static void schedule(Context c,boolean on){
        setLaunchAuto(c,on);
    }
    static class ApiError extends IOException{
        final int code;
        long retryMillis;
        ApiError(int n){super(n==429?"请求受限，请稍后重试":n==401||n==403?"授权失败，请检查密钥和账号区域":"佳明服务返回 "+n);code=n;}
    }
    static byte[] request(String base,String path,String auth,boolean token)throws Exception{
        HttpURLConnection h=(HttpURLConnection)new URL(base+path).openConnection();
        try{
            h.setInstanceFollowRedirects(false);h.setUseCaches(false);h.setConnectTimeout(14000);h.setReadTimeout(35000);
            h.setRequestMethod(token?"POST":"GET");
            h.setRequestProperty("Authorization",(token?"ApiKey ":"Bearer ")+auth);
            h.setRequestProperty("User-Agent","RidgeAndroid/1.0");
            if(token){h.setDoOutput(true);h.setFixedLengthStreamingMode(0);h.getOutputStream().close();}
            int code=h.getResponseCode();
            if(code!=200){
                ApiError error=new ApiError(code);
                error.retryMillis=retryMillis(h.getHeaderField("Retry-After"));
                throw error;
            }
            try(InputStream in=h.getInputStream()){return FilesIO.bytes(in,FilesIO.MAX);}
        }finally{h.disconnect();}
    }
    static long retryMillis(String header){
        if(header==null)return 0;
        try{return Math.max(0,Math.multiplyExact(Long.parseLong(header.trim()),1000));}
        catch(Exception ignored){
            try{return Math.max(0,java.time.ZonedDateTime.parse(header,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli()-System.currentTimeMillis());}
            catch(Exception invalid){return 0;}
        }
    }
    static final int DOWNLOAD_THREADS=4;
    private static final ExecutorService downloads=Executors.newFixedThreadPool(DOWNLOAD_THREADS);
    static final class Gateway {
        private long resumeAt;
        private final BooleanSupplier cancelled;
        Gateway(BooleanSupplier cancelled){this.cancelled=cancelled;}
        void check()throws InterruptedException{
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedException();
        }
        synchronized void pause(long millis){
            resumeAt=Math.max(resumeAt,android.os.SystemClock.elapsedRealtime()+millis);
        }
        void sleep(long millis)throws InterruptedException{
            long until=android.os.SystemClock.elapsedRealtime()+millis;
            while(true){
                check();
                long remaining=until-android.os.SystemClock.elapsedRealtime();
                if(remaining<=0)return;
                Thread.sleep(Math.min(remaining,200));
            }
        }
        void waitForSlot()throws InterruptedException{
            while(true){
                check();
                long remaining;
                synchronized(this){remaining=resumeAt-android.os.SystemClock.elapsedRealtime();}
                if(remaining<=0)return;
                sleep(Math.min(remaining,200));
            }
        }
        byte[] read(String host,String path,String auth,boolean token)throws Exception{
            for(int attempt=0;;attempt++){
                waitForSlot();
                long delay=1000L<<attempt;
                try{return request(host,path,auth,token);}
                catch(ApiError e){
                    if(e.code==429){
                        delay=Math.max(delay,e.retryMillis);
                        pause(delay);
                        if(delay>60000||attempt>=2)throw e;
                    }else{
                        if(attempt>=2||(e.code!=502&&e.code!=503&&e.code!=504))throw e;
                        delay=Math.max(delay,e.retryMillis);
                        if(delay>60000)throw e;
                        sleep(delay);
                    }
                }catch(SocketTimeoutException|SocketException e){
                    if(attempt>=2)throw e;
                    sleep(delay);
                }
            }
        }
    }
    interface Load<T,R>{R call(T value)throws Exception;}
    interface Save<T,R>{void accept(T input,R output)throws Exception;}
    static <T,R> void download(ExecutorService pool,List<T> items,Gateway gateway,Load<T,R> load,Save<T,R> save)throws Exception{
        CompletionService<R> completions=new ExecutorCompletionService<>(pool);
        Map<Future<R>,T> pending=new HashMap<>();
        Iterator<T> remaining=items.iterator();
        try{
            while(remaining.hasNext()||!pending.isEmpty()){
                gateway.check();
                while(pending.size()<DOWNLOAD_THREADS&&remaining.hasNext()){
                    T item=remaining.next();
                    pending.put(completions.submit(()->load.call(item)),item);
                }
                Future<R> finished=completions.poll(200,TimeUnit.MILLISECONDS);
                if(finished==null)continue;
                gateway.check();
                T item=pending.remove(finished);
                try{save.accept(item,finished.get());}
                catch(ExecutionException e){
                    Throwable cause=e.getCause();
                    if(cause instanceof Exception)throw (Exception)cause;
                    throw e;
                }
            }
        }finally{
            for(Future<R> future:pending.keySet())future.cancel(true);
        }
    }
    static String token(byte[] data)throws Exception{
        String body=new String(data,StandardCharsets.UTF_8).trim();
        if(body.startsWith("{")){
            JSONObject obj=new JSONObject(body);
            body=obj.optString("access_token",obj.optString("accessToken",obj.optString("token","")));
        }else if(body.startsWith("\""))body=body.replace("\"","");
        if(body.isEmpty()||body.contains("\n")||body.contains("<"))throw new IOException("没有获得授权");
        return body;
    }
    static String runSync(Context c,int mode,Consumer<String> progress){
        return runSync(c,mode,progress,()->false);
    }
    static String runSync(Context c,int mode,Consumer<String> progress,java.util.function.BooleanSupplier cancelled){
        SharedPreferences p=prefs(c);Store store=Store.get(c);
        if(!p.contains("key"))return "请先连接佳明";
        String host=p.getBoolean("cn",true)?"https://personal.connectapi.garmin.cn":"https://personal.connectapi.garmin.com";
        int[] counts={0,0};String result;
        Gateway gateway=new Gateway(()->cancelled.getAsBoolean()||!p.contains("key"));
        try{
            String token=token(gateway.read(host,"/personalapitoken-service/personal-api/personal-api-key/token",readKey(p),true));
            Fitness.Read reader=path->new String(gateway.read(host,path,token,false),StandardCharsets.UTF_8);
            String prefix=host.endsWith(".cn")?"cn-":"global-";
            if(mode==3)return Fitness.refresh(c,reader,null,prefix);
            JSONArray limited=mode==0?new JSONArray():null;
            String last=p.getString("last","");
            String date=mode!=1?"":"&startDate="+(last.isEmpty()?LocalDate.now():LocalDate.parse(last)).minusDays(7);
            String today=LocalDate.now().toString();
            int offset=0;String prev="";
            while(true){
                gateway.check();
                String path="/activitylist-service/activities/search/activities?start="+offset+"&limit="+(mode==0?3:50)+"&sortBy=startLocal&sortOrder=desc"+date;
                JSONArray a=new JSONArray(new String(gateway.read(host,path,token,false),StandardCharsets.UTF_8));
                if(a.length()==0)break;
                String first=a.getJSONObject(0).getString("activityId");
                if(first.equals(prev))throw new IOException("分页异常");prev=first;
                List<JSONObject> missing=new ArrayList<>();
                for(int i=0;i<a.length()&&(mode!=0||i<3);i++){
                    gateway.check();
                    JSONObject item=a.getJSONObject(i);
                    if(limited!=null)limited.put(item);
                    if(!store.has("remote",remoteId(host,item)))missing.add(item);
                }
                int pageStart=offset+1;
                int[] processed={0};
                if(!missing.isEmpty())progress.accept("正在下载第 "+pageStart+" 条起的运动 · 新增 "+counts[0]);
                download(downloads,missing,gateway,item->{
                    try{return gateway.read(host,"/download-service/files/activity/"+item.getLong("activityId"),token,false);}
                    catch(ApiError e){if(e.code==404)return null;throw e;}
                },(item,data)->{
                    if(data==null)counts[1]++;
                    else {
                        boolean[] found={false};
                        try{
                            FilesIO.visit(new ByteArrayInputStream(data),raw->{
                                if(found[0])return;
                                if(store.add(raw,remoteId(host,item),item.optString("activityName",""),0))counts[0]++;
                                found[0]=true;
                            });
                        }catch(Exception parsing){found[0]=false;}
                        if(!found[0])counts[1]++;
                    }
                    processed[0]++;
                    progress.accept("本页 "+processed[0]+"/"+missing.size()+" · 新增 "+counts[0]);
                });
                offset+=a.length();
                if(mode==0||a.length()<50)break;
            }
            if(counts[1]==0&&mode!=0)p.edit().putString("last",today).apply();
            gateway.check();
            progress.accept("正在更新心率与 FTP");
            String profile=Fitness.refresh(c,reader,limited,prefix);
            progress.accept("正在更新路段数据");
            String segmentNote="";
            try{SegmentRepository.loadOrBuild(store,store.list());}
            catch(Exception error){segmentNote=" · 路段更新失败";}
            result="新增 "+counts[0]+" 条"+(counts[1]==0?" · 同步完成":" · "+counts[1]+" 条无法下载或解析")+" · "+profile+segmentNote;
        }catch(ApiError e){result=e.getMessage();}
        catch(InterruptedException e){return "已停止同步，新增 "+counts[0]+" 条";}
        catch(java.security.GeneralSecurityException e){result="本机密钥不可用，请重新连接";}
        catch(Exception e){result="同步中断，请检查网络和授权后重试";}
        p.edit().putString("status",result).apply();return result;
    }
    private static String remoteId(String host,JSONObject item)throws JSONException{
        return (host.endsWith("cn")?"cn-":"global-")+item.getLong("activityId");
    }
}
