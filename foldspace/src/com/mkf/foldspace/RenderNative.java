package com.mkf.foldspace;

/** Value-only JNI boundary. Each view reuses its own plan and Android drawing objects. */
final class RenderNative {
    static { NativeLoader.load(); }
    private RenderNative() {}

    // Negative means no usable surface, zero reuses the last frame, positive holds width:height.
    static native long sample(boolean thumbnail, int width, int height, int cachedWidth,
                              int cachedHeight, long now, long previous);
    static native boolean glass(int width, int height, float density, float cornerDp,
                                boolean pressed, float[] values);
    static native boolean controls(int width, int height, int padWidth, int padHeight,
                                   float density, float[] values);

    static final class Glass {
        static final int RADIUS=0, HIGHLIGHT=1, INSET=2, STROKE=3,
                REFRACTION_HEIGHT=4, REFRACTION_AMOUNT=5, BLUR=6,
                DEPTH=7, ABERRATION=8, CONTRAST=9, WHITE=10, CHROMA=11,
                TINT_R=12, TINT_G=13, TINT_B=14, TINT_ALPHA=15;
        final float[] values = new float[16];
        private final float cornerDp;
        private int width, height;
        private float density;
        private boolean pressed;
        private boolean valid;
        int revision;

        Glass(float cornerDp) { this.cornerDp = cornerDp; }

        boolean prepare(int w, int h, float scale, boolean down) {
            if (valid && width == w && height == h && density == scale && pressed == down) return true;
            valid = glass(w, h, scale, cornerDp, down, values);
            if (valid) {
                width = w;
                height = h;
                density = scale;
                pressed = down;
                revision++;
            }
            return valid;
        }
    }

    static final class Controls {
        private final float[] values = new float[5];
        private int width, height, padWidth, padHeight;
        private float density;
        private boolean valid;

        boolean prepare(int w, int h, int pw, int ph, float scale) {
            if (valid && width == w && height == h && padWidth == pw && padHeight == ph
                    && density == scale) return false;
            valid = controls(w, h, pw, ph, scale, values);
            if (valid) {
                width = w;
                height = h;
                padWidth = pw;
                padHeight = ph;
                density = scale;
            }
            return valid;
        }
        boolean canMap() { return valid && values[0] > 0 && values[1] > 0; }
        float scaleX() { return values[0]; }
        float scaleY() { return values[1]; }
        float threshold() { return valid ? values[2] : Float.POSITIVE_INFINITY; }
        float drag(float offset) {
            if (!valid || !Float.isFinite(offset)) return 0;
            return Math.max(-values[3], Math.min(values[3], offset * values[4]));
        }
    }
}
