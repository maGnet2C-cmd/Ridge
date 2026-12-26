package app.ridge;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Locale;

/** Two aligned efforts plotted against normalized route distance. */
final class CompareChart extends View {
    private final float[] a,b;
    private final int colorA,colorB,sub;
    private final String unit;
    private final boolean pace,invert;
    private final float dp;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

    CompareChart(Context c,float[] a,float[] b,int colorA,int colorB,String unit,boolean pace,boolean invert,int sub){
        super(c);this.a=a;this.b=b;this.colorA=colorA;this.colorB=colorB;this.unit=unit;
        this.pace=pace;this.invert=invert;this.sub=sub;dp=getResources().getDisplayMetrics().density;
        paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),left=34*dp,right=6*dp,top=8*dp,bottom=18*dp;
        float plotW=w-left-right,plotH=h-top-bottom;
        float min=Float.MAX_VALUE,max=-Float.MAX_VALUE;int count=0;
        for(float v:a)if(Float.isFinite(v)){min=Math.min(min,v);max=Math.max(max,v);count++;}
        for(float v:b)if(Float.isFinite(v)){min=Math.min(min,v);max=Math.max(max,v);count++;}
        if(count<2||plotW<=0||plotH<=0){drawEmpty(c,w,h);return;}
        if(max-min<.001){max+=1;min-=1;}
        float pad=(max-min)*.08f;min-=pad;max+=pad;
        float topValue=invert?min:max,bottomValue=invert?max:min;
        paint.setTextSize(10*dp);paint.setStyle(Paint.Style.FILL);
        for(int i=0;i<3;i++){
            float y=top+plotH*i/2f;
            paint.setColor(withAlpha(sub,40));paint.setStrokeWidth(dp*.7f);
            c.drawLine(left,y,w-right,y,paint);
            paint.setColor(sub);paint.setTextAlign(Paint.Align.RIGHT);
            float value=(float)(topValue+(bottomValue-topValue)*i/2.);
            c.drawText(format(value),left-5*dp,y+3.5f*dp,paint);
        }
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.2f*dp);
        drawLine(c,a,colorA,left,top,plotW,plotH,min,max,invert);
        drawLine(c,b,colorB,left,top,plotW,plotH,min,max,invert);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);paint.setColor(sub);paint.setTextSize(10*dp);
        c.drawText("起点",left,h-3*dp,paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        c.drawText("全程 · "+unit,w-right,h-3*dp,paint);
    }

    private void drawLine(Canvas c,float[] values,int color,float left,float top,float plotW,float plotH,float min,float max,boolean upsideDown){
        Path path=new Path();boolean started=false;
        for(int i=0;i<values.length;i++){
            float v=values[i];
            if(!Float.isFinite(v)){started=false;continue;}
            float x=left+plotW*i/(float)(values.length-1);
            float n=(v-min)/(max-min);
            float y=top+(upsideDown?n:1f-n)*plotH;
            if(!started){path.moveTo(x,y);started=true;}else path.lineTo(x,y);
        }
        paint.setColor(color);c.drawPath(path,paint);
        paint.setStyle(Paint.Style.FILL);
        for(int i=0;i<values.length;i++){
            if(!Float.isFinite(values[i]))continue;
            float x=left+plotW*i/(float)(values.length-1);
            float n=(values[i]-min)/(max-min);
            float y=top+(upsideDown?n:1f-n)*plotH;
            c.drawCircle(x,y,2.1f*dp,paint);
        }
        paint.setStyle(Paint.Style.STROKE);
    }

    private void drawEmpty(Canvas c,float w,float h){
        paint.setStyle(Paint.Style.FILL);paint.setColor(sub);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(12*dp);
        c.drawText("没有足够的对比数据",w*.5f,h*.5f,paint);
    }

    private String format(float v){
        if(pace){int n=Math.max(0,Math.round(v));return String.format(Locale.CHINA,"%d:%02d",n/60,n%60);}
        if(unit.equals("bpm")||unit.equals("W"))return String.valueOf(Math.round(v));
        return String.format(Locale.CHINA,"%.1f",v);
    }

    private int withAlpha(int color,int alpha){return (color&0x00ffffff)|(alpha<<24);}
}
