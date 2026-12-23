package app.ridge;
import android.graphics.*;
import android.util.LruCache;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.json.JSONObject;

final class Tiles {
    static final int FOLLOW_SYSTEM=-1;
    static int systemBase(boolean night){return night?5:4;}

    static final String[] names={"离线轨迹","","地形等高线","彩色街道","浅色 · 有字","深色 · 有字","浅色 · 无字","深色 · 无字","骑行路线"};
    static final String[] providers={"仅本机","","OpenTopoMap","OpenStreetMap Mapnik","OpenFreeMap · 简洁","OpenFreeMap · 简洁","OpenFreeMap · 简洁","OpenFreeMap · 简洁","CyclOSM"};
    static final int[] order={4,5,6,7,3,2,8,0};
    static boolean valid(int id){return id>=0&&id<names.length&&id!=1;}
    static boolean dark(int id){return id==0||id==5||id==7;}
    static boolean vector(int id){return id>=4&&id<=7;}
    static boolean labels(int id){return id==4||id==5;}
    static int maxzoom(int id){return vector(id)?14:id==2?17:id==8?20:19;}
    private static final String VECTOR_CACHE="simple3_";
    static String keyPrefix(int id){return (vector(id)?VECTOR_CACHE:"")+id+"_";}
    static final LruCache<String,Bitmap> memory=new LruCache<String,Bitmap>((int)Math.min(28L<<20,Runtime.getRuntime().maxMemory()/10)){
        protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    static final Map<String,Long> retry=new ConcurrentHashMap<>();
    static final ExecutorService disk=Executors.newFixedThreadPool(2),network=Executors.newFixedThreadPool(2);
    static final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    static String planet;
    static synchronized String template()throws Exception{
        if(planet==null){
            String url=new JSONObject(new String(fetch("https://tiles.openfreemap.org/planet"),"UTF-8")).getJSONArray("tiles").getString(0);
            if(!url.startsWith("https://tiles.openfreemap.org/planet/")||url.contains("?"))throw new IOException();
            planet=url;
        }
        return planet;
    }
    static String url(int id,String tile)throws Exception{
        if(vector(id))return template().replace("{z}/{x}/{y}",tile);
        switch(id){
            case 2:return "https://a.tile.opentopomap.org/"+tile+".png";
            case 3:return "https://tile.openstreetmap.org/"+tile+".png";
            case 8:return "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/"+tile+".png";
            default:throw new IOException();
        }
    }
    static byte[] fetch(String url)throws Exception{
        HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
        con.setInstanceFollowRedirects(false);con.setRequestProperty("User-Agent","RidgeLocalAndroid/1.0 (app.ridge.local)");
        con.setConnectTimeout(6500);con.setReadTimeout(9000);
        try(InputStream raw=new BufferedInputStream(con.getInputStream())){
            raw.mark(2);boolean zip=raw.read()==31&&raw.read()==139;raw.reset();
            return FilesIO.bytes(zip?new GZIPInputStream(raw):raw,6<<20);
        }finally{con.disconnect();}
    }
    static void draw(TrailView v,Canvas c){
        int id=v.base;
        int z=Math.min(maxzoom(id),Math.max(0,(int)Math.floor(Math.log(v.scale/(220*v.dp))/Math.log(2))));
        int total=1<<z;float size=(float)v.scale/total;
        double left=v.cx*total-v.getWidth()/(2.*size),top=v.cy*total-v.getHeight()/(2.*size);
        Set<String> visible=new LinkedHashSet<>();
        RectF dst=new RectF();Rect src=new Rect();
        for(int x=Math.max(0,(int)left);x<Math.min(total,left+v.getWidth()/size);x++){
            for(int y=Math.max(0,(int)top);y<Math.min(total,top+v.getHeight()/size);y++){
                String key=keyPrefix(id)+z+"/"+x+"/"+y;visible.add(key);
                float a=(float)((x-left)*size),d=(float)((y-top)*size);
                dst.set(a,d,a+size+.5f,d+size+.5f);
                Bitmap b=memory.get(key);
                if(b!=null){c.drawBitmap(b,null,dst,paint);continue;}
                // Use a cached parent temporarily while the sharper tile decodes.
                for(int level=1;level<=Math.min(3,z);level++){
                    Bitmap parent=memory.get(keyPrefix(id)+(z-level)+"/"+(x>>level)+"/"+(y>>level));
                    if(parent==null)continue;
                    int mask=(1<<level)-1,w=parent.getWidth()>>level,sx=(x&mask)*w,sy=(y&mask)*w;
                    src.set(sx,sy,sx+w,sy+w);c.drawBitmap(parent,src,dst,paint);break;
                }
            }
        }
        v.visible=visible;
        if(!v.pinch.isInProgress())for(String k:visible){
            if(memory.get(k)!=null||retry.getOrDefault(k,0L)>System.currentTimeMillis()||!v.pending.add(k))continue;
            disk.execute(()->read(v,k,id));
        }
    }
    static boolean active(TrailView v,String k){return !v.detached&&v.visible.contains(k)&&k.startsWith(keyPrefix(v.base));}
    static void done(TrailView v,String k){
        v.pending.remove(k);if(!v.detached)v.postInvalidateOnAnimation();
    }
    static void read(TrailView v,String k,int id){
        if(!active(v,k)){done(v,k);return;}
        File dir=new File(v.getContext().getCacheDir(),"terrain");dir.mkdirs();
        File f=new File(dir,k.replace('/','_')+".png");
        if(f.isFile()){
            Bitmap b=BitmapFactory.decodeFile(f.getPath());
            if(b!=null){memory.put(k,b);if(System.currentTimeMillis()-f.lastModified()<604800000L){done(v,k);return;}}
        }
        network.execute(()->{
            try{
                if(!active(v,k))return;
                String tile=k.substring(keyPrefix(id).length());
                byte[] data;
                if(vector(id)){
                    File pbf=new File(dir,"vector_"+tile.replace('/','_')+".pbf");
                    if(pbf.exists()&&System.currentTimeMillis()-pbf.lastModified()<604800000L)data=java.nio.file.Files.readAllBytes(pbf.toPath());
                    else {data=fetch(url(id,tile));java.nio.file.Files.write(pbf.toPath(),data);}
                }else data=fetch(url(id,tile));
                Bitmap b=vector(id)?VectorTile.render(data,dark(id),labels(id),Integer.parseInt(tile.substring(0,tile.indexOf('/')))):BitmapFactory.decodeByteArray(data,0,data.length);
                if(b==null)throw new IOException();
                memory.put(k,b);if(active(v,k)){v.warning="";v.postInvalidateOnAnimation();}
                if(vector(id)){try(FileOutputStream o=new FileOutputStream(f)){b.compress(Bitmap.CompressFormat.PNG,100,o);}}
                else java.nio.file.Files.write(f.toPath(),data);
                if(Math.random()<.03){
                    File[] files=dir.listFiles();
                    if(files!=null&&files.length>1200){
                        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
                        for(int i=0;i<files.length-1000;i++)files[i].delete();
                    }
                }
            }catch(Exception e){if(active(v,k))v.warning="部分底图暂不可用";retry.put(k,System.currentTimeMillis()+60000L);}
            finally{done(v,k);}
        });
    }
}
