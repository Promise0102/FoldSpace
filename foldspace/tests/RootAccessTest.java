package com.mkf.foldspace;

import static com.mkf.foldspace.ClientNative.*;

public final class RootAccessTest {
    public static void main(String[] args) {
        for (int bits = 0; bits < 32; bits++) {
            boolean selected = (bits & 1) != 0, preview = (bits & 2) != 0, ready = (bits & 4) != 0;
            boolean pending = (bits & 8) != 0, draining = (bits & 16) != 0;
            int result = access(selected, preview, ready, pending, draining);
            if (draining ? result != DRAINING : pending ? result != CANCEL_ROOT :
                    preview ? result != (selected && ready ? ROOT_READY : REQUEST_ROOT) :
                    result != (selected ? SWITCH_BACK : SHIZUKU))
                throw new AssertionError("Incorrect settings action for " + bits);
        }
        for (boolean ready : new boolean[]{true,false}) {
            ClientNative root = new ClientNative();
            if (root.prepare(ready, ready, false) != (ready ? BIND : OFFLINE))
                throw new AssertionError("A Root display must never prompt for Shizuku or su");
            if (ready && root.event(BOUND,true) != CREATE) throw new AssertionError("Missing display");
            if (root.event(CLOSE,false) != RELEASE || root.event(RELEASED,false) != (ready ? UNBIND : FINISH))
                throw new AssertionError("Release sequencing");
        }
        System.out.println("PASS: Root settings, explicit consent and display release");
    }
}
