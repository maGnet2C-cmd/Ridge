package app.ridge;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A compact segmented bar used by the Garmin ability card. */
final class AbilityBar extends View {
    private final float[] weights;
    private final String[] labels;
    private final int[] colors;
    private final int labelColor;
    private final float dp;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);

    AbilityBar(Context c,float[] weights,String[] labels,int[] colors,int labelColor){
        super(c);
        this.weights=weights;this.labels=labels;this.colors=colors;this.labelColor=labelColor;
        dp=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=resolveSize(Math.round(180*dp),widthSpec);
        int height=resolveSize(Math.round(32*dp),heightSpec);
        setMeasuredDimension(width,height);
    }

    @Override protected void onDraw(Canvas c){
        int n=weights.length;
        if(n==0)return;
        float total=0;
        for(float w:weights)total+=Math.max(0,w);
        if(total<=0)return;
        float gap=3*dp,barH=12*dp,radius=4*dp;
        float usable=Math.max(0,getWidth()-gap*(n-1));
        float x=0;
        for(int i=0;i<n;i++){
            float seg=usable*Math.max(0,weights[i])/total;
            p.setStyle(Paint.Style.FILL);
            p.setColor(colors[Math.min(i,colors.length-1)]);
            c.drawRoundRect(x,0,x+seg,barH,radius,radius,p);
            if(labels!=null&&i<labels.length&&labels[i]!=null){
                p.setColor(labelColor);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                p.setTextSize(10.5f*dp);
                c.drawText(labels[i],x+seg/2,barH+15*dp,p);
            }
            x+=seg+gap;
        }
    }
}
