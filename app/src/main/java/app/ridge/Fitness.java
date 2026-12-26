package app.ridge;

import android.content.*;
import android.database.Cursor;
import java.nio.file.Files;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.json.*;

final class Fitness {
    static final String HR="/biometric-service/heartRateZones/v2?generateDefaults=false";
    static final String RIDES="/activitylist-service/activities/search/activities?activityType=cycling&start=0&limit=20&sortBy=startLocal&sortOrder=desc";
    static final String[] TYPES={"DEFAULT","RUNNING","CYCLING","SWIMMING","ROWING"};
    static final String[] LABELS={"通用","跑步","骑行","游泳","划船"};
    static final int MAX_AGE=90;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("fitness",0);}
    static void clear(Context c){prefs(c).edit().clear().apply();}
    static int valid(int v,int min,int max){return v>=min&&v<=max?v:0;}
    static int power(int watts){return valid(watts,30,800);}
    static class Zone {
        final int max,rest,threshold;
        final int[] floor=new int[5];
        boolean complete=true;
        Zone(JSONObject o){
            max=valid(o.optInt("maxHeartRateUsed"),80,250);
            rest=valid(o.optInt("restingHeartRateUsed"),25,max>0?max-1:150);
            threshold=valid(o.optInt("lactateThresholdHeartRateUsed"),50,max>0?max:250);
            for(int i=0;i<5;i++){
                floor[i]=valid(o.optInt("zone"+(i+1)+"Floor"),1,max>0?max:250);
                if(floor[i]==0||i>0&&floor[i]<=floor[i-1])complete=false;
            }
        }
        String describe(){
            List<String> fields=new ArrayList<>();
            if(max>0)fields.add("最大 "+max);
            if(rest>0)fields.add("静息 "+rest);
            if(threshold>0)fields.add("乳酸阈值 "+threshold);
            if(complete)fields.add("Z1–Z5 下限 "+Arrays.toString(floor));
            return String.join(" · ",fields);
        }
        int[] durations(Track t){
            if(!complete)return null;
            int[] seconds=new int[6];int total=0;
            for(int i=1;i<t.points.size();i++){
                Track.Pt pt=t.points.get(i);
                long span=pt.time-t.points.get(i-1).time;
                if(pt.cut||pt.hr<1||pt.hr>=255||span<=0||span>300000)continue;
                int z=0;while(z<5&&pt.hr>=floor[z])z++;
                int sec=Math.round(span/1000f);seconds[z]+=sec;total+=sec;
            }
            return total==0?null:seconds;
        }
        String distribution(Track t){
            int[] seconds=durations(t);
            return seconds==null?"":" 低于Z1及Z1至Z5依次累计秒数"+Arrays.toString(seconds);
        }
    }
    final Map<String,Zone> zones=new LinkedHashMap<>();
    final int ftp;final String rideDate,source,hrDate,status;
    final boolean recent;
    Fitness(Context c){
        SharedPreferences p=prefs(c);
        hrDate=p.getString("hrDate","");
        rideDate=p.getString("rideDate","");
        source=p.getString("source","");
        status=p.getString("status","下次同步佳明活动时自动更新");
        ftp=power(p.getInt("ftp",0));recent=fresh(rideDate);
        try{
            JSONArray arr=new JSONArray(p.getString("zones","[]"));
            for(int i=0;i<arr.length();i++){
                JSONObject o=arr.optJSONObject(i);if(o==null)continue;
                Zone z=new Zone(o);
                if(!z.describe().isEmpty())zones.put(o.optString("sport","DEFAULT"),z);
            }
        }catch(JSONException ignored){}
    }
    static boolean fresh(String date){
        try{
            long days=ChronoUnit.DAYS.between(LocalDate.parse(date),LocalDate.now());
            return days>=0&&days<=MAX_AGE;
        }catch(Exception e){return false;}
    }
    Zone zone(int sport){
        if(!fresh(hrDate))return null;
        return zones.getOrDefault(sport==1?"RUNNING":sport==2?"CYCLING":"DEFAULT",zones.get("DEFAULT"));
    }
    Zone zoneForDetail(int sport){
        return zones.getOrDefault(sport==1?"RUNNING":sport==2?"CYCLING":"DEFAULT",zones.get("DEFAULT"));
    }
    String detail(Track t){
        Zone z=zone(t.sport);
        String data=z==null?"":"\n佳明目前心率分区配置参考(bpm) "+z.describe()+z.distribution(t);
        if(t.sport==2){
            if(power(t.ftp)>0)data+=" 本次FIT记录的骑行FTP "+t.ftp+" W";
            else if(ftp>0&&recent&&t.sourceTime&&!t.date().isBefore(LocalDate.parse(rideDate))&&fresh(t.date().toString()))
                data+=" 近期骑行记录参考FTP "+ftp+" W";
        }
        return data;
    }
    String daily(){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<=2;i++){
            Zone z=zones.get(TYPES[i]);
            if(z!=null&&fresh(hrDate))s.append("\n佳明").append(LABELS[i]).append("心率配置(bpm) ").append(z.describe());
        }
        if(recent&&ftp>0)s.append("\n近期骑行记录参考FTP ").append(ftp).append(" W");
        return s.toString();
    }
    String target(boolean run){
        Zone z=zone(run?1:2);
        if(!run&&recent&&ftp>0)return "，参考功率 "+Math.round(ftp*.55)+"–"+Math.round(ftp*.65)+" W";
        if(z!=null&&z.complete)return "，参考心率 "+z.floor[1]+"–"+(z.floor[2]-1)+" bpm";
        return "";
    }
    interface Read {String get(String path)throws Exception;}
    static int localFit(Store store,String remote){
        try(Cursor cur=store.getReadableDatabase().rawQuery("SELECT id FROM tracks WHERE remote=? AND sport=2",new String[]{remote})){
            if(cur.moveToFirst())return power(FilesIO.parse(Files.readAllBytes(store.original(cur.getString(0)).toPath())).ftp);
        }catch(Exception ignored){}
        return 0;
    }
    static String refresh(Context c,Read read,JSONArray limited,String prefix)throws InterruptedException{
        SharedPreferences p=prefs(c);SharedPreferences.Editor edit=p.edit();
        String today=LocalDate.now().toString();
        String hr="心率已更新",watts="未发现新 FTP";
        try{
            JSONArray a=new JSONArray(read.get(HR));
            JSONArray useful=new JSONArray();
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);
                if(Arrays.asList(TYPES).contains(o.optString("sport","DEFAULT"))&&!new Zone(o).describe().isEmpty())useful.put(o);
            }
            if(a.length()>0&&useful.length()==0)throw new JSONException("invalid zones");
            edit.putString("zones",useful.toString()).putString("hrDate",today);
            if(a.length()==0)hr="暂无心率配置";
        }catch(InterruptedException ex){throw ex;}
        catch(Exception ex){hr="心率更新失败";}
        try{
            JSONArray rides=limited==null?new JSONArray(read.get(RIDES)):limited;
            int queries=0;boolean error=false;
            String latest=p.getString("stamp","");
            for(int i=0;i<Math.min(rides.length(),20);i++){
                JSONObject item=rides.getJSONObject(i);
                if(limited!=null){
                    JSONObject type=item.optJSONObject("activityType");
                    if(type==null||Track.type(type.optString("typeKey"))!=2)continue;
                }
                String stamp=item.optString("startTimeLocal","").replace('T',' ');
                if(stamp.length()<10||stamp.compareTo(latest)<0)continue;
                String day=stamp.substring(0,10);
                if(LocalDate.parse(day).isAfter(LocalDate.now().plusDays(1)))continue;
                long id=item.getLong("activityId");
                int value=0;String source="活动详情";
                if(queries<3){
                    queries++;
                    try{
                        JSONObject summary=new JSONObject(read.get("/activity-service/activity/"+id)).optJSONObject("summaryDTO");
                        if(summary!=null){
                            value=power(summary.optInt("functionalThresholdPower"));
                            if(value==0)value=power(summary.optInt("directFunctionalThresholdPower"));
                        }
                    }catch(InterruptedException ex){throw ex;}
                    catch(Exception ex){error=true;if(ex instanceof Sync.ApiError api&&api.code==429)queries=3;}
                }
                if(value==0&&i<3){value=localFit(Store.get(c),prefix+id);source="FIT";}
                if(value==0){value=power(item.optInt("maxFtp"));source="骑行摘要 maxFtp";}
                if(value>0){
                    if(stamp.equals(latest)&&source.contains("maxFtp")&&!p.getString("source","").contains("maxFtp")){
                        watts="FTP 已保留";break;
                    }
                    edit.putInt("ftp",value).putString("rideDate",day).putString("stamp",stamp).putString("source",source);
                    watts="FTP 已更新";break;
                }
            }
            if(error&&watts.equals("未发现新 FTP"))watts="FTP 查询不完整";
        }catch(InterruptedException ex){throw ex;}
        catch(Exception ex){watts="FTP 更新失败";}
        String status=hr+" · "+watts;
        edit.putString("status",status).apply();
        return status;
    }
}
