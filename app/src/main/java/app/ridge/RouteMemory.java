package app.ridge;

import java.time.Instant;
import java.util.*;

/**
 * Local route memory: private repeated sections ("my segments") and automatic
 * whole-route matching ("same-route time machine"). All geometry stays on device.
 */
final class RouteMemory {
    static final double EARTH=6371000;
    static final int MIN_VISITS=3,SHAPE=128,BINS=64,MAX_SEGMENTS=160;
    static final double CELL_DEG=.00025,SAMPLE_STEP=25,DEDUPE_COVERAGE=.80,VISIT_COVERAGE=.70;
    static final double MIN_SEGMENT=300;

    private RouteMemory(){}

    static final class Geo {
        final double lat,lon;
        Geo(double lat,double lon){this.lat=lat;this.lon=lon;}
    }

    static final class Part {
        final ArrayList<Geo> pts=new ArrayList<>();
        final ArrayList<Long> times=new ArrayList<>();
        final ArrayList<Integer> hr=new ArrayList<>(),power=new ArrayList<>();
        final ArrayList<Float> alt=new ArrayList<>();
        double[] cum=new double[0];
        double length;

        void finish(){
            int n=pts.size();
            cum=new double[n];
            for(int i=1;i<n;i++){
                cum[i]=cum[i-1]+haversine(pts.get(i-1),pts.get(i));
                if(!Double.isFinite(cum[i]))cum[i]=cum[i-1];
            }
            length=n==0?0:cum[n-1];
        }

        boolean timed(){
            long first=times.isEmpty()?0:times.get(0),last=times.isEmpty()?0:times.get(times.size()-1);
            return first>0&&last>0&&last>first;
        }

        Geo at(double distance){
            int n=pts.size();
            if(n==0)return null;
            if(n==1||distance<=0)return pts.get(0);
            if(distance>=length)return pts.get(n-1);
            int lo=0,hi=n-1;
            while(lo+1<hi){int mid=(lo+hi)>>>1;if(cum[mid]<=distance)lo=mid;else hi=mid;}
            double span=cum[hi]-cum[lo];
            double f=span<=0?0:Math.max(0,Math.min(1,(distance-cum[lo])/span));
            Geo a=pts.get(lo),b=pts.get(hi);
            return new Geo(a.lat+(b.lat-a.lat)*f,a.lon+(b.lon-a.lon)*f);
        }

        double timeAt(double distance){
            int n=pts.size();
            if(n<2||!timed())return Double.NaN;
            if(distance<=0)return times.get(0);
            if(distance>=length)return times.get(n-1);
            int lo=0,hi=n-1;
            while(lo+1<hi){int mid=(lo+hi)>>>1;if(cum[mid]<=distance)lo=mid;else hi=mid;}
            double span=cum[hi]-cum[lo];
            double f=span<=0?0:Math.max(0,Math.min(1,(distance-cum[lo])/span));
            long a=times.get(lo),b=times.get(hi);
            if(a<=0||b<=0||b<a)return Double.NaN;
            return a+(b-a)*f;
        }

        double valueAt(double distance,int kind){
            int n=pts.size();
            if(n<2)return Double.NaN;
            if(distance<=0)return value(0,kind);
            if(distance>=length)return value(n-1,kind);
            int lo=0,hi=n-1;
            while(lo+1<hi){int mid=(lo+hi)>>>1;if(cum[mid]<=distance)lo=mid;else hi=mid;}
            double span=cum[hi]-cum[lo];
            double f=span<=0?0:Math.max(0,Math.min(1,(distance-cum[lo])/span));
            double a=value(lo,kind),b=value(hi,kind);
            if(Double.isNaN(a)||Double.isNaN(b))return Double.NaN;
            return a+(b-a)*f;
        }

        private double value(int i,int kind){
            List<Integer> source=kind==0?hr:power;
            if(i<0||i>=source.size())return Double.NaN;
            int v=source.get(i);
            if(kind==0)return v>0&&v<255?v:Double.NaN;
            return v>=0?v:Double.NaN;
        }

