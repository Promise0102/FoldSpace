package com.mkf.foldspace;

/** Desktop JVM exercises the same native entry points and cache invalidation as the Android views. */
public final class RenderNativeTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Render check " + (checks + 1));
        checks++;
    }

    public static void main(String[] args) {
        long portrait = RenderNative.sample(true, 1080, 1920, 0, 0, 600, -1);
        check((portrait >>> 32) == 270 && (int) portrait == 480);
        check(RenderNative.sample(true, 1080, 1920, 270, 480, 699, 600) == 0);
        check(RenderNative.sample(true, 1080, 1920, 270, 480, 700, 600) == portrait);
        check(RenderNative.sample(true, 1920, 1080, 270, 480, 601, 600) > 0);
        check(RenderNative.sample(false, 1080, 1920, 1080, 1920, 649, 600) == 0);
        check(RenderNative.sample(false, 1080, 1920, 1080, 1920, 650, 600) > 0);
        check(RenderNative.sample(false, 0, 0, 1080, 1920, 650, 600) < 0);

        RenderNative.Glass glass = new RenderNative.Glass(24);
        check(glass.prepare(160, 60, 2, false));
        check(glass.values[RenderNative.Glass.RADIUS] == 30);
        check(glass.values[RenderNative.Glass.REFRACTION_AMOUNT] == -14);
        int revision = glass.revision;
        check(glass.prepare(160, 60, 2, false) && glass.revision == revision);
        check(glass.prepare(160, 60, 2, true) && glass.revision != revision);
        check(glass.values[RenderNative.Glass.REFRACTION_AMOUNT] == -20);
        check(glass.prepare(160, 60, 1, true) && glass.values[RenderNative.Glass.BLUR] == 5);
        check(!glass.prepare(160, 60, Float.NaN, false));
        check(!RenderNative.glass(160, 60, 2, 24, true, new float[1]));
        check(!RenderNative.glass(160, 60, 2, 24, true, null));

        RenderNative.Controls controls = new RenderNative.Controls();
        check(controls.prepare(1920, 1080, 1280, 540, 2) && controls.canMap());
        check(controls.scaleX() == 1.5f && controls.scaleY() == 2);
        check(!controls.prepare(1920, 1080, 1280, 540, 2) && controls.canMap());
        check(controls.threshold() == 220);
        check(Math.abs(controls.drag(-5000) + 307.2f) < .001f);
        check(controls.drag(Float.NaN) == 0);
        check(controls.prepare(1920, 1080, 0, 0, 2) && !controls.canMap());
        check(controls.prepare(1920, 1080, 1280, 540, 2) && controls.canMap());
        check(!controls.prepare(0, 0, 1280, 540, 2) && !controls.canMap());
        check(!RenderNative.controls(640, 480, 320, 240, 1, new float[4]));
        System.out.println("PASS: " + checks + " rendering, sampling and gesture mapping assertions");
    }
}
