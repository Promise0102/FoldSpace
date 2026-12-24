package com.mkf.foldspace;

/** Exercises the same exported entry points used inside the authorized shell process. */
public final class HostNativeTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Host JNI check " + (checks + 1));
        checks++;
    }

    public static void main(String[] args) {
        check(HostNative.validDisplay(160, 120, 120));
        check(HostNative.validDisplay(4096, 4096, 640));
        check(!HostNative.validDisplay(4097, 500, 240));
        check(!HostNative.validDisplay(160, 119, 240));
        check(!HostNative.validDisplay(160, 120, 119));
        check(!HostNative.validDisplay(160, 120, 641));
        check(!HostNative.validSlot(Integer.MAX_VALUE));
        check(HostNative.locate(0, 0) == -1);
        long full = HostNative.attach(HostNative.attach(0, 0, 1), 1, Integer.MAX_VALUE);
        check(full > 0 && HostNative.locate(full, Integer.MAX_VALUE) == 1);
        check(HostNative.detach(full, 0) == full);
        check(HostNative.detach(full, 17) == full);

        int[] tasks = {12, 8, 15, 0, 21, 0};
        check(HostNative.launchTarget(-1, 0, tasks) == 15);
        check(HostNative.launchTarget(21, 0, tasks) == 21);
        check(HostNative.launchTarget(12, 0, tasks) == HostNative.CANCEL);
        check(HostNative.launchTarget(15, 8, tasks) == HostNative.CANCEL);
        check(HostNative.launchTarget(21, 0, new int[0]) == HostNative.CANCEL);
        check(HostNative.launchTarget(-1, 0, new int[0]) == HostNative.START);
        check(HostNative.launchTarget(-1, 0, null) == HostNative.CANCEL);
        check(HostNative.launchTarget(-1, 0, new int[]{21}) == HostNative.CANCEL);
        check(HostNative.launchTarget(-1, 0, new int[202]) == HostNative.CANCEL);
        check(!HostNative.adoptable("com.mkf.foldspace", "", 1));
        check(!HostNative.adoptable("com.android.systemui", "", 1));
        check(!HostNative.adoptable("launcher", "launcher", 1));
        check(!HostNative.adoptable("other", "launcher", 2));
        check(!HostNative.adoptable("other", "launcher", 3));
        check(HostNative.adoptable("com.ss.android.ugc.aweme", "launcher", 1));

        check(HostNative.seekCandidate(800, 36, 500, 1080, 720));
        check(!HostNative.seekCandidate(270, 36, 500, 1080, 720));
        check(!HostNative.seekCandidate(800, 300, 500, 1080, 720));
        check(!HostNative.seekCandidate(800, 36, 100, 1080, 720));
        check(HostNative.nativeAction(.5f, .1f, 300) == HostNative.RESTORE);
        check(HostNative.nativeAction(.5f, .5f, 999) == HostNative.RETRY);
        check(HostNative.nativeAction(.5f, .5f, 1000) == HostNative.RETAINED);
        check(HostNative.mediaAction(12000, 12000, false, 8000, 0, 1000) == HostNative.CHANGED);
        check(HostNative.mediaAction(12000, 9000, true, 8000, 0, 1000) == HostNative.CHANGED);
        check(HostNative.mediaAction(12000, 12000, true, 8000, 6800, 999) == HostNative.RETRY);
        check(HostNative.mediaAction(12000, 12000, true, 8000, 6799, 300) == HostNative.RESTORE);
        check(HostNative.mediaAction(12000, 12000, true, 8000, 6800, 1000) == HostNative.RETAINED);
        System.out.println("PASS: " + checks + " JNI display, task adoption and playback assertions");
    }
}
