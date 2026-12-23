package app.ridge;

import android.graphics.*;

final class RouteLines {
    static final int DEFAULT_COLOR=0xff0cb1e8;
    static int color(int sport){
        switch(sport){
            case 1:return 0xffff0000;
            case 2:return 0xff00ff00;
            case 3:case 4:return 0xffffc0cb;
            default:return DEFAULT_COLOR;
        }
    }
    final Canvas canvas;
    final Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path line=new Path();
    final double factor,offsetX,offsetY,toleranceSquared;

    RouteLines(Bitmap target,double worldX,double worldY,double zoom,float pixelsPerDp,float width,int opacity){
        canvas=new Canvas(target);
        factor=zoom/Projected.UNIT;
        offsetX=target.getWidth()*.5-worldX*zoom;
        offsetY=target.getHeight()*.5-worldY*zoom;
        toleranceSquared=Math.max(.5,pixelsPerDp*pixelsPerDp);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(width*pixelsPerDp);
        stroke.setAlpha(Math.round(opacity*2.55f));
    }

    void draw(Projected projection,int color){
        if(projection.xy.length<4)return;
        int alpha=stroke.getAlpha();
        stroke.setColor(color);
        stroke.setAlpha(alpha);
        line.rewind();
        float anchorX=0,anchorY=0,lastX=0,lastY=0;
        boolean started=false;
        int[] points=projection.xy;
        for(int i=0;i<points.length;i+=2){
            boolean boundary=points[i]<0;
            float x=(float)((boundary?~points[i]:points[i])*factor+offsetX);
            float y=(float)(points[i+1]*factor+offsetY);
            if(boundary||!started){
                if(started&&(lastX!=anchorX||lastY!=anchorY))line.lineTo(lastX,lastY);
                line.moveTo(x,y);
                anchorX=x;anchorY=y;started=true;
            }else{
                float dx=x-anchorX,dy=y-anchorY;
                if(dx*dx+dy*dy>=toleranceSquared){
                    line.lineTo(x,y);
                    anchorX=x;anchorY=y;
                }
            }
            lastX=x;lastY=y;
        }
        if(lastX!=anchorX||lastY!=anchorY)line.lineTo(lastX,lastY);
        canvas.drawPath(line,stroke);
    }
}
