package app.ridge;

import java.util.*;
import org.json.*;
import static app.ridge.Track.*;

/** Reverse place lookup and constrained context for AI naming of private segments. */
final class SegmentNaming {
    static final int MAX_NAME=10,BATCH=10;
    private static long lastPhoton=0,lastNominatim=0;

    private SegmentNaming(){}

    /** Stable local signature; a generated name is only reused for the same segment data. */
    static String signature(RouteMemory.Segment s){
        long h=1125899906842597L;
        h=31*h+s.id.hashCode();h=31*h+s.sport;
        h=31*h+Double.doubleToLongBits(s.meters);h=31*h+s.ascent;
        List<RouteMemory.Geo> key=keyPoints(s.points);
        for(RouteMemory.Geo g:key){
            h=31*h+Double.doubleToLongBits(Math.round(g.lat*100000));
            h=31*h+Double.doubleToLongBits(Math.round(g.lon*100000));
        }
        return Long.toHexString(h);
    }

    static String clip(String text,int max){
        if(text==null)return "";
        String s=text.trim();
        if(s.codePointCount(0,s.length())<=max)return s;
        return s.substring(0,s.offsetByCodePoints(0,max)).trim();
    }

    /** Sanitize one model-proposed name. Never returns more than ten code points. */
    static String clean(String raw){
        if(raw==null)return "";
        String s=raw.trim();
        int line=s.indexOf('\n');if(line>=0)s=s.substring(0,line).trim();
        s=s.replaceAll("^[\\s\\-*•]+","");
        s=s.replaceAll("^\\d+\\s*[.、:：)）\\-]\\s*","");
        s=s.replaceAll("^[\\[【(（]?\\d+[\\]】)）]\\s*","");
        s=s.replaceAll("(?i)^(名称|路段名称|路线名称|name)\\s*[:：]\\s*","");
        s=s.replaceAll("[（(【\\[].*?[）)】\\]]","");
        s=s.replaceAll("^[\"'“”‘’「」『』]+|[\"'“”‘’「」『』]+$","");
        s=s.replaceAll("[^\\p{L}\\p{N}]","");
        for(String suffix:new String[]{"骑行路线","跑步路线","徒步路线","步行路线","路线","路段"}){
            while(s.endsWith(suffix)&&s.codePointCount(0,s.length())>suffix.codePointCount(0,suffix.length())+1)
                s=s.substring(0,s.length()-suffix.length());
        }
        if(s.codePointCount(0,s.length())>MAX_NAME)s=s.substring(0,s.offsetByCodePoints(0,MAX_NAME));
        return s.trim();
    }

    static ArrayList<String> names(String raw,int expected){
        ArrayList<String> result=new ArrayList<>();
        if(raw==null)return result;
        for(String line:raw.split("\\r?\\n")){
            String name=clean(line);
            if(!name.isEmpty())result.add(name);
            if(result.size()>=expected)break;
        }
        return result;
    }

    static ArrayList<RouteMemory.Geo> keyPoints(List<RouteMemory.Geo> points){
        ArrayList<RouteMemory.Geo> result=new ArrayList<>();
        if(points==null||points.isEmpty())return result;
        int n=points.size();
        if(n==1){result.add(points.get(0));return result;}
        double[] cum=new double[n];
        for(int i=1;i<n;i++)cum[i]=cum[i-1]+RouteMemory.haversine(points.get(i-1),points.get(i));
        double total=cum[n-1];
        for(int k=0;k<5;k++){
            double target=total*k/4.;
            int at=0;
            while(at+1<n&&cum[at+1]<target)at++;
            result.add(points.get(at));
        }
        return result;
    }

    static String routeContext(RouteMemory.Segment s,Track full,String places){
        StringBuilder out=new StringBuilder();
        out.append("运动 ").append(SPORTS[s.sport]);
        out.append(" 距离米 ").append(Math.round(s.meters));
        out.append(" 爬升米 ").append(s.ascent);
        double start=Float.isFinite(s.startAlt)?s.startAlt
                :full!=null?RouteMemory.altitudeAt(full,s.repFrom):Double.NaN;
        double end=Float.isFinite(s.endAlt)?s.endAlt
                :full!=null?RouteMemory.altitudeAt(full,s.repTo):Double.NaN;
        if(Double.isFinite(start)&&Double.isFinite(end)){
            out.append(" 起点海拔米 ").append(Math.round(start)).append(" 终点海拔米 ").append(Math.round(end));
            double diff=end-start;
            out.append(diff>25?" 趋势 起低终高":diff<-25?" 趋势 起高终低":" 趋势 起终点接近");
        }
        out.append("\n关键GPS ");
        boolean first=true;
        for(RouteMemory.Geo g:keyPoints(s.points)){
            if(!first)out.append(" → ");
            first=false;
            out.append(String.format(Locale.ROOT,"%.5f,%.5f",g.lat,g.lon));
        }
        out.append("\n附近地名 ").append(places==null||places.isEmpty()?"（无）":places);
        return out.toString();
    }

    static final class Location {
        final String city,places;
        Location(String city,String places){this.city=city;this.places=places==null?"":places;}
    }

    static Location location(double lat,double lon){
        try{
            Location value=photonLocation(lat,lon);
            if(!value.city.isEmpty()||!value.places.isEmpty())return value;
        }catch(Exception ignored){}
        try{
            Location value=nominatimLocation(lat,lon);
            if(!value.city.isEmpty()||!value.places.isEmpty())return value;
        }catch(Exception ignored){}
        try{return bigDataLocation(lat,lon);}catch(Exception ignored){return new Location("","");}
    }

