package com.mkf.foldspace;

import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Matrix;
import android.os.*;
import android.view.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

/** App-side client. Every potentially blocking Binder operation stays off the UI thread. */
public final class AppHostController {
    public interface Listener {void ready(int displayId);void error(String message);void state(JSONObject state);void seekResult(boolean ok);}
    private final Listener listener;
    private final AppCatalog.App app;
    private final int slot;
    private final IBinder ownerToken=new Binder();
    private final Handler main=new Handler(Looper.getMainLooper());
    // Replacing the app in one slot cannot overtake the previous RELEASE.
    // Other slots stay independent. Idle threads expire between hover sessions.
    private static final Executor[] SLOTS={serial(),serial()};
    private static Executor serial(){
        ThreadPoolExecutor executor=new ThreadPoolExecutor(1,1,20,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
    private final Executor io;
    private final InputQueue<MotionEvent> input;
    private final java.util.concurrent.atomic.AtomicBoolean reporting=new java.util.concurrent.atomic.AtomicBoolean();
    private final TouchStream stream=new TouchStream();
    private MotionEvent boundary;
    private boolean ready;
    private volatile boolean failed;
    private final Runnable bindTimeout=this::bindingTimedOut;
    private final Runnable resizeTick=this::flushResize;
    private int sentWidth,sentHeight,sentDensity;
    private boolean resizing;
    private final HostBinding binding;
    private volatile IBinder binder;
    private Surface surface;
    private int width,height,density;
    private volatile int displayId=-1;
    private static boolean permissionRequested;
    private static long askedAt;
    private static int pendingCode=843;
    private static boolean watchingPermission;
    private static void watchPermission(){
        if(watchingPermission)return;
        watchingPermission=true;
        Shizuku.addBinderDeadListener(()->permissionRequested=false);
        Shizuku.addRequestPermissionResultListener((code,result)->{if(code==pendingCode)permissionRequested=false;});
    }
    private int requestCode=-1;
    private final Runnable permissionTimeout=this::onPermissionTimeout;
    private void onPermissionTimeout(){
        if(requestCode==pendingCode)permissionRequested=false;
        if(!disposed)apply(lifecycle.event(ClientNative.PERMISSION,false));
    }
    private volatile boolean disposed;
    private final ClientNative lifecycle = new ClientNative();
    private boolean releaseFinished;
    private final java.util.ArrayList<Runnable> releaseCallbacks=new java.util.ArrayList<>();
    private final Shizuku.OnRequestPermissionResultListener permission=this::permissionResult;
    private void permissionResult(int code,int result){
        if(code!=requestCode || disposed)return;
        main.removeCallbacks(permissionTimeout);
        apply(lifecycle.event(ClientNative.PERMISSION, result == PackageManager.PERMISSION_GRANTED));
    }
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName name, IBinder service) {
            main.removeCallbacks(bindTimeout);
            if(disposed || failed)return;
            int effect = lifecycle.event(ClientNative.BOUND, service != null && surface != null && surface.isValid());
            if (effect == ClientNative.CREATE) binder = service;
            apply(effect);
        }
        public void onServiceDisconnected(ComponentName name) {
            main.removeCallbacks(bindTimeout);
            binder = null;
            if(disposed)return;
            apply(lifecycle.event(ClientNative.LOST, false));
        }
        public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
    };
    private void bindingTimedOut(){
        if(disposed || binder!=null)return;
        lifecycle.event(ClientNative.LOST,false);
        fail("分区服务连接超时，请检查授权后重试。");
    }
    public AppHostController(Context c,AppCatalog.App app,int slot,Listener listener){
        Context context=c.getApplicationContext();this.app=app;this.slot=slot;this.listener=listener;
        SessionRegistry.check(slot);
        io=SLOTS[slot];
        input=new InputQueue<>(io,this::deliverTouch,MotionEvent::recycle);
        binding=new HostBinding(context);
        if(!binding.root){watchPermission();Shizuku.addRequestPermissionResultListener(permission);}
    }
    public void prepare(Surface s,int w,int h,int dpi){surface=s;width=w;height=h;density=dpi;authorize();}
    private void authorize(){
        if(disposed)return;
        try{
            boolean online = binding.online();
            boolean granted = online && binding.granted();
            if(online && !granted){
                if(permissionRequested && SystemClock.uptimeMillis()-askedAt>=45000)permissionRequested=false;
                if(!permissionRequested)pendingCode=pendingCode>=65000?843:pendingCode+1;
                requestCode=pendingCode;
                main.postDelayed(permissionTimeout,45000);
            }
            apply(lifecycle.prepare(online, granted, permissionRequested));
        }catch(RuntimeException e){report(e);}
    }
    private void apply(int effect) {
        try {
            switch (effect) {
                case ClientNative.REQUEST:
                    permissionRequested = true;
                    askedAt=SystemClock.uptimeMillis();
                    Shizuku.requestPermission(requestCode);
                    break;
                case ClientNative.BIND:
                    main.postDelayed(bindTimeout,10000);
                    binding.bind(connection);
                    break;
                case ClientNative.CREATE:
                    create();
                    break;
                case ClientNative.OFFLINE:
                    fail(binding.root ? "请在设置中重新连接 Root，或切换到 Shizuku。" : "请先启动 Shizuku，再返回应用目录重试。");
                    break;
                case ClientNative.DENIED:
                    fail("需要允许 Shizuku，才能在分区内运行应用。");
                    break;
                case ClientNative.DISCONNECTED:
                    fail(binding.root ? "Root 服务已断开，请在设置中重新连接。" : "Shizuku 连接中断，请启动 Shizuku 后重试。");
                    break;
            }
        } catch (RuntimeException e) {
            if (effect == ClientNative.REQUEST) permissionRequested = false;
            lifecycle.event(ClientNative.FAILED, false);
            report(e);
        }
    }
    private void create(){
        final int w = width, h = height, dpi = density;
        sentWidth=w;sentHeight=h;sentDensity=dpi;
        io.execute(()->{
            if(disposed)return;
            try{
                displayId=call(HostProtocol.CREATE,p->{surface.writeToParcel(p,0);p.writeInt(w);p.writeInt(h);p.writeInt(dpi);p.writeInt(slot);p.writeStrongBinder(ownerToken);},Parcel::readInt);
                if(disposed)return;
                call(HostProtocol.LAUNCH,p->{app.intent.writeToParcel(p,0);p.writeInt(app.existingTaskId);p.writeInt(app.originalDisplayId);p.writeInt("视频".equals(app.category)?1:0);},Parcel::readString);
                main.post(()->{
                    if(disposed || failed || binder == null)return;
                    ready=true;
                    flushResize();
                    listener.ready(displayId);
                });
            }catch(Exception e){report(e);}
        });
    }
    public void resize(int w,int h,int dpi){
        if(disposed || (w==width && h==height && density==dpi))return;
        width=w;height=h;density=dpi;
        if(ready && !resizing){
            cancelTouch();
            resizing=true;
            main.postDelayed(resizeTick,16);
        }
    }
    private void flushResize(){
        resizing=false;
        if(disposed || !ready || (sentWidth==width && sentHeight==height && sentDensity==density))return;
        final int w=width,h=height,dpi=density;
        if(!HostNative.validDisplay(w,h,dpi))return;
        sentWidth=w;sentHeight=h;sentDensity=dpi;
        submit(HostProtocol.RESIZE,p->{p.writeInt(w);p.writeInt(h);p.writeInt(dpi);});
    }
    public void touch(MotionEvent source, Matrix transform){
        int action=source.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN && stream.superseded(transform==null?0:1,source.getDownTime()))cancelTouch();
        boolean end=action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL;
        if(!stream.accept(transform==null?0:1,source.getDownTime(),action==MotionEvent.ACTION_DOWN,
                end,ready && !failed && !disposed && !resizing))return;
        MotionEvent event=MotionEvent.obtain(source);
        if(transform!=null)event.transform(transform);
        if(action!=MotionEvent.ACTION_MOVE){
            forgetBoundary();
            if(!end)boundary=MotionEvent.obtainNoHistory(event);
        }
        input.offer(event,action==MotionEvent.ACTION_MOVE);
    }
    private void forgetBoundary(){if(boundary!=null){boundary.recycle();boundary=null;}}
    void cancelTouch(){
        stream.reset();
        if(boundary!=null){
            boundary.setAction(MotionEvent.ACTION_CANCEL);
            input.offer(boundary,false);
            boundary=null;
        }
    }
    private void deliverTouch(MotionEvent event){
        if(disposed || failed || reporting.get() || binder==null)return;
        try{
            // A single rejected touch (e.g. while focus changes) must not tear down
            // the whole task. A dead or stale service returns an IPC exception.
            call(HostProtocol.TOUCH,p->event.writeToParcel(p,0),Parcel::readInt);
        }
        catch(Exception e){report(e);}
    }
    public void back(){cancelTouch();submit(HostProtocol.KEY,p->p.writeInt(KeyEvent.KEYCODE_BACK));}
    public void seek(float fraction,float[] calibration){
        if(disposed || displayId<0)return;
        io.execute(()->{try{if(disposed)return;boolean ok=call(HostProtocol.SEEK,p->{p.writeFloat(fraction);p.writeFloatArray(calibration);},Parcel::readInt)!=0;main.post(()->{if(!disposed)listener.seekResult(ok);});}catch(Exception e){report(e);}});
    }
    private void submit(int code,Writer writer){if(disposed || !ready)return;input.barrier();io.execute(()->{try{if(!disposed)call(code,writer,p->null);}catch(Exception e){report(e);}});}
    public void dispose(){dispose(null);}
    public void dispose(Runnable completion){
        if(completion!=null){if(releaseFinished){main.post(completion);return;}releaseCallbacks.add(completion);}
        if(lifecycle.event(ClientNative.CLOSE, false) != ClientNative.RELEASE)return;
        disposed=true;ready=false;input.close();stream.reset();forgetBoundary();
        main.removeCallbacks(bindTimeout);main.removeCallbacks(resizeTick);main.removeCallbacks(permissionTimeout);
        if(!binding.root)main.post(()->Shizuku.removeRequestPermissionResultListener(permission));
        io.execute(()->{try{if(binder!=null && displayId>=0)call(HostProtocol.RELEASE,null,Parcel::readString);}catch(Exception e){android.util.Log.w("FoldSpaceHostClient","Release unavailable",e);}
            finally{main.post(()->{
                if(lifecycle.event(ClientNative.RELEASED, false) == ClientNative.UNBIND){
                    binding.unbind(connection);
                }
                releaseFinished=true;java.util.ArrayList<Runnable> callbacks=new java.util.ArrayList<>(releaseCallbacks);releaseCallbacks.clear();for(Runnable done:callbacks)done.run();
            });}
        });
    }
    private interface Writer{void write(Parcel p);}

    private interface Reader<T>{T read(Parcel p);}
    private <T>T call(int code,Writer writer,Reader<T> reader)throws Exception{
        IBinder target=binder;if(target==null || !target.isBinderAlive())throw new IllegalStateException("分区服务不可用");
        Parcel in=Parcel.obtain(),out=Parcel.obtain();try{in.writeInterfaceToken(HostProtocol.TOKEN);if(code!=HostProtocol.CREATE){in.writeInt(displayId);in.writeStrongBinder(ownerToken);}if(writer!=null)writer.write(in);if(!target.transact(code,in,out,0))throw new IllegalStateException("Unsupported host operation");out.readException();return reader.read(out);}finally{in.recycle();out.recycle();}
    }
    private void fail(String message){
        if(disposed || failed)return;
        failed=true;
        dispose();
        listener.error(message);
    }
    private void report(Exception e){
        if(disposed || failed || !reporting.compareAndSet(false,true))return;
        android.util.Log.e("FoldSpaceHostClient","Host operation failed",e);
        main.post(()->fail("分区运行失败，请检查授权和应用兼容性。"));
    }
}
