package com.mkf.foldspace;

import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.*;

/** User-started monitor. Overlay content stays attached while a manual Activity owns orientation. */
public final class HoverService extends Service {
    private static HoverService instance;
    private static final String STOP="com.mkf.foldspace.STOP";
    private FoldMonitor monitor;
    private WindowManager windows;
    private SpacePanel overlay,retiringOverlay;
    private ForegroundAppProbe entryProbe;
    private final OverlayNative lifecycle = new OverlayNative();
    private boolean lastHover, receiverRegistered;
    private boolean pausedForLock;
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))pauseForLock();
            else if(Intent.ACTION_USER_PRESENT.equals(i.getAction()) || Intent.ACTION_SCREEN_ON.equals(i.getAction()))resumeUnlocked();
        }
    };
    public static void suppressCurrent(){
        if(instance==null)return;
        instance.resumeUnlocked();
        if(instance.lastHover || instance.entryProbe!=null || instance.overlay!=null)
            instance.dispatch(OverlayNative.SUPPRESS,null);
    }
    static boolean running(){return instance!=null;}
    private void pauseForLock(){
        pausedForLock=true;monitor.stop();lastHover=false;
        dispatch(OverlayNative.SLEEP,null);
    }
    private void resumeUnlocked(){
        if(!pausedForLock || getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !getSystemService(PowerManager.class).isInteractive())return;
        pausedForLock=false;
        dispatch(OverlayNative.UNLOCK,null);
        monitor.start();
    }
    @Override public void onCreate(){
        super.onCreate(); instance=this; windows=(WindowManager)getSystemService(WINDOW_SERVICE);
        NotificationManager nm=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel("hover_monitor_internal","悬停监测服务",NotificationManager.IMPORTANCE_MIN);channel.setShowBadge(false);channel.setSound(null,null);nm.createNotificationChannel(channel);
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,HoverService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        Notification note=new Notification.Builder(this,"hover_monitor_internal").setSmallIcon(R.drawable.ic_space).setContentTitle("折境空间 · 自动悬停")
            .setOnlyAlertOnce(true).setLocalOnly(true).setContentText("自动悬停监测正在运行").setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"停止监测",stop).build()).build();
        startForeground(7,note);
        RootAccess.monitor(true);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_USER_PRESENT);filter.addAction(Intent.ACTION_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=33) registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED); else registerReceiver(screen,filter);
        receiverRegistered=true;
        monitor=new FoldMonitor(this,(angle,hover,available)->{
            boolean changed=hover!=lastHover;
            lastHover=hover;
            if(changed || (!hover && lifecycle.suppressed() && FoldPolicy.valid(angle) && !FoldPolicy.candidate(angle,false)))
                dispatch(hover ? OverlayNative.ENTER : OverlayNative.LEAVE, null);
            if(overlay!=null) overlay.status(angle,hover,available);
        });
        if(getSystemService(KeyguardManager.class).isKeyguardLocked() || !getSystemService(PowerManager.class).isInteractive())pauseForLock();
        else monitor.start();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null && STOP.equals(intent.getAction())){AppCatalog.prefs(this).edit().putBoolean("auto",false).apply();stopSelf();return START_NOT_STICKY;}
        return START_STICKY;
    }
    private void dispatch(int event, AppCatalog.App running) {
        boolean mayEnter = event == OverlayNative.ENTER || event == OverlayNative.UNLOCK
            || event == OverlayNative.PROBED || event == OverlayNative.RETIRED;
        boolean allowed = mayEnter && !MainActivity.visible && Settings.canDrawOverlays(this)
            && !getSystemService(KeyguardManager.class).isKeyguardLocked()
            && getSystemService(PowerManager.class).isInteractive();
        switch (lifecycle.dispatch(event, allowed)) {
            case OverlayNative.PROBE:
                ForegroundAppProbe attempt = new ForegroundAppProbe(this);
                entryProbe = attempt;
                attempt.start(app -> {
                    if (entryProbe != attempt) return;
                    entryProbe = null;
                    dispatch(OverlayNative.PROBED, app);
                });
                break;
            case OverlayNative.CANCEL_PROBE:
                if (entryProbe != null) entryProbe.cancel();
                entryProbe = null;
                break;
            case OverlayNative.SHOW:
                show(running);
                break;
            case OverlayNative.RETIRE:
                hide();
                break;
        }
    }
    private void show(AppCatalog.App running){
        SpacePanel next=new SpacePanel(this,new SpacePanel.Actions(){
            public void launch(AppCatalog.App app){
                AppCatalog.record(HoverService.this,app);
            }
            public void setAuto(boolean enabled){if(!enabled){AppCatalog.prefs(HoverService.this).edit().putBoolean("auto",false).apply();stopSelf();}}
            public void restart(){openSettingsAction("restart");}
            public void overlayPermission(){openSettingsAction("overlay");}
            public void shizuku(){openSettingsAction("shizuku");}
            public void close(){dispatch(OverlayNative.SUPPRESS, null);}
        },true);
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_FULLSCREEN,PixelFormat.TRANSLUCENT);
        p.setFitInsetsTypes(0);p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.gravity=Gravity.TOP|Gravity.START;p.setTitle("折境空间 · 半展开");p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        try{windows.addView(next,p);overlay=next;
            if(running!=null)next.post(()->{if(overlay==next)next.openAutomatically(running);});
            next.status(monitor.angle(),monitor.hovering(),monitor.available());}
        catch(RuntimeException e){
            if (overlay == next) dispatch(OverlayNative.SUPPRESS, null);
            else { next.dispose(); dispatch(OverlayNative.ATTACH_FAILED, null); }
            Log.e("FoldSpace","overlay unavailable",e);
        }
    }
    private void hide(){
        SpacePanel old=overlay;overlay=null;retiringOverlay=old;
        old.dispose(()->{
            try{windows.removeView(old);}catch(IllegalArgumentException ignored){}
            if(retiringOverlay==old)retiringOverlay=null;
            dispatch(OverlayNative.RETIRED, null);
        });
    }
    private void openSettingsAction(String action){
        dispatch(OverlayNative.SUPPRESS, null);
        try{startActivity(MainActivity.settingsIntent(this,action));}
        catch(RuntimeException error){Log.w("FoldSpace","Open settings failed",error);}
    }

    @Override public void onDestroy(){dispatch(OverlayNative.DESTROY, null);if(monitor!=null)monitor.stop();if(receiverRegistered)unregisterReceiver(screen);instance=null;RootAccess.monitor(false);super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
