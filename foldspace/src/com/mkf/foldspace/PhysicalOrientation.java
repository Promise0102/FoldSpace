package com.mkf.foldspace;

/** Display modes use natural dimensions; Find N2's inner panel is naturally landscape. */
final class PhysicalOrientation {
    static boolean landscape(int naturalWidth,int naturalHeight,int rotation){
        return PostureNative.landscape(naturalWidth, naturalHeight, rotation);
    }

    /** A positive result is the delay until the next display observation. */
    static final class Verification {
        static final int CONFIRMED = 0, ACTIVITY_TIMEOUT = -1, DISPLAY_TIMEOUT = -2;
        private final long[] clock;
        Verification(long started) { clock = new long[] {started, -1}; }
        int poll(long now, boolean attached, int width, int height, int rotation) {
            return PostureNative.rotationStep(clock, now, attached, width, height, rotation);
        }
    }
    private PhysicalOrientation(){}
}