        double altitudeAt(double distance){
            int n=pts.size();
            if(n==0||alt.size()!=n)return Double.NaN;
            if(n==1||distance<=0)return alt.get(0);
            if(distance>=length)return alt.get(n-1);
            int lo=0,hi=n-1;
            while(lo+1<hi){int mid=(lo+hi)>>>1;if(cum[mid]<=distance)lo=mid;else hi=mid;}
            float a=alt.get(lo),b=alt.get(hi);
            if(!Float.isFinite(a)||!Float.isFinite(b))return Double.NaN;
            double span=cum[hi]-cum[lo];
            double f=span<=0?0:Math.max(0,Math.min(1,(distance-cum[lo])/span));
            return a+(b-a)*f;
        }

        double ascentBetween(double distance0,double distance1){
            double a=Math.min(distance0,distance1),b=Math.max(distance0,distance1);
            double anchor=Double.NaN,up=0;
            for(int i=0;i<pts.size();i++){
                if(cum[i]<a||cum[i]>b||i>=alt.size())continue;
                float value=alt.get(i);
                if(!Float.isFinite(value))continue;
                if(Double.isNaN(anchor))anchor=value;
                else if(Math.abs(value-anchor)>=3){up+=Math.max(0,value-anchor);anchor=value;}
            }
            return up;
        }
    }

    static final class Route {
        final Track track;
        final ArrayList<Part> parts=new ArrayList<>();
        Part main;
        double minLat=90,maxLat=-90,minLon=180,maxLon=-180;
        volatile Shape shape;

        Route(Track track){this.track=track;}

        void finish(){
            double longest=0;
            for(Part p:parts){
                p.finish();
                if(p.length>longest){longest=p.length;main=p;}
            }
            if(main==null)return;
            for(Geo g:main.pts){
                minLat=Math.min(minLat,g.lat);maxLat=Math.max(maxLat,g.lat);
                minLon=Math.min(minLon,g.lon);maxLon=Math.max(maxLon,g.lon);
            }
        }

        int sport(){return track.sport;}
        String id(){return track.id;}
        double meanLat(){return (minLat+maxLat)*.5;}
        double startLat(){return main.pts.get(0).lat;}
        double startLon(){return main.pts.get(0).lon;}
        double endLat(){return main.pts.get(main.pts.size()-1).lat;}
        double endLon(){return main.pts.get(main.pts.size()-1).lon;}
        Shape shape(){Shape s=shape;if(s==null){s=Shape.of(this);shape=s;}return s;}
    }

    static final class Shape {
        final double[] lat,lon;
        final double length,meanLat;
        Shape(double[] lat,double[] lon,double length,double meanLat){
            this.lat=lat;this.lon=lon;this.length=length;this.meanLat=meanLat;
        }
        static Shape of(Route route){
            Part p=route.main;
            if(p==null||p.pts.size()<2||p.length<=0)return null;
            double[] lat=new double[SHAPE],lon=new double[SHAPE];
            for(int i=0;i<SHAPE;i++){
                Geo g=p.at(p.length*i/(SHAPE-1.));
                lat[i]=g.lat;lon[i]=g.lon;
            }
            return new Shape(lat,lon,p.length,route.meanLat());
        }
    }

    static Route from(Track t){
        Route r=new Route(t);
        Part current=null;
        for(Track.Pt p:t.points){
            if(!p.geo()){current=null;continue;}
            if(current==null||p.cut){current=new Part();r.parts.add(current);}
            current.pts.add(new Geo(p.lat,p.lon));
            current.times.add(p.time);current.hr.add(p.hr);current.power.add(p.power);current.alt.add(p.alt);
        }
        r.finish();
        return r;
    }

    static Route from(Projected path,Track t){
        Route r=new Route(t);
        Part current=null;
        int[] xy=path.xy;
        for(int i=0;i<xy.length;i+=2){
            boolean cut=xy[i]<0;
            int x=cut?~xy[i]:xy[i],y=xy[i+1];
            double lon=(x/Projected.UNIT-.5)*360;
            double lat=Math.toDegrees(Math.atan(Math.sinh(Math.PI*(1-2*(y/Projected.UNIT)))));
            if(cut)current=null;
            if(current==null||cut){current=new Part();r.parts.add(current);}
            current.pts.add(new Geo(lat,lon));current.times.add(0L);current.hr.add(0);current.power.add(-1);current.alt.add(Float.NaN);
        }
        r.finish();
        return r;
    }

    static ArrayList<Route> routes(Store store,List<Track> tracks)throws Exception{
        ArrayList<Route> out=new ArrayList<>();
        Projected.visit(tracks,store,box->true,(t,path)->{
            Route route=from(path,t);
            if(route.main!=null&&route.main.length>0)out.add(route);
        });
        return out;
    }

