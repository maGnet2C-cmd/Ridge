package app.ridge;

import android.graphics.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

// The minimal background map draws geographic context, with roads grouped by class.
final class VectorTile {
    static final int SIZE=512;
    static final List<String> LAYERS=Arrays.asList("landcover","park","landuse","water",
            "waterway","building","transportation","place");
    static final int[] LIGHT={0xfff5f4f1,0xffeaece5,0xffe9ece3,0xffeeece9,0xffd8e5ec,0xffcedce5,0xffe3e0dc};
    static final int[] DARK={0xff151619,0xff1a201e,0xff1b211e,0xff1c1d20,0xff17212a,0xff25313a,0xff222327};
    static final int[] ROAD_LIGHT={0xffdbd9d3,0xffd6d3ce,0xffc7c4be,0xffb9b6b0};
    static final int[] ROAD_DARK={0xff28292d,0xff303136,0xff3a3b40,0xff44444a};

    static final class Reader {
        final byte[] data;
        int pos,end;
        Reader(byte[] data,int start,int end){this.data=data;this.pos=start;this.end=end;}
        boolean more(){return pos<end;}
        int var()throws IOException{
            int value=0;
            for(int shift=0;shift<70&&pos<end;shift+=7){
                int next=data[pos++]&255;
                if(shift<32)value|=(next&127)<<shift;
                if(next<128)return value;
            }
            throw new IOException("Invalid tile");
        }
        int delta()throws IOException{int n=var();return (n>>>1)^-(n&1);}
        Reader block()throws IOException{
            int size=var();
            if(size<0||size>end-pos)throw new IOException("Invalid block");
            int start=pos;
            pos+=size;
            return new Reader(data,start,pos);
        }
        String text()throws IOException{
            Reader value=block();
            return new String(data,value.pos,value.end-value.pos,StandardCharsets.UTF_8);
        }
        void skip(int tag)throws IOException{
            switch(tag&7){
                case 0:var();break;
                case 1:pos+=8;break;
                case 2:block();break;
                case 5:pos+=4;break;
                default:throw new IOException("Invalid field");
            }
            if(pos>end)throw new IOException("Truncated field");
        }
    }

    static final class Layer {
        int extent=4096,kind=-1;
        int classKey=-1,subclassKey=-1,bridgeKey=-1,localNameKey=-1,nameKey=-1;
        final Reader features;
        final List<String> values=new ArrayList<>();

        Layer(Reader reader)throws IOException{
            features=new Reader(reader.data,reader.pos,reader.end);
            int index=0;
            while(reader.more()){
                int field=reader.var();
                if(field==10){
                    kind=LAYERS.indexOf(reader.text());
                    if(kind<0)return;
                }else if(field==26){
                    switch(reader.text()){
                        case "class":classKey=index;break;
                        case "subclass":subclassKey=index;break;
                        case "brunnel":bridgeKey=index;break;
                        case "name:zh":localNameKey=index;break;
                        case "name":nameKey=index;break;
                    }
                    index++;
                }else if(field==34){
                    Reader value=reader.block();
                    String str="";
                    while(value.more()){
                        int valueField=value.var();
                        if(valueField==10)str=value.text();else value.skip(valueField);
                    }
                    values.add(str);
                }else if(field==40)extent=reader.var();
                else reader.skip(field);
            }
        }
    }

    static final int FIRST_ROAD_ZOOM=9;

