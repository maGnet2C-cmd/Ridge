package app.ridge;
import static app.ridge.Track.*;
import java.util.*;

class Analysis {
    static class Split {
        double meters,seconds,elev,beats,heartTime;
        String rate(boolean bike){
            if(seconds<=0||meters<=0)return "—";
            if(bike)return fmt("%.1f",3.6*meters/seconds);
            int n=(int)Math.round(1000*seconds/meters);
            return fmt("%d:%02d",n/60,n%60);
        }
    }
    List<Split> splits=new ArrayList<>();
    int peakHr,peakPower,peakCad,avgPower,avgCad,hrSamples;
    double peakSpeed,high=-Double.MAX_VALUE,low=Double.MAX_VALUE;
    int[] zones=new int[5];
    Analysis(Track t){
        Pt last=null;Split current=new Split();
        long watts=0,cadence=0;int np=0,nc=0;
        double length=t.sport==2?5000:1000;
        for(Pt p:t.points){
            if(p.hr>0&&p.hr<255)peakHr=Math.max(peakHr,p.hr);
            if(p.power>=0){watts+=p.power;np++;peakPower=Math.max(peakPower,p.power);}
            if(p.cadence>0){cadence+=p.cadence;nc++;peakCad=Math.max(peakCad,p.cadence);}
            if(p.speed>0&&p.speed<75)peakSpeed=Math.max(peakSpeed,p.speed);
            if(Float.isFinite(p.alt)){high=Math.max(high,p.alt);low=Math.min(low,p.alt);}
        }
        avgPower=t.avgPower>0?t.avgPower:np==0?0:(int)Math.round((double)watts/np);
        avgCad=t.avgCadence>0?t.avgCadence:nc==0?0:(int)Math.round((double)cadence/nc);
        for(Pt p:t.points){
            Pt prev=last;last=p;if(prev==null)continue;
            double dt=(p.time-prev.time)/1000.;
            if(dt<=0||dt>300)continue;
            if(p.hr>0&&p.hr<=peakHr){
                int index=Math.min(4,Math.max(0,p.hr*10/peakHr-5));
                int sec=(int)Math.round(dt);zones[index]+=sec;hrSamples+=sec;
            }
            if(p.cut)continue;
            double d=p.cumulative-prev.cumulative;
            if(!Double.isFinite(d)||d<0){
                if(!p.geo()||!prev.geo())continue;
                d=distance(prev,p);
            }
            if(d>dt*75)continue;
            double delta=Float.isFinite(p.alt-prev.alt)?p.alt-prev.alt:0;
            if(d==0){if(current.meters>0)current.seconds+=dt;continue;}
            double remain=d;
            while(remain>1e-6){
                double portion=Math.min(remain,length-current.meters);
                double s=dt*portion/d;
                current.meters+=portion;current.seconds+=s;current.elev+=delta*portion/d;
                if(p.hr>0&&p.hr<255){current.heartTime+=s;current.beats+=s*p.hr;}
                remain-=portion;
                if(current.meters>=length-1e-6){splits.add(current);current=new Split();}
            }
        }
        if(current.meters>=1)splits.add(current);
    }
}