    static double haversine(Geo a,Geo b){
        double x=Math.toRadians(a.lon-b.lon),y=Math.toRadians(a.lat-b.lat);
        double h=Math.sin(y/2)*Math.sin(y/2)+Math.cos(Math.toRadians(a.lat))*Math.cos(Math.toRadians(b.lat))*Math.sin(x/2)*Math.sin(x/2);
        return 2*EARTH*Math.asin(Math.sqrt(Math.min(1,Math.max(0,h))));
    }

    // ---- whole-route matching -------------------------------------------------

    static final class Match {
        final Route route;
        final double score,distance,coverage,direction,startGap,endGap;
        Match(Route route,double score,double distance,double coverage,double direction,double startGap,double endGap){
            this.route=route;this.score=score;this.distance=distance;this.coverage=coverage;
            this.direction=direction;this.startGap=startGap;this.endGap=endGap;
        }
    }

    private static final class ProjectedShape {
        final Shape shape;final double[] x,y;
        ProjectedShape(Shape shape,double lat0){
            this.shape=shape;x=new double[shape.lat.length];y=new double[shape.lat.length];
            double cos=Math.cos(Math.toRadians(lat0));
            for(int i=0;i<x.length;i++){x[i]=shape.lon[i]*111320*cos;y[i]=shape.lat[i]*110540;}
        }
    }

    static List<Match> matches(Route current,List<Route> candidates){
        ArrayList<Match> result=new ArrayList<>();
        Shape a=current.shape();
        if(a==null||current.main==null||current.main.length<=0)return result;
        ProjectedShape pa=new ProjectedShape(a,current.meanLat());
        for(Route candidate:candidates){
            if(candidate==current||candidate.id().equals(current.id()))continue;
            if(candidate.sport()!=current.sport())continue;
            if(current.sport()<1||current.sport()>4)continue;
            if(candidate.main==null||candidate.main.length<=0)continue;
            double ratio=candidate.main.length/current.main.length;
            if(ratio<.75||ratio>1.33)continue;
            if(candidate.maxLat<current.minLat-.002||candidate.minLat>current.maxLat+.002
                    ||candidate.maxLon<current.minLon-.002||candidate.minLon>current.maxLon+.002)continue;
            if(haversine(new Geo(current.startLat(),current.startLon()),new Geo(candidate.startLat(),candidate.startLon()))>200)continue;
            if(haversine(new Geo(current.endLat(),current.endLon()),new Geo(candidate.endLat(),candidate.endLon()))>200)continue;
            Shape b=candidate.shape();
            if(b==null)continue;
            Match m=match(pa,b,candidate);
            if(m!=null)result.add(m);
        }
        result.sort((x,y)->{
            int c=Double.compare(y.score,x.score);
            if(c!=0)return c;
            return Long.compare(y.route.track.start,x.route.track.start);
        });
        return result;
    }

    private static Match match(ProjectedShape a,Shape b,Route candidate){
        double lat0=(a.shape.meanLat+b.meanLat)*.5;
        ProjectedShape pb=new ProjectedShape(b,lat0);
        // Re-project A around the shared latitude so both sides use the same metre scale.
        ProjectedShape pa=new ProjectedShape(a.shape,lat0);
        int n=a.x.length,m=pb.x.length;
        double sumA=0,sumB=0;int coverA=0,coverB=0;
        double dir=0;int dirSamples=0;
        double[] progress=new double[n];
        for(int i=0;i<n;i++){
            double[] at=new double[2];
            double d=nearest(pa.x[i],pa.y[i],pb.x,pb.y,at);
            sumA+=d;if(d<=60)coverA++;progress[i]=(at[0]+at[1])/(n-1.);
            if(i==0||i==n-1)continue;
            if(d<=80){dir+=Math.abs(progress[i]-i/(double)(n-1));dirSamples++;}
        }
        for(int i=0;i<m;i++){
            double d=nearest(pb.x[i],pb.y[i],pa.x,pa.y,new double[2]);
            sumB+=d;if(d<=60)coverB++;
        }
        double avgA=sumA/n,avgB=sumB/m;
        double distance=(avgA+avgB)*.5;
        double coverage=((double)coverA/n+coverB/(double)m)*.5;
        double direction=dirSamples==0?1:dir/dirSamples;
        double start=Math.hypot(pa.x[0]-pb.x[0],pa.y[0]-pb.y[0]);
        double end=Math.hypot(pa.x[n-1]-pb.x[m-1],pa.y[n-1]-pb.y[m-1]);
        if(distance>45||coverage<.82||direction>.17||start>200||end>200)return null;
        double score=1-distance/90-(1-coverage)*1.2-direction*.5;
        return new Match(candidate,score,distance,coverage,direction,start,end);
    }

