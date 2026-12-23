package app.ridge;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import com.garmin.fit.*;
import static app.ridge.Track.*;

class FilesIO {
    static final int MAX=32*1024*1024;
    static byte[] bytes(InputStream in,int max)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        byte[] buf=new byte[16384]; int n;
        while((n=in.read(buf))!=-1){
            if(b.size()+n>max)throw new IOException("单个文件过大");
            b.write(buf,0,n);
        }
        return b.toByteArray();
    }
    static String fingerprint(byte[] data)throws Exception{
        StringBuilder s=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(data))s.append(fmt("%02x",b&255));
        return s.toString();
    }
    static Track parse(byte[] data) throws Exception {
        Track t;
        if(data.length>=12 && data[8]=='.' && data[9]=='F'&&data[10]=='I'&&data[11]=='T')t=fit(data);
        else t=gpx(data);
        t.id=fingerprint(data);t.finish();return t;
    }
    static Track fit(byte[] data)throws Exception{
        Track t=new Track();Decode d=new Decode();MesgBroadcaster bus=new MesgBroadcaster(d);
        bus.addListener((RecordMesgListener)m->{
            if(t.points.size()>=450000)throw new IllegalArgumentException("轨迹过长");
            Integer y=m.getPositionLat(),x=m.getPositionLong();
            Float a=m.getEnhancedAltitude(),v=m.getEnhancedSpeed();
            if(a==null)a=m.getAltitude();if(v==null)v=m.getSpeed();
            double unit=180./2147483648.;
            t.points.add(new Pt(y==null?Double.NaN:y*unit,x==null?Double.NaN:x*unit,
                m.getTimestamp()==null?0:m.getTimestamp().getDate().getTime(),
                m.getHeartRate()==null?0:m.getHeartRate(),a==null?Float.NaN:a,v==null?0:v,false));
            Pt pt=t.points.get(t.points.size()-1);
            if(m.getPower()!=null)pt.power=m.getPower();
            if(m.getDistance()!=null)pt.cumulative=m.getDistance();
            if(m.getCadence()!=null)pt.cadence=m.getCadence();
        });
        bus.addListener((SessionMesgListener)m->{
            if(t.start==0){
                if(m.getThresholdPower()!=null)t.ftp=Fitness.power(m.getThresholdPower());
                if(m.getTotalTrainingEffect()!=null)t.aerobic=m.getTotalTrainingEffect();
                if(m.getTotalAnaerobicTrainingEffect()!=null)t.anaerobic=m.getTotalAnaerobicTrainingEffect();
                if(m.getSport()!=null)t.sport=type(m.getSport().toString());
                if(m.getStartTime()!=null)t.start=m.getStartTime().getDate().getTime();
                if(m.getAvgHeartRate()!=null)t.hr=m.getAvgHeartRate();
            }else {t.sport=5;t.hr=0;t.ftp=0;t.aerobic=t.anaerobic=-1;t.name="组合运动";}
            if(m.getTotalDistance()!=null)t.meters+=m.getTotalDistance();
            if(m.getTotalTimerTime()!=null)t.secs+=Math.round(m.getTotalTimerTime());
            if(m.getTotalCalories()!=null)t.calories+=m.getTotalCalories();
            if(m.getTotalElapsedTime()!=null)t.elapsed+=Math.round(m.getTotalElapsedTime());
            if(m.getTotalMovingTime()!=null)t.moving+=Math.round(m.getTotalMovingTime());
            if(m.getTotalDescent()!=null)t.descent+=m.getTotalDescent();
            if(m.getAvgPower()!=null)t.avgPower=m.getAvgPower();
            if(m.getAvgCadence()!=null)t.avgCadence=m.getAvgCadence();
            if(m.getTotalAscent()!=null)t.ascent+=m.getTotalAscent();
        });
        if(!d.read(new ByteArrayInputStream(data),bus,bus))throw new IOException("FIT 解码失败");
        if(t.sport==1||t.sport==3||t.sport==4){
            t.avgCadence*=2;for(Pt p:t.points)p.cadence*=2;
        }
        return t;
    }
    static Track gpx(byte[] data)throws Exception{
        XmlPullParser x=Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        x.setInput(new ByteArrayInputStream(data),null);
        Track t=new Track();Pt p=null;boolean cut=true;
        for(int e=x.next();e!=XmlPullParser.END_DOCUMENT;e=x.next()){
            String n=x.getName();
            if(e==XmlPullParser.START_TAG){
                if(x.getDepth()>64)throw new IOException("GPX 层级过深");
                if(x.getDepth()==1&&!"gpx".equals(n))throw new IOException("不支持的格式");
                if("trkseg".equals(n)||"rte".equals(n))cut=true;
                if("trkpt".equals(n)||"rtept".equals(n)){
                    p=new Pt(Double.parseDouble(x.getAttributeValue(null,"lat")),Double.parseDouble(x.getAttributeValue(null,"lon")),0,0,Float.NaN,0,cut);
                    if(!p.geo())throw new IOException("坐标无效");
                    cut=false;
                }else if(p==null){
                    if("name".equals(n)&&t.name.isEmpty())t.name=x.nextText().trim();
                    if("type".equals(n))t.sport=type(x.nextText().trim());
                }else if("ele".equals(n))p.alt=Float.parseFloat(x.nextText());
                else if("cad".equals(n))p.cadence=Integer.parseInt(x.nextText().trim());
                else if("power".equals(n))p.power=Math.round(Float.parseFloat(x.nextText().trim()));
                else if("hr".equals(n))p.hr=Integer.parseInt(x.nextText().trim());
                else if("time".equals(n)){
                    String s=x.nextText().trim();
                    try{p.time=Instant.parse(s).toEpochMilli();}catch(Exception ex){p.time=java.time.LocalDateTime.parse(s).atZone(ZONE).toInstant().toEpochMilli();}
                }
            }else if(e==XmlPullParser.END_TAG&&p!=null&&("trkpt".equals(n)||"rtept".equals(n))){
                t.points.add(p);p=null;
                if(t.points.size()>450000)throw new IOException("轨迹过长");
            }
        }
        if(t.points.size()<2)throw new IOException("没有有效轨迹");
        return t;
    }
    interface Visitor {void file(byte[] b)throws Exception;}
    static void visit(InputStream in,Visitor visitor)throws Exception{
        BufferedInputStream buf=new BufferedInputStream(in);buf.mark(8);
        boolean zip=buf.read()=='P'&&buf.read()=='K';buf.reset();
        if(!zip){visitor.file(bytes(buf,MAX));return;}
        int n=0;long total=0;
        try(ZipInputStream z=new ZipInputStream(buf)){
            for(ZipEntry e;(e=z.getNextEntry())!=null;){
                if(++n>25000)throw new IOException("压缩包条目过多");
                String name=e.getName().toLowerCase(Locale.ROOT);
                byte[] b=bytes(z,MAX);
                if((total+=b.length)>2L*1024*1024*1024)throw new IOException("压缩包过大");
                if(name.endsWith(".fit")||name.endsWith(".gpx")||name.endsWith(".ridge"))visitor.file(b);
            }
        }
    }
}
