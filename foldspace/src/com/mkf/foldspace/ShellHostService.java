package com.mkf.foldspace;

import android.app.UiAutomation;
import android.content.*;
import android.graphics.Rect;
import android.hardware.display.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.util.*;
import android.view.*;
import android.view.accessibility.*;
import org.json.JSONObject;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

/** Private display host, run by Shizuku or inside the explicitly bound libsu service. */
public final class ShellHostService extends Binder {
    private final HandlerThread workerThread=new HandlerThread("upper-host");
    private HandlerThread automationEvents;
    private final Handler worker;
    private final Context shellContext;
    private final int ownerUid;
    private final BackgroundTaskRestorer backgroundReturn;
    private static final class Session {
        VirtualDisplay display;int id=-1,width,height,restoreTaskId=-1,restoreDisplayId=0;
        String targetPackage="",transfer="",continuity="";
        AccessibilityNodeInfo seekNode;Rect seekBounds;long nextTreeQuery;
        IBinder owner;IBinder.DeathRecipient death;boolean video;
        final TouchStream touches=new TouchStream();
        volatile boolean interactive;
        MotionEvent cancel;
        Runnable playback;
    }
    private final SessionRegistry<Session> sessions=new SessionRegistry<>();
    // Only successfully launched displays are reachable by the short input path.
    private final ConcurrentHashMap<Integer,Session> interactive=new ConcurrentHashMap<>();
    private Session active;

    private UiAutomation automation;
    private boolean automationAttempted;
    private Method inject, setDisplayId;
    private volatile Object inputManager;
    // Without DESTROY_CONTENT_ON_REMOVAL: system moves remaining tasks home instead of finishing them.
    // PUBLIC | PRESENTATION | OWN_CONTENT | TOUCH | TRUSTED | OWN_FOCUS | NO_FOCUS_STEAL
    private final int trustedFlags=1|2|8|64|1024|16384|65536;

