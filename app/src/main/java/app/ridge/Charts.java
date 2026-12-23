package app.ridge;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

final class Charts extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    float[] data;
    String[] labels;
    int tint,selected=-1;
    float dp;
    Charts(Context c,float[] data,String[] labels,int tint,int selected){
        super(c);this.data=data;this.labels=labels;this.tint=tint;this.selected=selected;dp=getResources().getDisplayMetrics().density;
    }
    protected void onDraw(Canvas c){
        float max=-Float.MAX_VALUE,min=Float.MAX_VALUE;
        for(float f:data){max=Math.max(max,f);min=Math.min(min,f);}
        float w=getWidth(),h=getHeight();
        if(labels!=null){
            float dx=w/data.length;float r=Math.min(11*dp,dx*.28f);
            h-=26*dp;
            for(int i=0;i<data.length;i++){
                float x=dx*(i+.5f);
                p.setColor((tint&0xffffff)|0x28000000);c.drawRoundRect(x-r,0,x+r,h,r,r,p);
                p.setColor(selected==i?((MainActivity)getContext()).LIME:tint);
                if(data[i]>0)c.drawRoundRect(x-r,h-Math.max(dp*5,h*data[i]/Math.max(1,max)),x+r,h,r,r,p);
                p.setTextSize(dp*11);p.setTextAlign(Paint.Align.CENTER);
                p.setColor(selected==i?((MainActivity)getContext()).LIME:((MainActivity)getContext()).MINT);c.drawText(labels[i],x,h+20*dp,p);
            }
        }else if(data.length>1){
            p.setColor(0x26769189);p.setStrokeWidth(dp);
            for(int i=1;i<4;i++)c.drawLine(0,i*h/4,w,i*h/4,p);
            Path path=new Path();
            int step=Math.max(1,data.length/250);
            for(int i=0;i<data.length;i+=step){
                float sum=0;int n=Math.min(step,data.length-i);
                for(int j=i;j<i+n;j++)sum+=data[j];
                float x=w*i/Math.max(1,data.length-step),y=h*.90f-h*.8f*(sum/n-min)/Math.max(.01f,max-min);
                if(i==0)path.moveTo(x,y);else path.lineTo(x,y);
            }
            p.setColor(tint);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2*dp);p.setStrokeJoin(Paint.Join.ROUND);c.drawPath(path,p);
            path.lineTo(w,h);path.lineTo(0,h);path.close();p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0,0,0,h,(tint&0xffffff)|0x66000000,tint&0xffffff,Shader.TileMode.CLAMP));c.drawPath(path,p);p.setShader(null);
        }
    }
}
