package app.ridge;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import static app.ridge.Track.*;

/**
 * Collects the local evidence used by the built-in coaching agent.
 * It never sends activity names, activity dates or GPS points to the model.
 */
final class CoachAgent {
    static final String VERSION="ridge-coach-agent-2";

    private CoachAgent(){}

    static String fingerprint(String context)throws Exception{
        return FilesIO.fingerprint((VERSION+"\n"+context).getBytes(StandardCharsets.UTF_8));
    }

    static String detailContext(Context c,Track t,Analysis a){
        Fitness f=new Fitness(c);
        StringBuilder s=new StringBuilder("【本次运动】");
        s.append(Coach.metrics(t,a));
        if(t.elapsed>0)s.append(" 总用时秒 ").append(t.elapsed);
        if(t.moving>0)s.append(" 移动秒 ").append(t.moving);
        if(t.calories>0)s.append(" 热量kcal ").append(t.calories);
        if(t.descent>0)s.append(" 累计下降米 ").append(t.descent);
        if(a.high>=a.low)s.append(" 海拔范围米 ").append(Math.round(a.low)).append("–").append(Math.round(a.high));
        if(t.secs>0&&t.meters>0)s.append(" 平均配速或速度 ").append(t.pace());
        if(a.peakCad>0)s.append(" 峰值踏频或步频 ").append(a.peakCad);

        Fitness.Zone z=f.zoneForDetail(t.sport);
        int[] actual=z==null?null:z.durations(t);
        if(z!=null&&!z.describe().isEmpty()){
            s.append("\n【佳明心率档案】").append(z.describe());
            s.append(Fitness.fresh(f.hrDate)?"（90天内）":"（已过期，仅参考）");
            if(actual!=null)s.append("\n本次按佳明心率分区累计秒数（低于Z1及Z1–Z5）").append(Arrays.toString(actual));
        }
        if(actual==null&&a.hrSamples>0){
            s.append("\n【本次心率相对分布】按本次峰值心率 ").append(a.peakHr)
                .append(" bpm 分5档（<60%，60–70%，70–80%，80–90%，≥90%）秒数 ").append(Arrays.toString(a.zones));
        }

        if(t.sport==2){
            Integer ref=null;
            if(t.ftp>0){
                s.append("\n【本次骑行FTP】本次FIT记录 ").append(t.ftp).append(" W");
                ref=t.ftp;
            }
            if(f.ftp>0){
                boolean applicable=false;
                try{
                    applicable=f.recent&&t.sourceTime&&!t.date().isBefore(LocalDate.parse(f.rideDate))
                        &&Fitness.fresh(t.date().toString());
                }catch(Exception ignored){}
                s.append("\n【佳明骑行FTP】").append(f.ftp).append(" W（")
                    .append(applicable?"近期档案":"当前档案，可能已过期或晚于本次，仅参考").append("）");
                if(ref==null)ref=f.ftp;
            }
            int best=best20Power(t);
            int estimate=best>0?power((int)Math.round(best*.95)):0;
            if(estimate>0){
                s.append("\n【本次功率能力】最佳20分钟平均功率 ").append(best)
                    .append(" W，按95%估算FTP约 ").append(estimate).append(" W");
                if(ref==null)ref=estimate;
            }
            if(ref!=null&&ref>0){
                int[] pz=powerDurations(t,ref);
                if(pz!=null)s.append("\n本次功率分布（参考FTP ").append(ref)
                    .append(" W；分区按<55%，56–75%，76–90%，91–105%，106–120%，>120%）秒数 ")
                    .append(Arrays.toString(pz));
            }
        }

        if(!a.splits.isEmpty()){
            int n=a.splits.size(),show=n<=12?n:0;
            s.append("\n【分段数据】").append(t.sport==2?"每5公里":"每公里").append("（配速或速度，平均心率，净升）");
            if(show>0){
                for(int i=0;i<n;i++)appendSplit(s,a.splits.get(i),i,t.sport==2);
            }else{
                for(int i=0;i<6;i++)appendSplit(s,a.splits.get(i),i,t.sport==2);
                s.append("\n…");
                for(int i=n-4;i<n;i++)appendSplit(s,a.splits.get(i),i,t.sport==2);
            }
        }
        return s.toString();
    }

    private static void appendSplit(StringBuilder s,Analysis.Split sp,int index,boolean bike){
        s.append("\n").append(index+1).append(' ').append(sp.rate(bike));
        if(sp.heartTime>0)s.append(" 心率").append(Math.round(sp.beats/sp.heartTime));
        if(Math.abs(sp.elev)>=1)s.append(" 净升").append(Math.round(sp.elev)).append("m");
    }

