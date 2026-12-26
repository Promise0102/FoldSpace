package com.mkf.foldspace;

/** Main-thread adapter for the host connection and automatic monitor decisions. */
final class ClientNative {
    static { NativeLoader.load(); }

    static final int PREPARE = 1, PERMISSION = 2, BOUND = 3, LOST = 4, FAILED = 5, CLOSE = 6, RELEASED = 7;
    static final int NONE = 0, REQUEST = 1, BIND = 2, CREATE = 3, OFFLINE = 4, DENIED = 5,
        DISCONNECTED = 6, RELEASE = 7, UNBIND = 8, FINISH = 9;
    static final int RESUME = 1, ENABLE = 2, ASK_OVERLAY = 3, OVERLAY_DENIED = 4, NO_SENSOR = 5;

    private int state;
    private static native int step(int state, int event, boolean first, boolean second, boolean third);
    static native int autoMonitor(boolean request, boolean awaiting, boolean saved, boolean sensor, boolean overlay);
    static final int SHIZUKU = 0, REQUEST_ROOT = 1, ROOT_READY = 2, SWITCH_BACK = 3,
            CANCEL_ROOT = 4, DRAINING = 5;
    static native int access(boolean selected, boolean previewRoot, boolean ready, boolean pending, boolean draining);

    int prepare(boolean online, boolean authorized, boolean pending) {
        return update(step(state, PREPARE, online, authorized, pending));
    }
    int event(int code, boolean value) {
        return update(step(state, code, value, false, false));
    }
    private int update(int result) {
        state = result & 0xff;
        return result >>> 8;
    }
}
