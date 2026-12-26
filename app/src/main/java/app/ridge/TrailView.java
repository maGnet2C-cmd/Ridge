package app.ridge;
import android.content.*;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.util.concurrent.*;

class TrailView extends View {
    static final ExecutorService renderer=Executors.newFixedThreadPool(2);
    static final int[][] colors={{0xff218e90,0xff29dcc3,0xffbcfa64,0xffffec92},{0xff9955ef,0xffec467e,0xffff8833,0xffffec91},
        {0xff2440a5,0xff147eff,0xff38e5fc,0xffe7ffff},
        {0xff960529,0xffea3030,0xffff7300,0xffffc000},
        {0xff351189,0xff8221c9,0xffe533be,0xffff9fdf}};
    static final String[] names={"极光","日落","冰川","熔岩","霓虹"};
    float widthDp=4.2f;
    int opacity=100;
    boolean routeLines;
    int[] routeColors;
    volatile int base;
    volatile String warning="";
    volatile Set<String> visible=Collections.emptySet();
    final Set<String> pending=ConcurrentHashMap.newKeySet();
    static final android.util.LruCache<String,Bitmap> thumbs=new android.util.LruCache<String,Bitmap>(8<<20){
        protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    String thumbKey;
    int thumbnailBackground=NIGHT,thumbnailInk=0xffbcff9a;
    boolean lightThumbnail;
    void setThumbnailColors(int background,int ink){
        thumbnailBackground=background;
        thumbnailInk=ink;
        lightThumbnail=true;
    }
    final Paint spinner=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF ring=new RectF();
    boolean fullscreen;
    final Rect viewport=new Rect();
    private int creditInset;
    private int systemTop,systemBottom,shadeHeight;
    private final Paint systemBarShade=new Paint();
    private Shader topShade,bottomShade;
    static final class Frame {
        final List<String> ids;final int w,h,color,opacity;final float width;
        final boolean routeLines;
        final double x,y,zoom;final Bitmap bitmap;
        final Rect viewport;
        Frame(TrailView v){
            ids=v.ids;w=v.getWidth();h=v.getHeight();color=v.palette;width=v.widthDp;
            routeLines=v.routeLines;opacity=v.opacity;
            x=v.bx;y=v.by;zoom=v.bs;bitmap=v.layer;viewport=new Rect(v.viewport);
        }
    }
    static volatile Frame lastHeat;
    List<String> ids=new ArrayList<>();

    static final int NIGHT=0xff0b2625;
    final Paint p=new Paint(3);
    final List<Track> tracks;
    final boolean interactive,heat;
    final float dp;
    final Store store;
    int palette,revision;
    boolean online,ready,empty;
    volatile boolean detached;
    double cx,cy,scale,startX,startY,home;
    Camera initialCamera;
    static final class Camera {
        final double x,y,scale;
        Camera(double x,double y,double scale){this.x=x;this.y=y;this.scale=scale;}
        android.os.Bundle save(){
            android.os.Bundle value=new android.os.Bundle();
            value.putDouble("x",x);value.putDouble("y",y);value.putDouble("scale",scale);
            return value;
        }
        static Camera restore(android.os.Bundle value){
            if(value==null)return null;
            return new Camera(value.getDouble("x"),value.getDouble("y"),value.getDouble("scale"));
        }
    }
    Camera camera(){return ready?new Camera(cx,cy,scale):initialCamera;}
    double bx,by,bs;
    float px,py;
    Bitmap layer;
    final ScaleGestureDetector pinch;
    final GestureDetector gestures;
    Future<?> job;
    final Runnable redraw=this::render;
    String status;
    static double lon(int x){return .5+x/3600000000.;}
    static double lat(int y){return .5-Math.log(Math.tan(Math.PI/4+y*Math.PI/3600000000.))/(2*Math.PI);}
    TrailView(Context c,List<Track> tracks,boolean interactive,boolean heat,int palette,int base){
        super(c);this.tracks=tracks;this.interactive=interactive;this.heat=heat;
        this.palette=palette;this.base=base;online=base!=0;
        if(heat&&interactive)loadStyle(Sync.prefs(c));
        if(heat&&interactive)for(Track t:tracks)ids.add(t.id);
        spinner.setStrokeCap(Paint.Cap.ROUND);spinner.setStyle(Paint.Style.STROKE);spinner.setColor(0xff78e5ca);
        dp=getResources().getDisplayMetrics().density;
        store=Store.get(c);setContentDescription(heat?"个人运动热力图":"运动路线");
        pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
        });
        gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onDoubleTap(MotionEvent e){zoom(2,e.getX(),e.getY());return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                float creditBottom=getHeight()-creditInset;
                if(online&&(!fullscreen||e.getX()>=getWidth()-251*dp)&&e.getY()>=creditBottom-33*dp&&e.getY()<=creditBottom){
                    ((MainActivity)getContext()).credits(base);
                    return true;
                }
                return false;
            }
        });
    }
    void setRouteColors(int... colors){routeColors=colors;}
    void loadStyle(SharedPreferences prefs){
        routeLines=prefs.getBoolean("routeLines",true);
        widthDp=prefs.getFloat(routeLines?"routeWidth":"width",routeLines?1f:4.2f);
        opacity=prefs.getInt(routeLines?"routeOpacity":"opacity",routeLines?50:100);
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        if(w<=0||h<=0)return;
        if(!fullscreen)fitMap(w,h);
    }
    void layoutViewport(int left,int top,int right,int bottom,int credits,int statusBar,int navBar){
        int width=getWidth(),height=getHeight();
        if(width<=0||height<=0)return;
        creditInset=Math.max(0,credits);
        if(statusBar!=systemTop||navBar!=systemBottom||height!=shadeHeight){
            systemTop=statusBar;systemBottom=navBar;shadeHeight=height;
            topShade=statusBar==0?null:new LinearGradient(0,0,0,statusBar+14*dp,0xb5142222,0x00142222,Shader.TileMode.CLAMP);
            bottomShade=navBar==0?null:new LinearGradient(0,height-navBar-14*dp,0,height,0x00142222,0xb5142222,Shader.TileMode.CLAMP);
        }
        Rect safe=new Rect(left,top,right,bottom);
        if(safe.width()<width*.35f){safe.left=(int)(width*.12f);safe.right=(int)(width*.88f);}
        if(safe.height()<height*.28f){safe.top=(int)(height*.30f);safe.bottom=(int)(height*.72f);}
        if(!safe.equals(viewport)){
            if(fullscreen&&!heat&&initialCamera==null&&ready
                    &&(cx!=startX||cy!=startY||scale!=home))initialCamera=camera();
            viewport.set(safe);
            fitMap(width,height);
        }
        invalidate();
    }
    void fitMap(int w,int h){
        if(job!=null)job.cancel(true);
        ready=false;int rev=++revision;status=null;layer=null;
        if(!interactive&&!heat&&tracks.size()==1){
            thumbKey=tracks.get(0).id+"-"+w+"-"+h+"-"+lightThumbnail+"-"+thumbnailInk;
            layer=thumbs.get(thumbKey);
            if(layer!=null){bs=scale=1;cx=cy=bx=by=0;ready=true;invalidate();return;}
        }
        Frame recent=lastHeat;
        if(heat&&interactive&&recent!=null&&recent.w==w&&recent.h==h&&recent.color==palette&&recent.width==widthDp&&recent.routeLines==routeLines&&(!routeLines||recent.opacity==opacity)&&recent.ids.equals(ids)&&recent.viewport.equals(viewport)){
            layer=recent.bitmap;bx=cx=startX=recent.x;by=cy=startY=recent.y;bs=scale=home=recent.zoom;
            ready=true;invalidate();return;
        }
        Rect fitting=new Rect(viewport);
        job=renderer.submit(()->{
            try{
                double[] extent={1,0,1,0};
                Projected.visit(tracks,store,box->true,path->{
                    if(path.xy.length==0)return;
                    extent[0]=Math.min(extent[0],path.west/Projected.UNIT);
                    extent[1]=Math.max(extent[1],path.east/Projected.UNIT);
                    extent[2]=Math.min(extent[2],path.north/Projected.UNIT);
                    extent[3]=Math.max(extent[3],path.south/Projected.UNIT);
                });
                double left=extent[0],right=extent[1],top=extent[2],bottom=extent[3];
                boolean none=left>right;
                double fitWidth=fullscreen?fitting.width()*.88:interactive?w-84*dp:w*.83;
                double fitHeight=fullscreen?fitting.height()*.88:h*.78;
                double fit=none?Math.max(w,h)*.72:Math.min(48e6*dp,Math.min(fitWidth/(right-left+1e-12),fitHeight/(bottom-top+1e-12)));
                double offsetX=fullscreen?w*.5-fitting.exactCenterX():interactive?20*dp:0;
                double offsetY=fullscreen?h*.5-fitting.exactCenterY():0;
                double midX=none?.5:(left+right)*.5+offsetX/fit;
                double midY=none?.45:(top+bottom)*.5+offsetY/fit;
                post(()->{if(rev!=revision||detached)return;
                    empty=none;
                    if(none){status=fullscreen?"":"没有 GPS 轨迹";if(!fullscreen){invalidate();return;}}
                    startX=midX;startY=midY;home=fit;ready=true;
                    Camera requested=initialCamera;
                    initialCamera=null;
                    if(requested==null||requested.scale<=0)reset();
                    else {
                        cx=requested.x;cy=requested.y;
                        scale=Math.min(135e6*dp,requested.scale);
                        render();
                    }
                });
            }catch(InterruptedException ignored){
                Thread.currentThread().interrupt();
            }catch(Exception ex){post(()->{if(rev==revision&&!detached){status="读取轨迹失败";invalidate();}});}
        });
    }
    void reset(){if(ready){cx=startX;cy=startY;scale=home;render();}}
    void zoom(double factor,float x,float y){
        if(!ready)return;
        double s=Math.max(home*.45,Math.min(135e6*dp,scale*factor));
        cx+=(x-getWidth()/2.)*(1/scale-1/s);cy+=(y-getHeight()/2.)*(1/scale-1/s);scale=s;queue();
    }
    void queue(){
        removeCallbacks(redraw);postDelayed(redraw,70);invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!interactive||!ready)return false;
        getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);gestures.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1&&!pinch.isInProgress()){
            cx+=(px-e.getX())/scale;cy+=(py-e.getY())/scale;
            cx=Math.max(0,Math.min(1,cx));cy=Math.max(0,Math.min(1,cy));queue();
        }
        int index=e.getActionMasked()==MotionEvent.ACTION_POINTER_UP&&e.getActionIndex()==0?1:0;
        px=e.getX(index);py=e.getY(index);
        if(e.getActionMasked()==MotionEvent.ACTION_UP){performClick();if(cx!=bx||cy!=by||scale!=bs){removeCallbacks(redraw);post(redraw);}invalidate();}
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();detached=true;visible=Collections.emptySet();removeCallbacks(redraw);if(job!=null)job.cancel(true);}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();detached=false;}
    void render(){
        if(!ready||detached)return;
        if(empty){invalidate();return;}
        int w=getWidth(),h=getHeight(),rev=++revision;
        double x=cx,y=cy,s=scale;int theme=palette;
        boolean lines=routeLines;float width=widthDp;int alpha=opacity;
        if(job!=null)job.cancel(true);
        invalidate();
        job=renderer.submit(()->{
            try{
                Bitmap bitmap=drawTracks(w,h,x,y,s,theme,lines,width,alpha);
                if(Thread.currentThread().isInterrupted())return;
                post(()->{if(rev==revision&&!detached){layer=bitmap;bx=x;by=y;bs=s;
                    if(thumbKey!=null)thumbs.put(thumbKey,bitmap);
                    if(heat&&interactive&&x==startX&&y==startY&&s==home&&theme==palette&&lines==routeLines&&width==widthDp&&alpha==opacity)lastHeat=new Frame(this);
                    invalidate();}});
            }catch(InterruptedException ignored){
                Thread.currentThread().interrupt();
            }catch(Exception ex){post(()->{if(rev==revision&&!detached){status="无法显示此轨迹";invalidate();}});}
        });
    }
    Bitmap drawTracks(int width,int height,double x,double y,double scale,int theme,boolean lines,float strokeWidth,int alpha)throws Exception{
        float f=Math.min(1,Math.min(1400f/width,1500f/height));
        int w=Math.max(1,Math.round(width*f)),h=Math.max(1,Math.round(height*f));
        if(heat){
            float buffer=dp*f*strokeWidth*.5f+2;
            double halfW=(w*.5+buffer)/(scale*f),halfH=(h*.5+buffer)/(scale*f);
            java.util.function.Predicate<int[]> visible=box->box[1]>=(x-halfW)*Projected.UNIT
                &&box[0]<=(x+halfW)*Projected.UNIT&&box[3]>=(y-halfH)*Projected.UNIT
                &&box[2]<=(y+halfH)*Projected.UNIT;
            if(lines){
                Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                RouteLines render=new RouteLines(frame,x,y,scale*f,dp*f,strokeWidth,alpha);
                Projected.visit(tracks,store,visible,(track,path)->render.draw(path,RouteLines.color(track.sport)));
                return frame;
            }
            Grid grid=new Grid(w,h,Math.max(1,Math.round(dp*f*strokeWidth*.5f)));
            int[] k={0};
            Projected.visit(tracks,store,visible,path->grid.add(path,++k[0],x,y,scale*f));
            return grid.paint(theme);
        }
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);
        Paint line=new Paint(1);line.setStyle(Paint.Style.STROKE);line.setStrokeJoin(Paint.Join.ROUND);line.setStrokeCap(Paint.Cap.ROUND);
        for(int trackIndex=0;trackIndex<tracks.size();trackIndex++){
            Track t=tracks.get(trackIndex);
            Path path=new Path();
            int[] points=Projected.get(t,store).xy;float sx=0,sy=0;
            for(int i=0;i<points.length;i+=2){
                boolean cut=points[i]<0;
                float ny=(float)((points[i+1]/Projected.UNIT-y)*scale*f+h*.5),nx=(float)(((cut?~points[i]:points[i])/Projected.UNIT-x)*scale*f+w*.5);
                if(i==0){sx=nx;sy=ny;}
                if(cut)path.moveTo(nx,ny);else path.lineTo(nx,ny);
            }
            int route=routeColors!=null&&trackIndex<routeColors.length?routeColors[trackIndex]
                    :interactive?(Tiles.dark(base)?0xffbcff9a:0xff006557):thumbnailInk;
            int glow=routeColors!=null?androidx.core.graphics.ColorUtils.setAlphaComponent(route,44)
                    :lightThumbnail?androidx.core.graphics.ColorUtils.setAlphaComponent(route,44):0x6636caa2;
            line.setStrokeWidth(dp*f*(interactive?8:5));line.setColor(glow);c.drawPath(path,line);
            line.setStrokeWidth(dp*f*(interactive?3.6f:2.3f));line.setColor(route);c.drawPath(path,line);
            line.setColor(routeColors!=null?route:(lightThumbnail?thumbnailBackground:Color.WHITE));
            c.drawCircle(sx,sy,dp*f*3,line);
        }
        return b;
    }
    static class Grid {
        final int w,h,r;
        int[] seen,hits,span;
        int max;
        Grid(int w,int h,int r){this.w=w;this.h=h;this.r=r;seen=new int[w*h];hits=new int[w*h];span=new int[2*r+1];for(int i=-r;i<=r;i++)span[i+r]=(int)Math.sqrt(r*r-i*i);}
        // A track contributes at most once to a pixel, even when it doubles back.
        void add(byte[] bytes,int track,double x,double y,double scale){
            add(new Projected(bytes),track,x,y,scale);
        }
        void add(Projected path,int track,double x,double y,double scale){
            double ox=w*.5-x*scale,oy=h*.5-y*scale,f=scale/Projected.UNIT;
            if(path.east*f+ox<-r||path.west*f+ox>w+r||path.south*f+oy<-r||path.north*f+oy>h+r)return;
            double a=0,b=0;int[] points=path.xy;
            int lastX=Integer.MIN_VALUE,lastY=Integer.MIN_VALUE;
            for(int k=0;k<points.length;k+=2){
                boolean cut=points[k]<0;
                double nx=(cut?~points[k]:points[k])*f+ox,ny=points[k+1]*f+oy;
                if(!cut&&Math.round(a)==Math.round(nx)&&Math.round(b)==Math.round(ny)&&Math.round(nx)==lastX&&Math.round(ny)==lastY){a=nx;b=ny;continue;}
                if(!cut&&Math.min(a,nx)<w+r&&Math.max(a,nx)>=-r&&Math.min(b,ny)<h+r&&Math.max(b,ny)>=-r){
                    double dx=nx-a,dy=ny-b;
                    int steps=Math.max(1,(int)Math.ceil(Math.max(Math.abs(dx),Math.abs(dy))/Math.max(1,r*.55)));
                    int from=0,to=steps;
                    if(steps>w+h){
                        double axis=Math.abs(dx)>Math.abs(dy)?a:b,delta=Math.abs(dx)>Math.abs(dy)?dx:dy;
                        double u=(-r-axis)/delta,v=(Math.max(w,h)+r-axis)/delta;
                        from=Math.max(0,(int)(Math.min(u,v)*steps)-1);to=Math.min(steps,(int)(Math.max(u,v)*steps)+1);
                    }
                    for(int i=from;i<=to;i++){
                        int ix=(int)Math.round(a+dx*i/steps),iy=(int)Math.round(b+dy*i/steps);
                        if(ix==lastX&&iy==lastY)continue;
                        lastX=ix;lastY=iy;
                        for(int j=Math.max(0,iy-r);j<=Math.min(h-1,iy+r);j++){
                            int len=span[j-iy+r];
                            for(int n=Math.max(0,ix-len);n<=Math.min(w-1,ix+len);n++){
                                int at=j*w+n;if(seen[at]==track)continue;
                                seen[at]=track;max=Math.max(max,++hits[at]);
                            }
                        }
                    }
                }
                a=nx;b=ny;
            }
        }
        Bitmap paint(int theme){
            int[] pal=colors[theme];int[] lut=new int[max+1];
            for(int i=1;i<=max;i++){
                double v=max==1?1.7:Math.sqrt((i-1.)/(max-1))*3;
                int j=Math.min(2,(int)v);
                lut[i]=androidx.core.graphics.ColorUtils.blendARGB(pal[j],pal[j+1],(float)(v-j));
            }
            for(int i=0;i<hits.length;i++)seen[i]=lut[hits[i]];
            // A separable box blur keeps the glow independent of route count.
            int rad=3*r;
            for(int y=0;y<h;y++){
                int sum=0;int base=y*w;
                for(int x=-rad;x<w;x++){
                    if(x+rad<w&&seen[base+x+rad]!=0)sum++;
                    if(x>rad&&seen[base+x-rad-1]!=0)sum--;
                    if(x>=0)hits[base+x]=sum;
                }
            }
            for(int x=0;x<w;x++){
                int sum=0;
                for(int y=-rad;y<h;y++){
                    if(y+rad<h)sum+=hits[(y+rad)*w+x];
                    if(y>rad)sum-=hits[(y-rad-1)*w+x];
                    if(y>=0&&seen[y*w+x]==0&&sum>0)
                        seen[y*w+x]=(Math.min(85,sum*185/((2*rad+1)*(2*rad+1)))<<24)|(pal[1]&0xffffff);
                }
            }
            return Bitmap.createBitmap(seen,w,h,Bitmap.Config.ARGB_8888);
        }
    }
    @Override protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        if(!fullscreen){
            Path clip=new Path();float corner=(interactive?24:14)*dp;
            clip.addRoundRect(0,0,w,h,corner,corner,Path.Direction.CW);c.clipPath(clip);
        }
        c.drawColor(lightThumbnail?thumbnailBackground:online&&Tiles.vector(base)?Tiles.dark(base)?VectorTile.DARK[0]:VectorTile.LIGHT[0]:online?0xffe0e7e6:NIGHT);
        if(online&&ready)Tiles.draw(this,c);
        else{
            p.setColor(lightThumbnail?androidx.core.graphics.ColorUtils.setAlphaComponent(thumbnailInk,40):0x243f8e80);p.setStrokeWidth(dp);
            for(float ix=12*dp;ix<w;ix+=20*dp)for(float iy=12*dp;iy<h;iy+=20*dp)c.drawCircle(ix,iy,dp*.8f,p);
        }
        p.setColor(Color.WHITE);
        if(layer!=null){
            float z=(float)(scale/bs);
            float left=(float)(w*.5*(1-z)+(bx-cx)*scale),top=(float)(h*.5*(1-z)+(by-cy)*scale);
            p.setAlpha(routeLines?255:opacity*255/100);
            c.drawBitmap(layer,null,new RectF(left,top,left+w*z,top+h*z),p);p.setAlpha(255);
        }else{
            if(status==null){
                float radius=Math.min(14*dp,Math.min(w,h)*.15f);
                ring.set(w*.5f-radius,h*.5f-radius,w*.5f+radius,h*.5f+radius);
                spinner.setStrokeWidth(2.6f*dp);
                float angle=(android.os.SystemClock.uptimeMillis()%960)*.375f;
                if(lightThumbnail)spinner.setColor(thumbnailInk);
                c.drawArc(ring,angle,240,false,spinner);
                if(isShown()&&!detached)postInvalidateOnAnimation();
            }else if(interactive){
                p.setTextSize(dp*13);p.setTextAlign(Paint.Align.CENTER);c.drawText(status,w/2f,h/2f,p);
            }
        }
        if(online&&ready){
            float bottom=h-creditInset;
            p.setColor(0xe5213e39);
            if(fullscreen)c.drawRoundRect(Math.max(4*dp,w-251*dp),bottom-32*dp,w-8*dp,bottom,12*dp,12*dp,p);
            else c.drawRect(0,bottom-33*dp,w,bottom,p);
            p.setColor(Color.WHITE);p.setTextAlign(Paint.Align.RIGHT);p.setTextSize(10*dp);
            String credit=base==2?"© OpenTopoMap · SRTM · CC BY-SA":base==8?"© CyclOSM · OpenStreetMap France":Tiles.vector(base)?"OpenFreeMap · © OpenMapTiles":"OpenStreetMap 标准地图";
            c.drawText("© OpenStreetMap contributors",w-15*dp,bottom-19*dp,p);
            c.drawText(credit,w-15*dp,bottom-7*dp,p);
            if(!warning.isEmpty()){
                float top=fullscreen?viewport.top:14*dp;
                float left=fullscreen?w/2f-80*dp:61*dp;
                float right=fullscreen?w/2f+80*dp:w-10*dp;
                p.setColor(NIGHT);c.drawRoundRect(left,top,right,top+31*dp,12*dp,12*dp,p);
                p.setColor(Color.WHITE);p.setTextAlign(Paint.Align.CENTER);c.drawText(warning,(left+right)*.5f,top+19*dp,p);
            }
        }
        if(topShade!=null){
            systemBarShade.setShader(topShade);c.drawRect(0,0,w,systemTop+14*dp,systemBarShade);
        }
        if(bottomShade!=null){
            systemBarShade.setShader(bottomShade);c.drawRect(0,h-systemBottom-14*dp,w,h,systemBarShade);
        }
    }
}