    /** Returns distance and stores (segment index, fraction) in out[0],out[1]. */
    static double nearest(double x,double y,double[] xs,double[] ys,double[] out){
        double best=Double.MAX_VALUE;int bi=Math.max(0,xs.length-2);double bt=0;
        for(int i=0;i+1<xs.length;i++){
            double dx=xs[i+1]-xs[i],dy=ys[i+1]-ys[i],len=dx*dx+dy*dy;
            double t=len<=0?0:((x-xs[i])*dx+(y-ys[i])*dy)/len;
            t=Math.max(0,Math.min(1,t));
            double qx=xs[i]+dx*t,qy=ys[i]+dy*t;
            double d=(x-qx)*(x-qx)+(y-qy)*(y-qy);
            if(d<best){best=d;bi=i;bt=t;}
        }
        if(out!=null&&out.length>=2){out[0]=bi;out[1]=bt;}
        return Math.sqrt(best);
    }

    // ---- automatic personal segments -----------------------------------------

    static final class Visit {
        final String routeId,title;
        final long start;
        final double from,to;
        double seconds=-1;
        float coverage=1;
        Visit(String routeId,String title,long start,double from,double to){
            this.routeId=routeId;this.title=title;this.start=start;this.from=from;this.to=to;
        }
    }

    static final class Segment {
        String id;
        int sport,ascent;
        double meters,repFrom,repTo;
        float startAlt=Float.NaN,endAlt=Float.NaN;
        boolean loop;
        String repId;
        ArrayList<Geo> points;
        ArrayList<Visit> visits;
        String defaultName;
        long last;
        boolean timesLoaded,timesLoading;
    }

    private static final class SampleRoute {
        final Route route;
        final double[] dist,lat,lon;
        SampleRoute(Route route){
            this.route=route;
            Part p=route.main;
            int n=(int)Math.ceil(p.length/SAMPLE_STEP)+1;
            dist=new double[n];lat=new double[n];lon=new double[n];
            for(int i=0;i<n;i++){
                double d=Math.min(p.length,i*SAMPLE_STEP);
                Geo g=p.at(d);
                dist[i]=d;lat[i]=g.lat;lon[i]=g.lon;
            }
        }
    }

    private static final class Candidate {
        final int route,start,end;
        final double length;
        Candidate(int route,int start,int end,double length){this.route=route;this.start=start;this.end=end;this.length=length;}
    }

    private static final class Accepted {
        final int route,start,end;
        final double length;
        Accepted(int route,int start,int end,double length){this.route=route;this.start=start;this.end=end;this.length=length;}
    }

    private static long cellKey(long y,long x){return (y<<32)^(x&0xffffffffL);}
    private static long cellKey(double lat,double lon){return cellKey(Math.round(lat/CELL_DEG),Math.round(lon/CELL_DEG));}

    private static void addNeighborBits(HashMap<Long,long[]> cells,double lat,double lon,long[] into){
        long y=Math.round(lat/CELL_DEG),x=Math.round(lon/CELL_DEG);
        for(long dy=-1;dy<=1;dy++)for(long dx=-1;dx<=1;dx++){
            long[] value=cells.get(cellKey(y+dy,x+dx));
            if(value==null)continue;
            for(int w=0;w<into.length;w++)into[w]|=value[w];
        }
    }

