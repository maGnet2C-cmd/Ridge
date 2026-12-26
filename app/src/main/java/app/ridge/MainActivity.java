package app.ridge;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import androidx.core.graphics.Insets;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import static app.ridge.Track.*;
import static android.view.ViewGroup.LayoutParams.*;

public class MainActivity extends AppCompatActivity {
    static final ExecutorService CITY_WORKERS=Executors.newFixedThreadPool(6);
    static final int M=MATCH_PARENT,W=WRAP_CONTENT;
    static final int IMPORT=10,BACKUP=11,EXPORT=12;
    static final String[] TABS={"首页","运动","热力图","统计","我的"};
    static final int[] ICONS={R.drawable.ic_home,R.drawable.ic_activity,R.drawable.ic_map,R.drawable.ic_chart,R.drawable.ic_person};
    static final int[] SPORTS_ICONS={R.drawable.ic_activity,R.drawable.ic_run,R.drawable.ic_bike,R.drawable.ic_walk,R.drawable.ic_peak,R.drawable.ic_activity};
    static final String[] PERIODS={"全部时间","近 30 天","今年","去年","自定义日期"};
    int DARK=0xff0a493f,LIME=0xffd1fb91,MINT=0xff9ce6cf,WHITE=Color.WHITE;
    int bg,card,ink,sub,primary,muted,secondary,onSecondary;
    LinearLayout root,body;
    FrameLayout stage,container;
    View bottomInset;
    LinearLayout mapHeader,mapLegend;
    View mapZoom;
    BottomNavigationView nav;
    TextView progress;
    SharedPreferences prefs;
    Store store;
    ArrayList<Track> all=new ArrayList<>(),examples;
    int tab,sport,period,year=LocalDate.now().getYear(),limit=24,scrollY;
    LocalDate from,to;
    boolean demo,busy,loaded;
    volatile boolean stop;
    Track detail;
    TrailView map,routePreview;
    FrameLayout expandedRoute,routeControls;
    LinearLayout routeHeader;
    Bundle restoreDetail;
    ScrollView scroll;
    boolean segmentsPage,segmentsShowHidden,segmentsLoading;
    String segmentsError;
    int segmentSport,segmentGeneration,segmentTimesGeneration,segmentNamingGeneration,segmentNamingDone,segmentNamingTotal;
    boolean segmentNamingRunning,segmentNamingFailed,segmentCityRunning,segmentCityFailed;
    String segmentNamingError,segmentCityError,segmentCityFilter;
    int segmentCityGeneration;
    RouteMemory.Segment selectedSegment,detailReturnSegment;
    Track segmentMapTrack;
    int segmentReturnScroll;
    ArrayList<RouteMemory.Segment> segmentCache;
    String segmentCacheKey;
    ArrayList<RouteMemory.Route> routeCache;
    String routeCacheKey;
    final Object routeLock=new Object();
    Track timeFor;
    List<RouteMemory.Match> timeMatches;
    int timeGeneration;
    boolean comparePage,compareLoading;
    Track compareCurrent,compareOther;
    RouteMemory.Compare comparison;
    String compareError,compareAiFingerprint,compareAiText,compareAiError;
    boolean compareAiLoading;
    int compareGeneration,compareBackScroll,compareAiGeneration;
    int d(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    static final String[] schemes={"跟随系统壁纸","松林绿","海湾蓝","紫藤","玫瑰","琥珀","岩石灰"};
    int themeIndex;
    int tone(int attr){
        android.util.TypedValue v=new android.util.TypedValue();
        if(!getTheme().resolveAttribute(attr,v,true))return getColor(R.color.primary);
        return v.resourceId==0?v.data:getColor(v.resourceId);
    }
    int mix(int first,int last,float amount){return androidx.core.graphics.ColorUtils.blendARGB(first,last,amount);}
    @Override protected void onCreate(Bundle b){
        prefs=Sync.prefs(this);
        Sync.cancelLegacy(this);
        if(prefs.contains("mb"))prefs.edit().remove("mb").apply();
        if(!prefs.contains("mapMode")){
            int oldBase=prefs.getInt("base",0);
            int initial=Tiles.FOLLOW_SYSTEM;
            if(oldBase==0&&prefs.contains("online")&&!prefs.getBoolean("online",false))initial=0;
            else if(oldBase==2||oldBase==3)initial=oldBase;
            else if(oldBase==8||oldBase==9)initial=prefs.getBoolean("simpleMaps",false)&&oldBase==8?8:2;
            prefs.edit().putInt("mapMode",initial).apply();
        }
        themeIndex=prefs.getInt("scheme",0);
        boolean auto=themeIndex==0&&android.os.Build.VERSION.SDK_INT>=31;
        int[] themes={R.style.Scheme0,R.style.Scheme0,R.style.Scheme1,R.style.Scheme2,R.style.Scheme3,R.style.Scheme4,R.style.Scheme5};
        setTheme(auto?com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight_NoActionBar:themes[themeIndex]);
        super.onCreate(b);store=Store.get(this);
        card=tone(com.google.android.material.R.attr.colorSurface);
        ink=tone(com.google.android.material.R.attr.colorOnSurface);
        sub=tone(com.google.android.material.R.attr.colorOnSurfaceVariant);
        primary=tone(androidx.appcompat.R.attr.colorPrimary);
        secondary=tone(com.google.android.material.R.attr.colorPrimaryContainer);
        onSecondary=tone(com.google.android.material.R.attr.colorOnPrimaryContainer);
        boolean night=systemDark();
        bg=mix(night?0xff0d0f11:0xffffffff,primary,night?.038f:.046f);
        muted=mix(card,primary,.115f);
        DARK=mix(0xff040913,primary,night?.30f:.66f);
        MINT=mix(primary,Color.WHITE,.64f);
        LIME=auto?tone(com.google.android.material.R.attr.colorTertiaryContainer):mix(primary,Color.WHITE,.83f);
        if(night&&auto)LIME=tone(com.google.android.material.R.attr.colorOnTertiaryContainer);
        getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(0);getWindow().setNavigationBarColor(0);
        boolean light=androidx.core.graphics.ColorUtils.calculateLuminance(bg)>.5;
        WindowInsetsControllerCompat wc=WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        wc.setAppearanceLightStatusBars(light);wc.setAppearanceLightNavigationBars(light);
        stage=new FrameLayout(this){
            @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
                super.onLayout(changed,left,top,right,bottom);
                positionMapControls();
                positionExpandedRoute();
            }
        };
        root=col();root.setBackgroundColor(bg);
        bottomInset=new View(this);
        bottomInset.setBackgroundColor(bg);
        stage.addView(bottomInset,new FrameLayout.LayoutParams(M,0,Gravity.BOTTOM));
        stage.addView(root,new FrameLayout.LayoutParams(M,M));
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,i)->{
            Insets s=i.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(s.left,s.top,s.right,s.bottom);
            if(bottomInset.getLayoutParams().height!=s.bottom)
                bottomInset.setLayoutParams(new FrameLayout.LayoutParams(M,s.bottom,Gravity.BOTTOM));
            return WindowInsetsCompat.CONSUMED;
        });
        progress=txt("",13,onSecondary,true);progress.setBackgroundColor(secondary);pad(progress,20,10);progress.setVisibility(View.GONE);root.addView(progress,lp(M,W));
        container=new FrameLayout(this);root.addView(container,new LinearLayout.LayoutParams(M,0,1));
        nav=new BottomNavigationView(this);nav.setBackgroundColor(mix(card,primary,.11f));nav.setElevation(0);
        nav.setLabelVisibilityMode(1);nav.setItemHorizontalTranslationEnabled(false);
        for(int i=0;i<5;i++)nav.getMenu().add(0,i+1,i,TABS[i]).setIcon(ICONS[i]);
        root.addView(nav,lp(M,W));setContentView(stage);
        if(b!=null){restoreDetail=b.getBundle("detail");tab=b.getInt("tab");demo=b.getBoolean("demo");sport=b.getInt("sport");period=b.getInt("period");year=b.getInt("year",year);
            from=b.containsKey("from")?LocalDate.ofEpochDay(b.getLong("from")):null;to=b.containsKey("to")?LocalDate.ofEpochDay(b.getLong("to")):null;}
        nav.setSelectedItemId(tab+1);
        nav.setOnItemSelectedListener(item->{tab=item.getItemId()-1;limit=24;detail=null;detailReturnSegment=null;segmentsPage=false;selectedSegment=null;comparePage=false;show();return true;});
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){
                if(expandedRoute!=null){closeExpandedRoute();return;}
                if(comparePage){closeCompare();return;}
                if(detailReturnSegment!=null){
                    detail=null;selectedSegment=detailReturnSegment;detailReturnSegment=null;segmentsPage=true;show();
                    if(scroll!=null)scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,segmentReturnScroll);});
                    return;
                }
                if(selectedSegment!=null){selectedSegment=null;show();return;}
                if(segmentsPage){segmentsPage=false;segmentsShowHidden=false;show();return;}
                if(detail!=null){detail=null;show();if(scroll!=null)scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,scrollY);});}
                else if(tab!=0)go(0);
                else finish();
            }
        });
        reload();
        autoSyncOnLaunch(b!=null);
    }
    @Override public void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        b.putInt("tab",tab);b.putBoolean("demo",demo);b.putInt("sport",sport);b.putInt("period",period);b.putInt("year",year);
        if(from!=null)b.putLong("from",from.toEpochDay());
        if(to!=null)b.putLong("to",to.toEpochDay());
        if(detail!=null){
            Bundle state=new Bundle();
            state.putString("id",detail.id);
            state.putInt("listScroll",scrollY);
            state.putInt("scroll",scroll==null?0:scroll.getScrollY());
            state.putBoolean("expanded",expandedRoute!=null);
            TrailView preview=expandedRoute==null?map:routePreview;
            if(preview!=null&&preview.camera()!=null)state.putBundle("camera",preview.camera().save());
            if(expandedRoute!=null&&map.camera()!=null)state.putBundle("expandedCamera",map.camera().save());
            b.putBundle("detail",state);
        }
    }
    @Override protected void onResume(){super.onResume();root.removeCallbacks(planClock);root.post(planClock);}
    void autoSyncOnLaunch(boolean restored){
        if(restored||demo||!Sync.launchAutoOn(this)||!prefs.contains("key"))return;
        task("正在自动增量同步",()->Sync.runSync(this,1,this::report),true);
    }
    void reload(){
        Bundle saved=restoreDetail;
        restoreDetail=null;
        boolean useDemo=demo;
        Sync.io.execute(()->{
            ArrayList<Track> data=store.list();
            Track restored=saved==null?null:readDetail(saved.getString("id"),useDemo?Track.examples():data);
            runOnUiThread(()->{
                if(isDestroyed())return;
                all=data;loaded=true;
                invalidateRoutes();
                if(restored!=null)detail=restored;
                show();
                if(restored!=null){
                    scrollY=saved.getInt("listScroll");
                    if(map!=null)map.initialCamera=TrailView.Camera.restore(saved.getBundle("camera"));
                    if(scroll!=null)scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,saved.getInt("scroll"));});
                    if(map!=null&&saved.getBoolean("expanded")){
                        openExpandedRoute(TrailView.Camera.restore(saved.getBundle("expandedCamera")));
                    }
                }
            });
        });
    }
    private Track readDetail(String id,List<Track> activities){
        for(Track track:activities){
            if(!track.id.equals(id))continue;
            try {return store.detail(track);}
            catch(Exception ignored){return null;}
        }
        return null;
    }
    void go(int i){
        if(i!=tab){segmentsPage=false;selectedSegment=null;detailReturnSegment=null;comparePage=false;}
        if(i==tab){detail=null;show();}else nav.setSelectedItemId(i+1);
    }
    void toast(String s){Snackbar.make(root,s,Snackbar.LENGTH_LONG).setAnchorView(nav).show();}
    LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    void flex(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(0,W,1));}
    void pad(View v,int x,int y){v.setPadding(d(x),d(y),d(x),d(y));}
    GradientDrawable round(int color,int r){GradientDrawable g=new GradientDrawable();g.setCornerRadius(d(r));g.setColor(color);return g;}
    void clip(View v,int color,int r){v.setBackground(round(color,r));v.setClipToOutline(true);}
    TextView txt(String s,int size,int color,boolean strong){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);
        if(strong)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setLineSpacing(d(2),1);return t;
    }
    TextView label(String s,int size){return txt(s,size,ink,true);}
    void space(LinearLayout l,int h){l.addView(new Space(this),lp(d(h),d(h)));}
    void add(View v,int top){
        LinearLayout.LayoutParams p=lp(M,W);p.topMargin=d(top);
        // Keep the luminous rim on the same grid as the other cards.
        if(v.getBackground() instanceof Aura)p.leftMargin=p.rightMargin=-d(5);
        body.addView(v,p);
    }
    LinearLayout box(int color){LinearLayout l=col();clip(l,color,24);pad(l,18,18);return l;}
    MaterialButton btn(String s,int icon,Runnable run,boolean tonal){
        MaterialButton b=new MaterialButton(this);
        if(tonal){b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(secondary));b.setTextColor(onSecondary);b.setIconTint(android.content.res.ColorStateList.valueOf(onSecondary));}
        b.setText(s);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(d(50));b.setMinimumHeight(d(50));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setCornerRadius(d(26));b.setPadding(d(15),0,d(15),0);
        if(icon!=0){b.setIconResource(icon);b.setIconSize(d(19));b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);}
        b.setOnClickListener(v->run.run());return b;
    }
    ImageButton icon(int res,String desc,Runnable run,int color,int fill){
        ImageButton b=new ImageButton(this);b.setImageResource(res);b.setContentDescription(desc);b.setColorFilter(color);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x3056ad90),round(fill,24),round(WHITE,24)));
        b.setOnClickListener(v->run.run());b.setLayoutParams(lp(d(46),d(46)));return b;
    }
    LinearLayout titleRow(String title,int action,String desc,Runnable r){
        LinearLayout h=row();TextView mainTitle=label(title,28);mainTitle.setSingleLine();mainTitle.setAutoSizeTextTypeUniformWithConfiguration(17,28,1,2);h.addView(mainTitle,new LinearLayout.LayoutParams(0,d(44),1));
        if(demo){TextView tag=txt("示例 · 退出",12,onSecondary,true);clip(tag,secondary,20);pad(tag,12,9);tag.setOnClickListener(v->{demo=false;detail=null;show();});h.addView(tag);space(h,8);}
        if(action!=0)h.addView(icon(action,desc,r,primary,muted));
        return h;
    }
    void top(String title,int action,String desc,Runnable r){
        add(titleRow(title,action,desc,r),0);
    }
    void heading(String title,String link,Runnable click){
        LinearLayout r=row();flex(r,label(title,19));
        if(link!=null){TextView b=txt(link+"  ›",14,primary,true);pad(b,3,10);b.setOnClickListener(v->click.run());r.addView(b);}
        add(r,16);
    }
    void metrics(LinearLayout l,boolean dark,String...pairs){
        LinearLayout row=row();int i=0;
        while(i<pairs.length){
            LinearLayout col=col();TextView t=txt(pairs[i++],17,dark?WHITE:ink,true);t.setSingleLine(true);t.setAutoSizeTextTypeUniformWithConfiguration(11,18,1,2);
            col.addView(t,lp(M,d(26)));col.addView(txt(pairs[i++],12,dark?MINT:sub,false));flex(row,col);
        }l.addView(row,lp(M,W));
    }
    void show(){
        if(!loaded)return;
        if(expandedRoute!=null)closeExpandedRoute();
        segmentMapTrack=null;
        if(map!=null&&map.getParent()==stage)stage.removeView(map);
        container.removeAllViews();map=null;scroll=null;mapHeader=null;mapLegend=null;mapZoom=null;
        boolean subpage=comparePage||selectedSegment!=null||segmentsPage;
        boolean fullscreen=tab==2&&detail==null&&!subpage;
        root.setBackgroundColor(fullscreen?Color.TRANSPARENT:bg);
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),stage);
        boolean lightBars=!fullscreen&&androidx.core.graphics.ColorUtils.calculateLuminance(bg)>.5;
        bars.setAppearanceLightStatusBars(lightBars);
        bars.setAppearanceLightNavigationBars(androidx.core.graphics.ColorUtils.calculateLuminance(bg)>.5);
        nav.setVisibility(detail==null&&!subpage?View.VISIBLE:View.GONE);
        nav.setBackgroundColor(mix(card,primary,.11f));
        nav.setLayoutParams(lp(M,W));
        if(demo&&examples==null)examples=Track.examples();
        ArrayList<Track> list=demo?examples:all;
        if(fullscreen){heatmap(list);return;}
        body=col();body.setClipToPadding(false);body.setPadding(d(18),d(14),d(18),d(18));
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body,new ScrollView.LayoutParams(M,W));container.addView(scroll);
        if(comparePage){compareScreen();return;}
        if(selectedSegment!=null){segmentDetail();return;}
        if(segmentsPage){segments();return;}
        if(detail!=null){details();return;}
        if(tab==4){settings();return;}
        if(list.isEmpty()){welcome();return;}
        switch(tab){case 0:home(list);break;case 1:activities(list);break;case 3:statistics(list);break;}
    }
    void welcome(){
        top(tab==0?"迹野":TABS[tab],R.drawable.ic_upload,"导入运动",this::pick);
        if(examples==null)examples=Track.examples();
        LinearLayout hero=box(TrailView.NIGHT);
        LinearLayout h=row();flex(h,txt("个人热力图",21,WHITE,true));h.addView(txt("示例轨迹",12,MINT,true));hero.addView(h);
        hero.addView(new TrailView(this,examples,false,true,0,0),lp(M,d(224)));
        hero.addView(legend(0));add(hero,18);
        add(label("看看你走过的路",24),24);
        add(txt("连接 Garmin Connect，或从手机导入 FIT、GPX 和 ZIP 文件。运动记录保存在这台设备上。",15,sub,false),10);
        add(btn("连接佳明",R.drawable.ic_sync,this::connect,false),22);
        add(btn("从文件导入",R.drawable.ic_upload,this::pick,true),5);
        TextView tryIt=txt("先用示例数据体验  →",15,primary,true);tryIt.setGravity(Gravity.CENTER);pad(tryIt,4,15);
        View.OnClickListener open=v->{demo=true;go(2);};hero.setOnClickListener(open);tryIt.setOnClickListener(open);add(tryIt,4);
    }
    private TextView currentPlan;
    private LocalDate planDay;
    private long planChecked;
    private final Runnable planClock=new Runnable(){
        public void run(){
            if(loaded&&!busy&&!demo&&detail==null&&tab==0&&currentPlan!=null&&currentPlan.isAttachedToWindow()
                &&(!LocalDate.now().equals(planDay)||System.currentTimeMillis()-planChecked>=Daily.THREE_HOURS))reload();
            root.postDelayed(this,60000);
        }
    };
    @Override protected void onPause(){
        root.removeCallbacks(planClock);super.onPause();
    }
    LinearLayout aiBox(){
        LinearLayout l=col();
        l.setBackground(new Aura(card,getResources().getDisplayMetrics().density,systemDark()));
        pad(l,23,20);
        return l;
    }
    void confirmRegenerate(String title,String message,Runnable action){
        new MaterialAlertDialogBuilder(this).setTitle("重新生成"+title+"？").setMessage(message)
            .setNegativeButton("取消",null).setPositiveButton("重新生成",(dialog,which)->action.run()).show();
    }
    void dailyCard(ArrayList<Track> list,LocalDate now){
        LinearLayout panel=aiBox(),header=row();
        flex(header,label("今日运动建议",18));
        ProgressBar spinner=new ProgressBar(this);header.addView(spinner,lp(d(20),d(20)));
        panel.addView(header);space(panel,9);
        TextView advice=txt("正在整理近 30 天运动…",15,ink,false);advice.setLineSpacing(d(3),1);
        panel.addView(advice);space(panel,9);
        TextView meta=txt("近 30 天",12,sub,false);panel.addView(meta);add(panel,14);
        currentPlan=advice;planDay=now;planChecked=System.currentTimeMillis();
        if(demo){
            spinner.setVisibility(View.GONE);
            advice.setText("今天可轻松步行 20 分钟，用能自然交谈的节奏活动。疲劳时优先休息。");
            meta.setText("示例建议 · 未使用真实天气");return;
        }
        SharedPreferences p=Daily.prefs(this);
        Context app=getApplicationContext();
        class PlanDisplay{
            void load(boolean manual){
                if(currentPlan!=advice||!panel.isEnabled())return;
                panel.setEnabled(false);spinner.setVisibility(View.VISIBLE);
                LocalDate date=LocalDate.now();
                java.util.concurrent.CompletableFuture.supplyAsync(()->{
                    try{return Daily.plan(app,new Daily.History(list,date),date,manual);}
                    catch(Exception error){return null;}
                },Daily.queue).thenAccept(result->runOnUiThread(()->{
                    if(isDestroyed()||currentPlan!=advice)return;
                    panel.setEnabled(true);spinner.setVisibility(View.GONE);
                    if(result==null){
                        if(manual)toast("更新失败，已保留原建议");
                        else advice.setText("暂时无法生成建议，点击卡片可重试。");
                        return;
                    }
                    boolean same=result.text.contentEquals(advice.getText());
                    advice.setText(result.text);
                    meta.setText(result.caption+(p.contains("area")?" · Open-Meteo":""));
                    if(manual&&panel.isShown())toast(same?"已重新评估，建议不变":"今日建议已更新");
                }));
            }
        }
        PlanDisplay display=new PlanDisplay();
        panel.setOnClickListener(v->confirmRegenerate("今日运动建议",
            "将根据近 30 天运动和可用天气重新评估。"+(p.getBoolean("ai",false)?"调用 AI 时可能产生费用。":"本次由本机生成。"),()->display.load(true)));
        display.load(false);
    }
    void cityDialog(){
        if(busy)return;
        SharedPreferences p=Daily.prefs(this);
        LinearLayout content=col();pad(content,24,8);
        EditText input=new EditText(this);input.setSingleLine();input.setHint("城市名，例如深圳");input.setTextSize(16);
        input.setText(p.getString("city",""));input.selectAll();content.addView(input,lp(M,W));space(content,8);
        content.addView(txt("向 Open-Meteo 查询城市和今日天气，无需手机定位。出行时请更换城市。",14,sub,false));
        TextView status=txt("",14,primary,false);content.addView(status);
        MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(this).setTitle("天气城市").setView(content)
            .setPositiveButton("搜索",null).setNegativeButton("取消",null);
        if(p.contains("area"))builder.setNeutralButton("清除城市",(a,b)->{p.edit().clear().apply();show();});
        androidx.appcompat.app.AlertDialog dialog=builder.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String query=input.getText().toString().trim();
            if(query.length()<2||query.length()>64){input.setError("请输入 2 至 64 个字符");return;}
            v.setEnabled(false);input.setEnabled(false);status.setText("正在搜索…");
            Coach.workers.execute(()->{
                ArrayList<String> labels=new ArrayList<>(),names=new ArrayList<>(),coords=new ArrayList<>();
                boolean failed=false;
                try{
                    org.json.JSONArray results=Daily.cities(query);
                    for(int i=0;i<results.length();i++){
                        org.json.JSONObject item=results.getJSONObject(i);
                        String name=item.getString("name"),area=Daily.coords(item);
                        labels.add(name+" · "+item.optString("admin1","")+" "+item.optString("country",""));
                        names.add(name);coords.add(area);
                    }
                }catch(Exception e){failed=true;}
                String error=failed?"搜索失败，请检查网络":"未找到城市，可尝试拼音或英文";
                runOnUiThread(()->{
                    if(isDestroyed()||!dialog.isShowing())return;
                    v.setEnabled(true);input.setEnabled(true);
                    if(labels.isEmpty()){status.setText(error);return;}
                    status.setText("");dialog.dismiss();
                    choose("确认天气城市",labels.toArray(new String[0]),-1,i->{
                        p.edit().putString("city",names.get(i)).putString("area",coords.get(i)).remove("wxKey").apply();
                        show();
                    });
                });
            });
        });
    }
    void dailySettings(){
        SharedPreferences p=Daily.prefs(this);
        LinearLayout l=aiBox();l.addView(label("今日运动建议",18));space(l,7);
        l.addView(txt("结合近 30 天运动、今日天气与佳明能力生成可执行的今日计划。",14,sub,false));space(l,8);
        l.addView(btn(p.contains("area")?"天气城市 · "+p.getString("city",""):"设置天气城市",0,this::cityDialog,true),lp(M,W));
        TextView attribution=txt("天气来源 · Open-Meteo  ↗",13,primary,true);
        pad(attribution,0,8);attribution.setOnClickListener(v->link("https://open-meteo.com/"));l.addView(attribution);
        boolean enabled=Coach.prefs(this).contains("key");
        MaterialSwitch sw=new MaterialSwitch(this);sw.setTextColor(ink);sw.setText("由 AI 生成今日计划");
        sw.setChecked(enabled&&p.getBoolean("ai",false));sw.setEnabled(enabled);
        sw.setOnCheckedChangeListener((button,on)->p.edit().putBoolean("ai",on).apply());
        l.addView(sw,lp(M,W));
        l.addView(txt((enabled?"":"请先在上方配置 AI 服务。")+"开启后由 AI 生成计划，仅发送训练、天气和能力汇总（不含城市与轨迹），可能产生费用。",13,sub,false));
        add(l,14);
    }
    void home(ArrayList<Track> list){
        top("迹野",R.drawable.ic_plus,"添加运动",this::pick);
        LocalDate now=LocalDate.now(),monday=now.minusDays(now.getDayOfWeek().getValue()-1);
        float[] days=new float[7];int n=0,secs=0,climb=0;double meters=0;
        for(Track t:list)if(!t.date().isBefore(monday)&&!t.date().isAfter(now)){
            n++;secs+=t.secs;climb+=t.ascent;meters+=t.meters;days[t.date().getDayOfWeek().getValue()-1]+=t.meters;
        }
        LinearLayout hero=box(DARK);
        LinearLayout h=row();flex(h,txt("本周距离",15,MINT,true));h.addView(txt(fmt("%d.%02d — %d.%02d",monday.getMonthValue(),monday.getDayOfMonth(),now.getMonthValue(),now.getDayOfMonth()),13,MINT,false));
        hero.addView(h);space(hero,6);LinearLayout big=row();big.addView(txt(fmt("%.2f",meters/1000),43,WHITE,true));big.addView(txt("  km",20,LIME,true));hero.addView(big);
        space(hero,15);hero.addView(new Charts(this,days,"一 二 三 四 五 六 日".split(" "),mix(primary,WHITE,.47f),now.getDayOfWeek().getValue()-1),lp(M,d(92)));
        space(hero,17);metrics(hero,true,n+" 次","运动",duration(secs),"总时长",climb+" m","爬升");add(hero,15);
        hero.setOnClickListener(v->go(3));
        dailyCard(list,now);
        heading("最近运动","查看全部",()->go(1));
        for(int i=0;i<Math.min(5,list.size());i++)entry(list.get(i));
    }
    boolean systemDark(){
        int mode=getResources().getConfiguration().uiMode;
        return (mode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
    int mapMode(){return prefs.getInt("mapMode",Tiles.FOLLOW_SYSTEM);}
    int resolvedBase(){
        int choice=mapMode();
        return Tiles.valid(choice)?choice:Tiles.systemBase(systemDark());
    }
    int thumbnailBackground(){return systemDark()?TrailView.NIGHT:muted;}
    TrailView trackThumbnail(Track track){
        TrailView preview=new TrailView(this,Collections.singletonList(track),false,false,0,0);
        if(!systemDark())preview.setThumbnailColors(thumbnailBackground(),primary);
        return preview;
    }
    void entry(Track t){
        LinearLayout l=row();clip(l,card,21);pad(l,12,12);
        FrameLayout frame=new FrameLayout(this);
        clip(frame,thumbnailBackground(),15);
        if(t.count>1)frame.addView(trackThumbnail(t));
        else {
            ImageButton sportIcon=icon(SPORTS_ICONS[t.sport],SPORTS[t.sport],()->open(t),systemDark()?LIME:primary,thumbnailBackground());
            frame.addView(sportIcon,new FrameLayout.LayoutParams(d(46),d(46),Gravity.CENTER));
        }
        l.addView(frame,lp(d(85),d(85)));space(l,13);LinearLayout text=col();
        TextView name=label(t.name,16);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(name);
        space(text,5);text.addView(txt(SPORTS[t.sport]+"  ·  "+t.day(),12,sub,false));space(text,9);
        TextView stats=txt(fmt("%.2f km   ·   %s",t.meters/1000,duration(t.secs)),14,primary,true);stats.setSingleLine();text.addView(stats);
        flex(l,text);l.setOnClickListener(v->open(t));add(l,10);
    }
    void open(Track t){
        detailReturnSegment=null;
        scrollY=scroll==null?0:scroll.getScrollY();
        task("正在读取运动",()->{Track result=store.detail(t);runOnUiThread(()->{detail=result;show();});return "";},false);
    }
    LinearLayout subpageBar(String title){
        LinearLayout bar=row();
        bar.addView(icon(R.drawable.ic_back,"返回",()->getOnBackPressedDispatcher().onBackPressed(),primary,muted));
        space(bar,10);
        TextView name=label(title,23);name.setSingleLine();flex(bar,name);
        return bar;
    }
    String sourceKey(List<Track> source,boolean demo){
        long h=demo?0x9e3779b97f4a7c15L:0x243f6a8885a308d3L;
        for(Track t:source)h=31*h+t.id.hashCode();
        h=31*h+source.size();
        return Long.toHexString(h);
    }
    ArrayList<RouteMemory.Route> ensureRoutes(List<Track> source,boolean demo)throws Exception{
        String key=(demo?"demo:":"local:")+sourceKey(source,demo);
        synchronized(routeLock){
            if(routeCache!=null&&key.equals(routeCacheKey))return routeCache;
            ArrayList<RouteMemory.Route> loaded=RouteMemory.routes(store,source);
            routeCache=loaded;routeCacheKey=key;
            if(!key.equals(segmentCacheKey)){segmentCache=null;segmentCacheKey=null;}
            return loaded;
        }
    }
    void invalidateRoutes(){
        synchronized(routeLock){
            routeCache=null;routeCacheKey=null;segmentCache=null;segmentCacheKey=null;
        }
        segmentGeneration++;
        segmentTimesGeneration++;
        segmentNamingGeneration++;
        segmentCityGeneration++;
        segmentNamingRunning=false;segmentNamingFailed=false;segmentNamingError=null;
        segmentCityRunning=false;segmentCityFailed=false;segmentCityError=null;
        segmentsLoading=false;segmentsError=null;
    }
    void openSegments(){
        segmentsPage=true;selectedSegment=null;detailReturnSegment=null;segmentsShowHidden=false;segmentNamingFailed=false;segmentNamingError=null;segmentCityFailed=false;segmentCityError=null;
        if(segmentCache==null&&!segmentsLoading)loadSegments();
        show();
    }
    void loadSegments(){
        if(segmentsLoading)return;
        segmentsLoading=true;segmentsError=null;segmentNamingGeneration++;segmentNamingRunning=false;segmentNamingFailed=false;segmentNamingError=null;
        segmentCityGeneration++;segmentCityRunning=false;segmentCityFailed=false;segmentCityError=null;
        int generation=++segmentGeneration;
        boolean useDemo=demo;
        if(useDemo&&examples==null)examples=Track.examples();
        final List<Track> source=new ArrayList<>(useDemo?examples:all);
        final boolean demoMode=useDemo;
        Sync.io.execute(()->{
            try{
                ArrayList<RouteMemory.Segment> result;
                if(demoMode){
                    List<RouteMemory.Route> routes=ensureRoutes(source,true);
                    result=RouteMemory.segments(routes);
                    SegmentRepository.fillAscents(store,result,source,true);
                }else result=SegmentRepository.loadOrBuild(store,source);
                result.removeIf(s->!SegmentRepository.eligible(s));
                String key=(demoMode?"demo:":"local:")+sourceKey(source,demoMode);
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=segmentGeneration)return;
                    segmentsLoading=false;segmentCache=result;segmentCacheKey=key;
                    if(segmentsPage)show();
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=segmentGeneration)return;
                    segmentsLoading=false;segmentsError="路段识别失败，请稍后重试";
                    if(segmentsPage)show();
                });
            }
        });
    }
    Chip plainChip(String text,boolean selected,Runnable click){
        Chip c=new Chip(this);c.setText(text);c.setTextSize(13);c.setCheckable(true);c.setChecked(selected);
        c.setOnClickListener(v->click.run());
        return c;
    }
    String segmentAiName(RouteMemory.Segment s){
        String sig=SegmentNaming.signature(s);
        if(!sig.equals(prefs.getString("segaisig:"+s.id,"")))return "";
        return SegmentNaming.clean(prefs.getString("segai:"+s.id,""));
    }
    String segmentName(RouteMemory.Segment s){
        String custom=prefs.getString("segname:"+s.id,"");
        if(!custom.isEmpty())return SegmentNaming.clip(custom,SegmentNaming.MAX_NAME);
        String ai=segmentAiName(s);
        return ai.isEmpty()?s.defaultName:ai;
    }
    boolean segmentHidden(RouteMemory.Segment s){return prefs.getBoolean("seghide:"+s.id,false);}
    boolean hasSegmentAiNames(){
        if(segmentCache==null)return false;
        for(RouteMemory.Segment s:segmentCache)if(!segmentAiName(s).isEmpty())return true;
        return false;
    }
    String segmentCity(RouteMemory.Segment s){
        String sig=SegmentNaming.signature(s);
        if(prefs.contains("segcity:"+sig))return prefs.getString("segcity:"+sig,null);
        return demo?"示例":null;
    }
    String segmentPlaces(RouteMemory.Segment s){
        String sig=SegmentNaming.signature(s);
        return prefs.contains("segplaces:"+sig)?prefs.getString("segplaces:"+sig,""):null;
    }
    void ensureSegmentCities(){
        if(demo||segmentCache==null||segmentsLoading||segmentCityRunning||segmentCityFailed)return;
        ArrayList<RouteMemory.Segment> todo=new ArrayList<>();
        for(RouteMemory.Segment s:segmentCache)if(segmentCity(s)==null)todo.add(s);
        if(todo.isEmpty())return;
        startSegmentCities(todo);
    }
    void startSegmentCities(ArrayList<RouteMemory.Segment> todo){
        if(todo.isEmpty())return;
        final int generation=++segmentCityGeneration;
        final int dataGeneration=segmentGeneration;
        segmentCityRunning=true;segmentCityFailed=false;segmentCityError=null;
        final ArrayList<RouteMemory.Segment> batch=new ArrayList<>(todo);
        final int threads=Math.min(6,batch.size());
        final AtomicInteger cursor=new AtomicInteger(0);
        final AtomicReference<Exception> failure=new AtomicReference<>();
        final CountDownLatch latch=new CountDownLatch(threads);
        for(int t=0;t<threads;t++){
            CITY_WORKERS.execute(()->{
                try{
                    while(true){
                        if(generation!=segmentCityGeneration||dataGeneration!=segmentGeneration)return;
                        int index=cursor.getAndIncrement();
                        if(index>=batch.size())break;
                        RouteMemory.Segment s=batch.get(index);
                        ArrayList<RouteMemory.Geo> key=SegmentNaming.keyPoints(s.points);
                        SegmentNaming.Location location;
                        if(key.isEmpty())location=new SegmentNaming.Location("","");
                        else{
                            RouteMemory.Geo middle=key.get(key.size()/2);
                            location=SegmentNaming.location(middle.lat,middle.lon);
                        }
                        String sig=SegmentNaming.signature(s);
                        String city=location.city.isEmpty()?"未知城市":location.city;
                        prefs.edit().putString("segcity:"+sig,city).putString("segplaces:"+sig,location.places).apply();
                    }
                }catch(Exception error){
                    failure.compareAndSet(null,error);
                }finally{
                    latch.countDown();
                }
            });
        }
        Coach.workers.execute(()->{
            try{latch.await();}catch(InterruptedException error){Thread.currentThread().interrupt();failure.compareAndSet(null,error);}
            runOnUiThread(()->{
                if(isDestroyed()||generation!=segmentCityGeneration)return;
                segmentCityRunning=false;
                if(failure.get()!=null){segmentCityFailed=true;segmentCityError="城市识别失败，可点击重试";}
                if(segmentsPage)show();
            });
        });
    }
    void ensureSegmentNaming(){
        if(demo||segmentCache==null||segmentsLoading||segmentCityRunning||segmentNamingRunning||segmentNamingFailed)return;
        if(!Coach.prefs(this).contains("key"))return;
        ArrayList<RouteMemory.Segment> todo=new ArrayList<>();
        for(RouteMemory.Segment s:segmentCache){
            if(!prefs.getString("segname:"+s.id,"").isEmpty())continue;
            if(segmentAiName(s).isEmpty())todo.add(s);
        }
        if(todo.isEmpty())return;
        startSegmentNaming(todo);
    }
    void startSegmentNaming(ArrayList<RouteMemory.Segment> todo){
        if(todo.isEmpty())return;
        final int namingGeneration=++segmentNamingGeneration;
        final int dataGeneration=segmentGeneration;
        segmentNamingRunning=true;segmentNamingFailed=false;segmentNamingError=null;
        segmentNamingDone=0;segmentNamingTotal=todo.size();
        final ArrayList<RouteMemory.Segment> batchTodo=new ArrayList<>(todo);
        final ArrayList<RouteMemory.Segment> allSegments=new ArrayList<>(segmentCache);
        final Context app=getApplicationContext();
        Coach.workers.execute(()->{
            try{
                LinkedHashSet<String> used=new LinkedHashSet<>();
                for(RouteMemory.Segment s:allSegments){
                    String custom=prefs.getString("segname:"+s.id,"");
                    if(!custom.isEmpty())used.add(SegmentNaming.clip(custom,SegmentNaming.MAX_NAME));
                    else{
                        String ai=segmentAiName(s);
                        if(!ai.isEmpty())used.add(ai);
                    }
                }
                int named=0;
                for(int offset=0;offset<batchTodo.size();offset+=SegmentNaming.BATCH){
                    if(namingGeneration!=segmentNamingGeneration||dataGeneration!=segmentGeneration)return;
                    if(!Coach.prefs(app).contains("key"))throw new Coach.Failure("请先在“我的 → AI 运动分析”配置服务");
                    ArrayList<RouteMemory.Segment> batch=new ArrayList<>(batchTodo.subList(offset,Math.min(batchTodo.size(),offset+SegmentNaming.BATCH)));
                    StringBuilder request=new StringBuilder("已用名称：").append(used.isEmpty()?"无":String.join("、",used)).append('\n');
                    for(int i=0;i<batch.size();i++){
                        RouteMemory.Segment s=batch.get(i);
                        ArrayList<RouteMemory.Geo> key=SegmentNaming.keyPoints(s.points);
                        if(key.isEmpty())continue;
                        RouteMemory.Geo middle=key.get(key.size()/2);
                        String places=segmentPlaces(s);
                        if(places==null){
                            SegmentNaming.Location location=SegmentNaming.location(middle.lat,middle.lon);
                            String sig=SegmentNaming.signature(s);
                            prefs.edit().putString("segcity:"+sig,location.city.isEmpty()?"未知城市":location.city)
                                    .putString("segplaces:"+sig,location.places).apply();
                            places=location.places;
                        }
                        request.append("\n[").append(i+1).append("]\n")
                                .append(SegmentNaming.routeContext(s,null,places)).append('\n');
                    }
                    String raw=Coach.nameRoutes(app,request.toString());
                    if(namingGeneration!=segmentNamingGeneration||dataGeneration!=segmentGeneration)return;
                    ArrayList<String> names=SegmentNaming.names(raw,batch.size());
                    if(names.isEmpty())throw new IOException("AI 未返回可用的路段名称");
                    for(int i=0;i<names.size()&&i<batch.size();i++){
                        RouteMemory.Segment s=batch.get(i);
                        String name=names.get(i);
                        prefs.edit().putString("segai:"+s.id,name)
                                .putString("segaisig:"+s.id,SegmentNaming.signature(s)).apply();
                        used.add(name);named++;
                    }
                    segmentNamingDone=Math.min(segmentNamingTotal,segmentNamingDone+batch.size());
                }
                final boolean incomplete=named<batchTodo.size();
                runOnUiThread(()->{
                    if(isDestroyed()||namingGeneration!=segmentNamingGeneration)return;
                    segmentNamingRunning=false;
                    if(incomplete){segmentNamingFailed=true;segmentNamingError="部分路段未返回名称，可点击重试";}
                    if(segmentsPage){int y=scroll==null?0:scroll.getScrollY();show();if(scroll!=null)scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,y);});}
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(isDestroyed()||namingGeneration!=segmentNamingGeneration)return;
                    segmentNamingRunning=false;segmentNamingFailed=true;
                    segmentNamingError=error instanceof Coach.Failure?error.getMessage():"AI 命名失败，请检查网络、模型或额度";
                    if(segmentsPage)show();
                });
            }
        });
    }
    void chooseSegmentCity(){
        if(segmentCache==null)return;
        final LinkedHashMap<String,Integer> counts=new LinkedHashMap<>();
        for(RouteMemory.Segment s:segmentCache){
            String city=segmentCity(s);
            if(city!=null)counts.merge(city,1,Integer::sum);
        }
        if(counts.isEmpty()){toast("城市仍在识别中");return;}
        ArrayList<Map.Entry<String,Integer>> sorted=new ArrayList<>(counts.entrySet());
        sorted.sort((a,b)->{
            int c=Integer.compare(b.getValue(),a.getValue());
            return c!=0?c:a.getKey().compareTo(b.getKey());
        });
        String[] labels=new String[sorted.size()+1];labels[0]="全部城市";
        for(int i=0;i<sorted.size();i++)labels[i+1]=sorted.get(i).getKey()+" · "+sorted.get(i).getValue();
        int selected=0;
        if(segmentCityFilter!=null)for(int i=0;i<sorted.size();i++)if(sorted.get(i).getKey().equals(segmentCityFilter)){selected=i+1;break;}
        choose("按城市筛选",labels,selected,i->{segmentCityFilter=i==0?null:sorted.get(i-1).getKey();show();});
    }
    void segments(){
        if(segmentCache==null&&!segmentsLoading&&segmentsError==null)loadSegments();
        add(subpageBar("我的路段"),0);
        add(txt("从本机轨迹自动识别反复走过的路段 · 至少 3 次经过",13,sub,false),8);
        if(segmentCache!=null&&!segmentsLoading&&segmentsError==null){
            ensureSegmentCities();
            ensureSegmentNaming();
        }
        LinearLayout filters=row();
        String cityLabel=segmentCityRunning?"城市 · 识别中…":segmentCityFailed?"城市 · 重试":"城市 · "+(segmentCityFilter==null?"全部":segmentCityFilter);
        Chip cityFilterChip=chip(cityLabel,()->{
            if(segmentCityFailed){segmentCityFailed=false;segmentCityError=null;ensureSegmentCities();show();}
            else chooseSegmentCity();
        });
        cityFilterChip.setEnabled(!segmentCityRunning);
        filters.addView(cityFilterChip);space(filters,6);
        for(int i=0;i<=4;i++){
            int index=i;
            if(i>0)space(filters,6);
            filters.addView(plainChip(SPORTS[i],segmentSport==i,()->{segmentSport=index;show();}));
        }
        HorizontalScrollView chips=new HorizontalScrollView(this);chips.setHorizontalScrollBarEnabled(false);chips.addView(filters);add(chips,12);
        if(segmentsLoading){
            LinearLayout loading=box(card);
            ProgressBar bar=new ProgressBar(this);loading.addView(bar,lp(d(26),d(26)));
            space(loading,10);loading.addView(txt("正在识别路段…",14,sub,false));
            add(loading,10);return;
        }
        if(segmentsError!=null){
            add(txt(segmentsError,14,sub,false),16);
            add(btn("重试",0,this::loadSegments,true),8);return;
        }
        if(segmentCache==null)return;
        boolean aiOn=Coach.prefs(this).contains("key"),aiNames=hasSegmentAiNames();
        if(!demo&&(aiOn||aiNames)){
            if(segmentNamingRunning){
                add(txt("AI 正在结合路线 GPS 与附近地名命名 "+segmentNamingTotal+" 个路段…",13,primary,true),7);
            }else if(segmentNamingFailed){
                TextView retry=txt((segmentNamingError==null?"AI 命名失败":segmentNamingError)+" · 点击重试",13,sub,true);
                retry.setOnClickListener(v->{segmentNamingFailed=false;segmentNamingError=null;ensureSegmentNaming();show();});
                add(retry,7);
            }else if(aiNames){
                add(txt("AI 命名 · 结合路线 GPS 与附近地名，名称不超过 10 个字",12,sub,false),7);
            }
        }
        int hiddenCount=0;
        for(RouteMemory.Segment s:segmentCache)if(segmentHidden(s))hiddenCount++;
        if(segmentsShowHidden&&hiddenCount==0)segmentsShowHidden=false;
        if(segmentCityFilter!=null&&!segmentCityRunning){
            boolean exists=false;
            for(RouteMemory.Segment s:segmentCache)if(segmentCityFilter.equals(segmentCity(s))){exists=true;break;}
            if(!exists)segmentCityFilter=null;
        }
        ArrayList<RouteMemory.Segment> list=new ArrayList<>();
        for(RouteMemory.Segment s:segmentCache){
            if(segmentHidden(s)!=segmentsShowHidden)continue;
            if(segmentSport!=0&&s.sport!=segmentSport)continue;
            if(segmentCityFilter!=null&&!segmentCityFilter.equals(segmentCity(s)))continue;
            list.add(s);
        }
        if(list.isEmpty()){
            LinearLayout empty=box(card);
            String title=segmentsShowHidden?"没有隐藏的路段":segmentCityFilter!=null?"这个城市还没有识别到路段":"还没有识别到常走路线";
            empty.addView(label(title,17));space(empty,6);
            empty.addView(txt(segmentsShowHidden?"在路段详情中隐藏的路线会显示在这里。":
                    "同一路段至少有 3 次经过后，会自动出现在这里。所有识别结果只保存在本机。",14,sub,false));
            add(empty,14);
        }else{
            add(txt((segmentsShowHidden?"已隐藏 · ":"")+list.size()+" 个路段",13,sub,true),4);
            for(RouteMemory.Segment s:list)segmentEntry(s);
        }
        if(hiddenCount>0)add(btn(segmentsShowHidden?"返回自动识别列表":"查看已隐藏的 "+hiddenCount+" 个路段",0,()->{
            segmentsShowHidden=!segmentsShowHidden;show();
        },true),16);
        if(!demo){
            TextView place=txt("城市与路名 · 地名来自 Photon / © OpenStreetMap contributors  ↗",12,primary,true);
            place.setOnClickListener(v->link("https://www.openstreetmap.org/copyright"));
            add(place,16);
        }
    }
    void segmentEntry(RouteMemory.Segment s){
        LinearLayout l=row();clip(l,card,21);pad(l,10,10);
        FrameLayout frame=new FrameLayout(this);clip(frame,TrailView.NIGHT,15);
        RouteShapeView shape=new RouteShapeView(this,s.points,0xff9bea9f);
        frame.addView(shape,new FrameLayout.LayoutParams(M,M));
        l.addView(frame,lp(d(98),d(78)));space(l,13);LinearLayout text=col();
        TextView name=label(segmentName(s),16);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(name);
        space(text,5);
        text.addView(txt(SPORTS[s.sport]+" · "+fmt("%.1f km",s.meters/1000)+" · 爬升 "+s.ascent+" m",12,sub,false));
        space(text,8);
        text.addView(txt(s.visits.size()+" 次经过 · 最近 "+RouteMemory.day(s.last)+(segmentHidden(s)?" · 已隐藏":""),13,primary,true));
        flex(l,text);l.setContentDescription(segmentName(s)+"，"+s.visits.size()+" 次经过，爬升 "+s.ascent+" 米");
        l.setOnClickListener(v->{selectedSegment=s;show();});add(l,10);
    }
    void loadSegmentTimes(RouteMemory.Segment s){
        if(s.timesLoaded||s.timesLoading)return;
        s.timesLoading=true;
        int generation=++segmentTimesGeneration;
        boolean useDemo=demo;
        if(useDemo&&examples==null)examples=Track.examples();
        final List<Track> source=new ArrayList<>(useDemo?examples:all);
        Sync.io.execute(()->{
            try{
                for(RouteMemory.Visit visit:s.visits){
                    Track meta=null;
                    for(Track t:source)if(t.id.equals(visit.routeId)){meta=t;break;}
                    if(meta==null)continue;
                    try{
                        Track full=useDemo?meta:store.detail(meta);
                        visit.seconds=RouteMemory.visitSeconds(full,visit);
                    }catch(Exception ignored){}
                }
            }finally{
                s.timesLoading=false;s.timesLoaded=true;
                if(!useDemo)try{SegmentRepository.saveVisitTimes(store,s);}catch(Exception ignored){}
                int done=generation;
                runOnUiThread(()->{
                    if(!isDestroyed()&&done==segmentTimesGeneration&&selectedSegment==s)show();
                });
            }
        });
    }
    Track segmentTrack(RouteMemory.Segment s){
        Track t=new Track();t.id="sample-seg-"+s.id+"-"+s.points.size()+"-"+Math.round(s.points.get(0).lat*1e5)+"-"+Math.round(s.points.get(0).lon*1e5);
        t.name=segmentName(s);t.sport=s.sport;t.meters=s.meters;t.ascent=s.ascent;t.count=s.points.size();t.start=s.last;
        boolean first=true;
        for(RouteMemory.Geo g:s.points){
            t.points.add(new Track.Pt(g.lat,g.lon,0,0,Float.NaN,0,first));first=false;
        }
        return t;
    }
    void segmentDetail(){
        RouteMemory.Segment s=selectedSegment;
        add(subpageBar("路段详情"),0);
        segmentMapTrack=segmentTrack(s);
        space(body,14);body.addView(routeMap(segmentMapTrack),lp(M,d(270)));
        TextView name=label(segmentName(s),23);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);add(name,14);
        add(txt(SPORTS[s.sport]+" · "+fmt("%.1f km",s.meters/1000)+" · "+s.visits.size()+" 次经过",14,sub,false),7);
        double best=-1;boolean anyTime=false,anyFull=false;
        if(s.timesLoaded)for(RouteMemory.Visit v:s.visits)if(v.seconds>0){
            anyTime=true;
            if(v.coverage>=.9f){anyFull=true;if(best<0||v.seconds<best)best=v.seconds;}
        }
        LinearLayout stats=box(card);
        statPair(stats,"路段长度",fmt("%.1f km",s.meters/1000),"累计爬升",s.ascent+" m");
        statPair(stats,"经过次数",s.visits.size()+" 次","最快用时",best>0?duration((int)Math.round(best)):"—");
        add(stats,12);
        if(s.timesLoaded&&!anyTime)add(txt("原始记录缺少时间戳，无法计算路段用时。",13,sub,false),8);
        else if(s.timesLoaded&&!anyFull)add(txt("暂无完整经过记录，无法计算最快用时。",13,sub,false),8);
        LinearLayout actions=row();
        flex(actions,btn("重命名",0,()->renameSegment(s),true));space(actions,8);
        flex(actions,btn(segmentHidden(s)?"恢复显示":"隐藏路段",0,()->toggleSegmentHidden(s),true));
        add(actions,14);
        heading("经过记录",null,null);
        for(RouteMemory.Visit v:s.visits){
            LinearLayout row=row();pad(row,0,8);
            LinearLayout text=col();
            TextView title=txt(v.title,15,ink,true);title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(title);
            space(text,4);text.addView(txt(Instant.ofEpochMilli(v.start).atZone(Track.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")),12,sub,false));
            flex(row,text);
            String timeText=v.seconds>0?(v.coverage<.9f?"部分 ":"")+duration((int)Math.round(v.seconds)):"—";
            row.addView(txt(timeText,14,primary,true));
            row.addView(txt("  ›",18,sub,true));
            row.setContentDescription("查看「"+v.title+"」的运动详情");
            row.setOnClickListener(clicked->openVisit(v,s));
            add(row,0);
        }
        add(btn("返回我的路段",0,()->{selectedSegment=null;show();},true),16);
        loadSegmentTimes(s);
    }
    void openVisit(RouteMemory.Visit visit,RouteMemory.Segment segment){
        if(busy)return;
        boolean useDemo=demo;
        List<Track> source=useDemo?examples:all;
        Track meta=null;
        for(Track t:source)if(t.id.equals(visit.routeId)){meta=t;break;}
        if(meta==null){toast("找不到对应的运动记录");return;}
        segmentReturnScroll=scroll==null?0:scroll.getScrollY();
        final Track selected=meta;
        task("正在读取运动",()->{
            Track result=store.detail(selected);
            runOnUiThread(()->{
                if(isDestroyed())return;
                detailReturnSegment=segment;selectedSegment=null;segmentsPage=false;detail=result;show();
            });
            return "";
        },false);
    }
    void renameSegment(RouteMemory.Segment s){
        EditText input=new EditText(this);input.setSingleLine();input.setTextSize(16);input.setText(segmentName(s));input.selectAll();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(SegmentNaming.MAX_NAME)});
        LinearLayout form=col();pad(form,24,8);form.addView(input,lp(M,W));
        form.addView(txt("名称最多 10 个字，只保存在本机，不会影响原始运动记录。",13,sub,false));
        new MaterialAlertDialogBuilder(this).setTitle("重命名路段").setView(form)
                .setNegativeButton("取消",null).setPositiveButton("保存",(dialog,which)->{
                    String value=SegmentNaming.clip(input.getText().toString(),SegmentNaming.MAX_NAME);
                    if(value.isEmpty()){toast("名称不能为空");return;}
                    prefs.edit().putString("segname:"+s.id,value).apply();
                    show();
                }).show();
    }
    void toggleSegmentHidden(RouteMemory.Segment s){
        boolean hidden=segmentHidden(s);
        prefs.edit().putBoolean("seghide:"+s.id,!hidden).apply();
        if(!hidden){selectedSegment=null;show();toast("已隐藏，可在我的路段页底部恢复");}
        else show();
    }
    void clearSegmentMetadata(){
        for(String key:new ArrayList<>(prefs.getAll().keySet())){
            if(key.startsWith("segname:")||key.startsWith("seghide:")||key.startsWith("segai:")||key.startsWith("segaisig:")||key.startsWith("segcity:")||key.startsWith("segplaces:")||key.startsWith("compareAi:"))prefs.edit().remove(key).apply();
        }
    }

    List<Track> filter(List<Track> list){return filter(list,false);}
    List<Track> filter(List<Track> list,boolean heat){
        LocalDate now=LocalDate.now();List<Track> r=new ArrayList<>();
        for(Track t:list){
            if(sport!=0&&sport!=t.sport)continue;
            if(heat&&!t.sourceTime){r.add(t);continue;}
            LocalDate day=t.date();
            if(period==1&&(day.isBefore(now.minusDays(29))||day.isAfter(now)))continue;
            if(period==2&&day.getYear()!=now.getYear())continue;
            if(period==3&&day.getYear()!=now.getYear()-1)continue;
            if(period==4&&((from!=null&&day.isBefore(from))||(to!=null&&day.isAfter(to))))continue;
            r.add(t);
        }return r;
    }
    void choose(String title,String[] items,int index,IntConsumer use){
        new MaterialAlertDialogBuilder(this).setTitle(title).setSingleChoiceItems(items,index,(a,i)->{a.dismiss();use.accept(i);}).setNegativeButton("取消",null).show();
    }
    void date(String title,LocalDate initial,Consumer<LocalDate> action){
        DatePickerDialog dp=new DatePickerDialog(this,(v,y,m,d)->action.accept(LocalDate.of(y,m+1,d)),initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth());
        dp.setTitle(title);dp.show();
    }
    Chip chip(String s,Runnable click){
        Chip c=new Chip(this);c.setText(s+"  ▾");c.setTextSize(13);c.setCheckable(false);c.setOnClickListener(v->click.run());return c;
    }
    HorizontalScrollView filterRow(boolean heat){
        HorizontalScrollView sc=new HorizontalScrollView(this);sc.setHorizontalScrollBarEnabled(false);LinearLayout l=row();
        l.addView(chip(SPORTS[sport],()->choose("运动类型",SPORTS,sport,i->{sport=i;limit=24;show();})));space(l,6);
        l.addView(chip(period==4?rangeLabel():PERIODS[period],()->choose("时间范围",PERIODS,period,i->{
            if(i==4){customRange();return;}
            period=i;limit=24;show();
        })));
        if(heat){
            space(l,6);
            styleChip=chip(map.routeLines?"细线":TrailView.names[map.palette],this::style);
            l.addView(styleChip);
        }
        sc.addView(l);return sc;
    }
    String rangeLabel(){
        if(from==null&&to==null)return "全部时间";
        if(from==null)return "至 "+to;
        if(to==null)return from+" 起";
        return from+" 至 "+to;
    }
    void customRange(){
        LocalDate[] bounds={from,to};
        LinearLayout form=col();pad(form,20,6);
        for(int i=0;i<2;i++){
            int index=i;
            String field=i==0?"开始日期":"结束日期";
            LinearLayout row=row();
            MaterialButton select=btn(field+"  "+(bounds[i]==null?"不限":bounds[i]),0,()->{},true);
            select.setOnClickListener(v->date(field,bounds[index]==null?LocalDate.now():bounds[index],value->{
                bounds[index]=value;select.setText(field+"  "+value);
            }));
            flex(row,select);space(row,8);
            row.addView(icon(R.drawable.ic_close,"清除"+field,()->{bounds[index]=null;select.setText(field+"  不限");},primary,muted));
            form.addView(row,lp(M,W));
        }
        androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(this)
                .setTitle("自定义日期").setView(form).setNegativeButton("取消",null).setPositiveButton("应用",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(bounds[0]!=null&&bounds[1]!=null&&bounds[0].isAfter(bounds[1])){
                toast("结束日期应晚于或等于开始日期");return;
            }
            from=bounds[0];to=bounds[1];period=from==null&&to==null?0:4;limit=24;
            dialog.dismiss();show();
        });
    }
    void noMatches(){
        add(txt("当前筛选范围内没有可用记录。",15,sub,false),32);
        add(btn("清除筛选",0,()->{sport=0;period=0;show();},true),12);
    }
    void activities(List<Track> list){
        top("运动记录",R.drawable.ic_upload,"导入",this::pick);add(filterRow(false),6);
        List<Track> data=filter(list);if(data.isEmpty()){noMatches();return;}
        String month="";int n=0;
        for(Track t:data){
            if(++n>limit)break;
            String m=fmt("%d 年 %d 月",t.date().getYear(),t.date().getMonthValue());
            if(!m.equals(month)){add(txt(m,14,primary,true),13);month=m;}
            entry(t);
        }
        if(data.size()>limit)add(btn("再显示 24 条",0,()->{
            int y=scroll.getScrollY();limit+=24;show();scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,y);});
        },true),14);
    }
    LinearLayout legend(int palette){
        LinearLayout l=row();l.addView(txt("较少",12,0xffb9d7ce,false));space(l,12);
        View gradient=new View(this);GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,TrailView.colors[palette]);
        g.setCornerRadius(d(8));gradient.setBackground(g);l.addView(gradient,new LinearLayout.LayoutParams(0,d(7),1));
        space(l,12);l.addView(txt("较多",12,0xffb9d7ce,false));return l;
    }
    LinearLayout zoomButtons(boolean horizontal){
        LinearLayout stack=horizontal?row():col();
        int[] icons={R.drawable.ic_plus,R.drawable.ic_minus,R.drawable.ic_center};
        String[] labels={"放大","缩小","显示全部"};
        for(int i=0;i<icons.length;i++){
            int index=i;
            if(i>0)space(stack,4);
            stack.addView(icon(icons[i],labels[i],()->{
                if(index==2)map.reset();else map.zoom(index==0?1.7:1/1.7,map.getWidth()/2f,map.getHeight()/2f);
            },WHITE,0xee254943));
        }
        return stack;
    }
    FrameLayout routeMap(Track track){
        FrameLayout frame=new FrameLayout(this);clip(frame,TrailView.NIGHT,24);
        map=new TrailView(this,Collections.singletonList(track),true,false,prefs.getInt("palette",0),resolvedBase());
        frame.addView(map,new FrameLayout.LayoutParams(M,M));
        LinearLayout controls=zoomButtons(false);
        ImageButton expand=icon(R.drawable.ic_fullscreen,"全屏显示地图",()->openExpandedRoute(null),WHITE,0xee254943);
        controls.addView(new Space(this),0,lp(d(4),d(4)));
        controls.addView(expand,0);
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(W,W,Gravity.END|Gravity.TOP);
        p.topMargin=d(10);
        p.setMarginEnd(d(10));
        frame.addView(controls,p);
        ImageButton toggle=icon(R.drawable.ic_layers,"切换地图图层",this::toggleBase,WHITE,0xda254943);
        p=new FrameLayout.LayoutParams(d(46),d(46),Gravity.START|Gravity.TOP);
        p.topMargin=d(10);p.setMarginStart(d(10));frame.addView(toggle,p);
        return frame;
    }
    void openExpandedRoute(TrailView.Camera camera){
        Track subject=detail!=null?detail:segmentMapTrack;
        if(subject==null||map==null||expandedRoute!=null)return;
        routePreview=map;
        expandedRoute=new FrameLayout(this);
        expandedRoute.setBackgroundColor(TrailView.NIGHT);
        expandedRoute.setClickable(true);
        map=new TrailView(this,Collections.singletonList(subject),true,false,prefs.getInt("palette",0),resolvedBase());
        map.fullscreen=true;
        if(camera==null&&routePreview.ready&&(routePreview.cx!=routePreview.startX||routePreview.cy!=routePreview.startY||routePreview.scale!=routePreview.home)){
            camera=routePreview.camera();
        }
        map.initialCamera=camera;
        expandedRoute.addView(map,new FrameLayout.LayoutParams(M,M));

        routeControls=new FrameLayout(this);
        routeHeader=row();clip(routeHeader,card,24);
        routeHeader.addView(icon(R.drawable.ic_back,"返回运动详情",this::closeExpandedRoute,primary,muted));
        space(routeHeader,8);
        TextView name=label(subject.name,17);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        flex(routeHeader,name);
        routeHeader.addView(icon(R.drawable.ic_layers,"切换地图图层",this::toggleBase,primary,muted));
        FrameLayout.LayoutParams top=new FrameLayout.LayoutParams(M,W,Gravity.TOP);
        top.setMargins(d(12),d(10),d(12),0);
        routeControls.addView(routeHeader,top);
        LinearLayout zoom=zoomButtons(getResources().getConfiguration().screenHeightDp<470);
        FrameLayout.LayoutParams right=new FrameLayout.LayoutParams(W,W,Gravity.END|Gravity.CENTER_VERTICAL);
        right.setMarginEnd(d(12));
        routeControls.addView(zoom,right);
        expandedRoute.addView(routeControls,new FrameLayout.LayoutParams(M,M));
        root.setVisibility(View.INVISIBLE);
        stage.addView(expandedRoute,new FrameLayout.LayoutParams(M,M));
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),stage);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
    }
    void positionExpandedRoute(){
        if(expandedRoute==null||routeHeader.getHeight()==0||map.getWidth()==0)return;
        int left=root.getPaddingLeft(),top=root.getPaddingTop();
        int right=root.getPaddingRight(),bottom=root.getPaddingBottom();
        if(routeControls.getPaddingLeft()!=left||routeControls.getPaddingTop()!=top
                ||routeControls.getPaddingRight()!=right||routeControls.getPaddingBottom()!=bottom){
            routeControls.setPadding(left,top,right,bottom);
        }
        map.layoutViewport(left+d(24),top+routeHeader.getHeight()+d(22),
                map.getWidth()-right-d(70),map.getHeight()-bottom-d(43),bottom+d(4),top,bottom);
    }
    void closeExpandedRoute(){
        if(expandedRoute==null)return;
        int selectedBase=map.base;
        stage.removeView(expandedRoute);
        expandedRoute=null;routeControls=null;routeHeader=null;
        map=routePreview;routePreview=null;
        root.setVisibility(View.VISIBLE);
        if(map!=null&&map.base!=selectedBase){
            map.base=selectedBase;
            map.online=selectedBase!=0;
            map.warning="";
            map.render();
            map.invalidate();
        }
        boolean light=androidx.core.graphics.ColorUtils.calculateLuminance(bg)>.5;
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),stage);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
    }
    void credits(int base){
        ArrayList<String> labels=new ArrayList<>(),urls=new ArrayList<>();
        labels.add("© OpenStreetMap contributors");urls.add("https://www.openstreetmap.org/copyright");
        if(base==2){labels.add("© OpenTopoMap");urls.add("https://opentopomap.org/about");}
        if(Tiles.vector(base)){labels.add("OpenFreeMap");urls.add("https://openfreemap.org/");labels.add("© OpenMapTiles");urls.add("https://openmaptiles.org/");}
        if(base==8){
            labels.add("© CyclOSM · OpenStreetMap France");
            urls.add("https://www.cyclosm.org/");
        }
        new MaterialAlertDialogBuilder(this).setTitle("地图来源").setItems(labels.toArray(new String[0]),(dialog,i)->link(urls.get(i))).show();
    }
    void toggleBase(){
        if(map==null)return;
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=col();pad(panel,18,16);
        LinearLayout head=row();flex(head,label("地图图层",22));head.addView(icon(R.drawable.ic_close,"关闭",sheet::dismiss,primary,muted));panel.addView(head);
        panel.addView(txt("全部免令牌。在线底图服务会收到 IP 和浏览的地图区域。",13,sub,false));
        int chosen=mapMode();
        panel.addView(mapOption("跟随系统",Tiles.names[Tiles.systemBase(systemDark())],
                chosen==Tiles.FOLLOW_SYSTEM,()->{sheet.dismiss();setBase(Tiles.FOLLOW_SYSTEM);}),lp(M,W));
        LinearLayout group=null;
        for(int id:Tiles.order){
            if(id==4||id==2||id==0){
                space(panel,12);
                panel.addView(txt(id==4?"街道与路网":id==2?"地形与等高线":"离线",14,primary,true));
                group=col();panel.addView(group,lp(M,W));
            }
            LinearLayout.LayoutParams params=lp(M,W);params.topMargin=d(5);
            group.addView(mapOption(Tiles.names[id],Tiles.providers[id],chosen==id,()->{sheet.dismiss();setBase(id);}),params);
        }
        ScrollView sc=new ScrollView(this);sc.addView(panel);sheet.setContentView(sc);
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);sheet.show();
    }
    LinearLayout mapOption(String name,String provider,boolean selected,Runnable action){
        LinearLayout item=row();pad(item,12,8);clip(item,selected?secondary:muted,16);
        LinearLayout text=col();text.addView(txt(name,15,selected?onSecondary:ink,true));text.addView(txt(provider,12,sub,false));
        flex(item,text);item.addView(txt(selected?"✓":"›",20,primary,true));
        item.setOnClickListener(v->action.run());
        return item;
    }
    void setBase(int mode){
        prefs.edit().putInt("mapMode",mode).apply();
        int base=resolvedBase();
        Tiles.retry.clear();
        if(map!=null){map.base=base;map.online=base!=0;map.warning="";if(!map.heat)map.render();map.invalidate();}
    }
    LinearLayout styleLegend;
    Space legendGap;
    Chip styleChip;
    void updateStyleLegend(){
        styleLegend.removeAllViews();
        styleLegend.setVisibility(map.routeLines?View.GONE:View.VISIBLE);
        legendGap.setVisibility(map.routeLines?View.GONE:View.VISIBLE);
        if(!map.routeLines)styleLegend.addView(legend(map.palette));
        if(styleChip!=null)styleChip.setText((map.routeLines?"细线":TrailView.names[map.palette])+"  ▾");
    }
    void style(){
        if(map==null)return;
        TrailView target=map;
        boolean lines=target.routeLines;
        com.google.android.material.bottomsheet.BottomSheetDialog dlg=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=col();pad(panel,20,16);
        LinearLayout heading=row();flex(heading,label("轨迹样式",19));heading.addView(btn("完成",0,dlg::dismiss,true));panel.addView(heading);
        LinearLayout modes=row();
        for(boolean useLines:new boolean[]{true,false}){
            MaterialButton option=btn(useLines?"运动细线":"热度渐变",0,()->{
                if(target.routeLines==useLines)return;
                saveStyle(target,lines);
                dlg.dismiss();
                prefs.edit().putBoolean("routeLines",useLines).apply();
                target.loadStyle(prefs);updateStyleLegend();target.render();style();
            },lines!=useLines);
            flex(modes,option);if(useLines)space(modes,8);
        }
        panel.addView(modes,lp(M,W));
        if(!lines){
            LinearLayout swatches=row();panel.addView(swatches,lp(M,W));
            for(int i=0;i<TrailView.names.length;i++){
                int index=i;
                LinearLayout item=col();pad(item,3,8);
                View swatch=new View(this);
                GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,TrailView.colors[i]);
                gradient.setCornerRadius(d(9));swatch.setBackground(gradient);item.addView(swatch,lp(M,d(28)));space(item,6);
                TextView name=txt(TrailView.names[i],13,ink,true);name.setGravity(Gravity.CENTER);item.addView(name,lp(M,W));
                clip(item,i==target.palette?secondary:Color.TRANSPARENT,14);
                item.setOnClickListener(v->{
                    for(int j=0;j<swatches.getChildCount();j++)clip(swatches.getChildAt(j),index==j?secondary:Color.TRANSPARENT,14);
                    target.palette=index;prefs.edit().putInt("palette",index).apply();target.render();updateStyleLegend();
                });
                flex(swatches,item);
            }
        }
        for(int i=0;i<2;i++){
            boolean width=i==0;
            TextView label=label(width?fmt("线宽   %.1f dp",target.widthDp):"不透明度   "+target.opacity+"%",14);
            space(panel,9);panel.addView(label);
            com.google.android.material.slider.Slider slider=new com.google.android.material.slider.Slider(this);
            slider.setValueFrom(width?1:5);slider.setValueTo(width?12:100);slider.setValue(width?target.widthDp:target.opacity);
            slider.setContentDescription(width?"线宽":"不透明度");
            slider.addOnChangeListener((v,x,user)->{
                if(width){
                    target.widthDp=x;label.setText(fmt("线宽   %.1f dp",x));target.queue();
                }else{
                    target.opacity=Math.round(x);label.setText("不透明度   "+target.opacity+"%");
                    if(lines)target.queue();else target.invalidate();
                }
            });
            panel.addView(slider,lp(M,W));
        }
        dlg.setOnDismissListener(v->{
            if(target.routeLines==lines)saveStyle(target,lines);
        });
        ScrollView wrap=new ScrollView(this);wrap.addView(panel);dlg.setContentView(wrap);dlg.getWindow().setDimAmount(.09f);dlg.show();
    }
    void saveStyle(TrailView view,boolean lines){
        prefs.edit().putFloat(lines?"routeWidth":"width",view.widthDp)
                .putInt(lines?"routeOpacity":"opacity",view.opacity).apply();
    }
    void heatmap(List<Track> list){
        List<Track> data=filter(list,true);
        data.removeIf(t->t.count<2);
        int palette=prefs.getInt("palette",0);
        map=new TrailView(this,data,true,true,palette,resolvedBase());
        map.fullscreen=true;
        stage.addView(map,0,new FrameLayout.LayoutParams(M,M));

        mapHeader=col();pad(mapHeader,12,7);clip(mapHeader,card,22);
        LinearLayout title=titleRow("个人热力图",R.drawable.ic_down,"导出当前视图",this::saveMap);
        TextView mapTitle=(TextView)title.getChildAt(0);
        mapTitle.setAutoSizeTextTypeUniformWithConfiguration(15,23,1,2);
        mapTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(data.isEmpty())title.getChildAt(title.getChildCount()-1).setVisibility(View.GONE);
        mapHeader.addView(title,lp(M,W));
        mapHeader.addView(filterRow(true),lp(M,W));
        double meters=0;
        for(Track t:data)meters+=t.meters;
        if(!data.isEmpty()){
            TextView summary=txt(fmt("%d 条轨迹   ·   %.1f km",data.size(),meters/1000),12,sub,true);
            summary.setPadding(d(3),d(2),0,d(4));mapHeader.addView(summary);
        }
        FrameLayout.LayoutParams headerLayout=new FrameLayout.LayoutParams(M,W,Gravity.TOP);
        headerLayout.setMargins(d(12),d(8),d(12),0);
        container.addView(mapHeader,headerLayout);

        LinearLayout legendContent=box(0xf2224540);
        pad(legendContent,14,12);
        legendContent.setOnClickListener(v->style());
        legendContent.setContentDescription("轨迹图例和样式");
        styleLegend=legendContent;

        mapLegend=row();
        mapLegend.addView(icon(R.drawable.ic_layers,"切换地图图层",this::toggleBase,WHITE,0xee254943));
        legendGap=new Space(this);
        mapLegend.addView(legendGap,lp(d(8),d(8)));
        mapLegend.addView(legendContent,new LinearLayout.LayoutParams(0,W,1));
        updateStyleLegend();
        FrameLayout.LayoutParams footerLayout=new FrameLayout.LayoutParams(M,W,Gravity.BOTTOM);
        footerLayout.setMargins(d(12),0,d(12),d(36));
        container.addView(mapLegend,footerLayout);
        mapZoom=zoomButtons(getResources().getConfiguration().screenHeightDp<470);
        FrameLayout.LayoutParams zoomLayout=new FrameLayout.LayoutParams(W,W,Gravity.END|Gravity.CENTER_VERTICAL);
        zoomLayout.setMarginEnd(d(12));
        container.addView(mapZoom,zoomLayout);

        if(data.isEmpty()){
            LinearLayout empty=box(card);
            empty.addView(label(list.isEmpty()?"还没有运动轨迹":"没有符合条件的 GPS 轨迹",16));
            if(list.isEmpty()){
                empty.addView(btn("导入运动",R.drawable.ic_upload,this::pick,true));
                empty.addView(btn("查看示例",0,()->{demo=true;sport=0;period=0;show();},true));
            }else if(sport!=0||period!=0){
                empty.addView(btn("清除筛选",0,()->{sport=0;period=0;show();},true));
            }
            container.addView(empty,new FrameLayout.LayoutParams(W,W,Gravity.CENTER));
        }
    }
    void positionMapControls(){
        if(map==null||!map.heat||!map.fullscreen||map.getWidth()==0||mapHeader==null||mapHeader.getHeight()==0)return;
        int containerTop=container.getTop();
        int safeTop=containerTop+mapHeader.getBottom()+d(8);
        int safeBottom=containerTop+mapLegend.getTop()-d(8);
        int safeLeft=root.getPaddingLeft()+d(24);
        int safeRight=map.getWidth()-root.getPaddingRight()-d(70);
        int creditBottom=map.getHeight()-containerTop-container.getHeight()+d(2);
        map.layoutViewport(safeLeft,safeTop,safeRight,safeBottom,creditBottom,root.getPaddingTop(),0);
        float zoomHeight=mapZoom.getHeight();
        float zoomCenter=(safeTop+safeBottom)*.5f-containerTop;
        mapZoom.setTranslationY(zoomCenter-mapZoom.getTop()-zoomHeight*.5f);
        boolean fits=safeBottom-safeTop>=zoomHeight;
        mapZoom.setVisibility(fits?View.VISIBLE:View.INVISIBLE);
    }
    void saveMap(){
        if(map==null||map.layer==null){toast("请等轨迹绘制完成");return;}
        create("image/png","迹野热力图-"+LocalDate.now()+".png",EXPORT);
    }
    void statistics(List<Track> list){
        top("年度统计",0,"",null);
        TreeSet<Integer> years=new TreeSet<>(Comparator.reverseOrder());for(Track t:list)years.add(t.date().getYear());
        if(!years.contains(year))year=years.first();
        ArrayList<Integer> ys=new ArrayList<>(years);String[] names=new String[years.size()];
        for(int i=0;i<names.length;i++)names[i]=ys.get(i)+" 年";
        LinearLayout options=row();options.addView(chip(year+" 年",()->choose("年份",names,ys.indexOf(year),i->{year=ys.get(i);show();})));
        space(options,10);options.addView(chip(SPORTS[sport],()->choose("运动类型",SPORTS,sport,i->{sport=i;show();})));add(options,5);
        float[] months=new float[12];double meters=0;int n=0,secs=0,climb=0;Track longest=null;
        double[] bySport=new double[6];int[] visits=new int[6];HashSet<LocalDate> days=new HashSet<>();
        for(Track t:list)if(t.date().getYear()==year&&(sport==0||t.sport==sport)){
            n++;secs+=t.secs;climb+=t.ascent;meters+=t.meters;days.add(t.date());months[t.date().getMonthValue()-1]+=t.meters;
            bySport[t.sport]+=t.meters;visits[t.sport]++;if(longest==null||t.meters>longest.meters)longest=t;
        }
        if(n==0){noMatches();return;}
        LinearLayout hero=box(DARK);hero.addView(txt("全年距离  ·  km",14,MINT,true));space(hero,4);
        hero.addView(txt(fmt("%,.1f",meters/1000),38,WHITE,true));
        space(hero,22);hero.addView(new Charts(this,months,"1 2 3 4 5 6 7 8 9 10 11 12".split(" "),MINT,-1),lp(M,d(128)));
        space(hero,22);metrics(hero,true,days.size()+" 天","活跃天数",fmt("%.1f h",secs/3600.),"总时长",climb+" m","累计爬升");add(hero,12);
        heading("运动分布  ·  "+n+" 次",null,null);
        LinearLayout l=box(card);for(int i=1;i<=5;i++)if(visits[i]>0){
            LinearLayout row=row();TextView ty=label(SPORTS[i]+"   "+visits[i]+" 次",15);pad(ty,0,8);flex(row,ty);
            row.addView(txt(fmt("%.1f km",bySport[i]/1000),15,primary,true));l.addView(row);
        }add(l,12);heading("最远的一次",null,null);entry(longest);
    }
    void details(){
        Track t=detail;
        LinearLayout bar=row();bar.addView(icon(R.drawable.ic_back,"返回",()->getOnBackPressedDispatcher().onBackPressed(),primary,muted));space(bar,10);
        TextView title=label(t.name,21);title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);flex(bar,title);
        if(!demo)bar.addView(icon(R.drawable.ic_trash,"删除",()->new MaterialAlertDialogBuilder(this).setTitle("删除这条本地记录？")
            .setMessage("将移除本机原始文件和轨迹。佳明账号中的活动不受影响，后续同步可能重新下载。").setNegativeButton("取消",null)
            .setPositiveButton("删除",(a,b)->task("正在删除",()->{store.delete(t);return "已删除";},true)).show(),sub,muted));
        add(bar,0);add(txt((demo?"示例  ·  ":"")+SPORTS[t.sport]+"  ·  "+t.date().getYear()+"年"+t.day(),14,sub,false),12);
        if(t.count>1){space(body,14);body.addView(routeMap(t),lp(M,d(270)));}
        Analysis a=new Analysis(t);
        boolean bike=t.sport==2;
        LinearLayout summary=box(card);
        statPair(summary,"距离",fmt("%.2f km",t.meters/1000),bike?"平均速度":"平均配速",t.pace());
        statPair(summary,"计时时间",duration(t.secs),"累计爬升",t.ascent+" m");
        statPair(summary,"平均心率",t.hr>0?t.hr+" bpm":"—",t.calories>0?"消耗热量":"总用时",t.calories>0?t.calories+" kcal":duration(t.elapsed));
        add(summary,12);
        coachCard(t,a);
        timeMachineCard(t);
        if(!a.splits.isEmpty()){
            heading(bike?"每 5 公里分段":"每公里分段",null,null);
            LinearLayout l=box(card);pad(l,12,13);
            String[] heads={"公里",bike?"均速":"配速","净升 m","心率"};
            LinearLayout header=row();for(String s:heads)flex(header,txt(s,12,sub,true));l.addView(header);space(l,8);
            double best=0;for(Analysis.Split s:a.splits)best=Math.max(best,s.meters/s.seconds);
            int num=0;boolean fold=a.splits.size()>10;
            LinearLayout rest=col();
            for(Analysis.Split s:a.splits){
                num++;LinearLayout line=row();pad(line,0,6);
                String n=s.meters<(bike?4999.99:999.99)?fmt("%.2f",s.meters/1000):String.valueOf(num*(bike?5:1));
                flex(line,txt(n,13,sub,false));flex(line,txt(s.rate(bike),14,primary,true));
                flex(line,txt(a.high>=a.low?fmt("%+.0f",s.elev):"—",13,sub,false));
                flex(line,txt(s.heartTime>0?fmt("%.0f",s.beats/s.heartTime):"—",13,ink,true));
                LinearLayout target=fold&&num>8?rest:l;target.addView(line);
                View paceBar=new View(this);paceBar.setBackground(round(primary,4));LinearLayout track=row();
                track.addView(paceBar,new LinearLayout.LayoutParams(0,d(5),(float)(s.meters/s.seconds/best)));track.setWeightSum(1);target.addView(track,lp(M,W));
            }
            if(fold){rest.setVisibility(View.GONE);l.addView(rest);MaterialButton expand=btn("展开全部 "+num+" 段",0,()->{},true);
                expand.setOnClickListener(v->{boolean open=rest.getVisibility()!=View.VISIBLE;rest.setVisibility(open?View.VISIBLE:View.GONE);expand.setText(open?"收起分段":"展开全部 "+a.splits.size()+" 段");});l.addView(expand,lp(M,W));}
            space(l,10);l.addView(txt((bike?"均速 km/h":"配速 分:秒/km")+" · 按有效采样区间估算",12,sub,false));add(l,10);
        }
        heading("运动分析",null,null);
        LinearLayout more=box(card);
        if(t.elapsed>0)info(more,"总用时",duration(t.elapsed));
        if(t.moving>0)info(more,"移动时间",duration(t.moving));
        if(a.peakSpeed>0)info(more,"最高速度",fmt("%.1f km/h",a.peakSpeed*3.6));
        if(a.peakHr>0)info(more,"最高心率",a.peakHr+" bpm");
        if(a.high>=a.low)info(more,"最低 / 最高海拔",fmt("%.0f / %.0f m",a.low,a.high));
        if(t.descent>0)info(more,"累计下降",t.descent+" m");
        if(a.avgCad>0)info(more,bike?"平均 / 最高踏频":"平均 / 最高步频",a.avgCad+" / "+(a.peakCad>0?a.peakCad:"—")+(bike?" rpm":" spm"));
        if(a.avgPower>0)info(more,"平均 / 峰值功率",a.avgPower+" / "+(a.peakPower>0?a.peakPower:"—")+" W");
        if(more.getChildCount()>0)add(more,12);
        line(t,1,bike?"速度":"配速",bike?"km/h":"分/km",primary);
        line(t,0,"心率","bpm",0xffda655c);
        if(a.hrSamples>0){
            LinearLayout zones=box(card);zones.addView(label("心率分布",17));space(zones,5);
            Fitness.Zone configured=demo?null:new Fitness(this).zone(t.sport);
            int[] actual=configured==null?null:configured.durations(t);
            int total=actual==null?a.hrSamples:Arrays.stream(actual).sum();
            zones.addView(txt(actual==null?"按本次最高心率 "+a.peakHr+" bpm 分组":"按当前佳明心率分区 · bpm",12,sub,false));space(zones,10);
            int[] inks={0xff7999a3,0xff52a4d1,0xff27af89,0xfff19938,0xffdb5252};
            for(int i=4;i>=(actual==null?0:-1);i--){
                int seconds=actual==null?a.zones[i]:actual[i+1];
                if(i<0&&seconds==0)continue;
                LinearLayout row=row();pad(row,0,5);String bandTitle=i==4?"≥ 90%":i==0?"< 60%":(50+10*i)+"–"+(60+10*i)+"%";
                if(actual!=null)bandTitle=i<0?"< "+configured.floor[0]:"Z"+(i+1)+"  "+configured.floor[i]+(i==4?"+":"–"+(configured.floor[i+1]-1));
                row.addView(txt(bandTitle,12,sub,false),lp(d(actual==null?66:95),W));LinearLayout track=row();track.setWeightSum(1);clip(track,muted,6);
                View bandBar=new View(this);bandBar.setBackground(round(i<0?sub:inks[i],6));track.addView(bandBar,new LinearLayout.LayoutParams(0,d(10),(float)seconds/total));flex(row,track);
                row.addView(txt("  "+duration(seconds),12,ink,true));zones.addView(row);
            }add(zones,12);
        }
        line(t,2,"海拔","m",0xffb28532);
        line(t,3,bike?"踏频":"步频",bike?"rpm":"spm",0xff489bd1);
        line(t,4,"功率","W",0xffa572de);
    }
    void statPair(LinearLayout parent,String a,String x,String b,String y){
        if(parent.getChildCount()>0)space(parent,17);
        LinearLayout l=row();
        for(String[] kv:new String[][]{{a,x},{b,y}}){
            LinearLayout col=col();col.addView(txt(kv[0],13,sub,false));space(col,3);
            TextView value=label(kv[1],22);value.setSingleLine();value.setAutoSizeTextTypeUniformWithConfiguration(13,22,1,2);
            col.addView(value,lp(M,d(30)));flex(l,col);
        }parent.addView(l,lp(M,W));
    }
    void info(LinearLayout parent,String name,String value){
        LinearLayout l=row();pad(l,0,7);flex(l,txt(name,14,sub,false));l.addView(label(value,15));parent.addView(l);
    }
    void line(Track t,int mode,String title,String unit,int color){
        float[] vals=new float[t.points.size()];int n=0;float max=-Float.MAX_VALUE,min=Float.MAX_VALUE;
        for(Pt p:t.points){
            float v=mode==4?p.power:mode==3?p.cadence:mode==0?p.hr:mode==2?p.alt:t.sport==2?p.speed*3.6f:1000f/60/p.speed;
            if(!Float.isFinite(v)||mode==4&&v<0||mode==3&&v<=0||mode==0&&v<=0||mode==1&&(p.speed<.55f||p.speed>45))continue;
            vals[n++]=v;max=Math.max(max,v);min=Math.min(min,v);
        }
        if(n<2)return;
        LinearLayout l=box(card);LinearLayout h=row();flex(h,label(title,17));h.addView(txt(fmt("%.1f – %.1f %s",min,max,unit),13,sub,false));
        l.addView(h);space(l,12);l.addView(new Charts(this,Arrays.copyOf(vals,n),null,color,-1),lp(M,d(98)));add(l,12);
    }
    LinearLayout zoneAbility(String title,Fitness.Zone z,boolean expired){
        LinearLayout g=col();clip(g,muted,18);pad(g,14,12);
        LinearLayout head=row();head.addView(label(title,15));
        TextView meta=txt(zoneMeta(z,expired),12,sub,false);
        meta.setSingleLine(true);meta.setGravity(Gravity.END);
        meta.setAutoSizeTextTypeUniformWithConfiguration(8,12,1,2);
        flex(head,meta);g.addView(head,lp(M,W));
        space(g,9);
        if(z.complete){
            float[] weights=new float[5];
            int top=Math.max(z.max,z.floor[4]+1);
            for(int i=0;i<4;i++)weights[i]=Math.max(1,z.floor[i+1]-z.floor[i]);
            weights[4]=Math.max(1,top-z.floor[4]);
            int[] colors={0xff7999a3,0xff52a4d1,0xff27af89,0xfff19938,0xffdb5252};
            AbilityBar bar=new AbilityBar(this,weights,new String[]{"Z1","Z2","Z3","Z4","Z5"},colors,sub);
            bar.setContentDescription(title+"心率分区条 Z1 至 Z5");
            g.addView(bar,lp(M,W));
            space(g,4);
            StringBuilder lower=new StringBuilder("Z1–Z5 下限 ");
            for(int i=0;i<5;i++){
                if(i>0)lower.append(" / ");
                lower.append(z.floor[i]);
            }
            lower.append(" bpm");
            TextView label=txt(lower.toString(),11,sub,false);
            label.setSingleLine(true);
            label.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,2);
            g.addView(label,lp(M,W));
        }else{
            g.addView(txt("Z1–Z5 心率阈值尚未完整配置",12,sub,false),lp(M,W));
        }
        return g;
    }
    String zoneMeta(Fitness.Zone z,boolean expired){
        List<String> parts=new ArrayList<>();
        if(z.max>0)parts.add("最大 "+z.max);
        if(z.rest>0)parts.add("静息 "+z.rest);
        if(z.threshold>0)parts.add("阈值 "+z.threshold);
        if(expired)parts.add("已过期");
        return String.join(" · ",parts);
    }
    void fitnessCard(){
        Fitness f=new Fitness(this);
        LinearLayout panel=box(card);
        panel.addView(label("佳明运动能力",18));space(panel,5);
        panel.addView(txt(f.status,13,sub,false));
        if(!f.hrDate.isEmpty()){
            space(panel,12);
            LinearLayout h=row();flex(h,txt("心率分区 · bpm",13,primary,true));
            h.addView(txt(f.hrDate+(Fitness.fresh(f.hrDate)?"":" · 已过期"),12,sub,false));
            panel.addView(h,lp(M,W));
            int shown=0;
            for(int i=0;i<Fitness.TYPES.length;i++){
                Fitness.Zone z=f.zones.get(Fitness.TYPES[i]);if(z==null)continue;
                space(panel,8);panel.addView(zoneAbility(Fitness.LABELS[i]+"心率",z,!Fitness.fresh(f.hrDate)),lp(M,W));
                shown++;
            }
            if(shown==0){space(panel,8);panel.addView(txt("暂无可用心率分区",13,sub,false));}
        }
        space(panel,12);
        LinearLayout ftp=col();clip(ftp,muted,18);pad(ftp,14,12);
        LinearLayout head=row();flex(head,label("骑行 FTP",15));
        head.addView(txt(f.ftp>0?f.ftp+" W":"暂无记录",f.ftp>0?24:14,f.ftp>0?primary:sub,true));
        ftp.addView(head,lp(M,W));
        if(f.ftp>0){
            StringBuilder meta=new StringBuilder();
            if(!f.rideDate.isEmpty())meta.append(f.rideDate).append(" · ");
            meta.append(f.source.isEmpty()?"佳明档案":f.source);
            if(!f.recent)meta.append(" · 已过期");
            TextView m=txt(meta.toString(),12,sub,false);
            m.setSingleLine(true);m.setAutoSizeTextTypeUniformWithConfiguration(8,12,1,2);
            space(ftp,3);ftp.addView(m,lp(M,W));
            space(ftp,10);
            float[] weights={55,20,15,15,15,30};
            int[] colors={0xff7999a3,0xff52a4d1,0xff27af89,0xfff19938,0xffdb5252,0xffa572de};
            AbilityBar bar=new AbilityBar(this,weights,new String[]{"Z1","Z2","Z3","Z4","Z5","Z6"},colors,sub);
            bar.setContentDescription("骑行功率区间条 Z1 至 Z6");
            ftp.addView(bar,lp(M,W));
            space(ftp,4);
            int lo=Math.round(f.ftp*.55f),hi=Math.round(f.ftp*.65f);
            TextView cap=txt("按 FTP 百分比划分 · 轻松骑参考 "+lo+"–"+hi+" W",11,sub,false);
            cap.setSingleLine(true);cap.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,2);
            ftp.addView(cap,lp(M,W));
        }else{
            space(ftp,3);ftp.addView(txt("同步骑行记录后显示功率区间",12,sub,false));
        }
        panel.addView(ftp,lp(M,W));
        space(panel,10);
        panel.addView(txt(f.hrDate.isEmpty()&&f.ftp<=0?"同步佳明后显示心率分区与骑行 FTP。":"随佳明同步更新；超过 90 天的档案仅作参考。",12,sub,false));
        space(panel,8);panel.addView(btn("更新心率与 FTP",R.drawable.ic_sync,()->sync(3),true),lp(M,W));
        add(panel,14);
    }
    void coachSettings(){
        SharedPreferences p=Coach.prefs(this);
        boolean enabled=p.contains("key");
        LinearLayout l=aiBox();
        l.addView(label("AI 运动分析",18));space(l,6);
        if(enabled){
            l.addView(txt(Coach.PROVIDERS[p.getInt("provider",0)]+"  ·  "+p.getString("model",""),14,primary,true));
            space(l,6);
        }
        l.addView(txt("运动详情与同路对比只发送指标摘要，不含名称、日期或轨迹。「我的路段」会用路线关键 GPS 查询附近城市和地名；启用 AI 命名时，再将这些地名与关键点发送给 AI。",14,sub,false));
        space(l,10);
        l.addView(btn(enabled?"更换供应商或密钥":"配置 AI 服务",0,()->{
            if(!busy)choose("选择 AI 供应商",Coach.PROVIDERS,p.getInt("provider",-1),this::coachDialog);
        },false),lp(M,W));
        if(enabled)l.addView(btn("关闭分析并移除密钥",0,()->new MaterialAlertDialogBuilder(this)
            .setTitle("移除本机 AI 密钥？").setMessage("停止新的分析。已发送的请求可能仍会完成。已保存的总结将保留，重新配置后可查看。")
            .setNegativeButton("取消",null).setPositiveButton("移除",(d,i)->task("正在移除",()->{
                Coach.remove(this);Daily.prefs(this).edit().remove("ai").remove("hash").apply();Daily.forget(this);return "已关闭 AI 分析";
            },true)).show(),true),lp(M,W));
        add(l,16);
    }
    void coachDialog(int provider){
        LinearLayout l=col();pad(l,24,10);
        l.addView(txt("模型名称",13,sub,true));
        EditText model=new EditText(this);model.setSingleLine();model.setTextSize(15);
        model.setText(Coach.MODELS[provider]);l.addView(model,lp(M,W));
        EditText key=new EditText(this);key.setHint("API Key");key.setSingleLine();key.setTextSize(15);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        key.setSaveEnabled(false);l.addView(key,lp(M,W));space(l,10);
        l.addView(txt("密钥由 Android Keystore 加密保存在本机。验证会向供应商发送简短测试消息。保存后，打开未分析的运动将把含心率配置和骑行 FTP 的汇总指标发给该服务，可能产生费用。新配置将替换当前密钥。",14,sub,false));
        ScrollView sc=new ScrollView(this);sc.addView(l);
        androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle(Coach.PROVIDERS[provider]).setView(sc).setPositiveButton("验证并开启",null).setNegativeButton("取消",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String raw=key.getText().toString().trim(),name=model.getText().toString().trim();
            if(!name.matches("[a-zA-Z0-9._:/-]{1,150}")){model.setError("请输入模型名称");return;}
            if(!raw.matches("[!-~]{8,1024}")){key.setError("请输入有效的 API 密钥");return;}
            key.setText("");dialog.dismiss();
            task("正在验证 AI 服务",()->{
                try{Coach.request(provider,name,raw,null);}
                catch(Coach.Failure e){return e.getMessage();}
                catch(Exception e){return "验证失败，请检查网络和模型设置";}
                try{Coach.save(this,provider,name,raw);}
                catch(Exception e){return "本机密钥保存失败，请检查设备安全设置";}
                return "已开启 AI 运动分析";
            },true);
        });
    }
    void coachCard(Track t,Analysis analysis){
        if(demo||t.id.startsWith("sample-")||!Coach.prefs(this).contains("key"))return;
        LinearLayout cardView=aiBox(),head=row();
        flex(head,label("AI 运动分析",17));
        TextView source=txt("",12,primary,true);head.addView(source);
        cardView.addView(head);space(cardView,8);
        TextView text=txt("",15,ink,false);text.setLineSpacing(d(3),1f);
        cardView.addView(text,lp(M,W));add(cardView,12);
        ProgressBar progress=new ProgressBar(this);head.addView(progress,lp(d(20),d(20)));
        progress.setVisibility(View.GONE);
        class Display {
            void saved(){
                text.setText(t.coachText);source.setText(t.coachSource+" · 仅供参考");
            }
            void load(boolean manual){
                if(detail!=t||!cardView.isEnabled())return;
                cardView.setEnabled(false);progress.setVisibility(View.VISIBLE);
                if(t.coachText==null){source.setText("");text.setText("正在分析本次运动…");}
                String data=CoachAgent.detailContext(MainActivity.this,t,analysis);
                String fingerprint;
                try{fingerprint=CoachAgent.fingerprint(data);}
                catch(Exception error){
                    progress.setVisibility(View.GONE);cardView.setEnabled(true);
                    if(t.coachText!=null)saved();
                    else text.setText("分析失败，请检查网络或模型设置。点击卡片可重试。");
                    return;
                }
                Coach.analyze(MainActivity.this,t.id,data,fingerprint,manual).thenAccept(result->runOnUiThread(()->{
                    if(isDestroyed()||detail!=t)return;
                    progress.setVisibility(View.GONE);cardView.setEnabled(true);
                    if(result==null||result.failed){
                        String msg=result==null?"运动记录已变更":result.text;
                        if(t.coachText!=null){saved();toast(msg+"，已保留原分析");}
                        else text.setText(msg+"。点击卡片可重试。");
                        return;
                    }
                    t.coachText=result.text;t.coachSource=result.source;saved();
                }));
            }
        }
        Display display=new Display();
        cardView.setOnClickListener(v->confirmRegenerate(" AI 运动分析",
            "将使用最新可用的运动指标再次请求 AI，可能产生费用。成功后会替换原分析。",()->display.load(true)));
        if(t.coachText!=null)display.saved();
        display.load(false);
    }
    void timeMachineCard(Track t){
        if(t.count<2||t.sport<1||t.sport>4)return;
        LinearLayout panel=box(card),head=row();
        flex(head,label("同路时光机",18));
        head.addView(txt("自动匹配",12,primary,true));panel.addView(head);
        space(panel,7);
        TextView status=txt("正在从历史轨迹里寻找同一条路…",14,sub,true);status.setLineSpacing(d(3),1);
        panel.addView(status);space(panel,9);
        MaterialButton open=btn("对比这两次",R.drawable.ic_arrow,()->{
            if(timeFor==t&&timeMatches!=null&&!timeMatches.isEmpty())openTimeMachine(t,timeMatches.get(0).route.track);
        },true);open.setVisibility(View.GONE);panel.addView(open,lp(M,W));
        add(panel,12);
        timeFor=t;timeMatches=null;int generation=++timeGeneration;
        boolean useDemo=demo;
        if(useDemo&&examples==null)examples=Track.examples();
        final List<Track> source=new ArrayList<>(useDemo?examples:all);
        final boolean demoMode=useDemo;
        Sync.io.execute(()->{
            try{
                ArrayList<RouteMemory.Route> routes=ensureRoutes(source,demoMode);
                List<RouteMemory.Match> matches=RouteMemory.matches(RouteMemory.from(t),routes);
                runOnUiThread(()->{
                    if(isDestroyed()||detail!=t||generation!=timeGeneration)return;
                    timeMatches=matches;
                    if(matches.isEmpty()){
                        status.setText("还没有找到同一条路线。再完成一次相同路线，就能和过去的自己对比。");
                        return;
                    }
                    RouteMemory.Match match=matches.get(0);
                    status.setText("第 "+(matches.size()+1)+" 次走这条路\n最接近的是 "+RouteMemory.day(match.route.track.start)+" · "+match.route.track.name);
                    open.setVisibility(View.VISIBLE);
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(isDestroyed()||detail!=t||generation!=timeGeneration)return;
                    status.setText("暂时无法匹配历史路线，请稍后再试。");
                });
            }
        });
    }
    void closeCompare(){
        compareGeneration++;compareAiGeneration++;
        comparePage=false;compareLoading=false;compareError=null;
        compareCurrent=null;compareOther=null;comparison=null;
        compareAiFingerprint=null;compareAiText=null;compareAiError=null;compareAiLoading=false;
        show();
        if(scroll!=null)scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,compareBackScroll);});
    }
    void openTimeMachine(Track current,Track otherMeta){
        if(current==null||otherMeta==null)return;
        compareBackScroll=scroll==null?0:scroll.getScrollY();
        int generation=++compareGeneration;
        comparePage=true;compareLoading=true;compareError=null;compareCurrent=current;compareOther=null;comparison=null;
        compareAiFingerprint=null;compareAiText=null;compareAiError=null;compareAiLoading=false;compareAiGeneration++;
        show();
        boolean useDemo=demo;
        final List<Track> snapshot=useDemo&&examples!=null?new ArrayList<>(examples):null;
        Sync.io.execute(()->{
            try{
                Track full=null;
                if(snapshot!=null)for(Track t:snapshot)if(t.id.equals(otherMeta.id)){full=t;break;}
                if(full==null)full=store.detail(otherMeta);
                RouteMemory.Compare result=RouteMemory.compare(current,full);
                final Track fullTrack=full;
                final RouteMemory.Compare cmp=result;
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=compareGeneration||!comparePage)return;
                    compareLoading=false;compareOther=fullTrack;comparison=cmp;
                    show();
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=compareGeneration||!comparePage)return;
                    compareLoading=false;compareError="无法读取这次运动，请返回重试。";show();
                });
            }
        });
    }
    void compareScreen(){
        if(compareCurrent==null||comparePage==false)return;
        add(subpageBar("同路时光机"),0);
        if(compareLoading){
            LinearLayout l=box(card);ProgressBar bar=new ProgressBar(this);l.addView(bar,lp(d(26),d(26)));space(l,10);
            l.addView(txt("正在加载历史路线并按里程对齐…",14,sub,false));add(l,14);return;
        }
        if(compareError!=null||comparison==null){
            add(txt(compareError==null?"没有可用的对比数据。":compareError,14,sub,false),16);
            add(btn("返回运动详情",0,this::closeCompare,true),12);return;
        }
        Track a=compareCurrent,b=compareOther;
        add(txt("本次 · "+a.day(),13,primary,true),8);
        add(txt("上次 · "+b.day()+" · "+b.name,13,sub,false),4);
        LinearLayout frame=new LinearLayout(this);frame.setOrientation(LinearLayout.VERTICAL);clip(frame,TrailView.NIGHT,24);pad(frame,0,0);
        FrameLayout mapBox=new FrameLayout(this);
        map=new TrailView(this,Arrays.asList(a,b),true,false,prefs.getInt("palette",0),resolvedBase());
        map.setRouteColors(0xff7ef0d0,0xffffb36b);
        mapBox.addView(map,new FrameLayout.LayoutParams(M,M));
        LinearLayout zoom=zoomButtons(false);
        FrameLayout.LayoutParams side=new FrameLayout.LayoutParams(W,W,Gravity.END|Gravity.CENTER_VERTICAL);side.setMarginEnd(d(10));
        mapBox.addView(zoom,side);
        frame.addView(mapBox,lp(M,d(252)));add(frame,14);
        LinearLayout legend=row();pad(legend,4,10);
        legend.addView(dot(0xff7ef0d0));space(legend,5);legend.addView(txt("本次",12,sub,true));space(legend,14);
        legend.addView(dot(0xffffb36b));space(legend,5);legend.addView(txt("上次",12,sub,true));space(legend,12);flex(legend,txt("按里程对齐",11,sub,false));
        add(legend,0);

        LinearLayout table=box(card);
        LinearLayout head=row();pad(head,0,4);
        flex(head,txt("",12,sub,true));head.addView(txt("本次",12,primary,true),new LinearLayout.LayoutParams(d(86),W));head.addView(txt("上次",12,sub,true),new LinearLayout.LayoutParams(d(86),W));
        table.addView(head);
        compareRow(table,"用时",duration(a.secs),duration(b.secs));
        compareRow(table,"配速 / 均速",a.pace(),b.pace());
        compareRow(table,"平均心率",a.hr>0?a.hr+" bpm":"—",b.hr>0?b.hr+" bpm":"—");
        add(table,12);
        TextView delta=txt(compareDelta(a,b),14,ink,true);delta.setLineSpacing(d(3),1);add(delta,12);

        if(!comparison.valid){
            add(txt("原始记录的时间戳不足，无法生成按里程对齐的曲线。",14,sub,false),16);
        }else{
            boolean bike=a.sport==2;
            float[] ra=new float[comparison.speedA.length],rb=new float[comparison.speedB.length];
            for(int i=0;i<ra.length;i++){
                ra[i]=rate(comparison.speedA[i],bike);rb[i]=rate(comparison.speedB[i],bike);
            }
            compareChart(bike?"速度对比":"配速对比",bike?"km/h":"配速",ra,rb,bike?false:true,bike?false:true);
            if(RouteMemory.has(comparison.hrA)&&RouteMemory.has(comparison.hrB))
                compareChart("心率对比","bpm",comparison.hrA,comparison.hrB,false,false);
            if(RouteMemory.has(comparison.powerA)&&RouteMemory.has(comparison.powerB))
                compareChart("功率对比","W",comparison.powerA,comparison.powerB,false,false);
            addSectionDelta(bike,ra,rb);
        }
        compareAiCard(comparison);
        add(txt("对比以同方向整条路线为基准。配速、心率会随天气、恢复和路线细节变化，只用于回看，不构成训练结论。",12,sub,false),16);
    }
    float rate(float speed,boolean bike){
        if(!Float.isFinite(speed)||speed<=.1f)return Float.NaN;
        return bike?speed*3.6f:1000f/speed;
    }
    void compareRow(LinearLayout table,String label,String a,String b){
        LinearLayout row=row();pad(row,0,8);
        flex(row,txt(label,14,sub,false));
        row.addView(txt(a,15,ink,true),new LinearLayout.LayoutParams(d(86),W));
        row.addView(txt(b,15,sub,true),new LinearLayout.LayoutParams(d(86),W));
        table.addView(row);
    }
    String compareDelta(Track a,Track b){
        if(a.secs<=0||b.secs<=0||a.meters<=0||b.meters<=0)return "这次与上次的路线已对齐。";
        double value;
        String main;
        if(a.sport==2){
            double sa=a.meters*3.6/a.secs,sb=b.meters*3.6/b.secs;
            value=sa-sb;
            main=Math.abs(value)<.05?"均速基本一致":(value>0?"快 ":"慢 ")+fmt("%.1f km/h",Math.abs(value));
        }else{
            double pa=a.secs*1000/a.meters,pb=b.secs*1000/b.meters;
            value=pa-pb;
            main=Math.abs(value)<1?"配速基本一致":(value<0?"快 ":"慢 ")+Math.round(Math.abs(value))+" 秒/km";
        }
        StringBuilder out=new StringBuilder("本次 vs 上次：").append(main);
        if(a.hr>0&&b.hr>0){
            int h=a.hr-b.hr;
            out.append(" · 平均心率").append(h==0?"相同":(h>0?"高 ":"低 ")+Math.abs(h)+" bpm");
        }
        if(Math.abs(a.meters-b.meters)>Math.max(a.meters,b.meters)*.03)
            out.append(" · 距离略有差异");
        return out.toString();
    }
    void compareChart(String title,String unit,float[] a,float[] b,boolean pace,boolean invert){
        LinearLayout l=box(card),head=row();
        flex(head,label(title,17));
        head.addView(dot(primary));space(head,4);head.addView(txt("本次",11,sub,true));space(head,9);
        head.addView(dot(0xffd9822b));space(head,4);head.addView(txt("上次",11,sub,true));
        l.addView(head,lp(M,W));space(l,8);
        l.addView(new CompareChart(this,a,b,primary,0xffd9822b,unit,pace,invert,sub),lp(M,d(148)));
        add(l,12);
    }
    View dot(int color){
        View v=new View(this);GradientDrawable g=new GradientDrawable();g.setShape(GradientDrawable.OVAL);g.setColor(color);v.setBackground(g);
        v.setLayoutParams(lp(d(9),d(9)));
        return v;
    }
    void addSectionDelta(boolean bike,float[] a,float[] b){
        float[] sa=RouteMemory.sections(a),sb=RouteMemory.sections(b);
        int best=-1;float magnitude=0;
        for(int i=0;i<sa.length;i++){
            if(!Float.isFinite(sa[i])||!Float.isFinite(sb[i]))continue;
            float d=sa[i]-sb[i];
            if(Math.abs(d)>magnitude){magnitude=Math.abs(d);best=i;}
        }
        TextView note=txt("同一条路按里程分为 8 段。",13,sub,false);add(note,14);
        if(best<0||magnitude<(bike?.15f:1f)){
            add(txt("本次与上次的区间表现比较接近。",14,ink,true),5);return;
        }
        float d=sa[best]-sb[best];
        String change;
        if(bike)change=(d>0?"快 ":"慢 ")+fmt("%.1f km/h",Math.abs(d));
        else change=(d<0?"快 ":"慢 ")+Math.round(Math.abs(d))+" 秒/km";
        add(txt("差异最大：第 "+(best+1)+" 段（"+fmt("%d–%d%%",best*100/8,(best+1)*100/8)+"）本次"+change,14,ink,true),5);
    }
    void compareAiCard(RouteMemory.Compare cmp){
        if(!Coach.prefs(this).contains("key"))return;
        String data=CoachAgent.compareContext(cmp),fp;
        try{fp=CoachAgent.fingerprint(data);}
        catch(Exception error){return;}
        if(!fp.equals(compareAiFingerprint)){
            compareAiFingerprint=fp;compareAiText=null;compareAiError=null;compareAiLoading=false;
            String cached=prefs.getString("compareAi:"+fp,"");
            if(!cached.isEmpty())compareAiText=cached;
        }
        if(compareAiText==null&&compareAiError==null&&!compareAiLoading)startCompareAi(data,fp);
        LinearLayout panel=aiBox(),head=row();
        flex(head,label("AI 差异解读",18));
        head.addView(txt("AI · 仅供参考",12,primary,true));panel.addView(head);
        space(panel,7);
        panel.addView(txt("只发送本次与上次的对比数值，不含轨迹、日期或活动名称。",12,sub,false));
        space(panel,8);
        if(compareAiText!=null){
            TextView ai=txt(compareAiText,15,ink,false);ai.setLineSpacing(d(3),1);panel.addView(ai,lp(M,W));
        }else if(compareAiLoading){
            LinearLayout loading=row();ProgressBar bar=new ProgressBar(this);loading.addView(bar,lp(d(20),d(20)));space(loading,9);
            loading.addView(txt("正在生成差异解读…",14,sub,false));panel.addView(loading);
        }else{
            panel.addView(txt(compareAiError==null?"暂时无法生成解读。":compareAiError,14,sub,false));
            space(panel,8);panel.addView(btn("重试",0,()->{
                if(!compareAiLoading&&compareAiFingerprint!=null){startCompareAi(data,fp);show();}
            },true),lp(M,W));
        }
        add(panel,14);
    }
    void startCompareAi(String data,String fp){
        if(compareAiLoading)return;
        compareAiLoading=true;compareAiError=null;int generation=++compareAiGeneration;
        Context app=getApplicationContext();
        Coach.workers.execute(()->{
            try{
                String text=Coach.compare(app,data);
                Sync.prefs(app).edit().putString("compareAi:"+fp,text).apply();
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=compareAiGeneration||!comparePage)return;
                    compareAiLoading=false;compareAiText=text;show();
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(isDestroyed()||generation!=compareAiGeneration||!comparePage)return;
                    compareAiLoading=false;compareAiError=error instanceof Coach.Failure?error.getMessage():"AI 解读失败，请检查网络或模型设置";
                    show();
                });
            }
        });
    }
    void settings(){
        top("我的",0,"",null);
        LinearLayout routes=row();clip(routes,card,24);pad(routes,18,16);
        LinearLayout routeText=col();
        routeText.addView(label("我的路段",17));space(routeText,5);
        routeText.addView(txt("常走路段 · AI 命名",13,sub,false),lp(M,W));
        flex(routes,routeText);routes.addView(txt("查看  ›",14,primary,true));
        routes.setOnClickListener(v->openSegments());
        add(routes,14);
        LinearLayout colors=box(card);colors.addView(label("应用配色",18));space(colors,6);
        colors.addView(txt(themeIndex==0&&android.os.Build.VERSION.SDK_INT<31?"当前系统低于 Android 12，自动模式使用松林绿。":"自动模式使用系统动态配色，浅色与深色随系统切换。",13,sub,false));
        space(colors,8);
        colors.addView(btn(schemes[themeIndex]+"  ▾",0,()->choose("应用配色",schemes,themeIndex,i->{
            if(i!=themeIndex){prefs.edit().putInt("scheme",i).apply();recreate();}
        }),true),lp(M,W));add(colors,14);
        coachSettings();
        dailySettings();
        LinearLayout l=box(card);boolean connected=prefs.contains("key");
        l.addView(label("Garmin Connect",20));space(l,8);
        l.addView(txt(connected?(prefs.getBoolean("cn",true)?"中国区":"国际区")+"  ·  "+prefs.getString("status","密钥已保存在本机"):"连接后先读取最近 3 条活动，后续同步范围由你选择。",14,sub,false));
        space(l,14);
        if(connected){
            l.addView(btn("同步最近 3 条",R.drawable.ic_sync,()->sync(0),false),lp(M,W));
            l.addView(btn("增量同步",0,()->sync(1),true),lp(M,W));
            l.addView(btn("下载全部历史",R.drawable.ic_down,()->new MaterialAlertDialogBuilder(this)
                .setTitle("下载全部可用的活动？").setMessage("将逐页下载原始文件，可能消耗大量流量和时间。建议使用 Wi-Fi 并保持应用开启。再次执行时会跳过已下载的活动。")
                .setNegativeButton("取消",null).setPositiveButton("下载",(a,b)->sync(2)).show(),true),lp(M,W));
            space(l,8);MaterialSwitch sw=new MaterialSwitch(this);sw.setText("启动时自动增量同步");sw.setTextColor(ink);sw.setChecked(Sync.launchAutoOn(this));sw.setOnCheckedChangeListener((v,on)->Sync.setLaunchAuto(this,on));l.addView(sw,lp(M,W));
            l.addView(txt("开启后，每次启动应用自动同步上次同步日期前 7 天内的新活动；默认关闭。",13,sub,false));
            space(l,12);l.addView(btn("断开连接",0,()->new MaterialAlertDialogBuilder(this).setTitle("清除本机密钥？").setMessage("本机运动能力档案将清除，已下载的运动将保留。若要撤销密钥，请同时前往佳明网站。")
                .setNegativeButton("取消",null).setPositiveButton("断开",(a,b)->task("正在断开",()->{Sync.key(this,"",true);return "已断开";},true)).show(),true),lp(M,W));
        }else l.addView(btn("连接佳明",R.drawable.ic_sync,this::connect,false),lp(M,W));
        add(l,18);if(connected)fitnessCard();heading("本机数据",null,null);l=box(card);
        l.addView(label(all.size()+" 条运动",18));space(l,6);
        l.addView(txt("导入 FIT、GPX、ZIP 或迹野备份。重复文件会自动跳过。备份包含原始轨迹，未加密，不包含密钥或 AI 总结。",14,sub,false));
        space(l,14);l.addView(btn("导入或恢复",R.drawable.ic_upload,this::pick,true),lp(M,W));
        if(!all.isEmpty())l.addView(btn("导出本机备份",R.drawable.ic_down,()->create("application/zip","迹野备份-"+LocalDate.now()+".zip",BACKUP),true),lp(M,W));
        MaterialButton erase=btn("删除本机所有数据",R.drawable.ic_trash,this::confirmEraseLocal,true);
        int error=tone(com.google.android.material.R.attr.colorError);
        erase.setTextColor(error);
        erase.setIconTint(android.content.res.ColorStateList.valueOf(error));
        l.addView(erase,lp(M,W));
        add(l,12);
        add(btn(demo?"退出示例":"查看示例轨迹",R.drawable.ic_map,()->{demo=!demo;sport=period=0;go(0);},true),14);
        add(txt("迹野  1.1.0   ·   个人非商业使用\n解析使用 Garmin FIT SDK，地形底图可选。",13,sub,false),22);
        TextView osm=txt("© OpenStreetMap contributors  ↗",13,primary,true);osm.setOnClickListener(v->link("https://www.openstreetmap.org/copyright"));add(osm,7);
    }
    void confirmEraseLocal(){
        if(busy){toast("请等待当前任务完成");return;}
        new MaterialAlertDialogBuilder(this).setTitle("删除本机所有运动数据？")
                .setMessage("将永久清空本机的运动记录、轨迹和原始文件，并关闭启动时自动同步。佳明账号、应用偏好和已导出的备份会保留。")
                .setNegativeButton("取消",null)
                .setPositiveButton("删除", (dialog,which)->{
                    if(busy){toast("请等待当前任务完成");return;}
                    Sync.setLaunchAuto(this,false);
                    clearSegmentMetadata();
                    task("正在清空本机数据",()->{
                        prefs.edit().remove("last").remove("status").apply();
                        Daily.prefs(this).edit().remove("hash").remove("choice").remove("attempt").apply();
                        Daily.forget(this);
                        Fitness.clear(this);
                        int leftover=store.deleteAll();
                        return leftover==0?"已清空本机运动数据":"运动记录已清空，部分文件未能删除，请重试";
                    },true);
                }).show();
    }
    void link(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){toast("未找到浏览器");}}
    void connect(){
        if(busy)return;
        LinearLayout l=col();pad(l,24,8);
        RadioGroup group=new RadioGroup(this);group.setOrientation(LinearLayout.HORIZONTAL);
        for(String name:new String[]{"中国区","国际区"}){RadioButton b=new RadioButton(this);b.setId(View.generateViewId());b.setText(name);group.addView(b);}
        group.check(group.getChildAt(0).getId());l.addView(group);
        l.addView(txt("选择创建个人密钥时使用的站点。密钥由 Android Keystore 加密保存在本机。",14,sub,false));space(l,10);
        EditText key=new EditText(this);key.setHint("Personal API Key");key.setSingleLine();key.setTextSize(15);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);key.setSaveEnabled(false);l.addView(key,lp(M,W));
        TextView get=txt("前往佳明创建密钥  ↗",14,primary,true);pad(get,0,12);l.addView(get);
        get.setOnClickListener(v->link("https://connect.garmin."+(group.getChildAt(0).getId()==group.getCheckedRadioButtonId()?"cn":"com")+"/app/settings/personalApiToken"));
        androidx.appcompat.app.AlertDialog a=new MaterialAlertDialogBuilder(this).setTitle("连接佳明").setView(l).setNegativeButton("取消",null).setPositiveButton("读取最近 3 条",null).create();
        a.show();a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        a.getButton(-1).setOnClickListener(v->{
            String value=key.getText().toString().trim();
            if(value.isEmpty()||value.contains("\n")||value.contains("\r")){key.setError("请输入有效密钥");return;}
            boolean cn=group.getChildAt(0).getId()==group.getCheckedRadioButtonId();
            key.setText("");a.dismiss();
            task("正在连接佳明",()->{Sync.key(this,value,cn);return Sync.runSync(this,0,this::report);},true);
        });
    }
    void sync(int mode){
        if(busy)return;
        stop=false;
        progress.setOnClickListener(v->{stop=true;progress.setText("正在停止同步…");});
        task("正在同步  ·  点此停止",()->Sync.runSync(this,mode,msg->{
            if(!stop)report(msg+"  ·  点此停止");
        },()->stop),true);
    }
    interface Action {String call()throws Exception;}
    void report(String s){runOnUiThread(()->progress.setText(s));}
    void task(String title,Action action,boolean refresh){
        if(busy){toast("请等待当前任务完成");return;}
        busy=true;progress.setText(title);progress.setVisibility(View.VISIBLE);
        Sync.io.execute(()->{
            String message;boolean ok;
            try{message=action.call();ok=true;}catch(Exception e){message="未能完成，请检查文件格式、可用空间或权限";ok=false;}
            String msg=message;boolean success=ok;
            runOnUiThread(()->{
                if(isDestroyed())return;
                busy=false;progress.setOnClickListener(null);progress.setVisibility(View.GONE);
                if(refresh&&success){demo=false;detail=null;detailReturnSegment=null;period=0;sport=0;reload();}
                if(!msg.isEmpty())toast(msg);
            });
        });
    }
    void pick(){
        if(busy)return;
        Intent in=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        startActivityForResult(in,IMPORT);
    }
    void create(String type,String title,int code){
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE,title),code);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null)return;
        Uri uri=data.getData();
        if(code==IMPORT){
            ArrayList<Uri> items=new ArrayList<>();
            if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)items.add(data.getClipData().getItemAt(i).getUri());
            else if(uri!=null)items.add(uri);
            task("正在导入",()->{
                int[] n={0,0,0};
                for(Uri item:items)try(InputStream in=getContentResolver().openInputStream(item)){
                    FilesIO.visit(in,b->{
                        try{if(store.add(b,null,null,0))n[0]++;else n[1]++;}catch(Exception e){n[2]++;}
                        if((n[0]+n[1]+n[2])%10==0)report("已导入 "+n[0]+" 条");
                    });
                }catch(Exception e){n[2]++;}
                return n[0]+n[1]+n[2]==0?"未找到 FIT、GPX 或备份记录":fmt("导入 %d 条 · 重复 %d 条 · 失败 %d 条",n[0],n[1],n[2]);
            },true);
        }else if(code==BACKUP&&uri!=null)task("正在备份",()->{
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){store.backup(out);}return "备份已保存";
        },false);
        else if(code==EXPORT&&uri!=null&&map!=null&&map.getWidth()>0){
            Bitmap b=Bitmap.createBitmap(map.getWidth(),map.getHeight(),Bitmap.Config.ARGB_8888);
            map.draw(new Canvas(b));
            task("正在导出",()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException();}
                finally{b.recycle();}return "热力图已保存";
            },false);
        }
    }
}
