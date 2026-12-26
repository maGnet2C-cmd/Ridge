package app.ridge;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import android.graphics.*;
import android.view.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import android.os.Looper;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="zh-rCN-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RidgeTest {
    @Before public void useOfflineTilesForScreenTests(){
        Sync.prefs(RuntimeEnvironment.getApplication()).edit().putInt("mapMode",0).commit();
    }

    byte[] gpx(){
        return ("<gpx version='1.1'><trk><name>test</name><type>running</type><trkseg>"+
        "<trkpt lat='30' lon='120'><ele>15</ele><time>2025-03-01T10:00:00Z</time></trkpt>"+
        "<trkpt lat='30.001' lon='120'><ele>25</ele><time>2025-03-01T10:00:35Z</time></trkpt>"+
        "</trkseg><trkseg><trkpt lat='31' lon='120'/></trkseg></trk></gpx>").getBytes();
    }
    @Test public void gps()throws Exception{
        Track t=FilesIO.parse(gpx());assertEquals(111,t.meters,1);assertEquals(10,t.ascent);assertEquals(35,t.secs);
        assertEquals(1,t.sport);assertTrue(t.points.get(2).cut);assertTrue(t.count==3);
    }
    @Test public void density()throws Exception{
        Track t=FilesIO.parse(gpx());
        TrailView.Grid g=new TrailView.Grid(200,200,3);
        byte[] path=Store.geometry(t);
        for(int i:new int[]{1,1,1,2,2,3})g.add(path,i,TrailView.lon(1200000000),TrailView.lat(300000000),1e7);
        assertEquals(3,g.max);assertEquals(3,g.hits[20100]);
        assertEquals(0,g.hits[0]);assertNotNull(g.paint(1));
    }
    @Test public void manyRoutes()throws Exception{
        List<Track> tracks=Track.examples();
        List<byte[]> paths=new ArrayList<>();
        for(Track t:tracks)paths.add(Store.geometry(t));
        TrailView.Grid grid=new TrailView.Grid(800,1200,4);
        for(int i=1;i<=2000;i++)
            grid.add(paths.get(i%paths.size()),i,TrailView.lon(1201500000),TrailView.lat(302550000),4000000);
        assertEquals(2000,grid.max);
        assertNotNull(grid.paint(0));
    }
    @Test public void backup()throws Exception{
        Store.instance=null;Store db=Store.get(RuntimeEnvironment.getApplication());
        assertTrue(db.add(gpx(),"demo","测试",1));assertFalse(db.add(gpx(),null,null,0));
        ByteArrayOutputStream out=new ByteArrayOutputStream();db.backup(out);
        db.delete(db.list().get(0));assertTrue(db.list().isEmpty());
        FilesIO.visit(new ByteArrayInputStream(out.toByteArray()),data->assertTrue(db.add(data,null,null,0)));
        assertEquals("测试",db.list().get(0).name);assertEquals(3,db.detail(db.list().get(0)).points.size());
        assertTrue(db.has("remote","demo"));db.delete(db.list().get(0));db.close();Store.instance=null;
    }
    @Test public void tokens()throws Exception{
        for(String s:new String[]{"abc","\"abc\"","{\"access_token\":\"abc\"}","{\"accessToken\":\"abc\"}"})assertEquals("abc",Sync.token(s.getBytes()));
    }
    void idle()throws Exception{
        Sync.io.submit(()->{}).get(10,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idle();
    }
    void shot(MainActivity a,String name)throws Exception{
        View v=a.stage;
        int w=name.startsWith("small")?640:name.startsWith("landscape")?1688:780;
        int h=name.startsWith("small")?1280:name.startsWith("landscape")?780:1688;
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
        for(int i=0;i<6;i++){
            Thread.sleep(95);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        }
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));
        File dir=new File("build/shots");dir.mkdirs();
        try(FileOutputStream f=new FileOutputStream(new File(dir,name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,f);}
        b.recycle();
    }
    @Test @Config(sdk=35,qualifiers="zh-rCN-w320dp-h640dp-night-xhdpi")
    public void compactDark()throws Exception{
        Store.instance=null;MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        a.demo=true;a.go(2);shot(a,"smallMap");assertNotNull(a.map.layer);a.go(0);shot(a,"smallHome");
    }
    @Test public void fit()throws Exception{
        java.io.File f=java.io.File.createTempFile("sample",".fit");
        com.garmin.fit.FileEncoder enc=new com.garmin.fit.FileEncoder(f,com.garmin.fit.Fit.ProtocolVersion.V2_0);
        for(int i=0;i<8;i++){
            com.garmin.fit.RecordMesg rec=new com.garmin.fit.RecordMesg();
            rec.setPositionLat(300000000+i*300);rec.setPositionLong(1200000000);
            rec.setTimestamp(new com.garmin.fit.DateTime(1000000000L+i*3));
            rec.setPower(184);rec.setCadence((short)88);rec.setHeartRate((short)133);rec.setAltitude(12f+i);enc.write(rec);
        }
        com.garmin.fit.SessionMesg m=new com.garmin.fit.SessionMesg();
        m.setTotalCalories(120);m.setSport(com.garmin.fit.Sport.RUNNING);enc.write(m);enc.close();
        Track t=FilesIO.parse(java.nio.file.Files.readAllBytes(f.toPath()));assertEquals(8,t.count);assertEquals(120,t.calories);assertEquals(184,new Analysis(t).avgPower);assertEquals(176,new Analysis(t).avgCad);
        assertEquals(1,t.sport);assertEquals(133,t.hr);assertEquals(21,t.secs);
    }
    @Test public void splits(){
        Track t=new Track();t.sport=1;
        for(int i=0;i<=9;i++){
            Track.Pt pt=new Track.Pt(30,120,90000L*i,154,11+i,3,false);pt.cumulative=250*i;
            pt.cadence=176;pt.power=211;t.points.add(pt);
        }
        Analysis a=new Analysis(t);assertEquals(3,a.splits.size());assertEquals(250,a.splits.get(2).meters,0.001);
        assertEquals("6:00",a.splits.get(0).rate(false));assertEquals(810,a.hrSamples);assertEquals(176,a.avgCad);
        t.sport=2;assertEquals(1,new Analysis(t).splits.size());
    }
    @Test public void styleChoices()throws Exception{
        Store.instance=null;
        Sync.prefs(RuntimeEnvironment.getApplication()).edit().putInt("scheme",3).putBoolean("routeLines",false).putFloat("width",7f).putInt("opacity",66).putInt("palette",4).commit();
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        assertEquals(3,a.themeIndex);a.demo=true;a.go(2);shot(a,"custom");
        assertEquals(66,a.map.opacity);assertEquals(7f,a.map.widthDp,.01);assertEquals(4,a.map.palette);
        assertEquals(5,TrailView.colors.length);
        a.style();android.app.Dialog dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();assertTrue(dialog.isShowing());dialog.dismiss();
        a.toggleBase();dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();assertTrue(dialog.isShowing());dialog.dismiss();
        assertFalse(Tiles.valid(1));
        Tiles.planet="https://tiles.openfreemap.org/planet/example/{z}/{x}/{y}.pbf";
        for(int id:Tiles.order)if(id!=0)assertFalse(Tiles.url(id,"6/1/2").contains("?"));
    }
    @Test public void speed()throws Exception{
        java.util.List<Track> tracks=Track.examples();
        byte[][] raw=new byte[tracks.size()][];Projected[] projected=new Projected[raw.length];
        for(int i=0;i<raw.length;i++){raw[i]=Store.geometry(tracks.get(i));projected[i]=new Projected(raw[i]);}
        for(int pass=0;pass<4;pass++){
            TrailView.Grid grid=new TrailView.Grid(800,1200,4);
            long start=System.nanoTime();
            for(int i=1;i<=2000;i++){
                int k=i%raw.length;
                grid.add(pass%2==0?new Projected(raw[k]):projected[k],i,TrailView.lon(1201500000),TrailView.lat(302550000),4000000);
            }
            assertEquals(2000,grid.max);System.out.println("projected "+pass+" "+(System.nanoTime()-start)/1000000+" ms");
        }
    }
    @Test public void tileLocal()throws Exception{
        new File("build/shots").mkdirs();
        String sample=System.getenv("RIDGE_TILE");
        if(sample==null)return;
        byte[] b=java.nio.file.Files.readAllBytes(new File(sample).toPath());
        for(int id:new int[]{6,7}){
            long start=System.nanoTime();Bitmap raster=VectorTile.render(b,id==7,false,13);
            String key=id+"_13/4093/2724";Tiles.memory.put(key,raster);
            long decoded=System.nanoTime();
            for(int i=0;i<1000;i++)assertSame(raster,Tiles.memory.get(key));
            System.out.println("vector "+id+" raster ms "+(decoded-start)/1000000+" cache 1000 hits us "+(System.nanoTime()-decoded)/1000);
            try(FileOutputStream f=new FileOutputStream("build/shots/map"+id+".png")){raster.compress(Bitmap.CompressFormat.PNG,100,f);}
        }
    }
    @Test public void databaseBatch()throws Exception{
        Store.instance=null;
        Store db=Store.get(RuntimeEnvironment.getApplication());
        byte[] raw=Store.geometry(Track.examples().get(0));
        android.database.sqlite.SQLiteDatabase sql=db.getWritableDatabase();
        sql.beginTransaction();
        try{
            for(int i=0;i<1200;i++)sql.execSQL("INSERT INTO tracks(id,path) VALUES(?,?)",new Object[]{"bench"+i,raw});
            sql.setTransactionSuccessful();
        }finally{sql.endTransaction();}
        List<Track> tracks=db.list();
        long t=System.nanoTime();
        for(Track track:tracks)new Projected(db.path(track));
        long a=System.nanoTime();
        int[] count={0};
        Projected.visit(tracks,db,box->true,path->count[0]++);
        long b=System.nanoTime();
        assertEquals(1200,count[0]);
        Projected.visit(tracks,db,box->true,path->count[0]++);
        assertEquals(2400,count[0]);
        long c=System.nanoTime();
        System.out.println("DB1200 individual / batch / warm ms: "+(a-t)/1e6+" / "+(b-a)/1e6+" / "+(c-b)/1e6);
        Projected.cache.evictAll();Projected.visit(tracks,db,box->false,path->fail("offscreen"));
        sql.delete("tracks","id LIKE 'bench%'",null);db.close();Store.instance=null;
    }
    @Test public void thumbnailReuse()throws Exception{
        Store.instance=null;MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        Track track=Track.examples().get(0);
        TrailView.thumbs.evictAll();
        TrailView first=new TrailView(a,Collections.singletonList(track),false,false,0,0);
        first.layout(0,0,170,170);first.draw(new Canvas(Bitmap.createBitmap(170,170,Bitmap.Config.ARGB_8888)));
        assertNull(first.status);
        Bitmap cached=Bitmap.createBitmap(170,170,Bitmap.Config.ARGB_8888);TrailView.thumbs.put(first.thumbKey,cached);
        TrailView next=new TrailView(a,Collections.singletonList(track),false,false,0,0);
        next.layout(0,0,170,170);assertSame(cached,next.layer);assertNull(next.job);
    }
    @Test public void lightThemeUsesLabelledMapAndLightThumbnail()throws Exception{
        Store.instance=null;
        Sync.prefs(RuntimeEnvironment.getApplication()).edit().remove("mapMode").commit();
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        assertEquals(Tiles.FOLLOW_SYSTEM,a.mapMode());
        assertEquals(4,a.resolvedBase());
        TrailView thumbnail=a.trackThumbnail(Track.examples().get(0));
        assertTrue(thumbnail.lightThumbnail);
        assertEquals(a.muted,thumbnail.thumbnailBackground);
        assertEquals(a.primary,thumbnail.thumbnailInk);
        assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(thumbnail.thumbnailInk,thumbnail.thumbnailBackground)>=3);
        a.setBase(7);assertEquals(7,a.resolvedBase());
        a.setBase(Tiles.FOLLOW_SYSTEM);assertEquals(4,a.resolvedBase());
    }
    @Test @Config(sdk=35,qualifiers="zh-rCN-w390dp-h844dp-night-xhdpi")
    public void darkThemeUsesLabelledMapAndDarkThumbnail()throws Exception{
        Store.instance=null;
        Sync.prefs(RuntimeEnvironment.getApplication()).edit().remove("mapMode").commit();
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        assertEquals(5,a.resolvedBase());
        assertFalse(a.trackThumbnail(Track.examples().get(0)).lightThumbnail);
    }
    @Test public void baselineRoadsFollowZoom(){
        assertEquals(-1,VectorTile.roadRank("motorway","","",8));
        assertEquals(3,VectorTile.roadRank("motorway","","",9));
        assertEquals(-1,VectorTile.roadRank("secondary","","",10));
        assertEquals(2,VectorTile.roadRank("secondary","","",12));
        assertEquals(0,VectorTile.roadRank("minor","residential","",14));
        assertEquals(-1,VectorTile.roadRank("minor","service","",14));
        assertEquals(-1,VectorTile.roadRank("rail","","",14));
        assertEquals(-1,VectorTile.roadRank("primary","","tunnel",14));
    }
    @Test public void thinTracksKeepGapsAndAccumulateOpacity()throws Exception{
        Track t=new Track();
        t.points.add(new Track.Pt(0.,-.8,0,0,0,0,true));
        t.points.add(new Track.Pt(0.,-.2,0,0,0,0,false));
        t.points.add(new Track.Pt(0., .2,0,0,0,0,true));
        t.points.add(new Track.Pt(0., .8,0,0,0,0,false));
        Projected projected=new Projected(Store.geometry(t));
        Bitmap frame=Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888);
        RouteLines canvas=new RouteLines(frame,.5,.5,36000,1,2,50);
        canvas.draw(projected,RouteLines.color(2));
        int alpha=Color.alpha(frame.getPixel(50,100));
        assertEquals(128,alpha,2);
        assertEquals(0,frame.getPixel(100,100));
        canvas.draw(projected,RouteLines.color(2));
        assertTrue(Color.alpha(frame.getPixel(50,100))>alpha);
    }
    @Test public void dateFilterKeepsUndatedTracks()throws Exception{
        Store.instance=null;
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        Track undated=FilesIO.parse("<gpx><trk><trkseg><trkpt lat='1' lon='2'/><trkpt lat='1' lon='2.01'/></trkseg></trk></gpx>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(undated.sourceTime);
        Track dated=new Track();dated.start=Instant.parse("2024-02-15T12:00:00Z").toEpochMilli();
        LocalDate day=dated.date();
        a.period=4;a.from=null;a.to=day.minusDays(1);
        assertEquals(Collections.singletonList(undated),a.filter(Arrays.asList(dated,undated),true));
        a.from=day;a.to=null;
        assertEquals(Arrays.asList(dated,undated),a.filter(Arrays.asList(dated,undated),true));
    }
    @Test public void nationalOverviewDoesNotDrawRoads()throws Exception{
        String fixture=System.getenv("RIDGE_COUNTRY_TILE");
        if(fixture==null)return;
        byte[] raw=java.nio.file.Files.readAllBytes(new File(fixture).toPath());
        Bitmap tile=VectorTile.render(raw,true,true,6);
        Bitmap noLabels=VectorTile.render(raw,true,false,6);
        assertFalse(tile.sameAs(noLabels));
        Set<Integer> roads=new HashSet<>();
        for(int color:VectorTile.ROAD_DARK)roads.add(color);
        int[] pixels=new int[tile.getWidth()*tile.getHeight()];
        noLabels.getPixels(pixels,0,tile.getWidth(),0,0,tile.getWidth(),tile.getHeight());
        for(int color:pixels)assertFalse(roads.contains(color));
        noLabels.recycle();
        File dir=new File("build/shots");dir.mkdirs();
        try(FileOutputStream out=new FileOutputStream(new File(dir,"countryOverview.png"))){
            tile.compress(Bitmap.CompressFormat.PNG,100,out);
        }
    }
    @Test public void downloadsUseBoundedParallelismAndSerialSaves()throws Exception{
        ExecutorService pool=Executors.newFixedThreadPool(8);
        CountDownLatch started=new CountDownLatch(Sync.DOWNLOAD_THREADS);
        java.util.concurrent.atomic.AtomicInteger active=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger peak=new java.util.concurrent.atomic.AtomicInteger();
        List<Integer> items=Arrays.asList(0,1,2,3,4,5,6,7,8,9);
        Set<Integer> saved=new HashSet<>();
        Thread coordinator=Thread.currentThread();
        try{
            Sync.download(pool,items,new Sync.Gateway(()->false),item->{
                int current=active.incrementAndGet();
                peak.accumulateAndGet(current,Math::max);
                try{
                    started.countDown();
                    assertTrue(started.await(3,TimeUnit.SECONDS));
                    return item*2;
                }finally{active.decrementAndGet();}
            },(item,value)->{
                assertSame(coordinator,Thread.currentThread());
                assertEquals(item*2,value.intValue());
                assertTrue(saved.add(item));
            });
            assertEquals(Sync.DOWNLOAD_THREADS,peak.get());
            assertEquals(items.size(),saved.size());
            assertEquals(6000,Sync.retryMillis("6"));
        }finally{pool.shutdownNow();}
    }
    @Test public void eraseLocalRemovesIndexAndOriginals()throws Exception{
        Store.instance=null;Store db=Store.get(RuntimeEnvironment.getApplication());
        assertTrue(db.add(gpx(),"test-erase",null,0));
        Track track=db.list().get(0);
        assertTrue(db.original(track.id).exists());
        assertEquals(0,db.deleteAll());
        assertTrue(db.list().isEmpty());
        assertFalse(db.original(track.id).exists());
        assertTrue(db.add(gpx(),"test-erase",null,0));
        db.deleteAll();db.close();Store.instance=null;
    }
    @Test public void expandedActivityMapReturnsToDetail()throws Exception{
        Store.instance=null;
        org.robolectric.android.controller.ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a=controller.get();
        idle();a.demo=true;a.go(1);a.open(a.examples.get(0));idle();
        shot(a,"detailExpandButton");
        TrailView inline=a.map;
        assertTrue(inline.ready);
        inline.zoom(1.4f,inline.getWidth()*.5f,inline.getHeight()*.5f);
        double previousScale=inline.scale;
        android.widget.ScrollView detailScroll=a.scroll;
        detailScroll.scrollTo(0,100);
        int previousScroll=detailScroll.getScrollY();
        ArrayList<View> matches=new ArrayList<>();
        a.stage.findViewsWithText(matches,"全屏显示地图",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1,matches.size());
        View expand=matches.get(0);
        android.view.ViewGroup controls=(android.view.ViewGroup)expand.getParent();
        assertEquals(expand.getLeft(),controls.getChildAt(2).getLeft());
        assertEquals(expand.getRight(),controls.getChildAt(2).getRight());
        assertTrue(expand.performClick());
        shot(a,"expandedRoute");
        assertNotNull(a.expandedRoute);assertNotNull(a.map.layer);
        assertEquals(a.stage.getWidth(),a.map.getWidth());
        assertEquals(a.stage.getHeight(),a.map.getHeight());
        assertEquals(View.INVISIBLE,a.root.getVisibility());
        assertEquals(previousScale,a.map.scale,.001);
        a.getOnBackPressedDispatcher().onBackPressed();
        assertNull(a.expandedRoute);
        assertSame(inline,a.map);
        assertSame(detailScroll,a.scroll);
        assertEquals(previousScroll,detailScroll.getScrollY());
        assertEquals(previousScale,a.map.scale,.001);
        assertTrue(matches.get(0).performClick());
        shot(a,"expandedRoute");
        a.map.zoom(1.3f,a.map.getWidth()*.5f,a.map.getHeight()*.5f);
        double fullScale=a.map.scale;
        android.os.Bundle state=new android.os.Bundle();
        controller.pause().saveInstanceState(state).stop().destroy();

        RuntimeEnvironment.setQualifiers("zh-rCN-w844dp-h390dp-land-xhdpi");
        MainActivity recreated=Robolectric.buildActivity(MainActivity.class).setup(state).get();
        idle();shot(recreated,"landscapeRouteRestored");
        assertNotNull(recreated.detail);assertNotNull(recreated.expandedRoute);
        assertEquals(fullScale,recreated.map.scale,.001);
        recreated.getOnBackPressedDispatcher().onBackPressed();
        assertNull(recreated.expandedRoute);assertNotNull(recreated.detail);
        assertEquals(previousScale,recreated.map.initialCamera!=null?recreated.map.initialCamera.scale:recreated.map.scale,.001);
    }
    @Test public void screens()throws Exception{
        Store.instance=null;MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        assertTrue(a.loaded);shot(a,"start");
        a.go(2);shot(a,"emptyMap");assertTrue(a.map.empty);assertTrue(a.map.ready);
        assertEquals(a.stage.getHeight(),a.map.getHeight());
        a.demo=true;a.go(0);
        for(int i=0;i<5;i++){a.go(i);shot(a,"tab"+i);
            if(i==2){
                assertNotNull(a.map.layer);assertTrue(a.map.ready);
                assertEquals(a.stage.getWidth(),a.map.getWidth());
                assertEquals(a.stage.getHeight(),a.map.getHeight());
                assertTrue(a.stage.indexOfChild(a.map)<a.stage.indexOfChild(a.root));
                assertEquals(a.map.getWidth(),a.nav.getWidth());
                assertEquals(a.root.getHeight()-a.root.getPaddingBottom(),a.nav.getBottom());
                assertTrue(a.map.routeLines);
                assertEquals(View.GONE,a.styleLegend.getVisibility());
                assertEquals(50,a.map.opacity);
                assertEquals(1f,a.map.widthDp,0f);
                assertNull(a.scroll);
                double x=a.map.cx;
                float y=a.map.viewport.centerY();
                long now=android.os.SystemClock.uptimeMillis();
                for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
                    MotionEvent event=MotionEvent.obtain(now,now+action*20,action,action==MotionEvent.ACTION_DOWN?180f:230f,y,0);
                    assertTrue(a.stage.dispatchTouchEvent(event));
                    event.recycle();
                }
                assertNotEquals(x,a.map.cx,0.);
            }
        }
        a.sport=1;for(Track t:a.filter(a.examples))assertEquals(1,t.sport);
        a.go(1);a.open(a.examples.get(0));idle();assertNotNull(a.detail);shot(a,"detail");a.scroll.scrollTo(0,1100);shot(a,"split");
        a.getOnBackPressedDispatcher().onBackPressed();assertNull(a.detail);
        a.connect();assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
    }
    @Test public void coachPreservesOlderRows(){
        Store.instance=null;
        Store store=Store.get(RuntimeEnvironment.getApplication());
        for(int version:new int[]{2,3}){
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.create(null)){
                db.execSQL("CREATE TABLE tracks(id TEXT PRIMARY KEY, title TEXT, source_time INTEGER)");
                db.execSQL("INSERT INTO tracks VALUES('abc','保留',1)");
                store.onUpgrade(db,version,4);
                try(android.database.Cursor c=db.rawQuery("SELECT title,ai_text,ai_ticket FROM tracks WHERE id='abc'",null)){
                    assertTrue(c.moveToFirst());assertEquals("保留",c.getString(0));assertTrue(c.isNull(1));assertTrue(c.isNull(2));
                }
            }
        }
        Store.instance=null;
    }
    @Test public void coachProtocolsAndPrivacy()throws Exception{
        Track t=FilesIO.parse(gpx());
        t.name="Sensitive Place";t.id="private-id";t.aerobic=3.2f;t.anaerobic=0.6f;
        String data=Coach.metrics(t,new Analysis(t));
        assertTrue(data.contains("有氧训练效果 3.2"));assertTrue(data.contains("无氧训练效果 0.6"));
        assertFalse(data.contains(t.name));assertFalse(data.contains(t.id));
        assertFalse(data.contains("2025"));assertFalse(data.contains("120.00"));assertFalse(data.contains("30.001"));
        for(int i=0;i<3;i++){
            org.json.JSONObject body=Coach.payload(i,Coach.MODELS[i],data);
            assertEquals(i==1,body.has("system"));assertEquals(i==0,body.has("max_completion_tokens"));
            assertTrue(body.toString().contains(data));assertFalse(Coach.payload(i,Coach.MODELS[i],null).toString().contains(data));
            String reply="分析。".repeat(40);
            org.json.JSONObject obj=new org.json.JSONObject(i==1?
                "{content:[{type:'text',text:'"+reply+"'}]}":"{choices:[{message:{content:'"+reply+"'}}]}");
            String summary=Coach.summary(i,obj);assertEquals(99,summary.length());assertTrue(summary.endsWith("。"));
        }
    }
    @Test public void coachOnlyOnceAndDelete()throws Exception{
        Store.instance=null;Store db=Store.get(RuntimeEnvironment.getApplication());
        assertTrue(db.add(gpx(),null,null,0));String id=db.list().get(0).id;
        int[] calls={0};
        Coach.Generate generate=()->{calls[0]++;return "偏有氧。";};
        assertEquals("偏有氧。",Coach.cached(db.getWritableDatabase(),id,false,"OpenAI",generate).text);
        db.close();Store.instance=null;db=Store.get(RuntimeEnvironment.getApplication());
        assertEquals("OpenAI",Coach.cached(db.getWritableDatabase(),id,false,"DeepSeek",generate).source);
        assertEquals(1,calls[0]);
        db.deleteAll();assertNull(Coach.cached(db.getWritableDatabase(),id,false,"OpenAI",generate));
        db.add(gpx(),null,null,0);
        try{Coach.cached(db.getWritableDatabase(),id,false,"OpenAI",()->{throw new IOException();});fail();}catch(IOException expected){}
        assertTrue(Coach.cached(db.getWritableDatabase(),id,false,"OpenAI",generate).failed);
        assertEquals(1,calls[0]);assertFalse(Coach.cached(db.getWritableDatabase(),id,true,"OpenAI",generate).failed);
        assertEquals(2,calls[0]);
        db.delete(db.list().get(0));db.close();Store.instance=null;
    }
    @Test public void coachMergesParallelOpens()throws Exception{
        CountDownLatch pending=new CountDownLatch(1);
        CompletableFuture<Coach.Result> result=Coach.run("test",()->{
            pending.await(3,TimeUnit.SECONDS);return new Coach.Result("测试","test",false);
        });
        try{assertSame(result,Coach.run("test",()->{fail();return null;}));}finally{pending.countDown();}
        assertEquals("测试",result.get(5,TimeUnit.SECONDS).text);
    }
    @Test public void coachDetailAndNoPrefetch()throws Exception{
        Store.instance=null;
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        Coach.prefs(app).edit().putString("key","test").putInt("provider",0).putString("model","test").commit();
        Store db=Store.get(app);db.add(gpx(),null,null,0);
        Track t=db.list().get(0);
        app.reload();idle();app.go(0);app.go(1);app.go(4);
        try(android.database.Cursor c=db.getReadableDatabase().rawQuery("SELECT ai_ticket FROM tracks",null)){
            assertTrue(c.moveToFirst());assertTrue(c.isNull(0));
        }
        Coach.cached(db.getWritableDatabase(),t.id,false,"OpenAI",()->"本次运动较短，缺少心率数据，难以判断有氧或无氧倾向。");
        app.go(1);app.open(t);idle();shot(app,"aiDetail");
        android.widget.LinearLayout card=(android.widget.LinearLayout)app.body.getChildAt(5);
        assertTrue(((android.widget.TextView)card.getChildAt(2)).getText().toString().contains("本次运动较短"));
        assertAlignment(app.body.getChildAt(4),card);
        confirmAndCancel(card,"重新生成 AI 运动分析？");
        assertFalse(card.getChildAt(2).isClickable());
        app.finish();db.deleteAll();db.close();Store.instance=null;
    }
    Track recent(int age,int sport,int seconds,double km){
        Track t=new Track();t.id="local"+age;t.sport=sport;t.secs=seconds;t.meters=km*1000;
        t.start=LocalDate.now().minusDays(age).atTime(8,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return t;
    }
    org.json.JSONObject forecast(int code)throws Exception{
        return new org.json.JSONObject("{time:['"+LocalDate.now()+"'],weather_code:["+code+"],temperature_2m_min:[15],temperature_2m_max:[24],apparent_temperature_max:[23],wind_speed_10m_max:[12],precipitation_probability_max:[15]}");
    }
    @Test public void todayPlansUseOnlyThirtyDays()throws Exception{
        LocalDate day=LocalDate.now();
        Daily.Weather w=new Daily.Weather(forecast(1),day);
        Track unknown=recent(1,1,3000,8);unknown.sourceTime=false;
        Daily.History h=new Daily.History(Arrays.asList(recent(2,1,1800,5),recent(29,1,1800,5),recent(30,1,4500,12),unknown,recent(-1,2,4500,22)),day);
        assertEquals(2,h.n);assertEquals(1800,h.week);assertEquals(3600,h.total);
        String run=h.plans(w).get(0);
        assertTrue(run.contains("3.8 公里"));assertTrue(run.contains("6′40″"));
        assertTrue(h.plans(null).get(0).contains("室内"));
        Daily.History biking=new Daily.History(Arrays.asList(recent(1,2,2400,16),recent(4,2,2400,16)),day);
        assertTrue(biking.plans(w).get(0).contains("均速约 21.6"));
        for(String s:biking.plans(w))assertTrue(s.length()<100);
        assertFalse(biking.context.contains("local"));
    }
    @Test public void todaySafetyOverrides()throws Exception{
        LocalDate day=LocalDate.now();
        Daily.History h=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),day);
        for(int code:new int[]{95,99,65,86,45}){
            List<String> options=h.plans(new Daily.Weather(forecast(code),day));
            assertEquals(1,options.size());assertTrue(options.get(0).contains("室内"));
        }
        Daily.Weather w=new Daily.Weather(forecast(0),day);
        w.feels=37;assertTrue(h.plans(w).get(0).contains("炎热"));
        assertTrue(new Daily.History(Collections.singletonList(recent(0,2,3600,25)),day).plans(w).get(0).contains("不再加量"));
        assertTrue(new Daily.History(Collections.singletonList(recent(1,2,7200,45)),day).plans(w).get(0).contains("休息"));
        try{new Daily.Weather(forecast(0),day.plusDays(1));fail();}catch(IOException expected){}
    }
    void setDailyWeather(android.content.Context c)throws Exception{
        Daily.prefs(c).edit().clear().putString("area","test").putString("city","深圳").putString("wxKey","test"+LocalDate.now()).putLong("wxTime",System.currentTimeMillis()).putString("wx",forecast(1).toString()).commit();
    }
    @Test public void dailyCacheAndPrivacy()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();setDailyWeather(c);
        LocalDate today=LocalDate.now();
        Coach.prefs(c).edit().putString("alias","test-key-alias").commit();
        Daily.History h=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),today);
        int[] calls={0};
        Daily.Selector ai=(data,alias)->{
            calls[0]++;assertFalse(data.contains("深圳"));assertFalse(data.contains("latitude"));assertTrue(data.contains("多云"));return "1";
        };
        Daily.plan(c,h,today,ai);assertEquals(0,calls[0]);
        Daily.prefs(c).edit().putBoolean("ai",true).commit();
        assertTrue(Daily.plan(c,h,today,ai).text.contains("步行"));
        Daily.plan(c,h,today,ai);assertEquals(1,calls[0]);
        Daily.History changed=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,2400,6)),today);
        Daily.plan(c,changed,today,ai);assertEquals(2,calls[0]);
        Daily.plan(c,new Daily.History(Collections.singletonList(recent(0,1,1800,5)),today),today,ai);assertEquals(2,calls[0]);
    }
    @Test @Config(sdk=35,qualifiers="zh-rCN-w390dp-h844dp-night-xhdpi")
    public void dailyDarkCard()throws Exception{dailyScreen("todayDark");}
    @Test public void dailyHomeCard()throws Exception{dailyScreen("today");}
    void dailyScreen(String name)throws Exception{
        Store.instance=null;MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();setDailyWeather(a);
        a.all=new ArrayList<>(Arrays.asList(recent(2,1,1800,5),recent(5,1,1800,5)));
        for(Track t:a.all)t.name="晨跑";
        a.go(0);Daily.queue.submit(()->{}).get(5,TimeUnit.SECONDS);idle();shot(a,name);
        android.widget.LinearLayout panel=(android.widget.LinearLayout)a.body.getChildAt(2);
        assertTrue(((android.widget.TextView)panel.getChildAt(2)).getText().toString().contains("轻松跑"));
        assertTrue(panel.getBackground() instanceof Aura);
        assertAlignment(a.body.getChildAt(1),panel);
        confirmAndCancel(panel,"重新生成今日运动建议？");
        assertFalse(panel.getChildAt(4).isClickable());
        assertEquals("深圳",Daily.prefs(a).getString("city",""));
        a.go(4);shot(a,name+"Settings");
        assertAlignment(a.body.getChildAt(1),a.body.getChildAt(2));
        assertAlignment(a.body.getChildAt(1),a.body.getChildAt(3));
        a.finish();Store.instance=null;
    }
    String testZones(){
        return "[{sport:'DEFAULT',maxHeartRateUsed:180},{sport:'RUNNING',maxHeartRateUsed:191,restingHeartRateUsed:52,lactateThresholdHeartRateUsed:169,zone1Floor:100,zone2Floor:120,zone3Floor:140,zone4Floor:160,zone5Floor:175},{sport:'CYCLING',maxHeartRateUsed:182}]";
    }
    String ride(LocalDate date,long id,int ftp){
        return "{activityId:"+id+",startTimeLocal:'"+date+" 08:00:00',activityType:{typeKey:'cycling'},maxFtp:"+ftp+"}";
    }
    @Test public void profileSourceAndPlanning()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();
        setDailyWeather(c);
        LocalDate now=LocalDate.now();
        String rides="["+ride(now.minusDays(4),11,220)+"]";
        Fitness.refresh(c,path->path.equals(Fitness.HR)?testZones():path.equals(Fitness.RIDES)?rides:
                "{summaryDTO:{functionalThresholdPower:250,directFunctionalThresholdPower:245}}",null,"cn-");
        Fitness f=new Fitness(c);
        assertEquals(250,f.ftp);assertEquals(191,f.zone(1).max);assertEquals(182,f.zone(2).max);assertEquals(180,f.zone(4).max);
        assertEquals(169,f.zone(1).threshold);assertEquals(52,f.zone(1).rest);
        Track run=recent(2,1,1500,5);
        run.points.add(new Track.Pt(1,1,1000,100,0,0,true));
        run.points.add(new Track.Pt(1,1,11000,135,0,0,false));
        assertEquals(10,f.zone(1).durations(run)[2]);
        assertFalse(f.detail(run).contains("FTP"));assertTrue(f.detail(run).contains("191"));
        Track bike=recent(2,2,2400,16);bike.hr=133;
        assertTrue(f.detail(bike).contains("250 W"));bike.ftp=207;
        assertTrue(f.detail(bike).contains("207 W"));assertFalse(f.detail(bike).contains("250 W"));
        assertFalse(f.detail(recent(12,2,1800,12)).contains("250 W"));
        Daily.prefs(c).edit().putBoolean("ai",true).commit();Coach.prefs(c).edit().putString("alias","mock").commit();
        Daily.History h=new Daily.History(Arrays.asList(bike,recent(4,2,2400,16)),now);
        Daily.Advice a=Daily.plan(c,h,now,(data,key)->{
            assertTrue(data.contains("250 W"));assertTrue(data.contains("182"));assertTrue(data.contains("133"));return "0";
        });
        assertTrue(a.text.contains("138–163 W"));assertTrue(a.text.length()<100);
        assertTrue(f.target(true).contains("120–139 bpm"));Fitness.clear(c);
    }
    @Test public void limitedAndPartialProfile()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();
        LocalDate now=LocalDate.now();
        org.json.JSONArray items=new org.json.JSONArray("["+ride(now,21,230)+"]");
        Fitness.refresh(c,path->{
            assertNotEquals(Fitness.RIDES,path);
            if(path.equals(Fitness.HR))return testZones();
            return "{summaryDTO:{directFunctionalThresholdPower:237}}";
        },items,"cn-");
        assertEquals(237,new Fitness(c).ftp);
        Fitness.refresh(c,path->{throw new IOException();},null,"cn-");
        Fitness f=new Fitness(c);assertEquals(237,f.ftp);assertEquals(191,f.zone(1).max);
        Fitness.refresh(c,path->path.equals(Fitness.HR)?"[]":"{}",new org.json.JSONArray("["+ride(now.minusDays(5),22,260)+"]"),"cn-");
        f=new Fitness(c);assertEquals(237,f.ftp);assertNull(f.zone(1));
        Fitness.clear(c);assertEquals(0,new Fitness(c).ftp);
    }
    @Test public void staleProfileAndFallback()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();
        LocalDate now=LocalDate.now();
        Fitness.refresh(c,path->path.equals(Fitness.HR)?testZones():"{}",
            new org.json.JSONArray("["+ride(now.minusDays(95),333,233)+"]"),"cn-");
        Fitness f=new Fitness(c);assertEquals(233,f.ftp);assertFalse(f.recent);assertFalse(f.daily().contains("233 W"));
        assertEquals("",f.target(false));
        Fitness.prefs(c).edit().putString("hrDate",now.minusDays(100).toString()).commit();
        assertEquals("",new Fitness(c).daily());Fitness.clear(c);
    }

    void assertAlignment(View normal,View glow){
        Aura aura=(Aura)glow.getBackground();
        assertEquals(normal.getLeft(),glow.getLeft()+aura.edge.left,.01);
        assertEquals(normal.getRight(),glow.getLeft()+aura.edge.right,.01);
    }
    void confirmAndCancel(View card,String expected){
        assertTrue(card.performClick());
        androidx.appcompat.app.AlertDialog dialog=(androidx.appcompat.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        assertEquals("重新生成",dialog.getButton(-1).getText().toString());
        ArrayList<View> titles=new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(titles,expected,View.FIND_VIEWS_WITH_TEXT);
        assertFalse(titles.isEmpty());
        dialog.getButton(-2).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
    }
    @Test public void manualSummaryOnlyReplacesOnSuccess()throws Exception{
        Store.instance=null;Store store=Store.get(RuntimeEnvironment.getApplication());
        store.add(gpx(),null,null,0);Track t=store.list().get(0);
        android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();
        Coach.cached(db,t.id,false,"A",()->"旧分析");
        try{Coach.cached(db,t.id,true,"B",()->{throw new IOException();});fail();}catch(IOException expected){}
        assertEquals("旧分析",store.detail(t).coachText);
        Coach.cached(db,t.id,true,"B",()->"新分析");
        assertEquals("新分析",store.detail(t).coachText);
        assertEquals("B",store.detail(t).coachSource);
        store.deleteAll();store.close();Store.instance=null;
    }
    @Test public void manualPlanBypassesCachedChoice()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();setDailyWeather(c);
        Daily.prefs(c).edit().putBoolean("ai",true).commit();
        Coach.prefs(c).edit().putString("alias","mock").commit();
        LocalDate date=LocalDate.now();
        Daily.History h=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),date);
        int[] calls={0};
        Daily.Selector selector=(data,key)->Integer.toString(calls[0]++);
        assertTrue(Daily.plan(c,h,date,selector).text.contains("轻松跑"));
        assertTrue(Daily.plan(c,h,date,selector,true).text.contains("步行"));
        assertTrue(Daily.plan(c,h,date,selector).text.contains("步行"));
        assertEquals(2,calls[0]);
    }
    @Test public void coachSummaryKeepsStructuredLines()throws Exception{
        org.json.JSONObject msg=new org.json.JSONObject().put("content","强度｜有氧为主，心率平稳。\n观察｜后半程配速略降。\n建议｜今天注意补水和早睡。");
        org.json.JSONObject obj=new org.json.JSONObject().put("choices",new org.json.JSONArray().put(new org.json.JSONObject().put("message",msg)));
        String summary=null;
        try{summary=Coach.summary(0,obj);}catch(Exception e){fail(e.toString());}
        assertEquals(3,summary.split("\n").length);
        assertTrue(summary.startsWith("强度｜"));assertTrue(summary.contains("\n观察｜"));assertTrue(summary.contains("\n建议｜"));
        assertTrue(Coach.PROMPT.contains("不要提及"));assertTrue(Coach.PROMPT.contains("强度｜"));
        assertTrue(Daily.PROMPT.contains("最近建议"));assertTrue(Daily.PROMPT.contains("直接写出"));
    }
    @Test public void agentContextUsesStaleProfileAndEstimatesFtp()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();Fitness.clear(c);
        LocalDate now=LocalDate.now();
        Fitness.refresh(c,path->path.equals(Fitness.HR)?testZones():"{}",new org.json.JSONArray(),"cn-");
        Fitness.prefs(c).edit().putString("hrDate",now.minusDays(200).toString())
            .putInt("ftp",250).putString("rideDate",now.minusDays(200).toString()).putString("source","活动详情").commit();
        Track ride=new Track();ride.sport=2;ride.secs=1500;ride.meters=12000;ride.avgPower=250;ride.hr=145;
        long start=1700000000000L;
        for(int i=0;i<=1500;i++){
            Track.Pt p=new Track.Pt(30,120,start+i*1000L,145,10,8,false);p.power=250;ride.points.add(p);
        }
        String data=CoachAgent.detailContext(c,ride,new Analysis(ride));
        assertTrue(data.contains("佳明心率档案"));assertTrue(data.contains("最大 182"));assertTrue(data.contains("已过期"));
        assertTrue(data.contains("佳明骑行FTP"));assertTrue(data.contains("250 W"));
        assertTrue(data.contains("最佳20分钟平均功率 250 W"));assertTrue(data.contains("估算FTP约 238 W"));
        assertTrue(data.contains("本次功率分布"));assertFalse(data.contains("缺少"));
        assertEquals(1500,CoachAgent.powerDurations(ride,250)[3]);
        Fitness.clear(c);
    }
    @Test public void coachFingerprintRefreshesStaleCache()throws Exception{
        Store.instance=null;Store db=Store.get(RuntimeEnvironment.getApplication());
        db.deleteAll();assertTrue(db.add(gpx(),null,null,0));
        String id=db.list().get(0).id;
        int[] calls={0};Coach.Generate generate=()->{calls[0]++;return "分析结果";};
        assertEquals("分析结果",Coach.cached(db.getWritableDatabase(),id,false,"OpenAI","fp-1",generate).text);
        assertEquals(1,calls[0]);
        Coach.cached(db.getWritableDatabase(),id,false,"OpenAI","fp-1",generate);assertEquals(1,calls[0]);
        Coach.cached(db.getWritableDatabase(),id,false,"OpenAI","fp-2",generate);assertEquals(2,calls[0]);
        db.deleteAll();assertTrue(db.add(gpx(),null,null,0));id=db.list().get(0).id;
        Coach.cached(db.getWritableDatabase(),id,false,"Legacy",()->"旧版本缓存");
        assertEquals("旧版本缓存",Coach.cached(db.getWritableDatabase(),id,false,"OpenAI","fp-3",generate).text);
        assertEquals(2,calls[0]);
        db.deleteAll();db.close();Store.instance=null;
    }
    void prepareDailyAgent(android.content.Context c,LocalDate day)throws Exception{
        org.json.JSONObject wx=new org.json.JSONObject(forecast(1).toString());
        wx.put("time",new org.json.JSONArray().put(day.toString()));
        Daily.prefs(c).edit().clear().putString("area","test").putString("city","深圳").putBoolean("ai",true)
            .putString("wxKey","test"+day).putLong("wxTime",System.currentTimeMillis()).putString("wx",wx.toString()).commit();
        Coach.prefs(c).edit().putString("alias","mock-alias").commit();
    }
    void setAgentWeather(android.content.Context c,LocalDate day)throws Exception{
        org.json.JSONObject wx=new org.json.JSONObject(forecast(1).toString());
        wx.put("time",new org.json.JSONArray().put(day.toString()));
        Daily.prefs(c).edit().putString("wxKey","test"+day).putLong("wxTime",System.currentTimeMillis()).putString("wx",wx.toString()).commit();
    }
    @Test public void dailyAgentGeneratesAndVaries()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();LocalDate day=LocalDate.now();
        prepareDailyAgent(c,day);
        Daily.History h=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),day);
        int[] calls={0};
        String first="今天可轻松跑 3.2 公里，配速约 6′40″/公里，保持能完整说话的节奏。";
        Daily.Writer writer=(data,key)->{
            calls[0]++;assertFalse(data.contains("深圳"));assertFalse(data.contains("latitude"));
            assertTrue(data.contains("今天日期 "+day));assertTrue(data.contains("候选方案"));
            return first;
        };
        Daily.Advice a=Daily.planAgent(c,h,day,writer,false);
        assertEquals(first,a.text);assertEquals(1,calls[0]);
        Daily.Advice cached=Daily.planAgent(c,h,day,writer,false);
        assertEquals(first,cached.text);assertEquals(1,calls[0]);
        String second="今天改为轻松骑行 20 公里，均速约 20 公里/小时，注意补水和拉伸。";
        Daily.Advice manual=Daily.planAgent(c,h,day,(data,key)->{
            calls[0]++;assertTrue(data.contains("今天上一次建议"));assertTrue(data.contains(first));return second;
        },true);
        assertEquals(second,manual.text);assertEquals(2,calls[0]);
        setAgentWeather(c,day.plusDays(1));
        Daily.History nextHistory=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),day.plusDays(1));
        String third="今天安排轻松步行 25 分钟，保持能轻松交谈的强度，睡前做 5 分钟拉伸。";
        Daily.Advice next=Daily.planAgent(c,nextHistory,day.plusDays(1),(data,key)->{
            calls[0]++;assertTrue(data.contains("1天前"));assertTrue(data.contains(second));return third;
        },false);
        assertEquals(third,next.text);assertEquals(3,calls[0]);
    }
    @Test public void dailyAgentRetriesRepeatedSuggestion()throws Exception{
        android.content.Context c=RuntimeEnvironment.getApplication();LocalDate day=LocalDate.now();
        prepareDailyAgent(c,day);
        Daily.History h=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),day);
        String first="今天可轻松跑 3.2 公里，配速约 6′40″/公里，保持能完整说话的节奏。";
        Daily.planAgent(c,h,day,(data,key)->first,false);
        setAgentWeather(c,day.plusDays(1));
        int[] calls={0};
        Daily.History nextHistory=new Daily.History(Arrays.asList(recent(1,1,1800,5),recent(4,1,1800,5)),day.plusDays(1));
        Daily.Advice next=Daily.planAgent(c,nextHistory,day.plusDays(1),(data,key)->{
            calls[0]++;
            if(calls[0]==1)return first;
            assertTrue(data.contains("上一次输出与最近建议相同"));
            return "今天改为轻松步行 25 分钟，保持能轻松交谈的强度，晚上早睡恢复。";
        },false);
        assertEquals(2,calls[0]);assertTrue(next.text.contains("步行"));
    }
    @Test public void launchAutoSyncDefaultsOffAndPersists(){
        android.content.Context c=RuntimeEnvironment.getApplication();
        Sync.prefs(c).edit().clear().commit();
        assertFalse(Sync.launchAutoOn(c));
        Sync.setLaunchAuto(c,true);assertTrue(Sync.launchAutoOn(c));
        Sync.setLaunchAuto(c,false);assertFalse(Sync.launchAutoOn(c));
        Sync.prefs(c).edit().clear().commit();
    }
    int countViews(View v,Class<?> type){
        int count=type.isInstance(v)?1:0;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)count+=countViews(group.getChildAt(i),type);
        }
        return count;
    }
    @Test public void fitnessCardUsesAbilityBars()throws Exception{
        Store.instance=null;android.content.Context c=RuntimeEnvironment.getApplication();
        Fitness.clear(c);
        Fitness.refresh(c,path->path.equals(Fitness.HR)?testZones():"{}",new org.json.JSONArray(),"cn-");
        Fitness.prefs(c).edit().putInt("ftp",250).putString("rideDate",LocalDate.now().toString()).putString("source","活动详情").commit();
        Sync.prefs(c).edit().clear().putString("key","x").putInt("mapMode",0).commit();
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();idle();
        a.go(4);idle();shot(a,"fitnessCardTop");
        assertEquals(2,countViews(a.body,AbilityBar.class));
        View card=a.body.getChildAt(5);
        a.scroll.scrollTo(0,Math.max(0,card.getTop()-a.d(12)));shot(a,"fitnessCard");
        a.scroll.scrollTo(0,Math.max(0,card.getBottom()-a.scroll.getHeight()+a.d(72)));shot(a,"fitnessCardBottom");
        a.finish();Fitness.clear(c);Sync.prefs(c).edit().clear().commit();Store.instance=null;
    }
}
