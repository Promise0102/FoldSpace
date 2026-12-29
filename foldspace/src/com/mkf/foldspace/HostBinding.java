package com.mkf.foldspace;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import java.util.HashSet;
import rikka.shizuku.Shizuku;

/** Pin each probe/display to its original transport until its RELEASE has completed. */
final class HostBinding {
    private static final HashSet<HostBinding> active = new HashSet<>();
    private static final HashSet<Runnable> observers = new HashSet<>();
    static void observe(Runnable callback) { observers.add(callback); }
    static void forget(Runnable callback) { observers.remove(callback); }
    static void notifyState() {
        for (Runnable callback : new HashSet<>(observers)) callback.run();
    }
    private final Shizuku.UserServiceArgs args;
    private static SharedShizuku shared;
    private SharedShizuku connectionGroup;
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
    static boolean available(Context c) {
        if (RootAccess.selected(c)) return RootAccess.ready();
        try { return Shizuku.pingBinder(); }
        catch (RuntimeException error) { return false; }
    }
    boolean online() { return !draining() && (root ? RootAccess.ready() : Shizuku.pingBinder()); }
    boolean granted() { return root || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
    void bind(ServiceConnection connection) {
        if (retiring || draining()) throw new IllegalStateException("正在归还旧分区，请稍后重试");
        active.add(this);
        try {
            if (root) RootAccess.bind(connection);
            else {
                if (shared == null) shared = new SharedShizuku(args);
                connectionGroup = shared;
                connectionGroup.add(connection);
            }
        } catch (RuntimeException error) {
            unbind(connection);
            throw error;
        }
    }
    void unbind(ServiceConnection connection) {
        if (!active.remove(this)) return;
        try {
            if (root) RootAccess.unbind(connection);
            else if (connectionGroup != null) connectionGroup.remove(connection);
        } catch (RuntimeException e) { android.util.Log.w("FoldSpace","Host unbind",e); }
        if (retiring && !draining()) notifyState();
    }

    // In the bundled Shizuku API, unbindUserService(...,false) clears *all*
    // connections for a service tag. Only the final client may unbind the tag.
    private static final class SharedShizuku implements ServiceConnection {
        private final HashSet<ServiceConnection> clients = new HashSet<>();
        private final Shizuku.UserServiceArgs args;
        private IBinder service;
        private ComponentName component;

        SharedShizuku(Shizuku.UserServiceArgs args) { this.args = args; }
        void add(ServiceConnection client) {
            if (!clients.add(client)) return;
            if (clients.size() == 1) Shizuku.bindUserService(args, this);
            else if (service != null) {
                if (service.isBinderAlive()) client.onServiceConnected(component, service);
                else onServiceDisconnected(component);
            }
        }
        void remove(ServiceConnection client) {
            if (!clients.remove(client) || !clients.isEmpty() || shared != this) return;
            shared = null;
            service = null;
            Shizuku.unbindUserService(args, this, false);
        }
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (shared != this || service == binder && binder != null) return;
            if (service != null || binder == null || !binder.isBinderAlive()) {
                onServiceDisconnected(name);
                return;
            }
            component = name;
            service = binder;
            for (ServiceConnection client : new HashSet<>(clients))
                if (clients.contains(client)) client.onServiceConnected(name, binder);
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (shared != this) return;
            shared = null;
            service = null;
            HashSet<ServiceConnection> old = new HashSet<>(clients);
            clients.clear();
            for (ServiceConnection client : old) client.onServiceDisconnected(name);
        }
        @Override public void onNullBinding(ComponentName name) { onServiceDisconnected(name); }
        @Override public void onBindingDied(ComponentName name) { onServiceDisconnected(name); }
    }
}
