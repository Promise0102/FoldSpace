package com.mkf.foldspace;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import rikka.shizuku.Shizuku;

/** In-place settings. Only a confirmed change of backend retires the hosted apps. */
public final class SettingsPanel extends LinearLayout {
    public interface Actions {void setAuto(boolean enabled);void restart();void overlayPermission();void shizuku();}
    private final CompoundButton auto;
    private final TextView autoState,angleState,overlayState;
    private final TextView shizukuTab,rootTab,accessStatus,accessHint,accessButton;
    private final CompoundButton swipeOption,glassOption;
    private final TextView glassHint;
    private boolean previewRoot,previousMode;
    private final Actions actions;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean refreshing,hasSensor;
    private final ScrollView scroll;
    private final LinearLayout access;
    private final LinearLayout content,primary,secondary;
    private final LinearLayout autoCard,rule,permissions,options;
    private final TextView restart,footnote;
    private boolean wide;
    private final Runnable check=()->{if(isAttachedToWindow())refresh();};
    private final Runnable update=()->{main.removeCallbacks(check);main.post(check);};
    private final Shizuku.OnBinderReceivedListener received=update::run;
    private final Shizuku.OnBinderDeadListener dead=update::run;
    private final Shizuku.OnRequestPermissionResultListener permission=(code,result)->update.run();

    public SettingsPanel(Context c,Actions actions,Runnable back,TextView rotateButton){
        super(c);setOrientation(VERTICAL);setPadding(dp(14),dp(8),dp(14),dp(8));setBackground(SpaceStyle.glass(c,26,SpaceStyle.PANEL));setElevation(dp(4));
        setFocusableInTouchMode(true);setClickable(true);
        this.actions=actions;
        previousMode=RootAccess.selected(c);
        previewRoot=previousMode || RootAccess.requesting();
        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);
        TextView returnButton=SpaceStyle.button(c,"‹");returnButton.setTextSize(28);returnButton.setContentDescription("返回上一页");returnButton.setOnClickListener(v->back.run());header.addView(returnButton,new LayoutParams(dp(48),dp(48)));
        TextView title=SpaceStyle.text(c,"设置",19,SpaceStyle.INK);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setMaxLines(1);
        LayoutParams titleParams=new LayoutParams(0,-2,1);titleParams.leftMargin=dp(12);header.addView(title,titleParams);
        header.addView(rotateButton,new LayoutParams(dp(66),dp(46)));
        addView(header,new LayoutParams(-1,dp(48)));

        scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
        content=column();primary=column();secondary=column();
        content.setPadding(0,dp(8),0,dp(4));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        LayoutParams scrollParams=new LayoutParams(-1,0,1);scrollParams.topMargin=dp(2);addView(scroll,scrollParams);

        autoCard=row();autoCard.setGravity(Gravity.CENTER_VERTICAL);autoCard.setPadding(dp(16),dp(8),dp(12),dp(8));autoCard.setBackground(SpaceStyle.glass(c,22,SpaceStyle.CARD));
        LinearLayout autoLabels=column();TextView autoTitle=SpaceStyle.text(c,"自动悬停",16,SpaceStyle.INK);autoTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        LinearLayout autoLine=row();autoLine.setGravity(Gravity.CENTER_VERTICAL);
        autoLine.addView(autoTitle,new LayoutParams(0,-2,1));
        angleState=SpaceStyle.text(c,"",12,SpaceStyle.ACCENT);angleState.setPadding(dp(4),0,dp(6),0);
        autoLine.addView(angleState);autoLabels.addView(autoLine);
        autoState=SpaceStyle.text(c,"半展开时自动进入",11,SpaceStyle.MUTED);LayoutParams subtitle=new LayoutParams(-1,-2);subtitle.topMargin=dp(6);autoLabels.addView(autoState,subtitle);autoCard.addView(autoLabels,new LayoutParams(0,-2,1));
        auto=new GlassToggle(c);auto.setContentDescription("自动悬停开关");auto.setMinHeight(dp(48));autoCard.addView(auto,new LayoutParams(dp(56),dp(48)));
        auto.setOnCheckedChangeListener((button,enabled)->{if(!refreshing){actions.setAuto(enabled);main.post(this::refresh);}});