    /**
     * Repeated sub-paths ("my segments"), not only whole repeated activities.
     * Every accepted segment is covered by at least three different activities.
     * Grid support finds candidate intervals; coverage dedupe keeps one canonical
     * path for each corridor, and a second pass records the actual visits.
     */
    static ArrayList<Segment> segments(List<Route> routes){
        ArrayList<Segment> result=new ArrayList<>();
        for(int sport=1;sport<=4;sport++){
            ArrayList<Route> group=new ArrayList<>();
            for(Route r:routes)if(r.sport()==sport&&r.main!=null&&r.main.length>=MIN_SEGMENT)group.add(r);
            if(group.size()<MIN_VISITS)continue;
            ArrayList<SampleRoute> samples=new ArrayList<>();
            for(Route r:group)samples.add(new SampleRoute(r));
            int words=(samples.size()+63)/64;
            HashMap<Long,long[]> cells=new HashMap<>();
            for(int si=0;si<samples.size();si++){
                SampleRoute sr=samples.get(si);long bit=1L<<(si&63);int word=si>>6;
                for(int k=0;k<sr.dist.length;k++){
                    long key=cellKey(sr.lat[k],sr.lon[k]);
                    long[] bits=cells.get(key);
                    if(bits==null){bits=new long[words];cells.put(key,bits);}
                    bits[word]|=bit;
                }
            }
            ArrayList<Candidate> candidates=new ArrayList<>();
            long[] union=new long[words];
            for(int si=0;si<samples.size();si++){
                SampleRoute sr=samples.get(si);int runStart=-1;
                for(int k=0;k<sr.dist.length;k++){
                    Arrays.fill(union,0);
                    addNeighborBits(cells,sr.lat[k],sr.lon[k],union);
                    union[si>>6]&=~(1L<<(si&63));
                    int support=0;for(long u:union)support+=Long.bitCount(u);
                    if(support>=MIN_VISITS-1){
                        if(runStart<0)runStart=k;
                    }else if(runStart>=0){
                        double length=sr.dist[k-1]-sr.dist[runStart];
                        if(length>=MIN_SEGMENT-1e-6)candidates.add(new Candidate(si,runStart,k-1,length));
                        runStart=-1;
                    }
                }
                if(runStart>=0){
                    double length=sr.dist[sr.dist.length-1]-sr.dist[runStart];
                    if(length>=MIN_SEGMENT-1e-6)candidates.add(new Candidate(si,runStart,sr.dist.length-1,length));
                }
            }
            candidates.sort((a,b)->Double.compare(b.length,a.length));
            ArrayList<Accepted> accepted=new ArrayList<>();
            HashMap<Long,ArrayList<Integer>> index=new HashMap<>();
            for(Candidate candidate:candidates){
                SampleRoute sr=samples.get(candidate.route);
                int n=candidate.end-candidate.start+1,m=accepted.size();
                int[] cover=new int[m],seen=new int[m];Arrays.fill(seen,-1);int stamp=0;
                for(int k=candidate.start;k<=candidate.end;k++){
                    stamp++;long y=Math.round(sr.lat[k]/CELL_DEG),x=Math.round(sr.lon[k]/CELL_DEG);
                    for(long dy=-1;dy<=1;dy++)for(long dx=-1;dx<=1;dx++){
                        ArrayList<Integer> ids=index.get(cellKey(y+dy,x+dx));
                        if(ids==null)continue;
                        for(int id:ids)if(seen[id]!=stamp){seen[id]=stamp;cover[id]++;}
                    }
                }
                int best=-1,bestCount=0;
                for(int i=0;i<m;i++)if(cover[i]>bestCount){best=i;bestCount=cover[i];}
                if(best>=0&&bestCount/(double)n>=DEDUPE_COVERAGE)continue;
                int id=accepted.size();accepted.add(new Accepted(candidate.route,candidate.start,candidate.end,candidate.length));
                HashSet<Long> keys=new HashSet<>();
                for(int k=candidate.start;k<=candidate.end;k++)keys.add(cellKey(sr.lat[k],sr.lon[k]));
                for(long key:keys)index.computeIfAbsent(key,x->new ArrayList<>()).add(id);
            }

            for(Accepted a:accepted){
                SampleRoute rep=samples.get(a.route);int n=a.end-a.start+1;
                HashSet<Long> acceptedCells=new HashSet<>();
                for(int k=a.start;k<=a.end;k++)acceptedCells.add(cellKey(rep.lat[k],rep.lon[k]));
                int[] hits=new int[samples.size()];
                for(int k=a.start;k<=a.end;k++){
                    Arrays.fill(union,0);
                    addNeighborBits(cells,rep.lat[k],rep.lon[k],union);
                    for(int w=0;w<words;w++){
                        long bits=union[w];
                        while(bits!=0){
                            int bit=Long.numberOfTrailingZeros(bits);
                            int idx=(w<<6)+bit;
                            if(idx<samples.size())hits[idx]++;
                            bits&=bits-1;
                        }
                    }
                }
                int needed=Math.max(MIN_VISITS,(int)Math.ceil(n*VISIT_COVERAGE));
                ArrayList<Visit> visits=new ArrayList<>();
                for(int i=0;i<samples.size();i++){
                    if(hits[i]<needed)continue;
                    SampleRoute vr=samples.get(i);
                    double[] span=visitSpan(vr,acceptedCells);
                    if(span==null||span[2]<a.length*0.5)continue;
                    Visit visit=new Visit(vr.route.id(),vr.route.track.name,vr.route.track.start,span[0],span[1]);
                    visit.coverage=(float)Math.min(1,span[2]/a.length);
                    visits.add(visit);
                }
                if(visits.size()<MIN_VISITS)continue;
                visits.sort((x,y)->Long.compare(y.start,x.start));
                Segment s=new Segment();
                s.sport=sport;s.meters=a.length;s.repId=rep.route.id();
                double total=rep.route.main.length;
                s.repFrom=Math.min(rep.dist[a.start],rep.dist[a.end])/total;
                s.repTo=Math.max(rep.dist[a.start],rep.dist[a.end])/total;
                s.points=denseSlice(rep.route,rep.dist[a.start],rep.dist[a.end]);
                s.loop=haversine(s.points.get(0),s.points.get(s.points.size()-1))<120;
                s.id=segmentId(sport,rep.lat[a.start],rep.lon[a.start],rep.lat[a.end],rep.lon[a.end],a.length);
                s.visits=visits;s.last=visits.get(0).start;
                s.ascent=(int)Math.round(rep.route.main.ascentBetween(rep.dist[a.start],rep.dist[a.end]));
                s.defaultName=Track.SPORTS[sport]+(s.loop?"环线":"路段");
                result.add(s);
            }
        }
        result.sort((a,b)->{
            int c=Long.compare(b.last,a.last);
            if(c!=0)return c;
            int v=Integer.compare(b.visits.size(),a.visits.size());
            return v!=0?v:Double.compare(b.meters,a.meters);
        });
        if(result.size()>MAX_SEGMENTS)return new ArrayList<>(result.subList(0,MAX_SEGMENTS));
        return result;
    }

