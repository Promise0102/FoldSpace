package com.mkf.foldspace;

/** Stateless JNI boundary shared by the Android shell worker and desktop regression tests. */
final class HostNative {
    static { NativeLoader.load(); }
    private HostNative() {}

    // The registry is a value, never a pointer. Each worker owns a separate snapshot.
    static native long attach(long registry, int slot, int displayId);
    static native int locate(long registry, int displayId);
    static native long detach(long registry, int displayId);
    static native boolean validSlot(int slot);
    static native boolean validDisplay(int width, int height, int density);

    static final int START = -1, CANCEL = -2;
    // Ordered pairs of taskId/displayId, filtered to the requested package by the platform.
    static native int launchTarget(int requestedTask, int sourceDisplay, int[] candidates);
    static native boolean adoptable(String pkg, String launcher, int activityType);

    static native boolean restoreBackground(BackgroundReturn.Bridge bridge) throws Exception;
    static native float[] seekPoint(float fraction, float[] line, int width, int height);
    static native boolean seekCandidate(int width, int height, int centerY, int screenWidth, int screenHeight);
    static native boolean needsRestore(float before, float after);
    static final int RETRY = 0, CHANGED = 1, RETAINED = 2, RESTORE = 3;
    static native int mediaAction(long duration, long currentDuration, boolean sameMedia,
                                  long position, long currentPosition, long elapsedMs);
    static native int nativeAction(float before, float after, long elapsedMs);
}
