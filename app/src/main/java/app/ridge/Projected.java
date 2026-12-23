package app.ridge;
import android.util.LruCache;
import java.nio.ByteBuffer;

// Fixed-point world coordinates preserve sub-meter precision even at high zoom.
final class Projected {
    static final double UNIT=1L<<30;
    static final LruCache<String,Projected> cache=new LruCache<String,Projected>((int)Math.min(32L<<20,Runtime.getRuntime().maxMemory()/8)){
        protected int sizeOf(String k,Projected p){return p.xy.length*4+192;}
    };
    final int[] xy;
    int west=Integer.MAX_VALUE,east=Integer.MIN_VALUE,north=Integer.MAX_VALUE,south=Integer.MIN_VALUE;
    Projected(byte[] raw){
        ByteBuffer b=ByteBuffer.wrap(raw);xy=new int[raw.length/9*2];
        for(int i=0;i<xy.length;i+=2){
            boolean cut=b.get()!=0;
            int y=(int)Math.round(TrailView.lat(b.getInt())*UNIT),x=(int)Math.round(TrailView.lon(b.getInt())*UNIT);
            xy[i]=cut?~x:x;xy[i+1]=y;
            west=Math.min(west,x);east=Math.max(east,x);north=Math.min(north,y);south=Math.max(south,y);
        }
    }
    // Consume resident paths before fetching new ones so a large scan does not evict
    // every cache hit. Keep lightweight extents when the full geometry is evicted.
    static final android.util.LruCache<String,int[]> bounds=new android.util.LruCache<>(30000);
    static void visit(java.util.List<Track> tracks,Store db,java.util.function.Predicate<int[]> visible,java.util.function.Consumer<Projected> use)throws Exception{
        visit(tracks,db,visible,(track,path)->use.accept(path));
    }
    static void visit(java.util.List<Track> tracks,Store db,java.util.function.Predicate<int[]> visible,java.util.function.BiConsumer<Track,Projected> use)throws Exception{
        java.util.Map<String,Track> missing=new java.util.LinkedHashMap<>();
        for(Track t:tracks){
            if(Thread.interrupted())throw new InterruptedException();
            int[] box=bounds.get(t.id);
            if(box!=null&&!visible.test(box))continue;
            Projected path=cache.get(t.id);
            if(path==null&&t.id.startsWith("sample-"))path=get(t,db);
            if(path!=null)use.accept(t,path);else missing.put(t.id,t);
        }
        java.util.List<String> ids=new java.util.ArrayList<>(missing.keySet());
        for(int i=0;i<ids.size();i+=96){
            String[] batch=ids.subList(i,Math.min(ids.size(),i+96)).toArray(new String[0]);
            String params=String.join(",",java.util.Collections.nCopies(batch.length,"?"));
            try(android.database.Cursor c=db.getReadableDatabase().rawQuery("SELECT id,path FROM tracks WHERE id IN ("+params+")",batch)){
                while(c.moveToNext()){
                    if(Thread.interrupted())throw new InterruptedException();
                    String id=c.getString(0);
                    byte[] raw=c.getBlob(1);
                    if(raw==null)continue;
                    Projected path=new Projected(raw);
                    int[] box={path.west,path.east,path.north,path.south};
                    cache.put(id,path);bounds.put(id,box);
                    if(visible.test(box))use.accept(missing.get(id),path);
                }
            }
        }
    }
    static Projected get(Track t,Store db)throws Exception{
        Projected cached=cache.get(t.id);if(cached!=null)return cached;
        Projected p=new Projected(db.path(t));cache.put(t.id,p);return p;
    }
}