    static String places(double lat,double lon){return location(lat,lon).places;}

    static String normalizeCity(String raw){
        String s=raw==null?"":raw.trim();
        if(s.endsWith("市")&&s.length()>2)s=s.substring(0,s.length()-1);
        return s;
    }

    private static String firstNonEmpty(JSONObject o,String...keys){
        if(o==null)return "";
        for(String key:keys){
            String v=o.optString(key,"").trim();
            if(!v.isEmpty())return v;
        }
        return "";
    }

    private static Location photonLocation(double lat,double lon)throws Exception{
        synchronized(SegmentNaming.class){
            long wait=lastPhoton+120-System.currentTimeMillis();
            if(wait>0)Thread.sleep(wait);
            lastPhoton=System.currentTimeMillis();
        }
        JSONObject response=Daily.fetch(String.format(Locale.ROOT,
                "https://photon.komoot.io/reverse?lat=%.5f&lon=%.5f&limit=8&radius=2",lat,lon));
        return parsePhotonLocation(response);
    }

    private static Location nominatimLocation(double lat,double lon)throws Exception{
        synchronized(SegmentNaming.class){
            long wait=lastNominatim+1100-System.currentTimeMillis();
            if(wait>0)Thread.sleep(wait);
            lastNominatim=System.currentTimeMillis();
        }
        JSONObject response=Daily.fetch(String.format(Locale.ROOT,
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.5f&lon=%.5f&zoom=15&addressdetails=1&accept-language=zh-CN",lat,lon));
        return parseNominatimLocation(response);
    }

    private static Location bigDataLocation(double lat,double lon)throws Exception{
        JSONObject response=Daily.fetch(String.format(Locale.ROOT,
                "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=%.5f&longitude=%.5f&localityLanguage=zh",lat,lon));
        String city=firstNonEmpty(response,"city","locality","principalSubdivision");
        city=normalizeCity(city);
        return new Location(city,city.isEmpty()?"":city+"（城市）");
    }

    static Location parsePhotonLocation(JSONObject response){
        LinkedHashSet<String> names=new LinkedHashSet<>();
        String city="",town="",county="",district="",state="";
        JSONArray features=response.optJSONArray("features");
        if(features==null)return new Location("","");
        for(int i=0;i<features.length()&&names.size()<8;i++){
            JSONObject feature=features.optJSONObject(i);
            JSONObject p=feature==null?null:feature.optJSONObject("properties");
            if(p==null)continue;
            if(city.isEmpty())city=p.optString("city","").trim();
            if(town.isEmpty())town=p.optString("town","").trim();
            if(county.isEmpty())county=p.optString("county","").trim();
            if(district.isEmpty())district=p.optString("district","").trim();
            if(state.isEmpty())state=p.optString("state","").trim();
            String name=p.optString("name","").trim();
            String street=p.optString("street","").trim();
            String type=typeLabel(p.optString("osm_value",p.optString("type","")));
            if(!name.isEmpty())names.add(name+(type.isEmpty()?"":"（"+type+"）"));
            if(!street.isEmpty()&&!street.equals(name)&&names.size()<8)names.add(street+"（道路）");
        }
        String cityValue=normalizeCity(!city.isEmpty()?city:!town.isEmpty()?town:!county.isEmpty()?county:!district.isEmpty()?district:state);
        String places=String.join("；",names);
        if(places.isEmpty()&&!cityValue.isEmpty())places=cityValue+"（城市）";
        return new Location(cityValue,places);
    }

    static String parsePhoton(JSONObject response){return parsePhotonLocation(response).places;}

    static Location parseNominatimLocation(JSONObject response){
        LinkedHashSet<String> names=new LinkedHashSet<>();
        String name=response.optString("name","").trim();
        if(!name.isEmpty())names.add(name+(typeLabel(response.optString("type","")).isEmpty()?"":"（"+typeLabel(response.optString("type",""))+"）"));
        JSONObject address=response.optJSONObject("address");
        String city="";
        if(address!=null){
            addPlace(names,address,"road","道路");
            addPlace(names,address,"neighbourhood","片区");
            addPlace(names,address,"suburb","片区");
            addPlace(names,address,"village","片区");
            addPlace(names,address,"town","片区");
            addPlace(names,address,"city","城市");
            addPlace(names,address,"tourism","景点");
            addPlace(names,address,"park","公园");
            city=firstNonEmpty(address,"city","town","village","county","state","region");
        }
        return new Location(normalizeCity(city),String.join("；",names));
    }

    static String parseNominatim(JSONObject response){return parseNominatimLocation(response).places;}

    private static void addPlace(Set<String> names,JSONObject value,String key,String label){
        String s=value.optString(key,"").trim();
        if(!s.isEmpty())names.add(s+(label.isEmpty()?"":"（"+label+"）"));
    }

    private static String typeLabel(String value){
        String s=value.toLowerCase(Locale.ROOT);
        if(s.matches("street|residential|primary|secondary|tertiary|motorway|trunk|path|cycleway|footway|pedestrian|road|unclassified|living_street|service"))return "道路";
        if(s.equals("park")||s.equals("garden"))return "公园";
        if(s.matches("water|lake|river|reservoir|waterway"))return "水域";
        if(s.matches("peak|ridge|mountain|hill"))return "山地";
        if(s.matches("attraction|viewpoint|tourism"))return "景点";
        if(s.matches("city|town|village|suburb|neighbourhood|district|county"))return "片区";
        return "";
    }
}
