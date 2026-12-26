package app.ridge;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import static app.ridge.Track.*;

final class Store extends SQLiteOpenHelper {
    static volatile Store instance;
    static synchronized Store get(Context c){
        if(instance==null)instance=new Store(c.getApplicationContext());
        return instance;
    }
    final File root;
    private Store(Context c){
        super(c,"ridge.db",null,6);
        root=new File(c.getFilesDir(),"tracks");root.mkdirs();
    }
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE tracks(id TEXT PRIMARY KEY, title TEXT, sport INTEGER, stamp INTEGER, meters REAL, secs INTEGER, climb INTEGER, hr INTEGER, points INTEGER, remote TEXT UNIQUE, path BLOB, source_time INTEGER NOT NULL DEFAULT 1, ai_text TEXT, ai_source TEXT, ai_ticket TEXT, ai_fp TEXT)");
        db.execSQL("CREATE INDEX timeline ON tracks(stamp DESC)");
        createSegmentTables(db);
    }
    static void createSegmentTables(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS segments(id TEXT PRIMARY KEY, sport INTEGER NOT NULL, meters REAL NOT NULL, ascent INTEGER NOT NULL DEFAULT 0, rep_id TEXT NOT NULL, rep_from REAL NOT NULL, rep_to REAL NOT NULL, start_alt REAL, end_alt REAL, points BLOB NOT NULL, default_name TEXT, last INTEGER NOT NULL DEFAULT 0, times_loaded INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS segment_visits(segment_id TEXT NOT NULL, route_id TEXT NOT NULL, from_fraction REAL NOT NULL, to_fraction REAL NOT NULL, coverage REAL NOT NULL DEFAULT 1, seconds REAL NOT NULL DEFAULT -1, PRIMARY KEY(segment_id,route_id))");
        db.execSQL("CREATE INDEX IF NOT EXISTS segment_visits_route ON segment_visits(route_id)");
        db.execSQL("CREATE TABLE IF NOT EXISTS segment_meta(k TEXT PRIMARY KEY, v TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int version){
        if(old<2)db.execSQL("ALTER TABLE tracks ADD COLUMN source_time INTEGER NOT NULL DEFAULT -1");
        if(old<4){
            db.execSQL("ALTER TABLE tracks ADD COLUMN ai_text TEXT");
            db.execSQL("ALTER TABLE tracks ADD COLUMN ai_source TEXT");
            db.execSQL("ALTER TABLE tracks ADD COLUMN ai_ticket TEXT");
        }
        if(old<5)db.execSQL("ALTER TABLE tracks ADD COLUMN ai_fp TEXT");
        if(old<6)createSegmentTables(db);
    }
    File original(String id){
        if(!id.matches("[0-9a-f]{64}"))throw new IllegalArgumentException();
        return new File(root,id);
    }
    boolean has(String column,String key){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM tracks WHERE "+column+"=?",new String[]{key})){return c.moveToFirst();}
    }
    static byte[] geometry(Track t)throws Exception{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(b)){
            Pt last=null;boolean cut=true;
            int stride=1+t.points.size()/60000;
            int i=0;
            for(Pt p:t.points){
                if(!p.geo()){cut=true;continue;}
                cut|=p.cut;
                if(!cut&&(i++%stride!=0||distance(last,p)<5)&&p!=t.points.get(t.points.size()-1))continue;
                out.writeBoolean(cut);out.writeInt((int)Math.round(p.lat*1E7));out.writeInt((int)Math.round(p.lon*1E7));
                last=p;cut=false;
            }
        }
        return b.toByteArray();
    }
    synchronized boolean add(byte[] raw,String remote,String title,int sport)throws Exception{
        long stamp=0;
        if(raw.length>=4 && raw[0]=='R'&&raw[1]=='D'&&raw[2]=='G'&&raw[3]=='1'){
            DataInputStream d=new DataInputStream(new ByteArrayInputStream(raw));
            d.readInt();title=d.readUTF();sport=d.readInt();stamp=d.readLong();remote=d.readUTF();
            if(remote.isEmpty())remote=null;
            String hash=d.readUTF();raw=FilesIO.bytes(d,FilesIO.MAX);
            if(!FilesIO.fingerprint(raw).equals(hash))throw new IOException("备份校验失败");
        }
        String id=FilesIO.fingerprint(raw);
        SQLiteDatabase db=getWritableDatabase();
        if(remote!=null&&has("remote",remote))return false;
        if(has("id",id)){
            if(remote!=null)db.execSQL("UPDATE tracks SET remote=? WHERE id=? AND remote IS NULL",new String[]{remote,id});
            return false;
        }
        Track t=FilesIO.parse(raw);
        if(stamp>0)t.start=stamp;
        if(title!=null&&!title.trim().isEmpty())t.name=title.substring(0,Math.min(title.length(),96));
        if(sport>0&&sport<=5)t.sport=sport;
        ContentValues v=new ContentValues();
        v.put("id",id);v.put("title",t.name);v.put("sport",t.sport);v.put("stamp",t.start);
        v.put("meters",t.meters);v.put("secs",t.secs);v.put("climb",t.ascent);v.put("hr",t.hr);
        v.put("points",t.count);v.put("source_time",t.sourceTime?1:0);v.put("remote",remote);v.put("path",geometry(t));
        Files.write(original(id).toPath(),raw);
        try {db.insertOrThrow("tracks",null,v);}
        catch(Exception ex){original(id).delete();throw ex;}
        db.delete("segment_meta",null,null);
        return true;
    }
    ArrayList<Track> list(){
        ArrayList<Track> list=new ArrayList<>();
        ArrayList<Track> legacy=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,title,sport,stamp,meters,secs,climb,hr,points,source_time FROM tracks ORDER BY stamp DESC",null)){
            while(c.moveToNext()){
                Track t=new Track();t.id=c.getString(0);t.name=c.getString(1);t.sport=c.getInt(2);t.start=c.getLong(3);
                t.meters=c.getDouble(4);t.secs=c.getInt(5);t.ascent=c.getInt(6);t.hr=c.getInt(7);t.count=c.getInt(8);
                int timestamp=c.getInt(9);t.sourceTime=timestamp!=0;
                if(timestamp<0)legacy.add(t);
                list.add(t);
            }
        }
        if(!legacy.isEmpty())classifyLegacyDates(legacy);
        return list;
    }
    private void classifyLegacyDates(List<Track> legacy){
        // Older GPX imports substituted their import date. Recover whether the
        // source included a date without changing the legacy activity timeline.
        for(Track t:legacy){
            try(BufferedInputStream input=new BufferedInputStream(new FileInputStream(original(t.id)))){
                byte[] header=new byte[12];
                input.mark(header.length);
                int n=input.read(header);
                if(n==12&&header[8]=='.'&&header[9]=='F'&&header[10]=='I'&&header[11]=='T')continue;
                input.reset();
                t.sourceTime=FilesIO.parse(FilesIO.bytes(input,FilesIO.MAX)).sourceTime;
            }catch(Exception e){
                // Keep the recorded date if the original file is unavailable.
            }
        }
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            for(Track t:legacy)db.execSQL("UPDATE tracks SET source_time=? WHERE id=? AND source_time=-1",new Object[]{t.sourceTime?1:0,t.id});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    byte[] path(Track t)throws Exception{
        if(t.id.startsWith("sample-"))return geometry(t);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT path FROM tracks WHERE id=?",new String[]{t.id})){
            return c.moveToFirst()?c.getBlob(0):new byte[0];
        }
    }
    Track detail(Track s)throws Exception{
        if(s.id.startsWith("sample-"))return s;
        Track t=FilesIO.parse(Files.readAllBytes(original(s.id).toPath()));
        try(Cursor c=getReadableDatabase().rawQuery("SELECT ai_text,ai_source FROM tracks WHERE id=?",new String[]{s.id})){
            if(c.moveToFirst()){t.coachText=c.getString(0);t.coachSource=c.getString(1);}
        }
        t.name=s.name;t.sport=s.sport;t.start=s.start;return t;
    }
    synchronized void delete(Track t){
        SQLiteDatabase db=getWritableDatabase();
        db.delete("segment_visits","route_id=?",new String[]{t.id});
        db.delete("segment_meta",null,null);
        db.delete("tracks","id=?",new String[]{t.id});original(t.id).delete();
    }
    synchronized int deleteAll(){
        SQLiteDatabase db=getWritableDatabase();
        db.delete("segment_visits",null,null);
        db.delete("segments",null,null);
        db.delete("segment_meta",null,null);
        db.delete("tracks",null,null);
        File[] files=root.listFiles();
        int failures=0;
        if(files==null&&root.exists())failures++;
        if(files!=null)for(File file:files){
            try{Files.deleteIfExists(file.toPath());}
            catch(IOException failure){failures++;}
        }
        Projected.cache.evictAll();
        Projected.bounds.evictAll();
        TrailView.thumbs.evictAll();
        TrailView.lastHeat=null;
        return failures;
    }
    synchronized void backup(OutputStream os)throws Exception{
        try(ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(os));
            Cursor c=getReadableDatabase().rawQuery("SELECT id,title,sport,stamp,remote FROM tracks",null)){
            DataOutputStream d=new DataOutputStream(z);
            while(c.moveToNext()){
                String id=c.getString(0);
                z.putNextEntry(new ZipEntry(id+".ridge"));
                d.writeInt(0x52444731);d.writeUTF(c.getString(1));d.writeInt(c.getInt(2));d.writeLong(c.getLong(3));
                d.writeUTF(c.isNull(4)?"":c.getString(4));d.writeUTF(id);
                Files.copy(original(id).toPath(),z);z.closeEntry();
            }
        }
    }
}
