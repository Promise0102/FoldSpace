package com.mkf.foldspace;

import static com.mkf.foldspace.OverlayNative.*;

public final class OverlayNativeTest {
    private static void expect(int expected, int actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        OverlayNative a = new OverlayNative(), b = new OverlayNative();
        expect(PROBE, a.dispatch(ENTER, true));
        expect(CANCEL_PROBE, a.dispatch(SLEEP, false));
        expect(NONE, a.dispatch(PROBED, true));
        expect(NONE, a.dispatch(UNLOCK, true));
        expect(PROBE, a.dispatch(ENTER, true)); // a full fresh dwell after wake
        expect(SHOW, a.dispatch(PROBED, true));
        expect(RETIRE, a.dispatch(SUPPRESS, false));
        expect(NONE, a.dispatch(RETIRED, true));
        if (!a.suppressed()) throw new AssertionError("Close must suppress this posture");
        expect(PROBE, b.dispatch(ENTER, true));
        expect(NONE, a.dispatch(LEAVE, false));
        expect(PROBE, a.dispatch(ENTER, true));
        expect(NONE, a.dispatch(PROBED, false)); // overlay permission revoked during lookup
        expect(SHOW, b.dispatch(PROBED, true));
        expect(NONE, b.dispatch(ATTACH_FAILED, false));
        expect(NONE, b.dispatch(LEAVE, false));
        expect(PROBE, b.dispatch(ENTER, true));
        expect(CANCEL_PROBE, b.dispatch(DESTROY, false));
        expect(NONE, b.dispatch(PROBED, true));
        System.out.println("PASS: overlay lifetime, suppression, screen lock, stale callbacks and independent instances");
    }
}
