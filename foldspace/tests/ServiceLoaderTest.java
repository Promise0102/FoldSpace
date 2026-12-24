package com.mkf.foldspace;

/** Runs in a fresh JVM without java.library.path, as in a separate user service. */
public final class ServiceLoaderTest {
    public static void main(String[] args) {
        try {
            NativeLoader.loadFromInstalledApp("relative");
            throw new AssertionError("Relative native path accepted");
        } catch (UnsatisfiedLinkError expected) { }
        NativeLoader.loadFromInstalledApp(args[0]);
        if (!HostNative.validSlot(1) || HostNative.validSlot(2))
            throw new AssertionError("Service JNI failed");
        NativeLoader.load();
        System.out.println("PASS: absolute-path service load and repeated JNI initialization");
    }
}