    private static boolean nearCells(SampleRoute sr,int index,HashSet<Long> cells){
        long y=Math.round(sr.lat[index]/CELL_DEG),x=Math.round(sr.lon[index]/CELL_DEG);
        for(long dy=-1;dy<=1;dy++)for(long dx=-1;dx<=1;dx++)
            if(cells.contains(cellKey(y+dy,x+dx)))return true;
        return false;
    }

    private static double[] visitSpan(SampleRoute vr,HashSet<Long> cells){
        int start=-1,bestStart=-1,bestEnd=-1;double best=0;
        double total=vr.dist[vr.dist.length-1];
        for(int k=0;k<=vr.dist.length;k++){
            boolean near=k<vr.dist.length&&nearCells(vr,k,cells);
            if(near){if(start<0)start=k;}
            else if(start>=0){
                double length=vr.dist[k-1]-vr.dist[start];
                if(length>best){best=length;bestStart=start;bestEnd=k-1;}
                start=-1;
            }
        }
        if(bestStart<0||total<=0)return null;
        return new double[]{vr.dist[bestStart]/total,vr.dist[bestEnd]/total,best};
    }

    private static ArrayList<Geo> denseSlice(Route route,double from,double to){
        Part p=route.main;
        double a=Math.min(from,to),b=Math.max(from,to);
        ArrayList<Geo> out=new ArrayList<>();
        out.add(p.at(a));
        for(int i=0;i<p.pts.size();i++){
            if(p.cum[i]<=a||p.cum[i]>=b)continue;
            Geo g=p.pts.get(i),last=out.get(out.size()-1);
            if(haversine(last,g)>=1)out.add(g);
        }
        Geo end=p.at(b);
        if(haversine(out.get(out.size()-1),end)>=1)out.add(end);
        return out;
    }

    private static String segmentId(int sport,double lat1,double lon1,double lat2,double lon2,double meters){
        if(lat1>lat2||(lat1==lat2&&lon1>lon2)){
            double t=lat1;lat1=lat2;lat2=t;t=lon1;lon1=lon2;lon2=t;
        }
        long h=0xcbf29ce484222325L;
        long[] values={(long)sport,Math.round(lat1*100000),Math.round(lon1*100000),
                Math.round(lat2*100000),Math.round(lon2*100000),Math.round(meters/50)};
        for(long v:values){h^=v;h*=0x100000001b3L;}
        return "seg-"+Long.toHexString(h);
    }

