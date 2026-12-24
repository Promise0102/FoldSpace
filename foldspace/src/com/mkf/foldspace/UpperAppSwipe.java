package com.mkf.foldspace;

/** One horizontal gesture commits at most one application switch; vertical/multi-touch stays native. */
final class UpperAppSwipe {
    private final float slop,threshold;
    private float startX,startY;
    private static final int ENDED = 0, TRACKING = 1, HORIZONTAL = 2;
    private int mode;
    UpperAppSwipe(float slop,float threshold){this.slop=slop;this.threshold=threshold;}
    void start(float x,float y){startX=x;startY=y;mode=TRACKING;}
    boolean move(float x,float y,int pointers){
        mode = PostureNative.swipeMove(mode, x-startX, y-startY, pointers, slop);
        return mode == HORIZONTAL;
    }
    int finish(float x,float y){
        int previous = mode;
        mode = ENDED;
        return PostureNative.swipeFinish(previous, x-startX, y-startY, slop, threshold);
    }
    void cancel(){mode=ENDED;}
    float distance(float x){return x-startX;}
}
