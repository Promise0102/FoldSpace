package com.mkf.foldspace;

/** Primitive JNI boundary. Each monitor, gesture and rotation request owns its own state. */
final class PostureNative {
    static { NativeLoader.load(); }
    private PostureNative() {}

    static native long holdMillis();
    static native boolean valid(float angle);
    static native boolean candidate(float angle);
    static native boolean foldStep(long[] state, long now, boolean hasReading, float angle);
    static native long foldDelay(long since, long now);

    static native int swipeMove(int mode, float dx, float dy, int pointers, float slop);
    static native int swipeFinish(int mode, float dx, float dy, float slop, float threshold);

    static native boolean landscape(int width, int height, int rotation);
    static native int rotationStep(long[] clock, long now, boolean attached, int width, int height, int rotation);
    static native int closeTimeoutMillis();
    static native int orientationTarget(boolean opening, int original, int current);
}
