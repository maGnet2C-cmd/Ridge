package app.ridge;

import android.graphics.*;
import android.graphics.drawable.Drawable;

final class Aura extends Drawable {
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF edge=new RectF();
    final float dp;
    final int fill;
    final boolean dark;
    Shader spectrum;
    int alpha=255;
    Aura(int fill,float dp,boolean dark){this.fill=fill;this.dp=dp;this.dark=dark;}
    @Override protected void onBoundsChange(Rect b){
        edge.set(b);
        edge.inset(Math.round(5*dp),5*dp);
        float x=edge.centerX(),y=edge.centerY();
        spectrum=new SweepGradient(x,y,new int[]{
            0xffff7077,0xffffac54,0xffff79c7,0xff9c69ff,0xff547bff,
            0xff2fe2ff,0xff538aff,0xffb17aff,0xffff61bf,0xffff7077
        },new float[]{0,.105f,.21f,.30f,.41f,.57f,.66f,.79f,.90f,1});
        Matrix matrix=new Matrix();
        matrix.setScale(edge.width()/Math.max(1,edge.height()),1,x,y);
        spectrum.setLocalMatrix(matrix);
    }
    @Override public void draw(Canvas c){
        if(edge.isEmpty())return;
        float radius=24*dp;
        paint.setStyle(Paint.Style.FILL);paint.setShader(null);paint.setColor(fill);paint.setAlpha(alpha);
        c.drawRoundRect(edge,radius,radius,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setShader(spectrum);
        // Translucent strokes create a soft falloff on both sides of the rim.
        for(int i=10;i>=1;i--){
            paint.setStrokeWidth((i+1)*dp);
            paint.setAlpha(Math.round(alpha*(dark?.089f:.065f)*(11-i)/10));
            c.drawRoundRect(edge,radius,radius,paint);
        }
        paint.setAlpha(Math.round(.94f*alpha));paint.setStrokeWidth(1.55f*dp);
        c.drawRoundRect(edge,radius,radius,paint);
        paint.setShader(null);paint.setStrokeWidth(.5f*dp);
        paint.setColor(Color.WHITE);paint.setAlpha(alpha/3);
        c.drawRoundRect(edge,radius,radius,paint);
    }
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public void setAlpha(int a){alpha=a;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
}