    public ShellHostService() throws Exception {
        Class<?> threadClass=Class.forName("android.app.ActivityThread");
        Object thread=threadClass.getMethod("currentActivityThread").invoke(null);
        if(thread==null) thread=threadClass.getMethod("systemMain").invoke(null);
        Context system=(Context)threadClass.getMethod("getSystemContext").invoke(thread);
        shellContext=system.createPackageContext("com.android.shell",Context.CONTEXT_IGNORE_SECURITY);
        android.content.pm.ApplicationInfo app=shellContext.getPackageManager().getApplicationInfo("com.mkf.foldspace",0);
        ownerUid=app.uid;
        NativeLoader.loadFromInstalledApp(app.nativeLibraryDir);
        backgroundReturn=new BackgroundTaskRestorer(shellContext);workerThread.start();worker=new Handler(workerThread.getLooper());
        // Never process an old shell-owned recovery file with superuser privileges.
        if(android.os.Process.myUid()==2000)worker.post(LegacyRotationRecovery::restore);
    }
    public ShellHostService(Context ignored) throws Exception { this(); }
    @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
        if(code==16777115){int uid=Binder.getCallingUid();if(uid!=ownerUid && uid!=2000 && uid!=0)throw new SecurityException("Not owner");worker.post(()->{try{releaseAll();}finally{System.exit(0);}});if(reply!=null)reply.writeNoException();return true;}
        if(code<1 || code>HostProtocol.VERIFY_ROOT)return super.onTransact(code,data,reply,flags);
        if(Binder.getCallingUid()!=ownerUid)throw new SecurityException("Only FoldSpace may control this display");
        data.enforceInterface(HostProtocol.TOKEN);
        if(code==HostProtocol.VERIFY_ROOT){
            if(android.os.Process.myUid()!=0)throw new SecurityException("Root service required");
            IBinder witness=data.readStrongBinder();
            Parcel proof=Parcel.obtain(),answer=Parcel.obtain();
            try {
                proof.writeInterfaceToken(HostProtocol.TOKEN);
                if(witness==null || !witness.transact(HostProtocol.VERIFY_ROOT,proof,answer,0))
                    throw new SecurityException("Missing root callback");
                answer.readException();
                reply.writeNoException();
                reply.writeInt(HostProtocol.SERVICE_VERSION);
            } finally { proof.recycle();answer.recycle(); }
            return true;
        }
        boolean scoped=code!=HostProtocol.CREATE && code!=HostProtocol.CURRENT_APP;
        final int session=scoped?data.readInt():-1;
        final IBinder client=scoped?data.readStrongBinder():null;
        try {
            if(code==HostProtocol.CURRENT_APP){String current=run(()->foreground().toString());reply.writeNoException();reply.writeString(current);
            }else if(code==HostProtocol.CREATE){
                Surface surface=Surface.CREATOR.createFromParcel(data);int w=data.readInt(),h=data.readInt(),dpi=data.readInt(),slot=data.readInt();IBinder owner=data.readStrongBinder();
                int id;
                try{id=run(()->{
                    checkDisplay(w,h,dpi);
                    if(owner==null || !owner.isBinderAlive())throw new IllegalArgumentException("Live display owner required");
                    Session previous=sessions.at(slot);if(previous!=null){active=previous;release();}
                    Session next=new Session();next.width=w;next.height=h;next.owner=owner;
                    next.display=shellContext.getSystemService(DisplayManager.class).createVirtualDisplay("FoldSpace "+(slot==0?"video":"game"),w,h,dpi,surface,trustedFlags,null,worker);
                    if(next.display==null)throw new IllegalStateException("Display creation returned null");
                    int displayId;
                    try {
                        displayId=next.display.getDisplay().getDisplayId();next.id=displayId;
                        sessions.put(slot,displayId,next);
                    } catch(RuntimeException error) {
                        next.display.release();
                        throw error;
                    }
                    active=next;
                    next.death=()->worker.post(()->{if(sessions.get(displayId)==next){active=next;release();}});
                    try{owner.linkToDeath(next.death,0);configureDisplay(displayId);return displayId;}
                    catch(Exception error){release();throw error;}
                });}catch(TimeoutException | InterruptedException error){
                    // CREATE may already be running when its caller times out and never
                    // learns a display id. Clean up only the matching owner/slot.
                    worker.post(()->{
                        if(!HostNative.validSlot(slot))return;
                        Session orphan=sessions.at(slot);
                        if(orphan!=null && HostSessionKey.owns(orphan.owner,owner)){active=orphan;release();}
                    });
                    throw error;
                }finally{surface.release();}
                reply.writeNoException();reply.writeInt(id);
            }else if(code==HostProtocol.LAUNCH){
                Intent intent=Intent.CREATOR.createFromParcel(data);
                int taskId=data.readInt(),sourceDisplay=data.readInt();boolean video=data.readInt()!=0;
                String result=runHost(session,client,()->{
                    active.video=video;
                    String launched=launch(intent,taskId,sourceDisplay);
                    interactive.put(session,active);
                    return launched;
                });reply.writeNoException();reply.writeString(result);
            }else if(code==HostProtocol.TOUCH){
                MotionEvent event=MotionEvent.CREATOR.createFromParcel(data);
                boolean ok;try{ok=touch(session,client,event);}finally{event.recycle();}reply.writeNoException();reply.writeInt(ok?1:0);
            }else if(code==HostProtocol.RESIZE){
                int w=data.readInt(),h=data.readInt(),dpi=data.readInt();
                runHost(session,client,()->{
                    checkDisplay(w,h,dpi);
                    synchronized(active){
                        cancelInput(active,session);
                        active.display.resize(w,h,dpi);active.width=w;active.height=h;
                    }
                    return null;
                });
                reply.writeNoException();
            }else if(code==HostProtocol.RELEASE){
                String result=run(()->{
                    Session ended=sessions.get(session);
                    if(ended==null || !HostSessionKey.owns(ended.owner,client))return "session already ended";
                    active=ended;release();return ended.transfer+"; "+ended.continuity;
                },true);
                reply.writeNoException();reply.writeString(result);
            }else if(code==HostProtocol.STATUS){String state=runHost(session,client,()->status().toString());reply.writeNoException();reply.writeString(state);
            }else if(code==HostProtocol.SEEK){float fraction=data.readFloat();float[] line=data.createFloatArray();boolean ok=runHost(session,client,()->seek(fraction,line));reply.writeNoException();reply.writeInt(ok?1:0);
            }else if(code==HostProtocol.KEY){int key=data.readInt();if(key!=KeyEvent.KEYCODE_BACK)throw new SecurityException("Unsupported key");runHost(session,client,()->{active.interactive=true;long t=SystemClock.uptimeMillis();KeyEvent down=new KeyEvent(t,t,KeyEvent.ACTION_DOWN,key,0);KeyEvent up=new KeyEvent(t,t,KeyEvent.ACTION_UP,key,0);injectEvent(down);injectEvent(up);return null;});reply.writeNoException();}
        }catch(Exception error){Throwable cause=error instanceof ExecutionException?error.getCause():error;Log.e("FoldSpaceHost","command "+code+" failed",cause);reply.writeException(new IllegalStateException(cause.toString()));}
        return true;
    }
    private <T>T run(Callable<T> task)throws Exception{return run(task,false);}
    private <T>T run(Callable<T> task,boolean mustFinish)throws Exception{
        FutureTask<T> future=new FutureTask<>(task);
        if(!worker.post(future))throw new IllegalStateException("Host stopped");
        try{return future.get(12,TimeUnit.SECONDS);}
        catch(TimeoutException | InterruptedException error){
            if(!mustFinish){
                worker.removeCallbacks(future);
                future.cancel(false);
            }
            throw error;
        }
    }
    private <T>T runHost(int session,IBinder client,Callable<T> task)throws Exception{
        return run(()->{
            active=sessions.get(session);
            if(active==null || active.display==null || !HostSessionKey.owns(active.owner,client))
                throw new IllegalStateException("This display session has ended");
            return task.call();
        });
    }
    private static void checkDisplay(int w,int h,int dpi){
        if(!HostNative.validDisplay(w,h,dpi))throw new IllegalArgumentException("Display geometry outside supported bounds");
    }
    private void configureDisplay(int id){
        // Changes apply only to our temporary display, never to the phone's physical display.
        for(String[] command:new String[][]{{"/system/bin/wm","set-ignore-orientation-request","-d",String.valueOf(id),"true"},{"/system/bin/wm","user-rotation","-d",String.valueOf(id),"lock","0"}}){
            try{java.lang.Process p=new ProcessBuilder(command).redirectErrorStream(true).start();if(!p.waitFor(2,TimeUnit.SECONDS)){p.destroy();Log.w("FoldSpaceHost","Temporary display rotation configuration timed out");}else if(p.exitValue()!=0)Log.w("FoldSpaceHost","Temporary display rotation configuration unavailable");}
            catch(Exception e){Log.w("FoldSpaceHost","Temporary display configuration unavailable",e);}
        }
    }
    private java.util.List<android.app.ActivityManager.RunningTaskInfo> tasks(){return shellContext.getSystemService(android.app.ActivityManager.class).getRunningTasks(100);}
    private int displayOf(android.app.ActivityManager.RunningTaskInfo task){try{return task.getClass().getField("displayId").getInt(task);}catch(ReflectiveOperationException e){throw new IllegalStateException("Task display metadata unavailable",e);}}
    private android.app.ActivityManager.RunningTaskInfo task(int id){for(android.app.ActivityManager.RunningTaskInfo task:tasks())if(task.taskId==id)return task;return null;}
    private JSONObject foreground()throws Exception{
        for(android.app.ActivityManager.RunningTaskInfo task:tasks()){
            if(displayOf(task)!=Display.DEFAULT_DISPLAY || task.topActivity==null)continue;
            String pkg=task.topActivity.getPackageName();
            Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);android.content.pm.ResolveInfo launcher=shellContext.getPackageManager().resolveActivity(home,0);
            String homePackage=launcher==null || launcher.activityInfo==null?"":launcher.activityInfo.packageName;
            int type=0;
            try{type=(Integer)task.getClass().getMethod("getActivityType").invoke(task);}catch(ReflectiveOperationException ignored){}
            if(!HostNative.adoptable(pkg,homePackage,type))return new JSONObject();
            Intent launch=shellContext.getPackageManager().getLaunchIntentForPackage(pkg);if(launch==null || launch.getComponent()==null)return new JSONObject();
            JSONObject result=new JSONObject();result.put("component",launch.getComponent().flattenToString());result.put("taskId",task.taskId);result.put("displayId",displayOf(task));result.put("package",pkg);return result;
        }
        return new JSONObject();
    }
    private boolean moveTask(int taskId,int destination){
        if(destination==Display.DEFAULT_DISPLAY)throw new IllegalArgumentException("Foreground task transfer is only for hosting");
        try{
            java.lang.Process process=new ProcessBuilder("/system/bin/am","display","move-stack",String.valueOf(taskId),String.valueOf(destination)).redirectErrorStream(true).start();
            if(!process.waitFor(2,TimeUnit.SECONDS)){process.destroy();return false;}
            if(process.exitValue()!=0)return false;
            for(int i=0;i<8;i++){android.app.ActivityManager.RunningTaskInfo moved=task(taskId);if(moved!=null && displayOf(moved)==destination)return true;SystemClock.sleep(50);}
        }catch(Exception e){Log.w("FoldSpaceHost","Task transfer unavailable",e);}return false;
    }
    private String launch(Intent launch,int existingTaskId,int sourceDisplay)throws Exception{
        if(active.display==null)throw new IllegalStateException("Create display first");
        ComponentName component=launch.getComponent();if(component==null)throw new IllegalArgumentException("Explicit launcher required");
        boolean launcher=false;
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(component.getPackageName());
        for(android.content.pm.ResolveInfo info:shellContext.getPackageManager().queryIntentActivities(query,0)){
            if(info.activityInfo!=null && info.activityInfo.exported && info.activityInfo.enabled
                    && component.getPackageName().equals(info.activityInfo.packageName) && component.getClassName().equals(info.activityInfo.name)){launcher=true;break;}
        }
        if(!launcher)throw new IllegalArgumentException("Not an installed launcher activity");
        for(Session other:sessions.values())if(other!=active && component.getPackageName().equals(other.targetPackage))throw new IllegalStateException("该应用已在另一个分区运行，请选择其他应用");
        active.targetPackage=component.getPackageName();clearSeek();active.nextTreeQuery=0;
        List<android.app.ActivityManager.RunningTaskInfo> snapshot=tasks();
        int[] candidates=new int[snapshot.size()*2];
        int used=0;
        for(android.app.ActivityManager.RunningTaskInfo candidate:snapshot){
            if(candidate.topActivity==null || !active.targetPackage.equals(candidate.topActivity.getPackageName()))continue;
            candidates[used++]=candidate.taskId;
            candidates[used++]=displayOf(candidate);
        }
        int current=HostNative.launchTarget(existingTaskId,sourceDisplay,Arrays.copyOf(candidates,used));
        if(current>=0){
            PlaybackCheckpoint checkpoint=capturePlayback(Display.DEFAULT_DISPLAY,current);
            if(moveTask(current,active.display.getDisplay().getDisplayId())){
                active.restoreTaskId=current;active.restoreDisplayId=Display.DEFAULT_DISPLAY;active.transfer="adopted task="+current;
                restorePlayback(checkpoint,active.display.getDisplay().getDisplayId());return active.transfer;
            }
            throw new IllegalStateException("无法移动现有应用任务，已保留原页面，请退出后重试");
        }
        if(current!=HostNative.START)throw new IllegalStateException("原应用任务已变化，已取消承接以避免重新打开视频");
        // Argument array: user-supplied labels/URLs are never interpreted by a shell.
        java.lang.Process process=new ProcessBuilder("/system/bin/am","start","--display",String.valueOf(active.display.getDisplay().getDisplayId()),"--windowingMode","1","-a",Intent.ACTION_MAIN,"-c",Intent.CATEGORY_LAUNCHER,"-n",component.flattenToString(),"-f","0x10000000").redirectErrorStream(true).start();
        if(!process.waitFor(5,TimeUnit.SECONDS)){process.destroy();throw new IllegalStateException("应用启动超时，请在目录中重试");}
        java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[2048];int read;
        try(java.io.InputStream stream=process.getInputStream()){while((read=stream.read(buffer))!=-1){output.write(buffer,0,read);if(output.size()>16384)throw new IllegalStateException("Unexpected launch response");}}
        String result=output.toString("UTF-8");if(process.waitFor()!=0 || result.contains("Error:"))throw new IllegalStateException(result);
        for(android.app.ActivityManager.RunningTaskInfo hosted:tasks())if(displayOf(hosted)==active.display.getDisplay().getDisplayId() && hosted.topActivity!=null && active.targetPackage.equals(hosted.topActivity.getPackageName())){active.restoreTaskId=hosted.taskId;active.restoreDisplayId=Display.DEFAULT_DISPLAY;break;}
        active.transfer="started task="+active.restoreTaskId;
        return active.transfer;
    }
    private synchronized void initInput()throws Exception{
        if(inputManager!=null)return;
        Class<?> clazz;try{clazz=Class.forName("android.hardware.input.InputManagerGlobal");}catch(ClassNotFoundException e){clazz=Class.forName("android.hardware.input.InputManager");}
        Object instance=clazz.getMethod("getInstance").invoke(null);inject=clazz.getMethod("injectInputEvent",InputEvent.class,int.class);
        setDisplayId=InputEvent.class.getMethod("setDisplayId",int.class);
        inputManager=instance;
    }
    private boolean injectEvent(InputEvent event)throws Exception{if(active.display==null)return false;return injectAt(event,active.display.getDisplay().getDisplayId());}
    private boolean injectAt(InputEvent event,int destination)throws Exception{
        if(destination<=Display.DEFAULT_DISPLAY)throw new SecurityException("Only hosted displays accept input");
        if(inputManager==null)initInput();
        setDisplayId.invoke(event,destination);return (Boolean)inject.invoke(inputManager,event,0);
    }
    // A game launch may block the task worker for seconds. Input to the other
    // display never queues behind it, and never uses the worker's active field.
    private boolean touch(int id,IBinder owner,MotionEvent event)throws Exception{
        Session target=interactive.get(id);
        if(target==null || !HostSessionKey.owns(target.owner,owner))
            throw new IllegalStateException("This display session has ended");
        synchronized(target){
            if(interactive.get(id)!=target || !owner.isBinderAlive())
                throw new IllegalStateException("This display session has ended");
            int action=event.getActionMasked();
            boolean end=action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL;
            if(!target.touches.accept(0,event.getDownTime(),action==MotionEvent.ACTION_DOWN,end,true))return false;
            target.interactive=true;
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            long identity=Binder.clearCallingIdentity();
            try{
                boolean accepted=injectAt(event,id);
                if(!accepted && action==MotionEvent.ACTION_DOWN)target.touches.reset();
                if(action!=MotionEvent.ACTION_MOVE){
                    if(target.cancel!=null)target.cancel.recycle();
                    target.cancel=end || !target.touches.active()?null:MotionEvent.obtainNoHistory(event);
                }
                return accepted;
            }finally{Binder.restoreCallingIdentity(identity);}
        }
    }
    private void cancelInput(Session target,int id){
        target.touches.reset();
        MotionEvent event=target.cancel;target.cancel=null;
        if(event==null)return;
        try{event.setAction(MotionEvent.ACTION_CANCEL);injectAt(event,id);}
        catch(Exception ignored){}
        finally{event.recycle();}
    }
    private boolean input(MotionEvent event)throws Exception{if(active.display==null)return false;event.setSource(InputDevice.SOURCE_TOUCHSCREEN);return injectEvent(event);}
    private MediaController controller(){
        try{for(MediaController c:shellContext.getSystemService(MediaSessionManager.class).getActiveSessions(null))if(c.getPackageName().equals(active.targetPackage))return c;}catch(RuntimeException ignored){}
        return null;
    }
    private void initAutomation(){
        if(automationAttempted)return;automationAttempted=true;
        try{
            if(automationEvents==null){automationEvents=new HandlerThread("upper-accessibility-events");automationEvents.start();}
            Class<?> iface=Class.forName("android.app.IUiAutomationConnection");Object connection=Class.forName("android.app.UiAutomationConnection").getConstructor().newInstance();
            Constructor<UiAutomation> ctor=UiAutomation.class.getDeclaredConstructor(Looper.class,iface);ctor.setAccessible(true);automation=ctor.newInstance(automationEvents.getLooper(),connection);
            UiAutomation.class.getMethod("connect",int.class).invoke(automation,1);
            android.accessibilityservice.AccessibilityServiceInfo info=automation.getServiceInfo();
            info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS|android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(info);
        }catch(Exception e){stopAutomation();Log.w("FoldSpaceHost","Native progress discovery unavailable",e);}
    }
    private void stopAutomation(){
        if(automation!=null){
            try{UiAutomation.class.getMethod("disconnect").invoke(automation);}catch(Exception ignored){}
            automation=null;
        }
        if(automationEvents!=null){automationEvents.quitSafely();automationEvents=null;}
    }
    private void querySeek(){
        if(active.display==null || SystemClock.uptimeMillis()<active.nextTreeQuery)return;active.nextTreeQuery=SystemClock.uptimeMillis()+2000;
        querySeek(active.display.getDisplay().getDisplayId());
    }
    private void querySeek(int destination){
        clearSeek();initAutomation();if(automation==null)return;
        Display target=shellContext.getSystemService(DisplayManager.class).getDisplay(destination);if(target==null)return;
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();target.getRealMetrics(metrics);int queryWidth=metrics.widthPixels,queryHeight=metrics.heightPixels;
        List<AccessibilityWindowInfo> windows=automation.getWindowsOnAllDisplays().get(destination);if(windows==null)return;
        int inspected=0;
        for(AccessibilityWindowInfo window:windows){AccessibilityNodeInfo root=window.getRoot();if(root==null)continue;
            ArrayDeque<AccessibilityNodeInfo> queue=new ArrayDeque<>();queue.add(root);
            while(!queue.isEmpty()){
                AccessibilityNodeInfo node=queue.removeFirst();
                if(++inspected>700){node.recycle();while(!queue.isEmpty())queue.removeFirst().recycle();break;}
                CharSequence pkg=node.getPackageName();String cls=String.valueOf(node.getClassName());Rect bounds=new Rect();node.getBoundsInScreen(bounds);
                AccessibilityNodeInfo.RangeInfo range=node.getRangeInfo();
                if(active.targetPackage.contentEquals(pkg==null?"":pkg) && node.isVisibleToUser() && (cls.contains("SeekBar") || range!=null) && HostNative.seekCandidate(bounds.width(),bounds.height(),bounds.centerY(),queryWidth,queryHeight)){
                    if(active.seekNode!=null)active.seekNode.recycle();active.seekNode=AccessibilityNodeInfo.obtain(node);active.seekBounds=new Rect(bounds);
                }
                for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null)queue.add(child);}node.recycle();
            }
        }
    }
    private JSONObject status()throws Exception{
        JSONObject obj=new JSONObject();obj.put("displayId",active.display==null?-1:active.display.getDisplay().getDisplayId());obj.put("package",active.targetPackage);
        obj.put("transfer",active.transfer);obj.put("continuity",active.continuity);
        MediaController c=controller();boolean mediaSeek=false;
        if(c!=null){PlaybackState s=c.getPlaybackState();MediaMetadata m=c.getMetadata();long duration=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if(s!=null && duration>0){mediaSeek=(s.getActions()&PlaybackState.ACTION_SEEK_TO)!=0;long position=s.getPosition();if(s.getState()==PlaybackState.STATE_PLAYING)position+=(long)((SystemClock.elapsedRealtime()-s.getLastPositionUpdateTime())*s.getPlaybackSpeed());
                obj.put("duration",duration);obj.put("position",Math.max(0,Math.min(duration,position)));obj.put("playing",s.getState()==PlaybackState.STATE_PLAYING);}}
        if(!mediaSeek){try{querySeek();}catch(RuntimeException e){clearSeek();Log.w("FoldSpaceHost","Native seek discovery failed",e);}}obj.put("mode",mediaSeek?"media":active.seekBounds!=null?"native":"none");
        if(active.seekNode!=null){AccessibilityNodeInfo.RangeInfo range=active.seekNode.getRangeInfo();if(range!=null && range.getMax()>range.getMin())obj.put("fraction",(range.getCurrent()-range.getMin())/(range.getMax()-range.getMin()));}
        return obj;
    }
    private boolean seek(float fraction,float[] line)throws Exception{
        if(active.display==null || Float.isNaN(fraction))return false;fraction=Math.max(0,Math.min(1,fraction));
        MediaController c=controller();if(c!=null){PlaybackState s=c.getPlaybackState();MediaMetadata m=c.getMetadata();long duration=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);if(s!=null && duration>0 && (s.getActions()&PlaybackState.ACTION_SEEK_TO)!=0){c.getTransportControls().seekTo((long)(fraction*duration));return true;}}
        querySeek();
        if(line==null && active.seekNode!=null){AccessibilityNodeInfo.RangeInfo range=active.seekNode.getRangeInfo();if(range!=null){Bundle args=new Bundle();args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,range.getMin()+fraction*(range.getMax()-range.getMin()));if(active.seekNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),args))return true;}}
        if(line==null && active.seekBounds!=null)line=new float[]{active.seekBounds.left/(float)active.width,active.seekBounds.centerY()/(float)active.height,active.seekBounds.right/(float)active.width,active.seekBounds.centerY()/(float)active.height};
        float[] point=ControlGeometry.point(fraction,line,active.width,active.height);if(point==null)return false;float x=point[0],y=point[1];
        long down=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(down,down,MotionEvent.ACTION_DOWN,x,y,0);input(e);e.recycle();SystemClock.sleep(50);
        e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,Math.min(active.width-1,x+1),y,0);input(e);e.recycle();SystemClock.sleep(30);
        e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,x,y,0);input(e);e.recycle();return true;
    }
    private void clearSeek(){if(active.seekNode!=null){active.seekNode.recycle();active.seekNode=null;}active.seekBounds=null;}
    private static final class PlaybackCheckpoint{
        final int taskId;long position,duration;String mediaId="";float fraction=Float.NaN,min,max;
        PlaybackCheckpoint(int taskId){this.taskId=taskId;}
        boolean available(){return duration>0 || !Float.isNaN(fraction);}
    }
    private PlaybackCheckpoint capturePlayback(int source,int taskId){
        PlaybackCheckpoint saved=new PlaybackCheckpoint(taskId);active.continuity="unavailable";
        if(!active.video){active.continuity="not-video";return saved;}
        try{
            MediaController c=controller();if(c!=null){PlaybackState s=c.getPlaybackState();MediaMetadata m=c.getMetadata();
                if(s!=null && m!=null && (s.getActions()&PlaybackState.ACTION_SEEK_TO)!=0){saved.duration=m.getLong(MediaMetadata.METADATA_KEY_DURATION);saved.position=s.getPosition();saved.mediaId=String.valueOf(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));}}
            if(saved.duration<=0){querySeek(source);if(active.seekNode!=null){AccessibilityNodeInfo.RangeInfo r=active.seekNode.getRangeInfo();
                if(r!=null && r.getMax()>r.getMin()){saved.min=r.getMin();saved.max=r.getMax();saved.fraction=(r.getCurrent()-r.getMin())/(r.getMax()-r.getMin());}}}
            if(saved.available())active.continuity="captured";
        }catch(Exception e){Log.w("FoldSpaceHost","Playback checkpoint unavailable",e);}
        finally{clearSeek();}
        return saved;
    }
    // Keep the existing bounded media checks off the launch critical path. Once
    // the user interacts, no late attempt may change progress or inject a gesture.
    private void restorePlayback(PlaybackCheckpoint saved,int destination){
        if(saved==null || !saved.available())return;
        Session owner=active;
        final long started=SystemClock.uptimeMillis();
        owner.playback=new Runnable(){
            @Override public void run(){
                if(owner.playback!=this || sessions.get(destination)!=owner)return;
                long elapsed=SystemClock.uptimeMillis()-started;
                owner.playback=null;
                if(owner.interactive || elapsed>2200 || !owner.owner.isBinderAlive())return;
                active=owner;
                try{
                    if(checkPlayback(saved,destination,elapsed) && !owner.interactive && elapsed<1900){
                        owner.playback=this;
                        worker.postDelayed(this,300);
                    }
                }catch(Exception e){Log.w("FoldSpaceHost","Playback restore unavailable",e);}
                finally{clearSeek();}
            }
        };
        worker.postDelayed(owner.playback,300);
    }
    private boolean checkPlayback(PlaybackCheckpoint saved,int destination,long elapsed){
        android.app.ActivityManager.RunningTaskInfo current=task(saved.taskId);
        if(current==null || displayOf(current)!=destination || current.topActivity==null
                || !active.targetPackage.equals(current.topActivity.getPackageName()))return false;
        if(saved.duration>0){
            MediaController c=controller();
            if(c==null)return true;
            MediaMetadata m=c.getMetadata();PlaybackState s=c.getPlaybackState();
            if(m==null || s==null || (s.getActions()&PlaybackState.ACTION_SEEK_TO)==0)return true;
            int action=HostNative.mediaAction(saved.duration,m.getLong(MediaMetadata.METADATA_KEY_DURATION),
                    saved.mediaId.equals(String.valueOf(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))),
                    saved.position,s.getPosition(),elapsed);
            if(action==HostNative.RESTORE && !active.interactive){
                c.getTransportControls().seekTo(saved.position);
                active.continuity="media position restored";
            }
            return action==HostNative.RETRY;
        }
        querySeek(destination);
        if(active.seekNode==null)return true;
        AccessibilityNodeInfo.RangeInfo range=active.seekNode.getRangeInfo();
        if(range==null || range.getMax()!=saved.max || range.getMin()!=saved.min)return true;
        float after=(range.getCurrent()-range.getMin())/(range.getMax()-range.getMin());
        int action=HostNative.nativeAction(saved.fraction,after,elapsed);
        if(action==HostNative.RESTORE && !active.interactive){
            Bundle args=new Bundle();
            args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,saved.min+saved.fraction*(saved.max-saved.min));
            boolean ok=active.seekNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),args);
            active.continuity=ok?"native progress requested":"native progress unsupported";
        }
        return action==HostNative.RETRY;
    }
    private void releaseAll(){
        for(Session session:sessions.values()){
            active=session;
            try{release();}catch(RuntimeException e){Log.w("FoldSpaceHost","Display cleanup failed",e);}
        }
    }
    // libsu terminates its non-daemon process as soon as onDestroy returns.
    void closeRootHost(){
        CountDownLatch done=new CountDownLatch(1);
        worker.post(()->{try{releaseAll();}finally{done.countDown();}});
        try{done.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        workerThread.quitSafely();if(automationEvents!=null)automationEvents.quitSafely();
    }
    private void release(){
        if(active==null)return;
        if(active.playback!=null){worker.removeCallbacks(active.playback);active.playback=null;}
        if(active.display!=null)synchronized(active){
            int id=active.id;
            interactive.remove(id,active);cancelInput(active,id);
        }
        ArrayList<Integer> fallback=new ArrayList<>();int destination=active.restoreDisplayId,returned=0;
        try{
            if(active.display!=null){int ownedDisplay=active.id;
                for(android.app.ActivityManager.RunningTaskInfo hosted:tasks())if(displayOf(hosted)==ownedDisplay){
                    if(backgroundReturn.restore(hosted,destination))returned++;else fallback.add(hosted.taskId);
                }
            }
            active.transfer="background return count="+returned+" fallback="+fallback.size();
            // Returning apps to the background must not inject progress touches into display 0.
            active.continuity="background return; playback restore skipped";
        }catch(RuntimeException error){active.transfer="background return unavailable";Log.w("FoldSpaceHost","Task background return failed",error);}
        finally{
            active.restoreTaskId=-1;clearSeek();active.targetPackage="";
            if(active.owner!=null && active.death!=null)try{active.owner.unlinkToDeath(active.death,0);}catch(RuntimeException ignored){}
            if(active.display!=null){
                sessions.remove(active.id);
                try{active.display.release();}
                catch(RuntimeException error){Log.w("FoldSpaceHost","Display already closed",error);}
                finally{active.display=null;}
            }
            for(int taskId:fallback){boolean lowered=backgroundReturn.lowerAfterDisplayRemoval(taskId,destination);active.transfer+="; lower task="+taskId+" success="+lowered;}
            if(sessions.isEmpty()){stopAutomation();automationAttempted=false;}
        }
    }
}
