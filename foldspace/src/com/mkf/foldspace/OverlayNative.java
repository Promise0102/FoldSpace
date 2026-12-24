package com.mkf.foldspace;

/** Main-thread event adapter. Native state never contains object references. */
final class OverlayNative {
    static { NativeLoader.load(); }

    static final int ENTER = 1, LEAVE = 2, SUPPRESS = 3, SLEEP = 4, UNLOCK = 5,
        PROBED = 6, RETIRED = 7, DESTROY = 8, ATTACH_FAILED = 9;
    static final int NONE = 0, PROBE = 1, CANCEL_PROBE = 2, SHOW = 3, RETIRE = 4;
    private int state;

    private static native int step(int state, int event, boolean allowed);

    int dispatch(int event, boolean allowed) {
        int result = step(state, event, allowed);
        state = result & 0xff;
        return result >>> 8;
    }

    boolean suppressed() { return (state & 8) != 0; }
}
