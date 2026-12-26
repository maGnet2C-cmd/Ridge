package app.ridge;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * SQLite-backed personal segment library. Detection is only rerun when the
 * activity set changes; unchanged libraries are read straight from the DB.
 */
final class SegmentRepository {
    static final String VERSION="segments-1";

    private SegmentRepository(){}

    /** Hardcoded default list thresholds. Walking/hiking keep the recognition floor. */
    static boolean eligible(RouteMemory.Segment s){
        if(s.sport==1)return s.meters>1000;
        if(s.sport==2)return s.meters>5000;
        return s.meters>=RouteMemory.MIN_SEGMENT;
    }

    static String sourceSignature(List<Track> tracks){
        long h=0xcbf29ce484222325L;
        h^=tracks.size();h*=0x100000001b3L;
        for(Track t:tracks){
            h^=t.id.hashCode();h*=0x100000001b3L;
            h^=Long.hashCode(t.start);h*=0x100000001b3L;
        }
        return Long.toHexString(h);
    }

    private static String meta(SQLiteDatabase db,String key){
        try(Cursor c=db.rawQuery("SELECT v FROM segment_meta WHERE k=?",new String[]{key})){
            return c.moveToFirst()?c.getString(0):null;
        }
    }

    private static void putMeta(SQLiteDatabase db,String key,String value){
        ContentValues v=new ContentValues();v.put("k",key);v.put("v",value);
        db.insertWithOnConflict("segment_meta",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static byte[] encodePoints(List<RouteMemory.Geo> points){
        ByteBuffer b=ByteBuffer.allocate(points.size()*8).order(ByteOrder.BIG_ENDIAN);
        for(RouteMemory.Geo g:points){
            b.putInt((int)Math.round(g.lat*1e7));b.putInt((int)Math.round(g.lon*1e7));
        }
        return b.array();
    }

    private static ArrayList<RouteMemory.Geo> decodePoints(byte[] raw){
        ArrayList<RouteMemory.Geo> points=new ArrayList<>();
        if(raw==null||raw.length<16||raw.length%8!=0)return points;
        ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN);
        while(b.remaining()>=8)points.add(new RouteMemory.Geo(b.getInt()/1e7,b.getInt()/1e7));
        return points;
    }

    static synchronized ArrayList<RouteMemory.Segment> loadOrBuild(Store store,List<Track> tracks)throws Exception{
        SQLiteDatabase db=store.getWritableDatabase();
        String source=sourceSignature(tracks);
        if(VERSION.equals(meta(db,"version"))&&source.equals(meta(db,"source")))return load(store);
        ArrayList<RouteMemory.Segment> segments=build(store,tracks);
        save(db,segments,source);
        return segments;
    }

    static synchronized ArrayList<RouteMemory.Segment> refresh(Store store,List<Track> tracks)throws Exception{
        ArrayList<RouteMemory.Segment> segments=build(store,tracks);
        save(store.getWritableDatabase(),segments,sourceSignature(tracks));
        return segments;
    }

    private static ArrayList<RouteMemory.Segment> build(Store store,List<Track> tracks)throws Exception{
        ArrayList<RouteMemory.Route> routes=RouteMemory.routes(store,tracks);
        ArrayList<RouteMemory.Segment> segments=RouteMemory.segments(routes);
        fillAscents(store,segments,tracks,false);
        return segments;
    }

    static void fillAscents(Store store,List<RouteMemory.Segment> segments,List<Track> source,boolean useDemo){
        HashMap<String,Track> metas=new HashMap<>();
        for(Track t:source)metas.put(t.id,t);
        LinkedHashMap<String,ArrayList<RouteMemory.Segment>> groups=new LinkedHashMap<>();
        for(RouteMemory.Segment s:segments)groups.computeIfAbsent(s.repId,k->new ArrayList<>()).add(s);
        for(Map.Entry<String,ArrayList<RouteMemory.Segment>> entry:groups.entrySet()){
            Track meta=metas.get(entry.getKey());
            if(meta==null)continue;
            Track full=null;
            try{full=useDemo?meta:store.detail(meta);}catch(Exception ignored){}
            RouteMemory.Route fullRoute=full==null?null:RouteMemory.from(full);
            for(RouteMemory.Segment s:entry.getValue()){
                if(fullRoute!=null&&fullRoute.main!=null){
                    double a=s.repFrom*fullRoute.main.length,b=s.repTo*fullRoute.main.length;
                    s.ascent=(int)Math.round(fullRoute.main.ascentBetween(a,b));
                    double start=fullRoute.main.altitudeAt(a),end=fullRoute.main.altitudeAt(b);
                    s.startAlt=Float.isFinite((float)start)?(float)start:Float.NaN;
                    s.endAlt=Float.isFinite((float)end)?(float)end:Float.NaN;
                }else if(meta.meters>0)s.ascent=(int)Math.round(meta.ascent*Math.min(1,s.meters/meta.meters));
            }
        }
    }

    static synchronized ArrayList<RouteMemory.Segment> load(Store store){
        ArrayList<RouteMemory.Segment> out=new ArrayList<>();
        SQLiteDatabase db=store.getReadableDatabase();
        try(Cursor c=db.rawQuery("SELECT id,sport,meters,ascent,rep_id,rep_from,rep_to,start_alt,end_alt,points,default_name,last,times_loaded FROM segments",null)){
            while(c.moveToNext()){
                RouteMemory.Segment s=new RouteMemory.Segment();
                s.id=c.getString(0);s.sport=c.getInt(1);s.meters=c.getDouble(2);s.ascent=c.getInt(3);
                s.repId=c.getString(4);s.repFrom=c.getDouble(5);s.repTo=c.getDouble(6);
                s.startAlt=c.isNull(7)?Float.NaN:(float)c.getDouble(7);
                s.endAlt=c.isNull(8)?Float.NaN:(float)c.getDouble(8);
                s.points=decodePoints(c.getBlob(9));
                if(s.points.size()<2)continue;
                s.defaultName=c.getString(10);s.last=c.getLong(11);s.timesLoaded=c.getInt(12)!=0;
                s.loop=RouteMemory.haversine(s.points.get(0),s.points.get(s.points.size()-1))<120;
                s.visits=new ArrayList<>();
                try(Cursor v=db.rawQuery("SELECT v.route_id,t.title,t.stamp,v.from_fraction,v.to_fraction,v.coverage,v.seconds "+
                        "FROM segment_visits v JOIN tracks t ON t.id=v.route_id WHERE v.segment_id=? ORDER BY t.stamp DESC",new String[]{s.id})){
                    while(v.moveToNext()){
                        RouteMemory.Visit visit=new RouteMemory.Visit(v.getString(0),v.getString(1),v.getLong(2),v.getDouble(3),v.getDouble(4));
                        visit.coverage=v.getFloat(5);visit.seconds=v.getDouble(6);s.visits.add(visit);
                    }
                }
                if(!s.visits.isEmpty())out.add(s);
            }
        }
        out.sort((a,b)->{
            int c=Long.compare(b.last,a.last);
            if(c!=0)return c;
            int v=Integer.compare(b.visits.size(),a.visits.size());
            return v!=0?v:Double.compare(b.meters,a.meters);
        });
        return out;
    }

    private static void save(SQLiteDatabase db,List<RouteMemory.Segment> segments,String source)throws Exception{
        db.beginTransaction();
        try{
            db.delete("segment_visits",null,null);
            db.delete("segments",null,null);
            for(RouteMemory.Segment s:segments){
                ContentValues v=new ContentValues();
                v.put("id",s.id);v.put("sport",s.sport);v.put("meters",s.meters);v.put("ascent",s.ascent);
                v.put("rep_id",s.repId);v.put("rep_from",s.repFrom);v.put("rep_to",s.repTo);
                if(Float.isFinite(s.startAlt))v.put("start_alt",(double)s.startAlt);else v.putNull("start_alt");
                if(Float.isFinite(s.endAlt))v.put("end_alt",(double)s.endAlt);else v.putNull("end_alt");
                v.put("points",encodePoints(s.points));v.put("default_name",s.defaultName);v.put("last",s.last);
                v.put("times_loaded",s.timesLoaded?1:0);
                db.insertOrThrow("segments",null,v);
                for(RouteMemory.Visit visit:s.visits){
                    ContentValues r=new ContentValues();
                    r.put("segment_id",s.id);r.put("route_id",visit.routeId);
                    r.put("from_fraction",visit.from);r.put("to_fraction",visit.to);
                    r.put("coverage",visit.coverage);r.put("seconds",visit.seconds>0?visit.seconds:-1);
                    db.insertOrThrow("segment_visits",null,r);
                }
            }
            putMeta(db,"version",VERSION);putMeta(db,"source",source);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    static synchronized void saveVisitTimes(Store store,RouteMemory.Segment s)throws Exception{
        SQLiteDatabase db=store.getWritableDatabase();
        db.beginTransaction();
        try{
            for(RouteMemory.Visit visit:s.visits){
                ContentValues v=new ContentValues();v.put("seconds",visit.seconds>0?visit.seconds:-1);
                db.update("segment_visits",v,"segment_id=? AND route_id=?",new String[]{s.id,visit.routeId});
            }
            ContentValues state=new ContentValues();state.put("times_loaded",1);
            db.update("segments",state,"id=?",new String[]{s.id});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
