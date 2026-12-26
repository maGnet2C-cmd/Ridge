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
    static final String VERSION="ridge-plan-agent-2";
    static final String PROMPT="你是迹野内置的运动计划教练。根据过去30天训练、近期负荷、今日日期与天气、佳明运动能力档案和本机候选方案，直接写出今天的运动建议。\n"
        +"决策规则：安全优先，已完成足够运动、连续训练过多、近期负荷明显上升、天气危险或恢复不明时，优先减量或休息；从候选方案中选择或在其强度范围内调整，优先近期常做的运动。\n"
        +"参考心率分区和FTP时区分本次、档案和已过期；输入没有的指标不要提及，也不要编造阈值。若提供“最近建议”，今天的方案或侧重点必须与最近两天不同，避免复用相同句式和相同数值。\n"
        +"输出一句话自然中文建议，包含一个具体安排或休息建议及一个理由或注意事项，60至90字，含标点最多100字；只输出这句话，不要编号、标题、Markdown或解释。";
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
            ArrayList<String[]> recent=new ArrayList<>();
            for(Track t:list){
                if(!t.sourceTime||t.secs<=0||t.id.startsWith("sample-"))continue;
                long age=ChronoUnit.DAYS.between(Instant.ofEpochMilli(t.start).atZone(ZoneId.systemDefault()).toLocalDate(),today);
                if(age<0||age>=30)continue;
                seconds[(int)age]+=t.secs;counts[t.sport]++;total+=t.secs;n++;
                last=Math.min(last,(int)age);
                if(age<7){
                    week+=t.secs;
                    String item=SPORTS[t.sport]+" "+Math.max(1,t.secs/60)+"分钟 "+fmt("%.1f",t.meters/1000)+"公里"+(t.hr>0?" 平均心率"+t.hr:"");
                    recent.add(new String[]{String.valueOf(age),item});
                }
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
            b.append(" 此前连续运动天数 ").append(streak);
            if(n>0)b.append(" 距上次运动 ").append(last).append("天");
            double weekDaily=week/7.0,priorDaily=(total-week)/23.0;
            if(priorDaily>0.01)b.append(fmt(" 近7天日均分钟/此前23天日均分钟 %.2f",weekDaily/priorDaily));
            if(!recent.isEmpty()){
                recent.sort(Comparator.comparingInt(x->Integer.parseInt(x[0])));
                b.append(" 最近7天记录：");
                for(int i=0;i<recent.size();i++){
                    if(i>0)b.append("；");
                    b.append(recent.get(i)[0]).append("天前 ").append(recent.get(i)[1]);
                }
            }
            b.append(" 今天到29天前每日运动秒数 ").append(Arrays.toString(seconds));
            context=b.toString();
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
    interface Writer{String write(String data,String alias)throws Exception;}
    static final class Prepared {
        final Weather w;
        final String caption;
        final List<String> options;
        final Fitness profile;
        Prepared(Weather w,String caption,List<String> options,Fitness profile){
            this.w=w;this.caption=caption;this.options=options;this.profile=profile;
        }
    }
    static Prepared prepare(Context c,History history,LocalDate date)throws Exception{
        SharedPreferences p=prefs(c);
        String area=p.getString("area","");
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
        return new Prepared(w,caption,options,profile);
    }
    static Advice plan(Context c,History history,LocalDate date)throws Exception{
        return plan(c,history,date,false);
    }
    static Advice plan(Context c,History history,LocalDate date,boolean manual)throws Exception{
        SharedPreferences ai=Coach.prefs(c);
        Writer writer=(data,alias)->Coach.request(ai.getInt("provider",0),ai.getString("model",""),Coach.read(c,alias),data,PROMPT);
        return planAgent(c,history,date,writer,manual);
    }
    static Advice planAgent(Context c,History history,LocalDate date,Writer writer,boolean manual)throws Exception{
        SharedPreferences p=prefs(c),ai=Coach.prefs(c);
        Prepared pr=prepare(c,history,date);
        String alias=ai.getString("alias","");
        if(!p.getBoolean("ai",false)||alias.isEmpty()||history.n==0||pr.options.size()==1){
            Advice local=new Advice(pr.options.get(0),pr.caption+" · 本机");
            remember(c,date,local.text);
            return local;
        }
        List<String[]> recent=recentEntries(c,date);
        String previous=manual?p.getString("agentText",""):"";
        StringBuilder data=new StringBuilder();
        data.append("今天日期 ").append(date).append(" 周").append("一二三四五六日".charAt(date.getDayOfWeek().getValue()-1)).append('\n');
        data.append(history.context).append('\n');
        data.append(pr.w==null?"天气未确认":pr.w.context()).append('\n');
        String profile=pr.profile.daily().trim();
        if(!profile.isEmpty())data.append(profile).append('\n');
        if(!recent.isEmpty()){
            data.append("最近建议（方案或侧重点必须与最近两天不同）：\n");
            for(String[] r:recent){
                long days=ChronoUnit.DAYS.between(LocalDate.parse(r[0]),date);
                data.append(days).append("天前：").append(r[1]).append('\n');
            }
        }
        data.append("候选方案：\n");
        for(int i=0;i<pr.options.size();i++)data.append(i).append(' ').append(pr.options.get(i)).append('\n');
        String area=p.getString("area","");
        String hash=FilesIO.fingerprint((VERSION+"\n"+date+"\n"+area+"\n"+alias+"\n"+data).getBytes(StandardCharsets.UTF_8));
        if(!manual&&hash.equals(p.getString("agentHash",""))&&p.contains("agentText")){
            return new Advice(p.getString("agentText",""),p.getString("agentCaption",pr.caption+" · AI"));
        }
        String promptData=data.toString();
        if(!previous.isEmpty())promptData+="今天上一次建议（请换一个方案或侧重点）："+previous+"\n";
        try{
            String answer=clean(writer.write(promptData,alias));
            if(answer.isEmpty())throw new IOException("empty");
            String source="AI";
            if(repeated(answer,recent,previous)){
                String again=clean(writer.write(promptData+"上一次输出与最近建议相同。请换一个方案或侧重点，不要重复原句，仍遵守候选范围和字数要求。\n",alias));
                if(!again.isEmpty()&&!repeated(again,recent,previous))answer=again;
                else{
                    String alternate=null;
                    for(String option:pr.options)if(!repeated(option,recent,previous)){alternate=option;break;}
                    if(alternate!=null){answer=alternate;source="本机";}
                }
            }
            p.edit().putString("agentHash",hash).putString("agentText",answer)
                .putString("agentCaption",pr.caption+" · "+source).apply();
            remember(c,date,answer);
            return new Advice(answer,pr.caption+" · "+source);
        }catch(Exception e){
            if(manual)throw e instanceof IOException?(IOException)e:new IOException(e);
            String fallback=pr.options.get(0);
            remember(c,date,fallback);
            return new Advice(fallback,pr.caption+" · 本机");
        }
    }
    static Advice plan(Context c,History history,LocalDate date,Selector selector)throws Exception{
        return plan(c,history,date,selector,false);
    }
    static Advice plan(Context c,History history,LocalDate date,Selector selector,boolean manual)throws Exception{
        SharedPreferences p=prefs(c),ai=Coach.prefs(c);
        Prepared pr=prepare(c,history,date);
        String area=p.getString("area",""),alias=ai.getString("alias","");
        if(pr.options.size()==1||history.n==0||alias.isEmpty()||!p.getBoolean("ai",false))
            return new Advice(pr.options.get(0),pr.caption+" · 本机");
        long now=System.currentTimeMillis();
        StringBuilder data=new StringBuilder(history.context).append("\n")
            .append(pr.w==null?"天气尚未确认":pr.w.context()).append(pr.profile.daily());
        for(int i=0;i<pr.options.size();i++)data.append("\n").append(i).append(" ").append(pr.options.get(i));
        String hash=FilesIO.fingerprint((date+area+alias+data).getBytes(StandardCharsets.UTF_8));
        int index=-1;
        if(!manual&&hash.equals(p.getString("hash","")))index=p.getInt("choice",-1);
        else if(manual||!hash.equals(p.getString("attempt",""))||now-p.getLong("when",0)>900000){
            p.edit().putString("attempt",hash).putLong("when",now).apply();
            try{
                if(!p.getBoolean("ai",false)||!area.equals(p.getString("area","")))throw new IOException();
                String answer=selector.select(data.toString(),alias);
                int i=Integer.parseInt(answer);
                if(i>=0&&i<pr.options.size()&&hash.equals(p.getString("attempt",""))){
                    index=i;p.edit().putString("hash",hash).putInt("choice",i).apply();
                }
            }catch(Exception ignored){}
        }
        if(manual&&index<0&&hash.equals(p.getString("hash","")))throw new IOException();
        return new Advice(pr.options.get(Math.max(index,0)),pr.caption+(index<0?" · 本机":" · AI"));
    }
    static void forget(Context c){
        prefs(c).edit().remove("agentHash").remove("agentText").remove("agentCaption").remove("agentRecent").apply();
    }
    static String clean(String value){
        return value==null?"":value.replaceAll("\\s+"," ").trim();
    }
    private static String key(String text){
        return text==null?"":text.replaceAll("[\\s，。！？；：、,.!?;:]+","");
    }
    private static boolean repeated(String text,List<String[]> recent,String previous){
        String k=key(text);
        if(k.isEmpty())return false;
        if(previous!=null&&!previous.isEmpty()&&k.equals(key(previous)))return true;
        for(String[] row:recent)if(k.equals(key(row[1])))return true;
        return false;
    }
    private static List<String[]> recentEntries(Context c,LocalDate before){
        ArrayList<String[]> rows=new ArrayList<>();
        try{
            JSONArray a=new JSONArray(prefs(c).getString("agentRecent","[]"));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.optJSONObject(i);if(o==null)continue;
                LocalDate day;
                try{day=LocalDate.parse(o.optString("date",""));}catch(Exception e){continue;}
                String text=o.optString("text","");
                if(day.isBefore(before)&&!text.isEmpty())rows.add(new String[]{day.toString(),text});
            }
        }catch(Exception ignored){}
        rows.sort(Comparator.comparing(x->x[0]));
        while(rows.size()>6)rows.remove(0);
        return rows;
    }
    private static void remember(Context c,LocalDate date,String text){
        if(text==null||text.isEmpty())return;
        try{
            JSONArray old=new JSONArray(prefs(c).getString("agentRecent","[]"));
            JSONArray now=new JSONArray();
            for(int i=0;i<old.length();i++){
                JSONObject o=old.optJSONObject(i);if(o==null)continue;
                if(date.toString().equals(o.optString("date","")))continue;
                now.put(o);
            }
            now.put(new JSONObject().put("date",date.toString()).put("text",text));
            while(now.length()>10)now.remove(0);
            prefs(c).edit().putString("agentRecent",now.toString()).apply();
        }catch(Exception ignored){}
    }
}
