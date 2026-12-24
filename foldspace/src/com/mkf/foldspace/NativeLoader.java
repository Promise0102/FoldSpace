package com.mkf.foldspace;

import java.io.File;

/** The app and the Shizuku user service use different class loaders and processes. */
final class NativeLoader {
    private static final String LIBRARY = "foldspace";
    private static boolean loaded;

    private NativeLoader() {}
    private static native int abiVersion();

    static synchronized void load() {
        if (!loaded) {
            System.loadLibrary(LIBRARY);
            checkVersion();
        }
    }

    // Only the service calls this with ApplicationInfo from the system package manager.
    // Shizuku's class loader need not have the app's native search path.
    static synchronized void loadFromInstalledApp(String nativeLibraryDir) {
        if (loaded) return;
        if (nativeLibraryDir == null || !new File(nativeLibraryDir).isAbsolute())
            throw new UnsatisfiedLinkError("FoldSpace native library directory unavailable");
        System.load(new File(nativeLibraryDir, System.mapLibraryName(LIBRARY)).getAbsolutePath());
        checkVersion();
    }

    private static void checkVersion() {
        if (abiVersion() != 1) throw new UnsatisfiedLinkError("FoldSpace native ABI mismatch");
        loaded = true;
    }
}
