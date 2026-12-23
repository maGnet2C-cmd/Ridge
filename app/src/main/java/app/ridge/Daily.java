package app.ridge;

import android.content.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static app.ridge.Track.*;

final class Daily {
    static final String PROMPT="你是保守的运动计划助手。根据过去30天运动、近期负荷、休息日及今天的天气，从候选方案中选一个最合适的。"
        +"根据佳明心率分区和骑行FTP核对备选强度，优先考虑近期常做的运动，负荷大、恢复不明或天气不适时优先休息。只输出一个候选编号，从0开始，不要解释。";
    static final ExecutorService queue=Executors.newSingleThreadExecutor();
    static final long THREE_HOURS=3*3600_000L;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("daily",0);}
    static JSONObject fetch(String url)throws Exception{
        HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();
        h.setInstanceFollowRedirects(false);h.setConnectTimeout(6500);h.setReadTimeout(9000);
        h.setRequestProperty("User-Agent","RidgeAndroid/1.0");
        try(InputStream in=h.getInputStream()){
            return new JSONObject(new String(FilesIO.bytes(in,262144),StandardCharsets.UTF_8));
        }finally{h.disconnect();}
    }
    static JSONArray cities(String name)throws Exception{
        if(name.endsWith("市")&&name.length()>2)name=name.substring(0,name.length()-1);
        JSONArray a=fetch("https://geocoding-api.open-meteo.com/v1/search?name="+URLEncoder.encode(name,"UTF-8")+"&count=8&language=zh").optJSONArray("results");
        return a==null?new JSONArray():a;
    }
    static String coords(JSONObject city)throws Exception{
        return String.format(Locale.ROOT,"latitude=%.2f&longitude=%.2f",city.getDouble("latitude"),city.getDouble("longitude"));
    }
    static class Weather {
        int code,lo,hi,wind,rain,feels;
        static double value(JSONObject day,String key)throws Exception{
            double n=day.getJSONArray(key).getDouble(0);
            if(!Double.isFinite(n))throw new IOException();
            return n;
        }
        Weather(JSONObject day,LocalDate date)throws Exception{
            if(!date.toString().equals(day.getJSONArray("time").getString(0)))throw new IOException();
            code=(int)value(day,"weather_code");
            lo=(int)Math.floor(value(day,"temperature_2m_min"));
            hi=(int)Math.ceil(value(day,"temperature_2m_max"));
            feels=(int)Math.ceil(value(day,"apparent_temperature_max"));
            wind=(int)Math.ceil(value(day,"wind_speed_10m_max"));
            rain=(int)Math.round(value(day,"precipitation_probability_max"));
        }
        String condition(){
            if(code>=95)return "雷暴";
            if(code>=85||code>=71&&code<=77)return "降雪";
            if(code==56||code==57||code==66||code==67)return "冻雨";
            if(code>=51)return "有雨";
            if(code>=45)return "有雾";
            return code==0?"晴":code==3?"阴":"多云";
        }
        String label(){return condition()+" "+lo+"～"+hi+"°C";}
        String danger(){
            if(code>=95)return "有雷暴风险";
            if(hi>=33||feels>=35)return "体感炎热";
            if(wind>=35)return "风力较强";
            if(lo<=-5)return "气温过低";
            if(code>=45||rain>=70)return code>=45?"预报"+condition():"降雨概率较高";
            return "";
        }
        boolean mild(){return hi<28&&feels<30&&wind<24&&rain<45&&lo>2;}
        String context(){return label()+" 最高体感°C "+feels+" 最大风速km/h "+wind+" 降水概率% "+rain;}
    }
    static Weather weather(SharedPreferences p,String area,LocalDate today,long now)throws Exception{
        String key=area+today;
        if(key.equals(p.getString("wxKey",""))){
            long age=now-p.getLong("wxTime",0);
            if(age>=0&&age<THREE_HOURS)return new Weather(new JSONObject(p.getString("wx","")),today);
        }
        JSONObject day=fetch("https://api.open-meteo.com/v1/forecast?"+area+
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,wind_speed_10m_max,precipitation_probability_max&timezone=auto&forecast_days=1").getJSONObject("daily");
        Weather result=new Weather(day,today);
        if(area.equals(p.getString("area","")))p.edit().putString("wxKey",key).putLong("wxTime",now).putString("wx",day.toString()).apply();
        return result;
    }
    static double median(List<Double> list){
        Collections.sort(list);int n=list.size();
        return (list.get((n-1)/2)+list.get(n/2))*.5;
    }
    static class Sport {
        final List<Double> km=new ArrayList<>(),speed=new ArrayList<>();
        void add(Track t){
            double k=t.meters/1000,v=k*3600/t.secs;
            if(t.secs<300||!Double.isFinite(v)||k<.5)return;
            if(t.sport==1?(v<4||v>24):(v<7||v>55))return;
            km.add(k);speed.add(v);
        }
        String plan(boolean run,boolean easy){
            double dist=Math.min(run?8:35,median(km)*(easy?.5:.75));
            double v=median(speed)*(easy?.8:.9);
            if(run){
                int pace=(int)Math.ceil(3600/v/5)*5;
                return fmt("轻松跑 %.1f 公里，配速约 %d′%02d″/公里",dist,pace/60,pace%60);
            }
            return fmt("轻松骑行 %.1f 公里，均速约 %.1f 公里/小时",dist,v);
        }
    }
    static class History {
        final Sport run=new Sport(),bike=new Sport();
        final int[] seconds=new int[30],counts=new int[6];
        final long[] hrSum=new long[3],hrDuration=new long[3];
        int total,week,streak,days,n,last=30;
        final String context;
        History(List<Track> list,LocalDate today){
            for(Track t:list){
                if(!t.sourceTime||t.secs<=0||t.id.startsWith("sample-"))continue;
                long age=ChronoUnit.DAYS.between(Instant.ofEpochMilli(t.start).atZone(ZoneId.systemDefault()).toLocalDate(),today);
                if(age<0||age>=30)continue;
                seconds[(int)age]+=t.secs;counts[t.sport]++;total+=t.secs;n++;
                last=Math.min(last,(int)age);
                if(age<7)week+=t.secs;
                if((t.sport==1||t.sport==2)&&t.hr>0&&t.hr<255){
                    hrSum[t.sport]+=(long)t.hr*t.secs;hrDuration[t.sport]+=t.secs;
                }
                if(t.sport==1)run.add(t);
                if(t.sport==2)bike.add(t);
            }
            for(int v:seconds)if(v>0)days++;
            while(streak<29&&seconds[streak+1]>0)streak++;
            StringBuilder b=new StringBuilder("近30天运动日 "+days+" 总分钟 "+total/60+" 近7天分钟 "+week/60);
            for(int i=1;i<6;i++)if(counts[i]>0)b.append(" ").append(SPORTS[i]).append(counts[i]).append("次");
            for(Sport s:new Sport[]{run,bike})if(!s.km.isEmpty())b.append(fmt(" %s单次中位距离%.2f公里 中位时速%.2f",s==run?"跑步":"骑行",median(s.km),median(s.speed)));
            for(int i=1;i<=2;i++)if(hrDuration[i]>0)b.append(" ").append(SPORTS[i]).append("时长加权平均心率 ").append(hrSum[i]/hrDuration[i]);
            context=b+" 今天到29天前每日运动秒数 "+Arrays.toString(seconds);
        }
        List<String> plans(Weather w){
            List<String> out=new ArrayList<>();
            if(seconds[0]>=600){
                out.add(fmt("今天已运动 %d 分钟，建议不再加量。可轻柔拉伸 5 分钟，注意补水和休息。",seconds[0]/60));
                return out;
            }
            if(streak>=4||seconds[1]>=5400||week>=10800&&week*23L>(total-week)*12L){
                String why=streak>=4?"此前已连续运动 "+streak+" 天":seconds[1]>=5400?"昨天运动时间较长":"近一周运动量明显增加";
                out.add(why+"，今天建议休息。若身体舒适，可在室内做 10 分钟轻柔活动。");return out;
            }
            String risk=w==null?"天气尚未确认":w.danger();
            if(!risk.isEmpty()){
                out.add(risk+"，建议在室内轻松走动 15 分钟，保持能轻松交谈的强度。感到疲劳就休息。");return out;
            }
            if(last>=14&&n>0){
                out.add("最近两周没有运动记录，今天先轻松步行 15 分钟，身体舒适再逐步恢复训练。");return out;
            }
            boolean easy=!w.mild()||streak>=2||seconds[1]>=2700;
            String intro=!w.mild()?"天气条件一般，缩短训练。":streak>=2?"连续运动后，今天减量。":"";
            boolean runFirst=run.km.size()>=bike.km.size();
            for(boolean r:new boolean[]{runFirst,!runFirst}){
                Sport s=r?run:bike;
                if(s.km.size()>=2)out.add((intro.isEmpty()?fmt("近 30 天%s %d 次，今天可",r?"跑步":"骑行",s.km.size()):intro)+s.plan(r,easy)+"。以能完整说话为准，疲劳就停。");
            }
            out.add((n==0?"近 30 天没有可用记录，":intro)+"建议轻松步行 "+(easy||n==0?15:25)+" 分钟，保持能轻松交谈的强度。");
            out.add("今天建议休息，可做 5～10 分钟轻柔拉伸，优先保证睡眠。");
            return out;
        }
    }
    static final class Advice {
        final String text,caption;
        Advice(String text,String caption){this.text=text;this.caption=caption;}
    }
    interface Selector{String select(String data,String alias)throws Exception;}
    static Advice plan(Context c,History history,LocalDate date)throws Exception{
        return plan(c,history,date,false);
    }
    static Advice plan(Context c,History history,LocalDate date,boolean manual)throws Exception{
        SharedPreferences ai=Coach.prefs(c);
        return plan(c,history,date,(data,alias)->Coach.request(ai.getInt("provider",0),ai.getString("model",""),Coach.read(c,alias),data,PROMPT),manual);
    }
    static Advice plan(Context c,History history,LocalDate date,Selector selector)throws Exception{
        return plan(c,history,date,selector,false);
    }
    static Advice plan(Context c,History history,LocalDate date,Selector selector,boolean manual)throws Exception{
        SharedPreferences p=prefs(c),ai=Coach.prefs(c);
        String area=p.getString("area",""),alias=ai.getString("alias","");
        long now=System.currentTimeMillis();
        Weather w=null;
        if(!area.isEmpty())try{w=weather(p,area,date,now);}catch(Exception ignored){}
        String caption=area.isEmpty()?"天气城市未设置":p.getString("city","")+" · "+(w==null?"天气暂不可用":w.label());
        Fitness profile=new Fitness(c);
        List<String> options=history.plans(w);
        for(int i=0;i<options.size();i++){
            String plan=options.get(i);
            if(plan.contains("轻松跑")||plan.contains("轻松骑行")){
                String adjusted=plan.replace("。以能",profile.target(plan.contains("轻松跑"))+"。以能");
                if(adjusted.length()<100)options.set(i,adjusted);
            }
        }
        if(options.size()==1||history.n==0||alias.isEmpty()||!p.getBoolean("ai",false))
            return new Advice(options.get(0),caption+" · 本机");
        StringBuilder data=new StringBuilder(history.context).append("\n").append(w.context()).append(profile.daily());
        for(int i=0;i<options.size();i++)data.append("\n").append(i).append(" ").append(options.get(i));
        String hash=FilesIO.fingerprint((date+area+alias+data).getBytes(StandardCharsets.UTF_8));
        int index=-1;
        if(!manual&&hash.equals(p.getString("hash","")))index=p.getInt("choice",-1);
        else if(manual||!hash.equals(p.getString("attempt",""))||now-p.getLong("when",0)>900000){
            p.edit().putString("attempt",hash).putLong("when",now).apply();
            try{
                if(!p.getBoolean("ai",false)||!area.equals(p.getString("area","")))throw new IOException();
                String answer=selector.select(data.toString(),alias);
                int i=Integer.parseInt(answer);
                if(i>=0&&i<options.size()&&hash.equals(p.getString("attempt",""))){
                    index=i;p.edit().putString("hash",hash).putInt("choice",i).apply();
                }
            }catch(Exception ignored){}
        }
        if(manual&&index<0&&hash.equals(p.getString("hash","")))throw new IOException();
        return new Advice(options.get(Math.max(index,0)),caption+(index<0?" · 本机":" · AI"));
    }
}
