package com.mkf.foldspace;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.ComponentCallbacks2;
import android.content.res.Configuration;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Build;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppCatalog {
    public static final class App {
        public final String packageName, label, category;
        public final Intent intent;
        private final Bitmap suppliedIcon;
        public final int existingTaskId,originalDisplayId;
        App(String pkg, String label, String category, Intent intent, Bitmap icon) {
            this(pkg,label,category,intent,icon,-1,0);
        }
        App(String pkg,String label,String category,Intent intent,Bitmap icon,int taskId,int originalDisplayId){
            this.packageName = pkg; this.label = label; this.category = category; this.intent = intent; this.suppliedIcon = icon;
            this.existingTaskId=taskId;this.originalDisplayId=originalDisplayId;
        }
    }
    public interface Callback { void loaded(List<App> apps); }
    public interface RunningCallback{void loaded(App app);}
    public static void resolveRunning(Context context,android.content.ComponentName component,int taskId,int displayId,RunningCallback callback){
        if(cached!=null){
            for(App app:cached){
                if(!component.equals(app.intent.getComponent()))continue;
                App task=new App(app.packageName,app.label,app.category,app.intent,app.suppliedIcon,taskId,displayId);
                MAIN.post(()->callback.loaded(task));
                return;
            }
        }
        Context c=context.getApplicationContext();IO.execute(()->{
            App result=null;
            try{
                PackageManager pm=c.getPackageManager();Intent intent=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ResolveInfo ri=pm.resolveActivity(intent,0);
                if(ri!=null && ri.activityInfo!=null && ri.activityInfo.exported){
                    String label=ri.loadLabel(pm).toString();
                    String type=category(ri.activityInfo.applicationInfo,component.getPackageName(),label);
                    result=new App(component.getPackageName(),label,type,intent,null,taskId,displayId);
                }
            }catch(RuntimeException ignored){}
            App resolved=result;MAIN.post(()->callback.loaded(resolved));
        });
    }
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Icons are requested by visible tiles and the neighbouring pages only.
    // A cache entry holds one 144x144 bitmap, never a view or activity.
    private static final LruCache<String,Bitmap> icons=new LruCache<>(24);
    private static final java.util.HashMap<String,ArrayList<WeakReference<View>>> requests=new java.util.HashMap<>();
    private static final ExecutorService ICON_IO=Executors.newSingleThreadExecutor();
    static Bitmap icon(App app,View target){
        if(app.suppliedIcon!=null)return app.suppliedIcon;
        String key=app.packageName;
        Bitmap hit=icons.get(key);
        if(hit!=null)return hit;
        ArrayList<WeakReference<View>> pending=requests.get(key);
        if(pending!=null){pending.add(new WeakReference<>(target));return null;}
        ArrayList<WeakReference<View>> waiting=new ArrayList<>();
        waiting.add(new WeakReference<>(target));
        requests.put(key,waiting);
        android.content.ComponentName component=app.intent.getComponent();
        ICON_IO.execute(()->{
            if(component==null){MAIN.post(()->completeIcon(key,waiting,null));return;}
            Bitmap loaded=null;
            try{
                PackageManager pm=application.getPackageManager();
                Drawable drawable=pm.getActivityIcon(component);
                Bitmap image=Bitmap.createBitmap(144,144,Bitmap.Config.ARGB_8888);
                drawable.setBounds(0,0,144,144);
                drawable.draw(new Canvas(image));
                loaded=image;
            }catch(PackageManager.NameNotFoundException | RuntimeException ignored){}
            Bitmap result=loaded;
            MAIN.post(()->completeIcon(key,waiting,result));
        });
        return null;
    }
    private static void completeIcon(String key,ArrayList<WeakReference<View>> waiting,Bitmap result){
        if(requests.get(key)!=waiting)return;
        requests.remove(key);
        if(result==null)return;
        icons.put(key,result);
        for(WeakReference<View> reference:waiting){
            View target=reference.get();
            if(target instanceof ImageView)((ImageView)target).setImageBitmap(result);
            else if(target instanceof IconTarget)((IconTarget)target).showIcon(result);
        }
    }
    interface IconTarget {void showIcon(Bitmap bitmap);}
    // Main-thread publication. Multiple windows share one immutable snapshot and scan.
    private static List<App> cached;
    private static final ArrayList<Callback> listeners = new ArrayList<>();
    private static boolean observing, loading;
    private static int generation;
    private static Context application;
    private static final Runnable RELOAD = AppCatalog::scan;
    private static final BroadcastReceiver PACKAGES = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent change) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(change.getAction())
                    && change.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            invalidate();
        }
    };
    private static void invalidate() {
        generation++;
        cached = null;
        icons.evictAll();requests.clear();
        MAIN.removeCallbacks(RELOAD);
        if (!listeners.isEmpty()) MAIN.postDelayed(RELOAD, 300);
    }
    private static void observe(Context context) {
        if (observing) return;
        observing = true;
        application = context.getApplicationContext();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) application.registerReceiver(PACKAGES, filter, Context.RECEIVER_NOT_EXPORTED);
        else application.registerReceiver(PACKAGES, filter);
        application.registerComponentCallbacks(new ComponentCallbacks2() {
            private android.os.LocaleList locales = application.getResources().getConfiguration().getLocales();
            public void onConfigurationChanged(Configuration config) {
                if (!locales.equals(config.getLocales())) { locales = config.getLocales(); invalidate(); }
            }
            public void onLowMemory() { if (listeners.isEmpty()) invalidate();else icons.evictAll(); }
            public void onTrimMemory(int level) { if (level >= TRIM_MEMORY_UI_HIDDEN) onLowMemory(); }
        });
    }
    public static SharedPreferences prefs(Context c) { return c.getSharedPreferences("foldspace", Context.MODE_PRIVATE); }
    static void subscribe(Context context, Callback callback) {
        observe(context);
        listeners.add(callback);
        if (cached != null) callback.loaded(cached);
        else scan();
    }
    static void unsubscribe(Callback callback) {
        listeners.remove(callback);
        if (listeners.isEmpty()) MAIN.removeCallbacks(RELOAD);
    }
    private static void scan() {
        if (loading || listeners.isEmpty() || cached != null) return;
        loading = true;
        final int revision = generation;
        Context appContext = application;
        IO.execute(() -> {
            List<App> result = new ArrayList<>();
            boolean loaded;
            try { readApps(appContext, result);loaded=true; }
            catch (RuntimeException error) { android.util.Log.w("FoldSpace","Catalog unavailable",error);loaded=false; }
            final boolean complete=loaded;
            MAIN.post(() -> {
                loading = false;
                if (generation != revision) { scan(); return; }
                List<App> snapshot=Collections.unmodifiableList(result);
                if(complete)cached=snapshot;
                for (Callback cb : new ArrayList<>(listeners)) cb.loaded(snapshot);
            });
        });
    }
    static void retryIfNeeded() {
        if(cached==null)scan();
    }
    private static void readApps(Context appContext, List<App> result) {
            PackageManager pm = appContext.getPackageManager();
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            HashSet<String> seen = new HashSet<>();
            for (ResolveInfo ri : pm.queryIntentActivities(query, 0)) {
                if (ri.activityInfo == null || !ri.activityInfo.exported || !ri.activityInfo.enabled) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || pkg.equals(appContext.getPackageName()) || seen.contains(pkg)) continue;
                try {
                    String label = ri.loadLabel(pm).toString();
                    String appCategory=category(ri.activityInfo.applicationInfo,pkg,label);
                    if(!appCategory.equals("视频") && !appCategory.equals("游戏"))continue;
                    Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setClassName(pkg, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    result.add(new App(pkg, label, appCategory, launch, null));
                    seen.add(pkg);
                } catch (RuntimeException ignored) { /* One unavailable launcher must not break the directory. */ }
            }
            Collator collator = Collator.getInstance(Locale.CHINA);
            Collections.sort(result, (a, b) -> collator.compare(a.label, b.label));
    }
    private static String category(android.content.pm.ApplicationInfo info,String pkg,String label) {
        boolean game=info.category==android.content.pm.ApplicationInfo.CATEGORY_GAME || (info.flags&android.content.pm.ApplicationInfo.FLAG_IS_GAME)!=0;
        return WorkspacePolicy.category(pkg,label,info.category==android.content.pm.ApplicationInfo.CATEGORY_VIDEO,game);
    }
    private static int recentRevision;
    static int recentsVersion() { return recentRevision; }
    public static void record(Context c, App app) {
        if (WorkspacePolicy.OTHER.equals(app.category)) return;
        prefs(c).edit().putLong("recent." + app.packageName, System.currentTimeMillis())
                .putString("paired."+app.category,app.packageName).apply();
        recentRevision++;
    }
    static int[] kinds(List<App> apps) {
        int[] kinds = new int[apps.size()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = WorkspacePolicy.kind(apps.get(i).category);
        return kinds;
    }

    // Keep the package array in Chinese collation order. Rust uses it as the stable tie-breaker.
    private static int[] ranked(Context c, List<App> apps, int kind, String saved) {
        SharedPreferences prefs = prefs(c);
        String[] packages = new String[apps.size()];
        long[] recent = new long[apps.size()];
        for (int i = 0; i < packages.length; i++) {
            packages[i] = apps.get(i).packageName;
            recent[i] = prefs.getLong("recent." + packages[i], 0);
        }
        return WorkspaceNative.ranked(packages, kinds(apps), recent, kind, saved);
    }

    public static List<App> featured(Context c, List<App> apps) {
        List<App> result = new ArrayList<>();
        for (int index : ranked(c, apps, WorkspacePolicy.ALL, "")) result.add(apps.get(index));
        return result;
    }

    static App preferred(Context c, List<App> apps, String category) {
        String saved = prefs(c).getString("paired." + category, "");
        int[] result = ranked(c, apps, WorkspacePolicy.kind(category), saved);
        return result.length == 0 ? null : apps.get(result[0]);
    }
}
