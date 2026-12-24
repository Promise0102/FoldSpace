package com.mkf.foldspace;

/** Never rewind an advancing video, nor seek for tiny rounding differences or completed clips. */
public final class PlaybackContinuity {
    public static boolean needsRestore(float before,float after){
        return HostNative.needsRestore(before,after);
    }
    private PlaybackContinuity(){}
}
