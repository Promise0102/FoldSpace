package com.mkf.foldspace;

/** Per-monitor storage for the Rust posture tracker, using Android elapsed realtime. */
public final class FoldPolicy {
    public static final long HOLD_MS = PostureNative.holdMillis();
    public static boolean valid(float angle) { return PostureNative.valid(angle); }
    public static boolean candidate(float angle, boolean wasHovering) {
        return PostureNative.candidate(angle);
    }
    public static final class Tracker {
        // [hovering, pending since or -1]. Never retain a native reference between events.
        private final long[] state = {0, -1};
        public boolean accept(float angle, long now) {
            return PostureNative.foldStep(state, now, true, angle);
        }
        public boolean advance(long now) { return PostureNative.foldStep(state, now, false, 0); }
        public boolean hovering() { return state[0] != 0; }
        boolean pending() { return state[1] >= 0; }
        public long delay(long now) { return PostureNative.foldDelay(state[1], now); }
        public void reset() { state[0] = 0; state[1] = -1; }
    }
    private FoldPolicy() {}
}