    static double altitudeAt(Track full,double fraction){
        Route r=from(full);
        if(r.main==null||r.main.length<=0||!Double.isFinite(fraction))return Double.NaN;
        return r.main.altitudeAt(r.main.length*Math.max(0,Math.min(1,fraction)));
    }

    /** On-device segment time using the activity's real timestamps. */
    static double visitSeconds(Track full,Visit visit){
        Route r=from(full);
        if(r.main==null||r.main.length<=0||!r.main.timed())return -1;
        double f0=Math.min(visit.from,visit.to),f1=Math.max(visit.from,visit.to);
        double a=r.main.timeAt(r.main.length*f0),b=r.main.timeAt(r.main.length*f1);
        if(!Double.isFinite(a)||!Double.isFinite(b)||b<=a)return -1;
        return (b-a)/1000.;
    }

    // ---- two-effort comparison ------------------------------------------------

    static final class Compare {
        final Track current,previous;
        final float[] speedA,speedB,hrA,hrB,powerA,powerB;
        final boolean valid;
        Compare(Track current,Track previous,float[] speedA,float[] speedB,float[] hrA,float[] hrB,float[] powerA,float[] powerB,boolean valid){
            this.current=current;this.previous=previous;this.speedA=speedA;this.speedB=speedB;
            this.hrA=hrA;this.hrB=hrB;this.powerA=powerA;this.powerB=powerB;this.valid=valid;
        }
    }

    private static final class Series {
        float[] speed,hr,power;
        boolean valid;
    }

    private static Series series(Track t){
        Series s=new Series();s.speed=new float[BINS];s.hr=new float[BINS];s.power=new float[BINS];
        Arrays.fill(s.speed,Float.NaN);Arrays.fill(s.hr,Float.NaN);Arrays.fill(s.power,Float.NaN);
        Route r=from(t);
        Part p=r.main;
        if(p==null||p.length<=0||!p.timed())return s;
        double first=p.timeAt(0),last=p.timeAt(p.length);
        if(!Double.isFinite(first)||!Double.isFinite(last)||last<=first)return s;
        double bin=p.length/BINS;
        boolean any=false;
        for(int i=0;i<BINS;i++){
            double a=p.timeAt(bin*i),b=p.timeAt(bin*(i+1));
            if(Double.isFinite(a)&&Double.isFinite(b)&&b>a){
                double speed=bin/((b-a)/1000.);
                if(speed>.1&&speed<100){s.speed[i]=(float)speed;any=true;}
            }
            double h=p.valueAt(bin*(i+.5),0);
            if(Double.isFinite(h)&&h>0)s.hr[i]=(float)h;
            double w=p.valueAt(bin*(i+.5),1);
            if(Double.isFinite(w)&&w>=0)s.power[i]=(float)w;
        }
        s.valid=any;
        return s;
    }

    static Compare compare(Track current,Track previous){
        Series a=series(current),b=series(previous);
        return new Compare(current,previous,a.speed,b.speed,a.hr,b.hr,a.power,b.power,a.valid&&b.valid);
    }

    static boolean has(float[] values){
        for(float v:values)if(Float.isFinite(v))return true;
        return false;
    }

    static double average(float[] values){
        double sum=0;int n=0;
        for(float v:values)if(Float.isFinite(v)){sum+=v;n++;}
        return n==0?Double.NaN:sum/n;
    }

    /** Average per section of eight. Missing data stays NaN. */
    static float[] sections(float[] values){
        float[] out=new float[8];
        Arrays.fill(out,Float.NaN);
        int n=values.length;
        for(int s=0;s<8;s++){
            int a=(int)Math.floor(n*s/8.),b=(int)Math.floor(n*(s+1)/8.);
            double sum=0;int count=0;
            for(int i=a;i<b;i++)if(Float.isFinite(values[i])){sum+=values[i];count++;}
            if(count>0)out[s]=(float)(sum/count);
        }
        return out;
    }

    static String day(long start){
        return Instant.ofEpochMilli(start).atZone(Track.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("M月d日"));
    }
}
