package app.ridge;

import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

class Track {
    static final String[] SPORTS={"全部运动","跑步","骑行","步行","徒步","其他"};
    static final ZoneId ZONE=ZoneId.systemDefault();
    String id="",name="";
    String coachText,coachSource;
    float aerobic=-1,anaerobic=-1;
    int ftp;
    int calories,descent,elapsed,moving,avgPower,avgCadence;
    int sport=5, secs,hr,ascent, count;
    long start;
    boolean sourceTime=true;
    double meters;
    ArrayList<Pt> points=new ArrayList<>();
    static class Pt {
        double lat,lon;
        long time;
        int hr;
        int cadence,power=-1; float cumulative=Float.NaN;
        float alt, speed;
        boolean cut;
        Pt(double y,double x,long t,int h,float a,float v,boolean c){
            lat=y;lon=x;time=t;hr=h;alt=a;speed=v;cut=c;
        }
        boolean geo(){return Math.abs(lat)<=85.051129 && Math.abs(lon)<=180;}
    }
    static int type(String v){
        v=v.toLowerCase(Locale.ROOT);
        if(v.contains("run")||v.contains("跑")||v.equals("1"))return 1;
        if(v.contains("cycl")||v.contains("bike")||v.contains("ride")||v.contains("骑")||v.equals("2"))return 2;
        if(v.contains("walk")||v.contains("步行")||v.equals("11"))return 3;
        if(v.contains("hik")||v.contains("徒步")||v.equals("17"))return 4;
        return 5;
    }
    LocalDate date(){return Instant.ofEpochMilli(start).atZone(ZONE).toLocalDate();}
    static String fmt(String f,Object...args){return String.format(Locale.CHINA,f,args);}
    static String duration(int seconds){return fmt("%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);}
    String day(){return Instant.ofEpochMilli(start).atZone(ZONE).format(DateTimeFormatter.ofPattern("M月d日  HH:mm"));}
    String pace(){
        if(secs<=0||meters<=0)return "—";
        if(sport==2)return fmt("%.1f km/h",meters*3.6/secs);
        int p=(int)Math.round(secs*1000/meters);
        return fmt("%d′%02d″ /km",p/60,p%60);
    }
    static double distance(Pt a,Pt b){
        double x=Math.toRadians(a.lon-b.lon), y=Math.toRadians(a.lat-b.lat);
        double h=Math.sin(y/2)*Math.sin(y/2)+Math.cos(Math.toRadians(a.lat))*Math.cos(Math.toRadians(b.lat))*Math.sin(x/2)*Math.sin(x/2);
        return 12742000*Math.asin(Math.sqrt(Math.min(1,h)));
    }
    void finish() throws IOException {
        if(points.isEmpty()&&start==0)throw new IOException("没有运动数据");
        long first=0,last=0; double dist=0,total=0,up=0;
        int beats=0; Pt prev=null; float anchor=Float.NaN;
        for(Pt p:points){
            if(p.time>0){if(first==0)first=p.time;last=p.time;}
            if(p.hr>0&&p.hr<255){total+=p.hr;beats++;}
            if(p.geo()){
                count++;
                if(prev==null||!prev.geo())p.cut=true;
                if(!p.cut){
                    double d=distance(prev,p),dt=(p.time-prev.time)/1000.;
                    if(dt<0||dt>300||d>10000||(dt>0&&d/dt>75)||Math.abs(prev.lon-p.lon)>180)p.cut=true;
                    else {dist+=d;if(dt>0&&!(p.speed>0))p.speed=(float)(d/dt);}
                }
            }
            if(p.cut)anchor=Float.NaN;
            if(Float.isFinite(p.alt)){
                if(!Float.isFinite(anchor))anchor=p.alt;
                if(Math.abs(p.alt-anchor)>=3){up+=Math.max(0,p.alt-anchor);anchor=p.alt;}
            }
            prev=p;
        }
        if(start<=0)start=first;
        if(start==0){sourceTime=false;start=System.currentTimeMillis();}
        if(elapsed==0)elapsed=(int)Math.max(0,(last-first)/1000);
        if(secs==0)secs=(int)Math.max(0,(last-first)/1000);
        if(meters<=0)meters=dist;
        if(ascent==0)ascent=(int)Math.round(up);
        if(hr==0&&beats>0)hr=(int)Math.round(total/beats);
        if(name.trim().isEmpty())name=SPORTS[sport];
        name=name.substring(0,Math.min(name.length(),96));
    }
    static ArrayList<Track> examples(){
        ArrayList<Track> list=new ArrayList<>();
        double[][] nodes={{0,0},{-.82,-.13},{-1.28,-.76},{-1.25,-1.33},{-.93,-1.77},{.05,-1.93},{.85,-1.36},{1.12,-.72},{.58,-.14},{-.52,-1.12},{1.87,-1.58},{2.08,-.54},{1.12,.31},{.41,.55},{-1.08,.66},{-2.33,-.34},{-2.15,-1.23},{-2.36,-1.83},{-.86,-2.57},{.31,-2.34},{1.60,-2.27},{-2.01,.52},{-1.53,-2.47},{2.59,-.61},{2.36,-1.69},{1.42,.82},{.35,1.01},{-.67,.88},{-2.75,-.07},{-2.55,-1.12},{-1.87,-2.71},{.83,-2.79},{-.43,-1.71},{-.05,-.63},{-1.11,-.45},{-1.55,.28},{.76,.42},{-.67,.49}};
        int[][] routes={
          {0,1,2,3,4,5,6,7,8,0},{0,1,34,2,3,9,33,7,8,0},{0,1,2,3,4,5,6,10,11,12,13,0},
          {0,1,14,21,15,16,17,22,18,19,20,10,7,8,0},{0,1,9,32,5,6,7,8,0},
          {0,1,2,3,4,5,6,7,12,36,13,0},{0,1,14,15,2,3,4,5,32,9,1,0},
          {0,1,2,3,4,5,6,10,24,23,11,7,8,0},{0,1,35,21,28,29,16,3,4,5,6,7,8,0},
          {0,1,2,3,4,32,9,33,0},{0,1,2,3,4,5,6,7,8,0},
          {0,13,26,25,12,11,10,6,5,4,3,2,1,0},{0,1,2,3,4,5,19,31,20,10,11,7,8,0},
          {0,1,35,15,16,3,4,5,6,7,8,0},{0,1,14,27,26,13,0},{0,1,2,15,16,17,30,22,18,4,5,6,7,8,0},
          {0,1,2,3,4,5,6,7,8,0},{0,1,2,3,4,5,6,7,8,0},
          {0,13,36,8,7,6,5,4,3,2,1,0},{0,1,37,14,35,34,2,3,4,5,6,7,8,0}};
        Random rand=new Random(33);
        for(int k=0;k<32;k++){
            Track t=new Track();t.id="sample-"+k;
            t.sport=new int[]{1,2,1,3,1,4,2}[k%7];
            t.name=new String[]{"湖畔晨跑","午后骑行","环湖节奏跑","公园散步","轻松跑","山麓徒步","周末骑行"}[k%7];
            t.start=LocalDate.now().minusDays(k<5?k:k*6L).atTime(k==1?15:7,13).atZone(ZONE).toInstant().toEpochMilli();
            int[] path=routes[k%7];long time=t.start; double v=t.sport==1?3.1:t.sport==2?6.4:1.6;
            for(int j=1;j<path.length;j++){
                double[] a=nodes[path[j-1]],b=nodes[path[j]];
                for(int i=0;i<=50;i++){
                    double f=i/50.;
                    int u=path[j-1],z=path[j],seed=Math.min(u,z)*39+Math.max(u,z);
                    double g=u<z?f:1-f;
                    double w=(u<z?1:-1)*Math.sin(g*Math.PI)*(.13*Math.cos(seed)+.055*Math.sin(8*g+seed)+.026*Math.cos(g*21+seed)+.009*Math.sin(40*g+seed));
                    double x=a[0]+f*(b[0]-a[0])-w*(b[1]-a[1]),y=a[1]+f*(b[1]-a[1])+w*(b[0]-a[0]);
                    Pt p=new Pt(30.255+y*.009+rand.nextGaussian()*.000014,120.15+x*.0104+rand.nextGaussian()*.000014,time,(int)(108+7*v+15*Math.sin((i+j*50)*.03)+rand.nextInt(7)),(float)(31+15*Math.sin(j+f)+5*Math.cos(f*3+j)),(float)(v+.36*Math.sin(j*3+f)+rand.nextDouble()*.22),false);
                    if(!t.points.isEmpty())time+=(long)(1000*distance(t.points.get(t.points.size()-1),p)/p.speed);
                    p.time=time;p.cadence=(int)((t.sport==2?81:164)+6*Math.sin(i*.21));p.power=(int)(154+v*19+32*Math.cos(i*.27));t.points.add(p);
                }
            }
            try{t.finish();}catch(IOException ignored){}
            list.add(t);
        }
        return list;
    }
}
