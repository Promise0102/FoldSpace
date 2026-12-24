package com.mkf.foldspace;

public final class PhysicalOrientationTest {
    private static int checks;
    private static void check(int width,int height,int rotation,boolean expected){checks++;if(PhysicalOrientation.landscape(width,height,rotation)!=expected)throw new AssertionError(width+"x"+height+" rotation="+rotation);}
    private static void expect(int actual, int expected) {
        checks++;
        if (actual != expected) throw new AssertionError("Expected " + expected + " but received " + actual);
    }
    public static void main(String[] args){
        // Inner landscape-natural panel and portrait-natural cover panel need opposite parity.
        check(1920,1792,0,true);check(1920,1792,1,false);check(1920,1792,2,true);check(1920,1792,3,false);
        check(1080,2120,0,false);check(1080,2120,1,true);check(1080,2120,2,false);check(1080,2120,3,true);
        for(int rotation=0;rotation<4;rotation++)check(1080,1080,rotation,false);
        check(0,1792,0,false);check(1920,-1,0,false);check(1920,1792,4,false);
        PhysicalOrientation.Verification inner = new PhysicalOrientation.Verification(0);
        PhysicalOrientation.Verification outer = new PhysicalOrientation.Verification(1_000);
        // An already-wide inner display cannot confirm before the helper attaches.
        expect(inner.poll(0, false, 1920, 1792, 0), 150);
        expect(inner.poll(700, true, 1920, 1792, 0), 150);
        expect(inner.poll(1_049, true, 1920, 1792, 0), 150);
        expect(inner.poll(1_050, true, 1920, 1792, 1), 150);
        expect(outer.poll(1_050, true, 1080, 2120, 1), 150);
        expect(inner.poll(1_200, true, 1920, 1792, 2), 150);
        expect(outer.poll(1_400, true, 1080, 2120, 1), PhysicalOrientation.Verification.CONFIRMED);
        expect(inner.poll(1_549, true, 1920, 1792, 2), 150);
        expect(inner.poll(1_550, true, 1920, 1792, 2), PhysicalOrientation.Verification.CONFIRMED);
        PhysicalOrientation.Verification missing = new PhysicalOrientation.Verification(100);
        expect(missing.poll(5_099, false, 1920, 1792, 0), 150);
        expect(missing.poll(5_100, false, 1920, 1792, 0), PhysicalOrientation.Verification.ACTIVITY_TIMEOUT);
        PhysicalOrientation.Verification refused = new PhysicalOrientation.Verification(100);
        expect(refused.poll(5_100, true, 1920, 1792, 1), PhysicalOrientation.Verification.DISPLAY_TIMEOUT);
        expect(PostureNative.closeTimeoutMillis(), 1500);
        System.out.println("PASS: "+checks+" natural-panel and physical-orientation assertions");
    }
}
