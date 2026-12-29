package com.mkf.foldspace;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.Intent;
import android.os.PowerManager;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.mkf.foldspace.WorkspacePolicy.*;

/** Shared immersive surface with an uncluttered hero and four-app pages below the hinge. */
public final class SpacePanel extends FrameLayout {
    public interface Actions extends SettingsPanel.Actions {void launch(AppCatalog.App app);void close();}
    private final Actions actions;
    private final LinearLayout top,bottom,cards,footer;
    private final FrameLayout gridPages;
    private final HorizontalScrollView carousel;
    private final GridPager gridPager;
    private final FrameLayout playerControls,settingsLayer,lowerApp,pairToolbar;
    private final TextView pageMarker;
    private final ArrayList<AppCatalog.App> apps=new ArrayList<>();
    private AppHostView host,gameHost;
    private HoverRotation rotation;
    private String category="视频";
    private boolean switchingUpper,pairMode,sidebarExpanded,disposalFinished,disposalFinishing;
    private int pendingReleases;
    private final ArrayList<Runnable> disposalCallbacks=new ArrayList<>();
    private int switchDirection;
    private final ArrayList<AppCatalog.App> allApps=new ArrayList<>();
    private TextView videoTab,gameTab,catalogBack;
    private SettingsPanel settingsPanel;
    private boolean disposed,catalogLoaded,sensorAvailable;
    private float angle=Float.NaN;
    private int lastWidth,lastHeight,insetTop,insetBottom;
    private final AppCatalog.Callback catalog=this::onCatalog;
    private int[] kinds=new int[0];
    private int dataVersion, gridVersion=-1, gridWidth, gridHeight, visibleGrid=-1;
    private int cardVersion=-1, cardWidth, recentVersion=-1;
    private int markedPage=-1,markedCount=-1,restorePage=-1;
    private final int[] lastPage={0,0};
    private final ArrayList<AppCatalog.App> featured=new ArrayList<>();
    private final Runnable renderDirectory=()->{if(!disposed){refreshCards();refreshGrid();}};
    private final Runnable syncGrid=this::syncWindow;
    private final boolean overlayWindow;
    static final String SIMPLE_GLASS="simple_glass", SWIPE_APPS="swipe_apps";
    private boolean simpleGlass,swipeApps,powerRegistered;
    private final BroadcastReceiver power=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){refreshOptions();}
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener options=(p,key)->{
        if(SIMPLE_GLASS.equals(key) || SWIPE_APPS.equals(key))refreshOptions();
    };
    private final TextView hint;
    private final int ink=SpaceStyle.INK,muted=SpaceStyle.MUTED;

    public SpacePanel(Context context,Actions actions,boolean overlay){
        super(context);this.actions=actions;overlayWindow=overlay;setBackground(new Atmosphere());setFocusableInTouchMode(true);
        top=column();bottom=column();addView(top,new FrameLayout.LayoutParams(-1,-2));
        lowerApp=new FrameLayout(context){
            @Override public boolean dispatchTouchEvent(MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN
                        && (settingsPanel!=null || bottom.getVisibility()==VISIBLE || disposed))return true;
                return super.dispatchTouchEvent(event);
            }
        };
        addView(lowerApp,new FrameLayout.LayoutParams(-1,-2));addView(bottom,new FrameLayout.LayoutParams(-1,-2));
        carousel=new HeroPager(context);carousel.setHorizontalScrollBarEnabled(false);carousel.setClipToPadding(false);
        cards=row();carousel.addView(cards,new HorizontalScrollView.LayoutParams(-2,-1));top.addView(carousel,new LinearLayout.LayoutParams(-1,0,1));
        hint=text("",11,muted);hint.setGravity(Gravity.CENTER);top.addView(hint,new LinearLayout.LayoutParams(-1,dp(24)));

        gridPager=new GridPager(context);gridPager.setHorizontalScrollBarEnabled(false);gridPager.setFillViewport(true);gridPager.setClipToPadding(false);
        gridPages=new FrameLayout(context);gridPager.addView(gridPages,new HorizontalScrollView.LayoutParams(-2,-1));bottom.addView(gridPager,new LinearLayout.LayoutParams(-1,0,1));
        gridPages.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(restorePage>=0 && !disposed){gridPager.removeCallbacks(syncGrid);gridPager.post(syncGrid);}
        });
        footer=row();footer.setGravity(Gravity.CENTER_VERTICAL);
        TextView close=SpaceStyle.button(context,overlay?"收起":"关闭");close.setContentDescription(overlay?"收起，等待下次半展开":"关闭界面");catalogBack=close;close.setOnClickListener(v->{if(host!=null || gameHost!=null)showRuntime();else actions.close();});footer.addView(close,new LinearLayout.LayoutParams(dp(66),dp(48)));
        videoTab=SpaceStyle.button(context,"视频");gameTab=SpaceStyle.button(context,"游戏");
        videoTab.setOnClickListener(v->showCatalog("视频"));gameTab.setOnClickListener(v->showCatalog("游戏"));
        for(TextView tab:new TextView[]{videoTab,gameTab}){LinearLayout.LayoutParams tabParams=new LinearLayout.LayoutParams(dp(58),dp(48));tabParams.leftMargin=dp(6);footer.addView(tab,tabParams);}
        TextView pair=SpaceStyle.button(context,"双开");pair.setContentDescription("启动上视频、下游戏组合");pair.setOnClickListener(v->startPair());LinearLayout.LayoutParams pairParams=new LinearLayout.LayoutParams(dp(58),dp(48));pairParams.leftMargin=dp(6);footer.addView(pair,pairParams);
        LinearLayout.LayoutParams rotateParams=new LinearLayout.LayoutParams(dp(58),dp(48));rotateParams.leftMargin=dp(6);footer.addView(rotationButton(),rotateParams);
        pageMarker=text("",11,muted);pageMarker.setGravity(Gravity.CENTER);footer.addView(pageMarker,new LinearLayout.LayoutParams(0,-1,1));
        TextView settings=SpaceStyle.button(context,"设置");settings.setContentDescription("打开下半屏设置");settings.setOnClickListener(v->showSettings());footer.addView(settings,new LinearLayout.LayoutParams(dp(76),dp(48)));
        LinearLayout.LayoutParams footerParams=new LinearLayout.LayoutParams(-1,dp(48));footerParams.topMargin=dp(12);bottom.addView(footer,footerParams);

        playerControls=new FrameLayout(context);playerControls.setVisibility(GONE);addView(playerControls,new FrameLayout.LayoutParams(-1,-2));
        pairToolbar=new FrameLayout(context);pairToolbar.setVisibility(GONE);addView(pairToolbar,new FrameLayout.LayoutParams(-1,-2));
        settingsLayer=new FrameLayout(context);settingsLayer.setClickable(true);settingsLayer.setVisibility(GONE);addView(settingsLayer,new FrameLayout.LayoutParams(-1,-2));
        AppCatalog.subscribe(context,catalog);
        AppCatalog.prefs(context).registerOnSharedPreferenceChangeListener(options);
        refreshOptions();
        setOnApplyWindowInsetsListener((v,insets)->{Insets cutout=insets.getInsets(WindowInsets.Type.displayCutout());insetTop=cutout.top;insetBottom=cutout.bottom;arrange(getWidth(),getHeight());return insets;});
        RootAccess.attach(this);
    }
    private void onCatalog(List<AppCatalog.App> result){
        if(disposed)return;
        catalogLoaded=true;
        allApps.clear();allApps.addAll(result);
        kinds=AppCatalog.kinds(allApps);
        cardVersion=-1;
        filterApps();scheduleDirectory();
    }
    private void scheduleDirectory(){
        if(disposed)return;
        removeCallbacks(renderDirectory);
        post(renderDirectory);
    }
    public void dispose(){dispose(null);}
    boolean simpleGlass(){return simpleGlass;}
    boolean dynamicBackdrop(){return !simpleGlass && !disposed && gameHost!=null && settingsPanel==null && bottom.getVisibility()!=VISIBLE && pairToolbar.getVisibility()==VISIBLE;}
    private void refreshOptions(){
        if(disposed)return;
        SharedPreferences p=AppCatalog.prefs(getContext());
        boolean simple=p.getBoolean(SIMPLE_GLASS,false) || getContext().getSystemService(PowerManager.class).isPowerSaveMode();
        boolean swipe=p.getBoolean(SWIPE_APPS,true);
        if(swipeApps!=swipe){
            swipeApps=swipe;
            if(host!=null)host.setAppSwipeListener(swipeApps?this::switchUpperApp:null);
        }
        if(simpleGlass!=simple){
            simpleGlass=simple;
            LiquidGlassDrawable.releaseScene(this);
            if(gameHost!=null)gameHost.releaseBackdrop();
            invalidateGlass(this);
        }
        refreshSettings();
    }
    void snapshotReady(){
        if(!dynamicBackdrop())return;
        LiquidGlassDrawable.invalidateScene(this);
        invalidateGlass(pairToolbar);
    }
    private void invalidateGlass(View view){
        if(view instanceof GlassButton || view instanceof GlassLayout || view instanceof GlassToggle
                || view instanceof HeroCard || view.getBackground() instanceof LiquidGlassDrawable)view.invalidate();
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)invalidateGlass(group.getChildAt(i));
        }
    }
    @Override protected void onDetachedFromWindow(){
        stopPowerListener();
        LiquidGlassDrawable.releaseScene(this);super.onDetachedFromWindow();
    }
    private void stopPowerListener(){
        if(powerRegistered){getContext().unregisterReceiver(power);powerRegistered=false;}
    }
    public void dispose(Runnable completion){
        if(completion!=null){if(disposalFinished){post(completion);return;}disposalCallbacks.add(completion);}
        if(disposed)return;disposed=true;top.animate().cancel();lowerApp.animate().cancel();pairToolbar.animate().cancel();settingsLayer.removeAllViews();settingsPanel=null;
        AppCatalog.unsubscribe(catalog);removeCallbacks(renderDirectory);gridPager.removeCallbacks(syncGrid);
        AppCatalog.prefs(getContext()).unregisterOnSharedPreferenceChangeListener(options);stopPowerListener();
        RootAccess.detach(this);
        pendingReleases=(host!=null?1:0)+(gameHost!=null?1:0);
        if(pendingReleases==0)finishDisposal();else{
            if(host!=null)host.dispose(this::hostReleased);
            if(gameHost!=null)gameHost.dispose(this::hostReleased);
        }
    }
    private void hostReleased(){if(--pendingReleases==0)finishDisposal();}
    private void finishDisposal(){
        if(disposalFinishing)return;disposalFinishing=true;
        if(rotation!=null){HoverRotation old=rotation;rotation=null;old.close(this::completeDisposal);}else completeDisposal();
    }
    private void completeDisposal(){
        if(disposalFinished)return;disposalFinished=true;
        ArrayList<Runnable> callbacks=new ArrayList<>(disposalCallbacks);disposalCallbacks.clear();for(Runnable done:callbacks)done.run();
    }
    public void status(float value,boolean hover,boolean available){
        angle=value;sensorAvailable=available;if(settingsPanel!=null)settingsPanel.fold(value,available);
    }
    public void suspendRotation(){if(rotation!=null){rotation.close();rotation=null;}refreshRotationButtons(this);}
    private boolean rotated(){return rotation!=null && !rotation.isClosed();}
    private String rotationLabel(){return rotated()?(rotation.isPending()?"旋转中":"还原"):"横屏";}
    private String rotationDescription(){return !rotated()?"手动切换为横屏":rotation.isPending()?"正在切换横屏，点击取消":"撤回手动横屏，跟随原方向";}
    private TextView rotationButton(){
        TextView button=SpaceStyle.button(getContext(),rotationLabel());button.setTag("manual-orientation");button.setContentDescription(rotationDescription());button.setOnClickListener(v->toggleRotation());return button;
    }
    private void toggleRotation(){
        if(disposed)return;
        if(rotated())suspendRotation();else{rotation=new HoverRotation(this,()->{if(!disposed)refreshRotationButtons(this);});rotation.start();refreshRotationButtons(this);}
    }
    private void refreshRotationButtons(View view){
        if(view instanceof TextView && "manual-orientation".equals(view.getTag())){
            TextView label=(TextView)view;
            if(!rotationLabel().contentEquals(label.getText()))label.setText(rotationLabel());
            view.setContentDescription(rotationDescription());
        }
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)refreshRotationButtons(group.getChildAt(i));}
    }
    public void refreshRecents(){AppCatalog.retryIfNeeded();scheduleDirectory();refreshSettings();}
    public void refreshSettings(){if(settingsPanel!=null)settingsPanel.refresh();}
    void backendChanged(){
        if(disposed)return;
        pairMode=false;sidebarExpanded=false;
        if(host!=null || gameHost!=null){
            closeUpper();closeGame();
            playerControls.removeAllViews();playerControls.setVisibility(GONE);
            pairToolbar.removeAllViews();pairToolbar.setVisibility(GONE);
            bottom.setBackground(null);bottom.setVisibility(VISIBLE);
            catalogBack.setText(overlayWindow?"收起":"关闭");catalogBack.setContentDescription("关闭界面");
            arrange(getWidth(),getHeight());refreshCards();refreshGrid();
        }
        refreshSettings();
    }
    public void showSettings(){
        if(disposed || settingsPanel!=null)return;
        LiquidGlassDrawable.invalidateScene(this);
        cancelSwitch();
        if(host!=null)host.cancelInput();
        if(gameHost!=null)gameHost.cancelInput();
        settingsPanel=new SettingsPanel(getContext(),actions,this::hideSettings,rotationButton());settingsPanel.fold(angle,sensorAvailable);
        bottom.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        playerControls.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        pairToolbar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        settingsLayer.addView(settingsPanel,new FrameLayout.LayoutParams(-1,-1));settingsLayer.setVisibility(VISIBLE);settingsLayer.bringToFront();
        settingsPanel.setAlpha(0);settingsPanel.setTranslationY(dp(8));settingsPanel.animate().alpha(1).translationY(0).setDuration(180).start();settingsPanel.requestFocus();
    }
    public boolean hideSettings(){
        if(settingsPanel==null)return false;
        settingsPanel.animate().cancel();settingsLayer.removeAllViews();settingsLayer.setVisibility(GONE);settingsPanel=null;
        bottom.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        playerControls.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        pairToolbar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        LiquidGlassDrawable.invalidateScene(this);
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){if(settingsPanel!=null && event.getKeyCode()==KeyEvent.KEYCODE_BACK){if(event.getAction()==KeyEvent.ACTION_UP)hideSettings();return true;}return super.dispatchKeyEvent(event);}
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);arrange(w,h);}
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(!powerRegistered && !disposed){
            IntentFilter filter=new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            if(android.os.Build.VERSION.SDK_INT>=33)getContext().registerReceiver(power,filter,Context.RECEIVER_NOT_EXPORTED);
            else getContext().registerReceiver(power,filter);
            powerRegistered=true;
            refreshOptions();
        }
        post(()->ImmersiveMode.apply(this));
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused){post(()->ImmersiveMode.apply(this));refreshSettings();}}
    private static void place(View view, int[] bounds, int offset) {
        FrameLayout.LayoutParams old=(FrameLayout.LayoutParams)view.getLayoutParams();
        if(old.width==bounds[offset+2] && old.height==bounds[offset+3]
                && old.leftMargin==bounds[offset] && old.topMargin==bounds[offset+1])return;
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                bounds[offset + 2], bounds[offset + 3], Gravity.TOP | Gravity.LEFT);
        params.leftMargin = bounds[offset];
        params.topMargin = bounds[offset + 1];
        view.setLayoutParams(params);
    }
    private void arrange(int w,int h){
        if(w<=0 || h<=0)return;
        LiquidGlassDrawable.invalidateScene(this);
        int[] bounds = WorkspaceNative.layout(w, h, getResources().getDisplayMetrics().density,
                insetTop, insetBottom, host != null, sidebarExpanded);
        place(top, bounds, 0);
        place(bottom, bounds, 4);
        fitFooter(bounds[6]);
        place(playerControls, bounds, 4);
        place(settingsLayer, bounds, 4);
        place(lowerApp, bounds, 8);
        place(pairToolbar, bounds, 12);
        if(lastWidth!=w || lastHeight!=h){lastWidth=w;lastHeight=h;scheduleDirectory();}
    }
    // The Find N2 cover display has about 340 dp inside the directory margins.
    // Give every action a share of the available width before laying out the pager.
    private void fitFooter(int available){
        boolean compact=available<dp(448);
        boolean showPage=available>=dp(380);
        pageMarker.setVisibility(showPage?VISIBLE:GONE);
        int[] wide={66,58,58,58,58,0,76};
        for(int i=0;i<wide.length;i++){
            View child=footer.getChildAt(i);
            LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)child.getLayoutParams();
            boolean marker=child==pageMarker;
            int width=compact?0:dp(wide[i]);
            float weight=compact?(marker?.7f:1f):(marker?1f:0f);
            int gap=i==0 || marker?0:dp(compact?4:6);
            if(params.width==width && params.weight==weight && params.leftMargin==gap)continue;
            params.width=width;params.weight=weight;params.leftMargin=gap;
            child.setLayoutParams(params);
        }
    }
    private void refreshCards(){
        if(disposed || getWidth()==0 || host!=null)return;
        int width=Math.max(1,top.getLayoutParams().width-(allApps.size()<2?0:dp(24)));
        int revision=AppCatalog.recentsVersion();
        if(cardVersion>=0 && width==cardWidth && revision==recentVersion)return;
        List<AppCatalog.App> next=AppCatalog.featured(getContext(),allApps);
        recentVersion=revision;
        if(cardVersion>=0 && width==cardWidth && next.equals(featured))return;
        int page=WorkspaceNative.visiblePage(carousel.getScrollX(),Math.max(1,cardWidth+dp(12)),featured.size());
        if(!next.equals(featured))page=0;
        cardVersion=dataVersion;cardWidth=width;featured.clear();featured.addAll(next);
        cards.removeAllViews();
        for(AppCatalog.App app:featured){
            HeroCard card=new HeroCard(getContext(),app);card.setContentDescription("打开"+app.label);
            card.setClickable(true);card.setFocusable(true);card.setOnClickListener(v->open(app));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width,-1);p.rightMargin=next.size()<2?0:dp(12);cards.addView(card,p);
        }
        if(allApps.isEmpty()){
            TextView empty=text(catalogLoaded?"未找到视频或游戏应用":"正在读取应用…",16,ink);
            empty.setGravity(Gravity.CENTER);cards.addView(empty,new LinearLayout.LayoutParams(width,-1));
        }
        hint.setText(featured.size()>1?"常用应用 · 左右滑动":featured.isEmpty()?"":"常用应用");
        final int x=page*(width+dp(12));
        carousel.post(()->{if(!disposed && width==cardWidth)carousel.scrollTo(x,0);});
    }

    private void refreshGrid(){
        if(disposed || bottom.getVisibility()!=VISIBLE)return;
        int width=gridPager.getWidth(),height=gridPager.getHeight();
        if(width<=0 || height<=0)return;
        if(gridVersion==dataVersion && width==gridWidth && height==gridHeight)return;
        gridWidth=width;gridHeight=height;gridVersion=dataVersion;
        int pages=WorkspaceNative.pages(apps.size());
        int page=Math.min(pages-1,lastPage[kind(category)]);
        restorePage=page;
        gridPages.removeAllViews();
        gridPages.setLayoutParams(new HorizontalScrollView.LayoutParams(width*pages,height));
        gridPages.setMinimumWidth(width*pages);
        fillWindow(page);
        gridPager.removeCallbacks(syncGrid);
        gridPager.post(syncGrid);
    }
    private void syncWindow(){
        if(disposed || gridWidth==0 || gridVersion!=dataVersion || gridPager.getWidth()!=gridWidth)return;
        if(restorePage>=0){
            // A scroll before the strip has been measured would snap to the previous end.
            if(gridPages.getWidth()!=gridWidth*WorkspaceNative.pages(apps.size()))return;
            int x=restorePage*gridWidth;
            restorePage=-1;
            gridPager.scrollTo(x,0);
        }
        int page=WorkspaceNative.visiblePage(gridPager.getScrollX(),gridWidth,WorkspaceNative.pages(apps.size()));
        if(page!=visibleGrid)fillWindow(page);
    }
    // The strip keeps its full scroll range. Each page holds at most four tiles,
    // and only the current page and its direct neighbours have Android views.
    private void fillWindow(int page){
        visibleGrid=page;lastPage[kind(category)]=page;
        int count=WorkspaceNative.pages(apps.size());
        for(int i=gridPages.getChildCount()-1;i>=0;i--){
            View child=gridPages.getChildAt(i);
            if(Math.abs((Integer)child.getTag()-page)>1)gridPages.removeViewAt(i);
        }
        for(int p=Math.max(0,page-1);p<=Math.min(count-1,page+1);p++){
            if(gridPages.findViewWithTag(p)!=null)continue;
            GridLayout grid=new GridLayout(getContext());grid.setTag(p);
            grid.setColumnCount(2);grid.setRowCount(2);grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
            FrameLayout.LayoutParams position=new FrameLayout.LayoutParams(gridWidth,gridHeight,Gravity.TOP|Gravity.LEFT);
            position.leftMargin=p*gridWidth;
            gridPages.addView(grid,position);
            if(apps.isEmpty()){
                TextView empty=text(catalogLoaded?"暂无"+category+"应用":"正在读取应用…",14,muted);
                empty.setGravity(Gravity.CENTER);
                grid.addView(empty,new GridLayout.LayoutParams(GridLayout.spec(0,2,1f),GridLayout.spec(0,2,1f)));continue;
            }
            boolean compact=gridHeight<dp(212);
            int spacing=dp(compact?3:6);
            for(int slot=0;slot<4;slot++){
                int index=p*4+slot;
                View tile=index<apps.size()?appTile(apps.get(index),compact):new View(getContext());
                GridLayout.LayoutParams cell=new GridLayout.LayoutParams(GridLayout.spec(slot/2,1f),GridLayout.spec(slot%2,1f));
                cell.width=0;cell.height=0;
                cell.leftMargin=slot%2==0?0:spacing;cell.rightMargin=slot%2==0?spacing:0;
                cell.topMargin=slot<2?0:spacing;cell.bottomMargin=slot<2?spacing:0;
                grid.addView(tile,cell);
            }
        }
        if(markedPage==page && markedCount==count)return;
        markedPage=page;markedCount=count;
        pageMarker.setText(count>1?(page+1)+" / "+count:"");
        pageMarker.setContentDescription(count>1?"第"+(page+1)+"页，共"+count+"页":null);
        gridPager.setContentDescription(category+"应用，第"+(page+1)+"页，共"+count+"页，左右滑动翻页");
    }
    private View appTile(AppCatalog.App app,boolean compact){
        LinearLayout tile=new GlassLayout(getContext());tile.setOrientation(compact?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);int pad=dp(compact?6:9);tile.setPadding(pad,pad,pad,pad);
        tile.setClickable(true);tile.setFocusable(true);
        int iconSize=compact?Math.max(dp(20),Math.min(dp(36),gridHeight/2-dp(18))):dp(44);
        ImageView icon=new ImageView(getContext());
        Bitmap bitmap=AppCatalog.icon(app,icon);
        if(bitmap==null)icon.setImageResource(R.drawable.ic_space);else icon.setImageBitmap(bitmap);
        tile.addView(icon,new LinearLayout.LayoutParams(iconSize,iconSize));
        TextView label=text(app.label,compact?13:14,ink);
        label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(compact?-2:-1,-2);
        if(compact)labelParams.leftMargin=dp(8);else labelParams.topMargin=dp(8);
        tile.addView(label,labelParams);
        tile.setContentDescription("打开"+app.label);tile.setOnClickListener(v->open(app));return tile;
    }
    private void filterApps(){
        dataVersion++;markedPage=-1;apps.clear();
        for(int index:WorkspaceNative.directory(kinds,kind(category)))apps.add(allApps.get(index));
        boolean video=VIDEO.equals(category);
        videoTab.setTextColor(video?SpaceStyle.INK:SpaceStyle.MUTED);gameTab.setTextColor(video?SpaceStyle.MUTED:SpaceStyle.INK);
        videoTab.setSelected(video);gameTab.setSelected(!video);
    }
    private void showCatalog(String type){
        if(disposed)return;
        LiquidGlassDrawable.invalidateScene(this);
        cancelSwitch();
        hideSettings();
        if(host!=null)host.cancelInput();
        if(gameHost!=null)gameHost.cancelInput();
        if(!category.equals(type)){category=type;filterApps();}
        boolean active=host!=null || gameHost!=null;
        catalogBack.setText(active?"返回":overlayWindow?"收起":"关闭");
        catalogBack.setContentDescription(active?"返回正在运行的分区":"关闭界面");
        bottom.setBackground(active?SpaceStyle.glass(getContext(),24,0xFA273B60):null);
        bottom.setVisibility(VISIBLE);playerControls.setVisibility(GONE);pairToolbar.setVisibility(GONE);
        refreshGrid();scheduleDirectory();
    }
    private void open(AppCatalog.App app){applyEvent(PICK,app);}
    public void openAutomatically(AppCatalog.App app){applyEvent(AUTOMATIC,app);}
    private void chooseGameForPair(){applyEvent(CHOOSE_GAME,null);}
    private void startPair(){applyEvent(START_PAIR,null);}
    private void singleVideo(){applyEvent(SINGLE_VIDEO,null);}
    private boolean hasVideo(){return host!=null && VIDEO.equals(host.app().category);}

    /** Execute the Rust plan. Only an explicit pair request reads the saved app choices. */
    private void applyEvent(int event, AppCatalog.App selected) {
        if (disposed) return;
        if(HostBinding.draining() || RootAccess.requesting()){
            if(event!=AUTOMATIC)Toast.makeText(getContext(),"正在切换授权方式，请稍候",Toast.LENGTH_SHORT).show();
            return;
        }
        if(event==START_PAIR&&!catalogLoaded){
            Toast.makeText(getContext(),"正在读取应用，请稍候",Toast.LENGTH_SHORT).show();return;
        }
        if(event==AUTOMATIC && !HostBinding.available(getContext()))return;
        if((event==PICK || event==START_PAIR) && !HostBinding.available(getContext())){
            showSettings();
            if(settingsPanel!=null)settingsPanel.focusAccess();
            return;
        }
        AppCatalog.App video = null, game = null;
        if (event == START_PAIR) {
            if(!hasVideo())video = AppCatalog.preferred(getContext(), allApps, VIDEO);
            if(gameHost==null)game = AppCatalog.preferred(getContext(), allApps, GAME);
        }
        Plan plan = new Plan(event, pairMode, selected == null ? OTHER_KIND : kind(selected.category),
                hasVideo(), gameHost != null, video != null, game != null);
        pairMode = plan.paired;
        if (plan.upper == CLOSE && host!=null) closeUpper();
        if (plan.lower == CLOSE && gameHost!=null) closeGame();
        if (plan.upper == OPEN_SELECTED) openUpper(selected);
        if (plan.upper == OPEN_PREFERRED) openUpper(video);
        if (plan.upper == REUSE) openUpper(host.app());
        if (plan.lower == OPEN_SELECTED) openGame(selected);
        if (plan.lower == OPEN_PREFERRED) openGame(game);
        if (plan.lower == REUSE) openGame(gameHost.app());
        if (plan.screen == RUNTIME) {
            showRuntime();
        } else {
            boolean needVideo = plan.screen == VIDEO_DIRECTORY;
            showCatalog(needVideo ? VIDEO : GAME);
            if (event == START_PAIR) Toast.makeText(getContext(),
                    needVideo ? "请选择上半区视频应用" : "请选择下半区游戏应用", Toast.LENGTH_SHORT).show();
        }
    }
    private void launched(AppCatalog.App app){
        if(disposed)return;actions.launch(app);
    }
    private void openUpper(AppCatalog.App app){
        hideSettings();if(host!=null && host.app().packageName.equals(app.packageName) && host.isReusable())return;
        if(host!=null){top.removeView(host);host.dispose();}
        host=new AppHostView(getContext(),app,WorkspacePolicy.slot(app.category),()->launched(app));
        if(swipeApps)host.setAppSwipeListener(this::switchUpperApp);
        for(int i=0;i<top.getChildCount();i++)top.getChildAt(i).setVisibility(GONE);
        top.addView(host,0,new LinearLayout.LayoutParams(-1,0,1));arrange(getWidth(),getHeight());animateTop();
    }
    private void openGame(AppCatalog.App app){
        hideSettings();if(gameHost!=null && gameHost.app().packageName.equals(app.packageName) && gameHost.isReusable())return;
        if(gameHost!=null){lowerApp.removeView(gameHost);gameHost.dispose();}
        gameHost=new AppHostView(getContext(),app,WorkspacePolicy.slot(app.category),()->launched(app));lowerApp.addView(gameHost,new FrameLayout.LayoutParams(-1,-1));
        lowerApp.setAlpha(.12f);lowerApp.animate().alpha(1).setDuration(220).start();
    }
    private void showRuntime(){
        if(gameHost==null || host==null)pairMode=false;
        hideSettings();bottom.setVisibility(GONE);playerControls.removeAllViews();
        int screen=WorkspaceNative.runtime(hasVideo(),gameHost!=null);
        if(screen==TOOLBAR){playerControls.setVisibility(GONE);pairToolbar.setVisibility(VISIBLE);toolbar(false);}
        else if(screen==PAD){
            pairToolbar.setVisibility(GONE);playerControls.setVisibility(VISIBLE);
            playerControls.addView(host.controls(()->showCatalog("视频"),this::showSettings,this::chooseGameForPair,rotationButton()),new FrameLayout.LayoutParams(-1,-1));
        }else{playerControls.setVisibility(GONE);showCatalog("视频");}
        arrange(getWidth(),getHeight());
    }
    private void toolbar(boolean expanded){
        sidebarExpanded=expanded;pairToolbar.removeAllViews();pairToolbar.setContentDescription(expanded?"贴边侧边栏":"展开贴边侧边栏");
        if(!expanded){
            TextView handle=SpaceStyle.button(getContext(),"‹");handle.setTextSize(25);handle.setMinHeight(0);handle.setContentDescription("展开右侧贴边工具栏");handle.setOnClickListener(v->toolbar(true));pairToolbar.addView(handle,new FrameLayout.LayoutParams(-1,-1));
        }else{
            LinearLayout panel=column();panel.setPadding(dp(5),dp(5),dp(5),dp(5));panel.setBackground(SpaceStyle.glass(getContext(),22,0xBA273B60));
            TextView collapse=SpaceStyle.button(getContext(),"›");collapse.setTextSize(24);collapse.setMinHeight(dp(36));collapse.setContentDescription("收起侧边栏");collapse.setOnClickListener(v->toolbar(false));panel.addView(collapse,new LinearLayout.LayoutParams(-1,dp(36)));
            ScrollView scroll=new ScrollView(getContext());scroll.setVerticalScrollBarEnabled(false);LinearLayout items=column();scroll.addView(items,new ScrollView.LayoutParams(-1,-2));LinearLayout.LayoutParams scrollParams=new LinearLayout.LayoutParams(-1,0,1);scrollParams.topMargin=dp(6);panel.addView(scroll,scrollParams);
            if(host!=null)tool(items,"上返回",()->host.back());if(gameHost!=null)tool(items,"下返回",()->gameHost.back());
            tool(items,"视频",()->showCatalog("视频"));tool(items,"游戏",()->showCatalog("游戏"));if(host!=null && gameHost!=null)tool(items,"单屏",this::singleVideo);
            LinearLayout.LayoutParams rotateParams=new LinearLayout.LayoutParams(-1,dp(44));rotateParams.bottomMargin=dp(6);items.addView(rotationButton(),rotateParams);
            tool(items,"设置",this::showSettings);tool(items,"收起",actions::close);pairToolbar.addView(panel,new FrameLayout.LayoutParams(-1,-1));
        }
        arrange(getWidth(),getHeight());pairToolbar.animate().cancel();pairToolbar.setTranslationX(dp(expanded?36:12));pairToolbar.setAlpha(.25f);pairToolbar.animate().translationX(0).alpha(1).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void tool(LinearLayout bar,String label,Runnable action){TextView button=SpaceStyle.button(getContext(),label);button.setTextSize(12);button.setMinHeight(dp(44));button.setOnClickListener(v->action.run());button.setContentDescription(label);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(44));p.bottomMargin=dp(6);bar.addView(button,p);}
    private void closeUpper(){
        if(host!=null){host.animate().cancel();top.removeView(host);host.dispose();host=null;}
        top.animate().cancel();top.setAlpha(1);top.setTranslationX(0);top.setTranslationY(0);switchingUpper=false;switchDirection=0;
        for(int i=0;i<top.getChildCount();i++)top.getChildAt(i).setVisibility(VISIBLE);
        arrange(getWidth(),getHeight());scheduleDirectory();
    }
    private void closeGame(){
        LiquidGlassDrawable.invalidateScene(this);
        lowerApp.animate().cancel();if(gameHost!=null){lowerApp.removeView(gameHost);gameHost.dispose();gameHost=null;}
    }
    private void cancelSwitch(){
        if(!switchingUpper)return;
        switchingUpper=false;switchDirection=0;
        top.animate().cancel();top.setAlpha(1);top.setTranslationX(0);top.setTranslationY(0);
        if(host!=null){host.animate().cancel();host.setAlpha(1);host.setTranslationX(0);}
    }
    private boolean switchUpperApp(int direction){
        if(disposed || switchingUpper || host==null || settingsPanel!=null || RootAccess.requesting() || !swipeApps)return false;
        if(!HostBinding.available(getContext())){showSettings();settingsPanel.focusAccess();return false;}
        int current=-1;
        for(int i=0;i<allApps.size();i++)if(allApps.get(i).packageName.equals(host.app().packageName)){current=i;break;}
        int index=WorkspaceNative.nextVideo(kinds,current,direction);
        if(index<0){Toast.makeText(getContext(),"暂无其他视频应用可切换",Toast.LENGTH_SHORT).show();return false;}
        AppCatalog.App next=allApps.get(index);AppHostView previous=host;
        switchingUpper=true;previous.animate().cancel();previous.animate().translationX(-direction*getWidth()*.22f).alpha(0).setDuration(130).withEndAction(()->{
            if(disposed || !switchingUpper || host!=previous || settingsPanel!=null || !swipeApps){
                previous.setTranslationX(0);previous.setAlpha(1);switchingUpper=false;return;
            }
            switchDirection=direction;openUpper(next);showRuntime();
        }).start();return true;
    }
    private void animateTop(){
        int direction=switchDirection;switchDirection=0;top.animate().cancel();top.setAlpha(.12f);top.setTranslationX(direction*dp(34));top.setTranslationY(direction==0?dp(6):0);
        top.animate().alpha(1).translationX(0).translationY(0).setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator()).withEndAction(()->switchingUpper=false).start();
    }
    private LinearLayout column(){LinearLayout view=row();view.setOrientation(LinearLayout.VERTICAL);return view;}
    private LinearLayout row(){return new LinearLayout(getContext());}
    private TextView text(String value,float size,int color){return SpaceStyle.text(getContext(),value,size,color);}
    private int dp(float value){return SpaceStyle.dp(getContext(),value);}

    private final class HeroPager extends HorizontalScrollView{
        private float startX,startY;private int startPage;
        HeroPager(Context context){super(context);setOverScrollMode(OVER_SCROLL_NEVER);setContentDescription("常用应用，每次左右滑动切换一张卡片");}
        private int stride(){if(cards==null || cards.getChildCount()==0)return Math.max(1,getWidth());View card=cards.getChildAt(0);return Math.max(1,card.getWidth()+dp(12));}
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){startX=event.getRawX();startY=event.getRawY();startPage=WorkspaceNative.visiblePage(getScrollX(),stride(),cards.getChildCount());}
            boolean handled=super.dispatchTouchEvent(event);
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
                int target=WorkspaceNative.heroPage(startPage,cards.getChildCount(),startX-event.getRawX(),
                        startY-event.getRawY(),dp(24),action==MotionEvent.ACTION_UP);
                smoothScrollTo(target*stride(),0);
            }
            return handled;
        }
        @Override public void fling(int velocityX){}
    }
    private final class GridPager extends HorizontalScrollView{
        private float downX;private int downPage;
        GridPager(Context c){super(c);setOverScrollMode(OVER_SCROLL_NEVER);setContentDescription("视频和游戏应用四宫格，左右滑动翻页");}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);if(w!=oldw || h!=oldh)scheduleDirectory();}
        @Override public boolean onInterceptTouchEvent(MotionEvent event){if(event.getActionMasked()==MotionEvent.ACTION_DOWN){downX=event.getX();downPage=WorkspaceNative.visiblePage(getScrollX(),getWidth(),WorkspaceNative.pages(apps.size()));}return super.onInterceptTouchEvent(event);}
        @Override public boolean onTouchEvent(MotionEvent event){
            boolean handled=super.onTouchEvent(event);int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
                int target=WorkspaceNative.gridPage(downPage,apps.size(),getWidth(),getScrollX(),
                        downX-event.getX(),action==MotionEvent.ACTION_UP);
                smoothScrollTo(target*getWidth(),0);
            }
            return handled;
        }
        @Override public void fling(int velocityX){} // release snaps to one four-app page
        @Override protected void onScrollChanged(int x,int y,int oldx,int oldy){
            super.onScrollChanged(x,y,oldx,oldy);
            if(!disposed && gridWidth>0 && restorePage<0 && WorkspaceNative.visiblePage(x,gridWidth,WorkspaceNative.pages(apps.size()))!=visibleGrid){
                removeCallbacks(syncGrid);post(syncGrid);
            }
        }
    }
    private final class HeroCard extends View implements AppCatalog.IconTarget {
        private final AppCatalog.App app;
        private Bitmap bitmap;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final android.text.TextPaint titlePaint=new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subtitlePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect=new RectF(),icon=new RectF(),art=new RectF(),outline=new RectF();
        private final LiquidGlassDrawable surface;
        private final Path path=new Path();
        private final String subtitle;
        private String title;
        private float radius,cx,cy,disc,baseline,titleX;
        HeroCard(Context c,AppCatalog.App app){
            super(c);this.app=app;surface=new LiquidGlassDrawable(this,26);SpaceStyle.press(this);
            bitmap=AppCatalog.icon(app,this);
            titlePaint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));titlePaint.setColor(ink);
            subtitlePaint.setTextSize(dp(12));subtitlePaint.setColor(0xFFDEE6F7);
            subtitle=GAME.equals(app.category)?"游戏  ·  下半屏  ↘":"视频  ·  上半屏  ↗";
        }
        public void showIcon(Bitmap image){bitmap=image;invalidate();}
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            radius=Math.min(dp(26),Math.min(w,h)/2f);
            rect.set(0,0,w,h);outline.set(rect);outline.inset(.5f,.5f);
            path.rewind();path.addRoundRect(rect,radius,radius,Path.Direction.CW);
            surface.setBounds(0,0,w,h);
            cx=w*.89f;cy=h*.57f;disc=Math.min(w*.37f,h*.70f);
            float half=disc*.44f;art.set(cx-half,cy-half,cx+half,cy+half);
            boolean shortCard=h<dp(156);
            float padding=Math.min(dp(22),Math.min(w*.075f,h*.13f));
            float iconSize=Math.min(dp(shortCard?34:38),h*.27f);
            float iconY=shortCard?(h-iconSize)*.5f:padding;
            icon.set(padding,iconY,padding+iconSize,iconY+iconSize);
            float titleSize=Math.min(dp(32),Math.min(w*.095f,h*(shortCard?.21f:.16f)));
            titlePaint.setTextSize(titleSize);
            titleX=shortCard?icon.right+dp(12):padding;
            baseline=shortCard?h*.5f:Math.min(Math.max(icon.bottom+titleSize+dp(12),h*.58f),h-dp(44));
            title=TextUtils.ellipsize(app.label,titlePaint,Math.max(1,w*.65f-titleX),TextUtils.TruncateAt.END).toString();
        }
        @Override protected void onDraw(Canvas canvas){
            if(LiquidGlassDrawable.isCapturing() || title==null)return;
            int save=canvas.save();canvas.clipPath(path);surface.draw(canvas);
            paint.setColor(0xFF263D82);canvas.drawCircle(cx,cy,disc,paint);
            paint.setColor(0x2256A7FF);canvas.drawCircle(cx,cy,disc*.84f,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0x445E8DF1);
            canvas.drawCircle(cx,cy,disc*.94f,paint);canvas.drawCircle(cx,cy,disc*.74f,paint);
            paint.setStyle(Paint.Style.FILL);paint.setAlpha(72);
            if(bitmap!=null){
                canvas.drawBitmap(bitmap,null,art,paint);paint.setColor(Color.WHITE);
                canvas.drawBitmap(bitmap,null,icon,paint);
            }
            canvas.drawText(title,titleX,baseline,titlePaint);
            canvas.drawText(subtitle,titleX,baseline+dp(23),subtitlePaint);
            canvas.restoreToCount(save);
            paint.setStyle(Paint.Style.STROKE);paint.setColor(0x35DFE8FF);
            canvas.drawRoundRect(outline,radius,radius,paint);paint.setStyle(Paint.Style.FILL);
        }
    }

    private static final class Atmosphere extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Shader[] layers=new Shader[3];
        @Override protected void onBoundsChange(Rect bounds){
            float w=bounds.width(),h=bounds.height();
            layers[0]=new LinearGradient(0,0,w,h,new int[]{0xFF465473,0xFF253554,0xFF121E39},null,Shader.TileMode.CLAMP);
            layers[1]=new RadialGradient(w*.46f,h*.15f,Math.max(1,w*.8f),0x6597ABDB,0x0097ABDB,Shader.TileMode.CLAMP);
            layers[2]=new RadialGradient(w*.8f,h*.75f,Math.max(1,w*.65f),0x442342A5,0x002342A5,Shader.TileMode.CLAMP);
        }
        @Override public void draw(Canvas canvas){
            for(Shader layer:layers){paint.setShader(layer);canvas.drawRect(getBounds(),paint);}
            paint.setShader(null);
        }
        public void setAlpha(int alpha){}public void setColorFilter(ColorFilter filter){}public int getOpacity(){return PixelFormat.OPAQUE;}
    }
}
