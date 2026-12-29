package com.mkf.foldspace;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.TextView;

/** Shared colors, radii and controls for the directory, player and lower-half settings. */
final class SpaceStyle {
    static final int INK=0xFFF4F7FF, MUTED=0xFFB5C3DB, ACCENT=0xFFB1CAFF;
    static final int PAPER=0xFF0B1221, PANEL=0xFF2A3C60, CARD=0x344E6898;
    static final int TINT=0x2A7295CF, DIVIDER=0x20DDEBFF, RIM=0x26D8E4FF;
    static int dp(Context c,float value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
    static TextView text(Context c,String value,float size,int color){
        TextView view=new TextView(c);view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setIncludeFontPadding(false);return view;
    }
    static Drawable glass(Context c,int radius,int color){
        GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(c,radius));shape.setStroke(dp(c,1),RIM);
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF),shape,null);
    }

    static TextView button(Context c,String label){
        TextView view=new GlassButton(c);view.setText(label);view.setTextSize(13);view.setTextColor(INK);view.setIncludeFontPadding(false);view.setGravity(Gravity.CENTER);view.setClickable(true);view.setFocusable(true);
        view.setMinHeight(dp(c,48));view.setMaxLines(1);
        if(!"‹".equals(label) && !"›".equals(label))
            view.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return view;
    }
    static void press(android.view.View view){
        view.setOnTouchListener((v,event)->{
            int action=event.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN){v.animate().cancel();v.animate().scaleX(.965f).scaleY(.94f).setDuration(110).start();}
            else if(action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_CANCEL){v.animate().cancel();v.animate().scaleX(1).scaleY(1).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(.8f)).start();}
            return false;
        });
    }
    private SpaceStyle(){}
}
