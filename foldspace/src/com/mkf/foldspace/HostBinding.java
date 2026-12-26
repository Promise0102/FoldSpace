package com.mkf.foldspace;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import java.util.HashSet;
import rikka.shizuku.Shizuku;

/** Pin each probe/display to its original transport until its RELEASE has completed. */
final class HostBinding {
    private static final HashSet<HostBinding> active = new HashSet<>();
    private final Shizuku.UserServiceArgs args;
    final boolean root;
    private boolean retiring;

    HostBinding(Context c) {
        root = RootAccess.selected(c);
        args = root ? null : new Shizuku.UserServiceArgs(new ComponentName(c, ShellHostService.class))
                .daemon(false).tag("foldspace-upper-host").version(HostProtocol.SERVICE_VERSION)
                .processNameSuffix("upper_host");
    }
    static void modeChanged(boolean root) {
        for (HostBinding binding : active) if (binding.root != root) binding.retiring = true;
    }
    static boolean draining() {
        for (HostBinding binding : active) if (binding.retiring) return true;
        return false;
    }
    boolean online() { return !draining() && (root ? RootAccess.ready() : Shizuku.pingBinder()); }
    boolean granted() { return root || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
    void bind(ServiceConnection connection) {
        if (retiring || draining()) throw new IllegalStateException("正在归还旧分区，请稍后重试");
        active.add(this);
        try {
            if (root) RootAccess.bind(connection);
            else Shizuku.bindUserService(args, connection);
        } catch (RuntimeException error) {
            active.remove(this);
            throw error;
        }
    }
    void unbind(ServiceConnection connection) {
        if (!active.remove(this)) return;
        try {
            if (root) RootAccess.unbind(connection);
            else Shizuku.unbindUserService(args, connection, false);
        } catch (RuntimeException e) { android.util.Log.w("FoldSpace","Host unbind",e); }
    }
}
