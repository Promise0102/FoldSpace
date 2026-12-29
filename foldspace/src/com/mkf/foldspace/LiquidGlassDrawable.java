package com.mkf.foldspace;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.WeakHashMap;
import static com.mkf.foldspace.RenderNative.Glass.*;

/**
 * Native adapter for QmDeve/AndroidLiquidGlassView's MIT AGSL shader and RenderNode pipeline.
 * Copyright (c) 2025-2026 Donny Yang; full license in AndroidLiquidGlassView-MIT-LICENSE.txt.
 * Upstream commit: d4238c557e46271f29ec0e3d3ee211bcf58dc2e0. Shader kept unmodified.
 */
final class LiquidGlassDrawable extends Drawable {
    private static final WeakHashMap<View,Backdrop> BACKDROPS=new WeakHashMap<>();
    private static boolean capturing;
    private final View host;
    private final RenderNative.Glass glass;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private final Path clip=new Path();
    private final RectF stroke=new RectF();
    private final Matrix highlightPosition=new Matrix();
    private LinearGradient edge,fill;
    private RadialGradient glow,pressedGlow;
    private float cachedRadius=-1;
    private Api33 renderer;
    private boolean unsupported;
    private float touchX=.3f,touchY=.2f;
    private int opacity=255;
    LiquidGlassDrawable(View host,float radius){this.host=host;glass=new RenderNative.Glass(radius);}
    static boolean isCapturing(){return capturing;}
    static void invalidateScene(View root){
        Backdrop scene=BACKDROPS.get(root);
        if(scene!=null)scene.recordedAt=-1;
    }
    static void releaseScene(View root){
        Backdrop old=BACKDROPS.remove(root);
        if(old!=null)old.node.discardDisplayList();
    }
    private void prepareShape(Rect bounds,float radius){
        if(cachedRadius==radius && rect.left==bounds.left && rect.right==bounds.right
                && rect.top==bounds.top && rect.bottom==bounds.bottom)return;
        cachedRadius=radius;rect.set(bounds);
        clip.rewind();clip.addRoundRect(rect,radius,radius,Path.Direction.CW);
        stroke.set(rect);stroke.inset(glass.values[INSET],glass.values[INSET]);
        edge=new LinearGradient(stroke.left,stroke.top,stroke.right,stroke.bottom,
                new int[]{0xD4EFFFFF,0x24BDCCFF,0x8697BAEF},new float[]{0,.55f,1},Shader.TileMode.CLAMP);
        fill=null;
        float spread=glass.values[HIGHLIGHT];
        glow=new RadialGradient(0,0,spread,0x3DFFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP);
        pressedGlow=null;
    }
    @Override public void draw(Canvas canvas){
        if(capturing || getBounds().isEmpty())return;
        Rect bounds=getBounds();
        if(!glass.prepare(bounds.width(),bounds.height(),host.getResources().getDisplayMetrics().density,host.isPressed()))return;
        float radius=glass.values[RADIUS];
        prepareShape(bounds,radius);
        int save=canvas.save();canvas.clipPath(clip);
        boolean drawn=false;
        if(Build.VERSION.SDK_INT>=33 && canvas.isHardwareAccelerated() && !unsupported){
            try{
                View root=host;while(root.getParent() instanceof View){root=(View)root.getParent();if(root instanceof SpacePanel)break;}
                if(root instanceof SpacePanel && ((SpacePanel)root).simpleGlass()){
                    renderer=null;
                }else{
                    if(renderer==null)renderer=new Api33(host);
                    Backdrop backdrop=BACKDROPS.get(root);if(backdrop==null){backdrop=new Backdrop();BACKDROPS.put(root,backdrop);}backdrop.record(root);
                    renderer.draw(canvas,backdrop.node,root,host,rect,glass);drawn=true;
                }
            }catch(RuntimeException error){unsupported=true;android.util.Log.w("FoldSpaceGlass","Using glass fallback on this renderer",error);}
        }
        if(!drawn){
            if(fill==null)fill=new LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
                    new int[]{0xAA8BADD2,0x88526A9B,0xAA233A61},null,Shader.TileMode.CLAMP);
            paint.setShader(fill);paint.setAlpha(opacity);canvas.drawRect(rect,paint);paint.setShader(null);
        }
        paint.setColor(host.isPressed()?0x3649BFFF:host.isSelected()?0x385FADFF:0x164C8BF2);
        paint.setAlpha(paint.getAlpha()*opacity/255);canvas.drawRect(rect,paint);
        if(host.isPressed() && pressedGlow==null)
            pressedGlow=new RadialGradient(0,0,glass.values[HIGHLIGHT],0x85FFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP);
        RadialGradient light=host.isPressed()?pressedGlow:glow;
        highlightPosition.setTranslate(rect.left+rect.width()*touchX,rect.top+rect.height()*touchY);
        light.setLocalMatrix(highlightPosition);
        paint.setAlpha(opacity);paint.setShader(light);canvas.drawRect(rect,paint);
        canvas.restoreToCount(save);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(glass.values[STROKE]);
        paint.setShader(edge);canvas.drawRoundRect(stroke,radius,radius,paint);paint.setShader(null);paint.setStyle(Paint.Style.FILL);
    }
    @Override public void setHotspot(float x,float y){
        float nx=Math.max(0,Math.min(1,x/Math.max(1,host.getWidth())));
        float ny=Math.max(0,Math.min(1,y/Math.max(1,host.getHeight())));
        if(Math.abs(nx-touchX)<.01f && Math.abs(ny-touchY)<.01f)return;
        touchX=nx;touchY=ny;invalidateSelf();
    }
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] state){invalidateSelf();return true;}
    @Override public void setAlpha(int alpha){if(alpha!=opacity){opacity=alpha;invalidateSelf();}}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

    private static final class Backdrop {
        final RenderNode node=new RenderNode("FoldSpace shared glass backdrop");long recordedAt=-1;
        void record(View root){
            long current=android.os.SystemClock.uptimeMillis();
            int width=root.getWidth(),height=root.getHeight();
            if(recordedAt>=0 && node.hasDisplayList() && node.getWidth()==width && node.getHeight()==height
                    && root instanceof SpacePanel && !((SpacePanel)root).dynamicBackdrop())return;
            long sample=RenderNative.sample(false,width,height,node.getWidth(),node.getHeight(),current,
                    node.hasDisplayList()?recordedAt:-1);
            if(sample==0)return;
            if(sample<0)throw new IllegalStateException("Backdrop not laid out");
            node.setPosition(0,0,width,height);Canvas recording=node.beginRecording(width,height);capturing=true;
            try{drawScene(recording,root,root instanceof SpacePanel?(SpacePanel)root:null);recordedAt=current;}finally{capturing=false;node.endRecording();}
        }
        // Never re-enter root.draw(): doing so can poison cached child display lists or create a
        // RenderNode cycle. Record background layers explicitly, excluding interactive glass.
        private void drawScene(Canvas canvas,View view,SpacePanel panel){
            if(view.getVisibility()!=View.VISIBLE || view.getAlpha()==0 || view instanceof GlassButton || view instanceof GlassLayout || view instanceof GlassToggle || view instanceof android.widget.GridLayout)return;
            if(view.getWidth()==0 || view.getHeight()==0 || canvas.quickReject(0,0,view.getWidth(),view.getHeight()))return;
            int save=canvas.save();canvas.clipRect(0,0,view.getWidth(),view.getHeight());
            Drawable background=view.getBackground();if(background!=null && !(background instanceof LiquidGlassDrawable))background.draw(canvas);
            if(view instanceof AppHostView){if(panel!=null)((AppHostView)view).drawBackdrop(canvas,panel);}
            else if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);int childSave=canvas.save();canvas.translate(child.getLeft()-view.getScrollX()+child.getTranslationX(),child.getTop()-view.getScrollY()+child.getTranslationY());drawScene(canvas,child,panel);canvas.restoreToCount(childSave);
            }}
            canvas.restoreToCount(save);
        }
    }
    @android.annotation.TargetApi(33)
    private static final class Api33 {
        private static String shaderCode;
        private final RuntimeShader shader;
        private final RenderNode node=new RenderNode("FoldSpace refractive glass control");
        private final int[] hostPosition=new int[2],rootPosition=new int[2];
        private int appliedRevision;
        private float blurRadius;
        private RenderEffect blur;
        private RenderNode source;
        private float lastX,lastY;
        Api33(View host){
            if(shaderCode==null)try(InputStream input=host.getResources().openRawResource(R.raw.liquidglass_effect);ByteArrayOutputStream output=new ByteArrayOutputStream()){
                byte[] buffer=new byte[2048];int count;while((count=input.read(buffer))!=-1)output.write(buffer,0,count);shaderCode=new String(output.toByteArray(),StandardCharsets.UTF_8);
            }catch(IOException error){throw new IllegalStateException("Liquid glass shader unavailable",error);}
            shader=new RuntimeShader(shaderCode);
        }
        void draw(Canvas canvas,RenderNode backdrop,View root,View host,RectF bounds,RenderNative.Glass glass){
            int width=(int)bounds.width(),height=(int)bounds.height();if(width<=0 || height<=0)return;
            host.getLocationInWindow(hostPosition);root.getLocationInWindow(rootPosition);
            float x=hostPosition[0]-rootPosition[0]+bounds.left,y=hostPosition[1]-rootPosition[1]+bounds.top;
            if(source!=backdrop || x!=lastX || y!=lastY || node.getWidth()!=width || node.getHeight()!=height || !node.hasDisplayList()){
                node.setPosition(0,0,width,height);
                Canvas content=node.beginRecording(width,height);
                try{content.translate(-x,-y);content.drawRenderNode(backdrop);}finally{node.endRecording();}
                source=backdrop;lastX=x;lastY=y;
            }
            if(appliedRevision!=glass.revision){
                float[] p=glass.values;float radius=p[RADIUS];
                shader.setFloatUniform("size",width,height);shader.setFloatUniform("offset",0,0);shader.setFloatUniform("cornerRadii",radius,radius,radius,radius);
                shader.setFloatUniform("refractionHeight",p[REFRACTION_HEIGHT]);shader.setFloatUniform("refractionAmount",p[REFRACTION_AMOUNT]);
                shader.setFloatUniform("depthEffect",p[DEPTH]);shader.setFloatUniform("chromaticAberration",p[ABERRATION]);
                shader.setFloatUniform("contrast",p[CONTRAST]);shader.setFloatUniform("whitePoint",p[WHITE]);shader.setFloatUniform("chromaMultiplier",p[CHROMA]);
                shader.setFloatUniform("tintColor",p[TINT_R],p[TINT_G],p[TINT_B]);shader.setFloatUniform("tintAlpha",p[TINT_ALPHA]);
                if(blur==null || blurRadius!=p[BLUR]){
                    blurRadius=p[BLUR];
                    blur=RenderEffect.createBlurEffect(blurRadius,blurRadius,Shader.TileMode.CLAMP);
                }
                node.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader,"content"),blur));
                appliedRevision=glass.revision;
            }
            int save=canvas.save();canvas.translate(bounds.left,bounds.top);canvas.drawRenderNode(node);canvas.restoreToCount(save);
        }
    }
}
