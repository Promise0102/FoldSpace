package com.mkf.foldspace;

/** Seek coordinates are always finite, normalized, and confined to the hosted display. */
public final class ControlGeometry {
    public static float[] point(float fraction,float[] line,int width,int height){
        return HostNative.seekPoint(fraction,line,width,height);
    }
    private ControlGeometry(){}
}
