package com.mkf.foldspace;

import static com.mkf.foldspace.ClientNative.*;

public final class ClientNativeTest {
    private static void check(int result, int expected) {
        if (result != expected) throw new AssertionError("Expected " + expected + ", got " + result);
    }
    public static void main(String[] args) {
        ClientNative upper = new ClientNative(), lower = new ClientNative();
        check(upper.prepare(true, false, false), REQUEST);
        check(lower.prepare(true, false, true), NONE);
        check(upper.event(PERMISSION,true), BIND);
        check(lower.event(PERMISSION,true), BIND);
        check(upper.event(BOUND,true), CREATE);
        check(lower.event(CLOSE,false), RELEASE);
        check(lower.event(BOUND,true), NONE);
        check(lower.event(RELEASED,false), UNBIND);
        check(lower.event(CLOSE,false), NONE);
        check(upper.event(LOST,false), DISCONNECTED);
        check(upper.event(CLOSE,false), RELEASE);
        check(upper.event(RELEASED,false), UNBIND);
        ClientNative denied = new ClientNative();
        check(denied.prepare(true, false, false), REQUEST);
        check(denied.event(PERMISSION,false), DENIED);
        check(denied.event(CLOSE,false), RELEASE);
        check(denied.event(RELEASED,false), FINISH);
        check(new ClientNative().prepare(false,false,false), OFFLINE);
        check(autoMonitor(false,false,true,true,true), RESUME);
        check(autoMonitor(true,false,false,true,false), ASK_OVERLAY);
        check(autoMonitor(false,true,true,true,true), ENABLE);
        check(autoMonitor(false,true,true,true,false), OVERLAY_DENIED);
        check(autoMonitor(true,false,false,false,true), NO_SENSOR);
        System.out.println("PASS: Shizuku permission sharing, late callbacks and monitor activation");
    }
}