    // Only add streets as the user approaches street level. Rails, service access
    // and incidental facility lines are intentionally absent on this background.
    static int roadRank(String type,String detail,String brunnel,int zoom){
        if(zoom<FIRST_ROAD_ZOOM||"tunnel".equals(brunnel)||detail.endsWith("_link"))return -1;
        switch(type){
            case "motorway":return 3;
            case "trunk":return zoom>=10?3:-1;
            case "primary":return zoom>=11?2:-1;
            case "secondary":return zoom>=12?2:-1;
            case "tertiary":return zoom>=13?1:-1;
            case "minor":return zoom>=14&&(detail.equals("residential")||detail.equals("unclassified")||detail.equals("living_street"))?0:-1;
            default:return -1;
        }
    }
    static Bitmap render(byte[] raw,boolean dark,boolean labels,int zoom)throws IOException{
        Reader tile=new Reader(raw,0,raw.length);
        Layer[] layers=new Layer[LAYERS.size()];
        while(tile.more()){
            int field=tile.var();
            if(field!=26){tile.skip(field);continue;}
            Layer layer=new Layer(tile.block());
            if(layer.kind>=0&&layer.extent>0)layers[layer.kind]=layer;
        }
        Bitmap out=Bitmap.createBitmap(SIZE,SIZE,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        int[] surface=dark?DARK:LIGHT;
        canvas.drawColor(surface[0]);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        Path path=new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        for(int i=0;i<layers.length;i++){
            Layer layer=layers[i];
            if(layer==null)continue;
            if(i==4&&zoom<10||(i==2||i==5)&&zoom<14||i==7&&!labels)continue;
            if(i==6&&zoom<FIRST_ROAD_ZOOM)continue;
            if(i==6){
                for(int rank=0;rank<4;rank++){
                    paint.setColor((dark?ROAD_DARK:ROAD_LIGHT)[rank]);
                    paint.setStrokeWidth(1.0f+rank*.55f);
                    drawLayer(canvas,path,paint,layer,zoom,rank,dark);
                }
            }else{
                paint.setColor(i<6?surface[i+1]:dark?0xff96979e:0xff606068);
                paint.setStrokeWidth(1.2f);
                drawLayer(canvas,path,paint,layer,zoom,-1,dark);
            }
        }
        return out;
    }
    private static void drawLayer(Canvas canvas,Path path,Paint paint,Layer layer,int zoom,int rank,boolean dark)throws IOException{
        Reader source=layer.features;
        Reader reader=new Reader(source.data,source.pos,source.end);
        float factor=(float)SIZE/layer.extent;
        ArrayList<RectF> labels=new ArrayList<>();
        while(reader.more()){
            int field=reader.var();
            if(field!=18){reader.skip(field);continue;}
            Reader feature=reader.block(),geometry=null,tags=null;
            int type=0;
            while(feature.more()){
                int key=feature.var();
                if(key==18)tags=feature.block();
                else if(key==24)type=feature.var();
                else if(key==34)geometry=feature.block();
                else feature.skip(key);
            }
            if(geometry==null)continue;
            String category="",subclass="",tunnel="",name="",local="";
            if((rank>=0||layer.kind==7)&&tags!=null){
                while(tags.more()){
                    int key=tags.var(), index=tags.var();
                    if(index<0||index>=layer.values.size())continue;
                    String value=layer.values.get(index);
                    if(key==layer.classKey)category=value;
                    else if(key==layer.subclassKey)subclass=value;
                    else if(key==layer.bridgeKey)tunnel=value;
                    else if(key==layer.localNameKey)local=value;
                    else if(key==layer.nameKey)name=value;
                }
            }
            if(layer.kind==7){
                int minZoom;
                switch(category){
                    case "country":minZoom=2;break;
                    case "state":minZoom=5;break;
                    case "city":minZoom=7;break;
                    case "town":minZoom=10;break;
                    case "village":case "suburb":minZoom=13;break;
                    default:continue;
                }
                String text=local.isEmpty()?name:local;
                if(zoom>=minZoom&&type==1&&!text.isEmpty()&&geometry.var()==9)
                    drawLabel(canvas,paint,labels,text,geometry.delta()*factor,geometry.delta()*factor,dark);
                continue;
            }
            if(rank>=0&&roadRank(category,subclass,tunnel,zoom)!=rank)continue;
            if(type!=2&&type!=3)continue;
            paint.setStyle(type==2?Paint.Style.STROKE:Paint.Style.FILL);
            path.rewind();
            int x=0,y=0;
            while(geometry.more()){
                int op=geometry.var(),count=op>>>3,cmd=op&7;
                if(cmd==7){path.close();continue;}
                if(cmd!=1&&cmd!=2)throw new IOException("Invalid geometry");
                for(int n=0;n<count;n++){
                    x+=geometry.delta();
                    y+=geometry.delta();
                    if(cmd==1)path.moveTo(x*factor,y*factor);else path.lineTo(x*factor,y*factor);
                }
            }
            canvas.drawPath(path,paint);
        }
    }
    private static void drawLabel(Canvas c,Paint p,List<RectF> existing,String text,float x,float y,boolean dark){
        p.setTextSize(17);
        float half=p.measureText(text)*.5f;
        RectF bounds=new RectF(x-half-5,y-18,x+half+5,y+5);
        if(bounds.left<0||bounds.top<0||bounds.right>SIZE||bounds.bottom>SIZE)return;
        for(RectF other:existing)if(RectF.intersects(bounds,other))return;
        existing.add(bounds);
        p.setTextAlign(Paint.Align.CENTER);
        int color=p.getColor();
        p.setColor(dark?DARK[0]:LIGHT[0]);
        p.setStrokeWidth(3.5f);
        p.setStyle(Paint.Style.STROKE);
        c.drawText(text,x,y,p);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        c.drawText(text,x,y,p);
    }
}
