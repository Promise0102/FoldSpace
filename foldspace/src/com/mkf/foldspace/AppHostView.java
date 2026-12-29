package com.mkf.foldspace;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** Live app above the hinge, unobstructed gesture pad below it. */
public final class AppHostView extends FrameLayout implements TextureView.SurfaceTextureListener,AppHostController.Listener{
    private final TextureView texture;
    private final TextView message;
    private final AppCatalog.App app;
    private final int slot;
    private final Runnable launched;
    private AppHostController controller,closingController;
    private Surface surface;
    private int width,height;
    private boolean disposed,recorded,failed;
    private boolean dragCancelled;
    private java.util.function.IntPredicate appSwipe;
    private UpperAppSwipe swipe;
    private final RenderNative.Controls geometry=new RenderNative.Controls();
    private final Matrix padTransform=new Matrix();
    private Bitmap backdrop,spare;
    private boolean copying,hasFrame;
    private int generation;
    private long retryAfter;
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private long backdropAt=-1;
    private final Rect backdropBounds=new Rect();
    private final Paint backdropPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
    public AppHostView(Context c,AppCatalog.App app,int slot,Runnable launched){
        super(c);this.app=app;this.slot=slot;this.launched=launched;setBackgroundColor(SpaceStyle.PAPER);
        texture=new TextureView(c);texture.setSurfaceTextureListener(this);addView(texture,new LayoutParams(-1,-1));
        message=SpaceStyle.text(c,RootAccess.selected(c)?"正在连接 Root 服务…":"正在连接 Shizuku…",14,SpaceStyle.INK);message.setGravity(Gravity.CENTER);message.setBackgroundColor(SpaceStyle.PAPER);message.setPadding(dp(20),dp(12),dp(20),dp(12));addView(message,new LayoutParams(-1,-1));
        texture.setOnTouchListener((v,event)->{if(controller!=null)controller.touch(event,null);return true;});
    }
    public View controls(Runnable directory,Runnable settings,Runnable games,TextView rotateButton){
        LinearLayout box=new LinearLayout(getContext());box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar=new LinearLayout(getContext());bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back=SpaceStyle.button(getContext(),"返回");back.setContentDescription("返回上方应用，长按打开视频目录");back.setOnClickListener(v->{if(controller!=null)controller.back();});back.setOnLongClickListener(v->{directory.run();return true;});bar.addView(back,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView gameButton=SpaceStyle.button(getContext(),"游戏双开");gameButton.setOnClickListener(v->games.run());LinearLayout.LayoutParams gameParams=new LinearLayout.LayoutParams(0,dp(48),1.4f);gameParams.leftMargin=dp(6);bar.addView(gameButton,gameParams);
        LinearLayout.LayoutParams rotateParams=new LinearLayout.LayoutParams(0,dp(48),1);rotateParams.leftMargin=dp(6);bar.addView(rotateButton,rotateParams);
        TextView settingsButton=SpaceStyle.button(getContext(),"设置");settingsButton.setContentDescription("打开下半屏设置");settingsButton.setOnClickListener(v->settings.run());LinearLayout.LayoutParams settingsParams=new LinearLayout.LayoutParams(0,dp(48),1);settingsParams.leftMargin=dp(6);bar.addView(settingsButton,settingsParams);
        box.addView(bar,new LinearLayout.LayoutParams(-1,dp(48)));
        View pad=new View(getContext());pad.setBackground(new LiquidGlassDrawable(pad,26));pad.setContentDescription("触控区，轻点及上下滑动同步到上方应用");pad.setFocusable(true);
        pad.setOnTouchListener((v,event)->{
            v.getParent().requestDisallowInterceptTouchEvent(true);
            if(controller==null)return true;
            if(geometry.prepare(width,height,v.getWidth(),v.getHeight(),getResources().getDisplayMetrics().density)
                    && geometry.canMap())padTransform.setScale(geometry.scaleX(),geometry.scaleY());
            if(!geometry.canMap())return true;
            // Android transforms every pointer and historical sample as one event.
            controller.touch(event,padTransform);
            return true;
        });
        LinearLayout.LayoutParams padParams=new LinearLayout.LayoutParams(-1,0,1);padParams.topMargin=dp(12);box.addView(pad,padParams);
        TextView note=SpaceStyle.text(getContext(),"触控区轻点和滑动均传递到上方应用",10,SpaceStyle.MUTED);note.setGravity(Gravity.CENTER);box.addView(note,new LinearLayout.LayoutParams(-1,dp(26)));return box;
    }
    public void setAppSwipeListener(java.util.function.IntPredicate listener){
        if(swipe!=null){swipe.cancel();swipe=null;}
        appSwipe=listener;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent event){
        if(slot!=0 || appSwipe==null || failed || disposed)return false;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            dragCancelled=false;
            geometry.prepare(getWidth(),getHeight(),0,0,getResources().getDisplayMetrics().density);
            swipe=new UpperAppSwipe(ViewConfiguration.get(getContext()).getScaledTouchSlop(),geometry.threshold());
            swipe.start(event.getRawX(),event.getRawY());return false;
        }
        if(swipe==null)return false;
        if(action==MotionEvent.ACTION_CANCEL){swipe.cancel();return false;}
        // Interception sends ACTION_CANCEL to the hosted app before this view owns the horizontal drag.
        if(action==MotionEvent.ACTION_UP)return false;
        return swipe.move(event.getRawX(),event.getRawY(),event.getPointerCount());
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        if(slot!=0 || appSwipe==null || swipe==null)return super.onTouchEvent(event);
        int action=event.getActionMasked();
        if(event.getPointerCount()>1 || action==MotionEvent.ACTION_CANCEL){swipe.cancel();dragCancelled=true;restoreDrag();return true;}
        if(dragCancelled)return true;
        if(action==MotionEvent.ACTION_MOVE){setTranslationX(geometry.drag(swipe.distance(event.getRawX())));return true;}
        if(action==MotionEvent.ACTION_UP){int direction=swipe.finish(event.getRawX(),event.getRawY());if(direction==0 || !appSwipe.test(direction))restoreDrag();return true;}
        return true;
    }
    private void restoreDrag(){if(getTranslationX()!=0)animate().translationX(0).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
    public void back(){if(controller!=null)controller.back();}
    void cancelInput(){if(controller!=null)controller.cancelTouch();if(swipe!=null)swipe.cancel();dragCancelled=true;restoreDrag();}
    public AppCatalog.App app(){return app;}
    public boolean isReusable(){return !disposed && !failed;}
    public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){
        if(disposed)return;
        releaseBackdrop();
        width=w;height=h;surface=new Surface(st);
        failed=false;message.setOnClickListener(null);message.setClickable(false);
        message.setVisibility(VISIBLE);message.setText("正在连接分区…");
        controller=new AppHostController(getContext(),app,slot,this);controller.prepare(surface,w,h,density());
    }
    public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){
        if(w!=width || h!=height)releaseBackdrop();
        width=w;height=h;if(controller!=null)controller.resize(w,h,density());
    }
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st){if(controller!=null){closingController=controller;controller=null;closingController.dispose();}if(surface!=null){surface.release();surface=null;}releaseBackdrop();return true;}
    public void onSurfaceTextureUpdated(SurfaceTexture st){if(slot==1)hasFrame=true;}
    public void dispose(){dispose(null);}
    public void dispose(Runnable completion){
        disposed=true;animate().cancel();texture.animate().cancel();
        if(controller!=null){closingController=controller;controller=null;}
        if(closingController!=null)closingController.dispose(completion);else if(completion!=null)completion.run();
        if(surface!=null){surface.release();surface=null;}releaseBackdrop();
    }
    void drawBackdrop(Canvas canvas,SpacePanel panel){
        // No GPU readback from the drawing call. A snapshot is requested only when the
        // visible glass needs one. Never sample video, hidden windows or settings.
        if(slot!=1 || disposed || failed || !panel.dynamicBackdrop() || !texture.isAvailable()
                || surface==null || !surface.isValid() || !isShown())return;
        long now=android.os.SystemClock.uptimeMillis();
        if(!copying && hasFrame && now>=retryAfter){
            long sample=RenderNative.sample(true,width,height,backdrop==null?0:backdrop.getWidth(),
                    backdrop==null?0:backdrop.getHeight(),now,backdropAt);
            if(sample>0){
                int w=(int)(sample>>>32),h=(int)sample,version=generation;
                if(spare==null || spare.getWidth()!=w || spare.getHeight()!=h)
                    spare=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                Bitmap into=spare;spare=null;copying=true;hasFrame=false;
                main.post(()->{
                    if(disposed || version!=generation)return;
                    if(!panel.dynamicBackdrop() || surface==null || !surface.isValid()){
                        copying=false;spare=into;return;
                    }
                    try{
                        PixelCopy.request(surface,into,status->{
                            if(disposed || version!=generation)return;
                            copying=false;
                            if(status!=PixelCopy.SUCCESS || !panel.dynamicBackdrop()){
                                spare=into;retryAfter=android.os.SystemClock.uptimeMillis()+1000;
                                return;
                            }
                            spare=backdrop;backdrop=into;backdropAt=android.os.SystemClock.uptimeMillis();
                            panel.snapshotReady();
                        },main);
                    }catch(RuntimeException e){
                        copying=false;spare=into;retryAfter=android.os.SystemClock.uptimeMillis()+1000;
                    }
                });
            }
        }
        if(backdrop!=null){backdropBounds.set(0,0,getWidth(),getHeight());canvas.drawBitmap(backdrop,null,backdropBounds,backdropPaint);}
    }
    void releaseBackdrop(){generation++;copying=false;hasFrame=false;backdrop=null;spare=null;backdropAt=-1;retryAfter=0;}
    public void ready(int id){failed=false;message.setVisibility(GONE);texture.setAlpha(0);texture.animate().alpha(1).setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();if(!recorded){recorded=true;launched.run();}}
    public void error(String value){
        if(disposed)return;
        failed=true;
        message.setText(value+"\n\n点按重试");
        message.setVisibility(VISIBLE);message.setBackgroundColor(0xE60B1221);
        message.setOnClickListener(v->{
            if(disposed || !failed || surface==null || !surface.isValid())return;
            failed=false;
            message.setOnClickListener(null);message.setClickable(false);
            message.setText("正在重新连接…");
            controller=new AppHostController(getContext(),app,slot,this);
            controller.prepare(surface,width,height,density());
        });
    }
    public void state(JSONObject state){} // progress UI was deliberately removed; host diagnostics remain available
    public void seekResult(boolean ok){}
    private int density(){return Math.max(120,Math.min(640,getResources().getDisplayMetrics().densityDpi));}
    private int dp(float value){return SpaceStyle.dp(getContext(),value);}
}
