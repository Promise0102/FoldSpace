package com.mkf.foldspace;

/** A window request has no access to global auto-rotate settings and needs no timer. */
final class OrientationSession {
    private static final int NO_WRITE = Integer.MIN_VALUE;
    interface Window {int requested();void request(int orientation);}
    private final Window window;
    private int previous = NO_WRITE;
    private boolean started;
    OrientationSession(Window window){this.window=window;}
    void start(){
        if(started)return;
        int initial = window.requested();
        int target = PostureNative.orientationTarget(true, initial, initial);
        if (target != NO_WRITE) {
            window.request(target);
            previous = initial;
        }
        started=true;
    }
    void close(){
        if (!started) return;
        started = false;
        int saved = previous;
        previous = NO_WRITE;
        if (saved == NO_WRITE) return;
        int target = PostureNative.orientationTarget(false, saved, window.requested());
        if (target != NO_WRITE) window.request(target);
    }
}