        access=column();
        access.setPadding(dp(14),dp(11),dp(14),dp(11));
        access.setBackground(SpaceStyle.glass(c,22,SpaceStyle.CARD));
        LinearLayout caption=row();caption.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=SpaceStyle.text(c,"授权方式",16,SpaceStyle.INK);
        heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);caption.addView(heading,new LayoutParams(0,-2,1));
        heading.setMaxLines(1);heading.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        accessStatus=SpaceStyle.text(c,"",11,SpaceStyle.ACCENT);
        accessStatus.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        accessStatus.setGravity(Gravity.END);accessStatus.setMaxLines(1);
        accessStatus.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        caption.addView(accessStatus,new LayoutParams(0,-2,1.45f));access.addView(caption);
        LinearLayout tabs=row();
        shizukuTab=SpaceStyle.button(c,"Shizuku");rootTab=SpaceStyle.button(c,"Root");
        shizukuTab.setOnClickListener(v->{previewRoot=false;refresh();scroll.post(()->scroll.smoothScrollTo(0,access.getTop()));});
        rootTab.setOnClickListener(v->{previewRoot=true;refresh();scroll.post(()->scroll.smoothScrollTo(0,access.getTop()));});
        tabs.addView(shizukuTab,new LayoutParams(0,dp(48),1));
        LayoutParams other=new LayoutParams(0,dp(48),1);other.leftMargin=dp(8);tabs.addView(rootTab,other);
        LayoutParams tabParams=new LayoutParams(-1,-2);tabParams.topMargin=dp(9);access.addView(tabs,tabParams);
        accessHint=SpaceStyle.text(c,"",12,SpaceStyle.MUTED);accessHint.setLineSpacing(dp(3),1);
        accessHint.setPadding(dp(2),dp(8),dp(2),dp(8));access.addView(accessHint,new LayoutParams(-1,-2));
        accessButton=SpaceStyle.button(c,"");accessButton.setFilterTouchesWhenObscured(true);
        accessButton.setOnClickListener(v->accessClicked());access.addView(accessButton,new LayoutParams(-1,-2));

        if(previewRoot&&!RootAccess.ready())scroll.post(()->scroll.scrollTo(0,access.getTop()));
        rule=column();rule.setPadding(dp(16),dp(12),dp(16),dp(12));rule.setBackground(SpaceStyle.glass(c,22,0x204A6391));
        LinearLayout range=row();range.setGravity(Gravity.CENTER_VERTICAL);TextView degrees=SpaceStyle.text(c,"110°–140°",24,SpaceStyle.INK);degrees.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        degrees.setMaxLines(1);degrees.setAutoSizeTextTypeUniformWithConfiguration(12,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        range.addView(degrees,new LayoutParams(0,-2,1));
        TextView dwell=SpaceStyle.text(c,"连续 3 秒",11,SpaceStyle.ACCENT);dwell.setGravity(Gravity.CENTER);dwell.setPadding(dp(12),dp(7),dp(12),dp(7));dwell.setBackground(SpaceStyle.glass(c,15,SpaceStyle.TINT));range.addView(dwell);rule.addView(range);
        TextView details=SpaceStyle.text(c,"范围内进入 · 范围外退出",11,SpaceStyle.MUTED);LayoutParams detailParams=new LayoutParams(-1,-2);detailParams.topMargin=dp(8);rule.addView(details,detailParams);

        permissions=column();permissions.setPadding(dp(12),dp(2),dp(12),dp(2));permissions.setBackground(SpaceStyle.glass(c,22,0x24465E88));
        overlayState=permissionRow(permissions,"悬浮窗权限",actions::overlayPermission);
        options=column();options.setPadding(dp(14),dp(4),dp(12),dp(6));
        options.setBackground(SpaceStyle.glass(c,22,0x24465E88));
        TextView swipeHint=SpaceStyle.text(c,"关闭后，左右滑动交给上方应用处理",11,SpaceStyle.MUTED);
        swipeOption=option(options,"上屏横滑切应用",swipeHint,SpacePanel.SWIPE_APPS);
        View divider=new View(c);divider.setBackgroundColor(SpaceStyle.DIVIDER);
        options.addView(divider,new LayoutParams(-1,dp(1)));
        glassHint=SpaceStyle.text(c,"",11,SpaceStyle.MUTED);
        glassOption=option(options,"轻量玻璃",glassHint,SpacePanel.SIMPLE_GLASS);
        restart=SpaceStyle.button(c,"重新启动监测");restart.setOnClickListener(v->actions.restart());
        footnote=SpaceStyle.text(c,"点击应用单独打开。点「双开」可同时运行上屏视频和下屏游戏。",11,SpaceStyle.MUTED);
        footnote.setPadding(dp(4),dp(10),dp(4),dp(6));footnote.setLineSpacing(dp(3),1);
        arrangeCards(false);refresh();
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        boolean split=MeasureSpec.getSize(widthSpec)>=dp(576)
                && getResources().getConfiguration().fontScale<=1.25f;
        if(split!=wide)arrangeCards(split);
        super.onMeasure(widthSpec,heightSpec);
    }
    private void arrangeCards(boolean split){
        wide=split;
        primary.removeAllViews();secondary.removeAllViews();content.removeAllViews();
        content.setOrientation(wide?HORIZONTAL:VERTICAL);
        int gap=dp(10);
        if(wide){
            content.addView(primary,new LayoutParams(0,-2,1));
            LayoutParams second=new LayoutParams(0,-2,1.08f);second.leftMargin=gap;
            content.addView(secondary,second);
        }
        LinearLayout left=wide?primary:content,right=wide?secondary:content;
        addCard(left,autoCard,0);
        addCard(right,access,wide?0:gap);
        addCard(left,rule,gap);addCard(left,permissions,gap);
        addCard(right,options,gap);addCard(left,restart,gap);
        addCard(right,footnote,0);
    }
    private CompoundButton option(LinearLayout parent,String title,TextView hint,String key){
        LinearLayout item=row();item.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout labels=column();labels.setPadding(0,dp(10),dp(6),dp(10));
        labels.addView(SpaceStyle.text(getContext(),title,14,SpaceStyle.INK));
        hint.setPadding(0,dp(4),0,0);labels.addView(hint);
        item.addView(labels,new LayoutParams(0,-2,1));
        GlassToggle button=new GlassToggle(getContext());button.setContentDescription(title);
        button.setOnCheckedChangeListener((view,checked)->{
            if(!refreshing)AppCatalog.prefs(getContext()).edit().putBoolean(key,checked).apply();
        });
        item.addView(button,new LayoutParams(dp(56),dp(48)));
        item.setOnClickListener(v->button.performClick());
        parent.addView(item,new LayoutParams(-1,-2));
        return button;
    }
    private TextView permissionRow(LinearLayout parent,String name,Runnable action){
        LinearLayout row=new GlassLayout(getContext());row.setPadding(dp(10),0,dp(10),0);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(52));row.setFocusable(true);row.setClickable(true);
        TextView label=SpaceStyle.text(getContext(),name,13,SpaceStyle.INK);row.addView(label,new LayoutParams(0,-2,1));
        TextView state=SpaceStyle.text(getContext(),"",11,SpaceStyle.MUTED);row.addView(state);TextView chevron=SpaceStyle.text(getContext(),"  ›",20,SpaceStyle.MUTED);row.addView(chevron);row.setOnClickListener(v->action.run());row.setContentDescription(name);parent.addView(row,new LayoutParams(-1,-2));return state;
    }
    void focusAccess(){
        scroll.post(()->{
            int y=wide?0:access.getTop();
            if(access.getHeight()>scroll.getHeight())y+=access.getHeight()-scroll.getHeight();
            scroll.scrollTo(0,Math.max(0,y));
        });
    }
    public void fold(float angle,boolean available){
        String state=available && FoldPolicy.valid(angle)?Math.round(angle)+"°":"";
        if(hasSensor!=available){hasSensor=available;refresh();}
        if(!state.contentEquals(angleState.getText()))angleState.setText(state);
    }
    public void refresh(){
        refreshing=true;
        boolean enabled=AppCatalog.prefs(getContext()).getBoolean("auto",false);
        boolean overlay=Settings.canDrawOverlays(getContext());
        if(auto.isChecked()!=enabled)auto.setChecked(enabled);
        auto.setEnabled(hasSensor || enabled);
        swipeOption.setChecked(AppCatalog.prefs(getContext()).getBoolean(SpacePanel.SWIPE_APPS,true));
        glassOption.setChecked(AppCatalog.prefs(getContext()).getBoolean(SpacePanel.SIMPLE_GLASS,false));
        boolean saving=getContext().getSystemService(PowerManager.class).isPowerSaveMode();
        String effect=saving?"系统省电模式下已临时启用":glassOption.isChecked()?"保留高光，关闭实时折射和背景取样":"省电模式下自动启用，减少背景取样";
        if(!effect.contentEquals(glassHint.getText()))glassHint.setText(effect);
        String state=enabled?(overlay?"已开启 · 半展开时自动进入":"待开启悬浮窗权限"):"已关闭 · 可手动打开应用";
        if(!hasSensor)state=enabled?"传感器暂不可用，监测已暂停":"无铰链传感器，可手动打开";
        if(!state.contentEquals(autoState.getText()))autoState.setText(state);
        refreshing=false;
        String overlayText=overlay?"已允许":"去开启";
        if(!overlayText.contentEquals(overlayState.getText()))overlayState.setText(overlayText);
        refreshAccess();
    }
    private int action(){
        return ClientNative.access(RootAccess.selected(getContext()),previewRoot,RootAccess.ready(),
                RootAccess.requesting(),HostBinding.draining());
    }
    private void accessClicked(){
        // A delayed tap on a former cancel/status button must not start a new request.
        int current=action();
        if(!Integer.valueOf(current).equals(accessButton.getTag())){refreshAccess();return;}
        switch(current){
            case ClientNative.REQUEST_ROOT:RootAccess.request(getContext());break;
            case ClientNative.CANCEL_ROOT:RootAccess.cancel();break;
            case ClientNative.SWITCH_BACK:RootAccess.useShizuku(getContext());break;
            case ClientNative.SHIZUKU:actions.shizuku();break;
        }
        refreshAccess();
    }
    private void refreshAccess(){
        boolean root=RootAccess.selected(getContext());
        if(previousMode!=root){previewRoot=root;previousMode=root;}
        boolean pending=RootAccess.requesting(),busy=HostBinding.draining();
        if(pending)previewRoot=true;
        shizukuTab.setSelected(!previewRoot);rootTab.setSelected(previewRoot);
        shizukuTab.setTextColor(previewRoot?SpaceStyle.MUTED:SpaceStyle.INK);rootTab.setTextColor(previewRoot?SpaceStyle.INK:SpaceStyle.MUTED);
        String shizukuLabel=previewRoot?"Shizuku":"✓  Shizuku",rootLabel=previewRoot?"✓  Root":"Root";
        if(!shizukuLabel.contentEquals(shizukuTab.getText()))shizukuTab.setText(shizukuLabel);
        if(!rootLabel.contentEquals(rootTab.getText()))rootTab.setText(rootLabel);
        shizukuTab.setEnabled(!pending&&!busy);rootTab.setEnabled(!pending&&!busy);
        boolean online=false,granted=false;
        if(!previewRoot)try{
            online=Shizuku.pingBinder();
            granted=online&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;
        }catch(RuntimeException ignored){}
        int next=action();
        String status,hint,button;
        switch(next){
            case ClientNative.REQUEST_ROOT:
                status=root?"Root · 未连接":"当前使用 Shizuku";
                hint=RootAccess.failure();
                if(hint.isEmpty())hint=root?"上次连接已结束。请手动重新连接，后台不会申请 Root。":"仅限已 Root 的手机。将请求超级用户权限以管理分区任务和触控，无需启动 Shizuku。";
                if(!root)hint+=" 切换成功后将收起当前分区。";
                button=root?"重新连接 Root":"授权并使用 Root";break;
            case ClientNative.ROOT_READY:
                status="Root · 已连接";
                hint="已通过 Root 管理分区和触控。切回 Shizuku 可断开本次连接。";
                button="";break;
            case ClientNative.SWITCH_BACK:
                status="当前使用 Root";
                hint="切换后将收起当前分区并断开 Root。"+(granted?"Shizuku 已就绪。":"使用前需启动并授权 Shizuku。");
                button="切换到 Shizuku";break;
            case ClientNative.CANCEL_ROOT:
                status="正在连接 Root…";hint="请在超级用户管理器中确认。连接失败将保留原有方式。";
                button="取消连接";break;
            case ClientNative.DRAINING:
                status="正在收起分区…";hint="等待应用返回后台。";button="";break;
            default:
                status=granted?"Shizuku · 已连接":online?"Shizuku · 待授权":"Shizuku · 未启动";
                hint=granted?"分区服务已就绪，无需 Root。":online?"允许折境空间使用 Shizuku 即可开启分区。":"请先启动 Shizuku，无需 Root。";
                button=granted?"":online?"授权 Shizuku":"打开 Shizuku";
        }
        if(!status.contentEquals(accessStatus.getText()))accessStatus.setText(status);
        if(!hint.contentEquals(accessHint.getText()))accessHint.setText(hint);
        accessButton.setTag(next);
        if(!button.contentEquals(accessButton.getText()))accessButton.setText(button);
        accessButton.setVisibility(button.isEmpty()?GONE:VISIBLE);
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        HostBinding.observe(update);
        Shizuku.addBinderReceivedListener(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        update.run();
    }
    @Override protected void onDetachedFromWindow(){
        HostBinding.forget(update);
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        main.removeCallbacks(check);
        super.onDetachedFromWindow();
    }
    private void addCard(LinearLayout parent,View card,int margin){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=margin;parent.addView(card,p);}
    private LinearLayout row(){return new LinearLayout(getContext());}
    private LinearLayout column(){LinearLayout view=row();view.setOrientation(VERTICAL);return view;}
    private int dp(float value){return SpaceStyle.dp(getContext(),value);}
}
