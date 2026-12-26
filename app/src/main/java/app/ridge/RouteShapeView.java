package app.ridge;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.List;

/** A small, map-free route fingerprint used in the personal segment library. */
final class RouteShapeView extends View {
    private final List<RouteMemory.Geo> points;
    private final int color;
    private final float dp;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();

    RouteShapeView(Context c,List<RouteMemory.Geo> points,int color){
        super(c);this.points=points;this.color=color;
        dp=getResources().getDisplayMetrics().density;
        paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription("路段形状");
    }

    @Override protected void onDraw(Canvas c){
        if(points==null||points.size()<2)return;
        double minLat=90,maxLat=-90,minLon=180,maxLon=-180;
        for(RouteMemory.Geo g:points){
            minLat=Math.min(minLat,g.lat);maxLat=Math.max(maxLat,g.lat);
            minLon=Math.min(minLon,g.lon);maxLon=Math.max(maxLon,g.lon);
        }
        double midLat=(minLat+maxLat)*.5,cos=Math.cos(Math.toRadians(midLat));
        double west=minLon*cos,east=maxLon*cos,spanX=Math.max(1e-9,east-west),spanY=Math.max(1e-9,maxLat-minLat);
        float pad=10*dp,w=getWidth()-pad*2,h=getHeight()-pad*2;
        if(w<=0||h<=0)return;
        float scale=(float)Math.min(w/spanX,h/spanY);
        float ox=pad+(w-(float)spanX*scale)*.5f,oy=pad+(h-(float)spanY*scale)*.5f;
        path.reset();
        boolean first=true;
        for(RouteMemory.Geo g:points){
            float x=ox+(float)((g.lon*cos-west)*scale);
            float y=oy+(float)((maxLat-g.lat)*scale);
            if(first){path.moveTo(x,y);first=false;}else path.lineTo(x,y);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(8*dp);paint.setColor(withAlpha(color,38));c.drawPath(path,paint);
        paint.setStrokeWidth(2.6f*dp);paint.setColor(color);c.drawPath(path,paint);
        RouteMemory.Geo a=points.get(0),b=points.get(points.size()-1);
        float sx=ox+(float)((a.lon*cos-west)*scale),sy=oy+(float)((maxLat-a.lat)*scale);
        float ex=ox+(float)((b.lon*cos-west)*scale),ey=oy+(float)((maxLat-b.lat)*scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(color,0x55));c.drawCircle(sx,sy,4.5f*dp,paint);
        paint.setColor(color);c.drawCircle(sx,sy,3*dp,paint);
        paint.setColor(withAlpha(color,0x66));c.drawCircle(ex,ey,4.5f*dp,paint);
        paint.setColor(withAlpha(color,0xcc));c.drawCircle(ex,ey,3*dp,paint);
    }

    private int withAlpha(int color,int alpha){
        return (color&0x00ffffff)|(alpha<<24);
    }
}