    static String compareContext(RouteMemory.Compare c){
        Track a=c.current,b=c.previous;
        StringBuilder s=new StringBuilder("【同路线两次运动对比】");
        s.append("运动 ").append(SPORTS[a.sport]);
        s.append(" 本次距离米 ").append(Math.round(a.meters));
        s.append(" 上次距离米 ").append(Math.round(b.meters));
        if(a.secs>0)s.append(" 本次计时秒 ").append(a.secs);
        if(b.secs>0)s.append(" 上次计时秒 ").append(b.secs);
        s.append(" 本次平均配速或速度 ").append(a.pace());
        s.append(" 上次平均配速或速度 ").append(b.pace());
        if(a.hr>0)s.append(" 本次平均心率 ").append(a.hr);
        if(b.hr>0)s.append(" 上次平均心率 ").append(b.hr);
        if(a.avgPower>0)s.append(" 本次平均功率W ").append(a.avgPower);
        if(b.avgPower>0)s.append(" 上次平均功率W ").append(b.avgPower);
        if(a.secs>0&&b.secs>0&&a.meters>0&&b.meters>0){
            if(a.sport==2){
                double sa=a.meters*3.6/a.secs,sb=b.meters*3.6/b.secs;
                s.append(" 本次较上次均速差km/h ").append(Track.fmt("%.2f",sa-sb));
            }else{
                double pa=a.secs*1000/a.meters,pb=b.secs*1000/b.meters;
                s.append(" 本次较上次配速差秒每公里 ").append(Math.round(pa-pb));
            }
        }
        if(c.valid){
            float[] x=new float[c.speedA.length],y=new float[c.speedB.length];
            for(int i=0;i<x.length;i++){
                x[i]=a.sport==2?c.speedA[i]*3.6f:1000f/c.speedA[i];
                y[i]=a.sport==2?c.speedB[i]*3.6f:1000f/c.speedB[i];
            }
            s.append("\n本次8段").append(a.sport==2?"均速km/h":"配速秒每公里").append(" ");
            sections(s,RouteMemory.sections(x));
            s.append("\n上次8段").append(a.sport==2?"均速km/h":"配速秒每公里").append(" ");
            sections(s,RouteMemory.sections(y));
        }
        return s.toString();
    }

    private static void sections(StringBuilder s,float[] values){
        for(int i=0;i<values.length;i++){
            if(i>0)s.append(' ');
            s.append(Float.isFinite(values[i])?Math.round(values[i]):"—");
        }
    }

    static int power(int watts){
        return watts>=30&&watts<=800?watts:0;
    }

    static int best20Power(Track t){
        if(t.sport!=2||t.points.size()<2)return 0;
        double[] times=new double[t.points.size()+1],energy=new double[t.points.size()+1];
        int n=0;double best=0;
        for(int i=1;i<t.points.size();i++){
            Pt prev=t.points.get(i-1),p=t.points.get(i);
            long ms=p.time-prev.time;
            if(prev.power<0||ms<=0||ms>30000){
                best=Math.max(best,bestWindow(times,energy,n));
                n=0;times[0]=0;energy[0]=0;
                continue;
            }
            double sec=ms/1000.0;
            times[n+1]=times[n]+sec;
            energy[n+1]=energy[n]+prev.power*sec;
            n++;
        }
        best=Math.max(best,bestWindow(times,energy,n));
        return (int)Math.round(best);
    }

    private static double bestWindow(double[] time,double[] energy,int n){
        if(n<=0)return 0;
        double best=0;int r=0;
        for(int l=0;l<n;l++){
            if(r<l)r=l;
            while(r<n&&time[r+1]-time[l]<1200.0)r++;
            if(r>=n)break;
            double total=energy[r]-energy[l];
            double need=1200.0-(time[r]-time[l]);
            if(need>1e-6){
                double sec=time[r+1]-time[r];
                if(sec<=0)continue;
                total+=(energy[r+1]-energy[r])/sec*need;
            }
            best=Math.max(best,total/1200.0);
        }
        return best;
    }

    static int[] powerDurations(Track t,int ftp){
        if(ftp<=0)return null;
        int[] seconds=new int[6];int total=0;
        for(int i=1;i<t.points.size();i++){
            Pt pt=t.points.get(i),prev=t.points.get(i-1);
            long span=pt.time-prev.time;
            if(prev.power<0||span<=0||span>300000)continue;
            double ratio=prev.power/(double)ftp;
            int z=ratio<.55?0:ratio<.75?1:ratio<.9?2:ratio<1.05?3:ratio<1.2?4:5;
            int sec=Math.round(span/1000f);
            seconds[z]+=sec;total+=sec;
        }
        return total==0?null:seconds;
    }
}
