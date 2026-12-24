package com.mkf.foldspace;

/** Only immutable snapshots cross JNI. Android objects stay on their owning thread. */
final class WorkspaceNative {
    static { NativeLoader.load(); }
    private WorkspaceNative() {}

    static native int classify(String pkg, String label, boolean video, boolean game);
    static native int slot(int kind);
    static native int[] directory(int[] kinds, int category);
    static native int[] ranked(String[] packages, int[] kinds, long[] recent, int category, String saved);
    static native int nextVideo(int[] kinds, int currentIndex, int direction);
    static native int[] plan(int event, boolean paired, int kind, boolean activeVideo,
                             boolean activeGame, boolean availableVideo, boolean availableGame);
    static native int runtime(boolean video, boolean game);
    static native int[] layout(int width, int height, float density, int insetTop, int insetBottom,
                               boolean hosted, boolean expanded);
    static native int pages(int total);
    static native int visiblePage(int offset, int width, int count);
    static native int heroPage(int start, int count, float dx, float dy, int threshold, boolean released);
    static native int gridPage(int start, int total, int width, int offset, float dx, boolean released);
}
