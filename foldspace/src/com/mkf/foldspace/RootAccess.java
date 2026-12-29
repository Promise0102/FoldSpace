package com.mkf.foldspace;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.*;
import android.util.Log;
import android.widget.Toast;
import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One non-daemon libsu binding per app process. The application keeps the verified
 * display Binder, not a general purpose shell. All state changes run on main.
 */
final class RootAccess {
    private static final String PREF = "use_root_host";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final HashSet<SpacePanel> panels = new HashSet<>();
    private static final HashSet<ServiceConnection> clients = new HashSet<>();
    private static final ComponentName NAME = new ComponentName("com.mkf.foldspace", RootHostService.class.getName());
    private static boolean monitoring;
    private static Attempt attempt;
    private static Link live;
    private static Link pending;
    private static String failure = "";

    private RootAccess() {}
    static boolean selected(Context c) { return AppCatalog.prefs(c).getBoolean(PREF, false); }
    static boolean requesting() { return attempt != null; }
    static boolean ready() { return live != null && live.service.isBinderAlive(); }
    static String failure() { return failure; }
    static void attach(SpacePanel panel) { panels.add(panel); }
    static void detach(SpacePanel panel) { panels.remove(panel); idle(); }
    static void monitor(boolean running) { monitoring = running; idle(); }

    // Called only by an explicit settings button, never by an Intent or a probe.
    static void request(Context context) {
        if (panels.isEmpty() || requesting() || ready() || HostBinding.draining()) return;
        if (!android.os.Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) {
            failure = "Root 模式仅支持手机主用户，请使用 Shizuku。";
            return;
        }
        if (live != null) lost(live);
        failure = "";
        Attempt a = new Attempt(context.getApplicationContext());
        attempt = a;
        HostBinding.notifyState();
        MAIN.postDelayed(a.timeout, 35000);
        IO.execute(() -> {
            if (a.finished) return;
            try {
                Shell shell = Shell.Builder.create().setContext(a.app).setCommands("su")
                        .setTimeout(22).build();
                MAIN.post(() -> a.authorized(shell));
            } catch (RuntimeException | LinkageError error) {
                MAIN.post(() -> a.fail("未取得 Root 权限。请检查设备和授权管理器，或使用 Shizuku。"));
            }
        });
    }

    static void useShizuku(Context c) {
        cancel();
        failure = "";
        if (selected(c)) switchTo(c, false);
        idle();
    }

    static void cancel() {
        if (attempt != null) attempt.finish(false);
    }

    private static void switchTo(Context c, boolean root) {
        AppCatalog.prefs(c).edit().putBoolean(PREF, root).apply();
        HostBinding.modeChanged(root);
        for (SpacePanel panel : new HashSet<>(panels)) panel.backendChanged();
    }

    // These paths never run su, including after a process or service restart.
    static void bind(ServiceConnection client) {
        if (!ready()) { client.onServiceDisconnected(NAME); return; }
        clients.add(client);
        client.onServiceConnected(NAME, live.service);
    }
    static void unbind(ServiceConnection client) { clients.remove(client); idle(); }

    private static void idle() {
        if (panels.isEmpty()) cancel();
        if (live == null || !clients.isEmpty()) return;
        if (selected(live.app) && (monitoring || !panels.isEmpty())) return;
        Link old = live;
        live = null;
        old.close();
    }
    private static void lost(Link link) {
        if (live != link) return;
        live = null;
        failure = "Root 服务已断开，请重新连接。";
        HashSet<ServiceConnection> lost = new HashSet<>(clients);
        clients.clear();
        for (ServiceConnection client : lost) client.onServiceDisconnected(NAME);
        link.close();
        HostBinding.notifyState();
    }

    private static void closeShell(Shell shell) {
        if (shell != null) IO.execute(() -> {
            try { shell.close(); } catch (Exception e) { Log.w("FoldSpaceRoot","Shell close",e); }
        });
    }

    private static final class Attempt {
        final Context app;
        final Runnable timeout = () -> fail("Root 连接超时，请检查授权后重试。");
        volatile boolean finished;
        Shell shell;
        Link link;
        Attempt(Context app) { this.app = app; }

        void authorized(Shell result) {
            if (attempt != this) { closeShell(result); return; }
            shell = result;
            if (!result.isRoot()) { fail("未获 Root 授权，原有方式保持不变。"); return; }
            try {
                // libsu retains its pending connection until the service responds.
                // After a timeout reuse that launch task, not a second pending bind.
                if (pending == null) {
                    link = new Link(app);
                    link.task = RootService.bindOrTask(new Intent(app, RootHostService.class), MAIN::post, link);
                    pending = link;
                } else link = pending;
                Shell.Task task = link.task;
                if (task != null) IO.execute(() -> {
                    if (finished) return;
                    try { result.execTask(task); }
                    catch (Exception e) { MAIN.post(() -> fail("Root 服务启动失败，请重试。")); }
                });
            } catch (RuntimeException | LinkageError e) { fail("无法启动 Root 服务，请使用 Shizuku。"); }
        }
        void fail(String message) {
            if (attempt != this) return;
            failure = message;
            finish(false);
            Toast.makeText(app, message, Toast.LENGTH_LONG).show();
        }
        void finish(boolean success) {
            if (attempt != this) return;
            finished = true;
            attempt = null;
            MAIN.removeCallbacks(timeout);
            closeShell(shell);
            shell = null;
            if (!success) {
                if (link != null && link != pending) link.close();
                HostBinding.notifyState();
                return;
            }
            live = link;
            failure = "";
            switchTo(app, true);
            Toast.makeText(app, "已连接 Root 服务", Toast.LENGTH_SHORT).show();
            idle();
        }
    }

    private static final class Link implements ServiceConnection {
        final Context app;
        Shell.Task task;
        IBinder service;
        boolean closed;
        Link(Context c) { app = c; }
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (service != null) return;
            if (pending == this) pending = null;
            task = null;
            Attempt a = attempt;
            if (closed || a == null || a.link != this) { close(); return; }
            service = binder;
            IO.execute(() -> {
                if (a.finished) return;
                boolean verified = verify(binder);
                MAIN.post(() -> {
                    if (attempt != a || closed) { close(); return; }
                    if (verified && binder.isBinderAlive()) a.finish(true);
                    else a.fail("Root 服务校验失败，请检查系统兼容性或改用 Shizuku。");
                });
            });
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (closed) return;
            if (pending == this) pending = null;
            if (live == this) lost(this);
            else if (attempt != null && attempt.link == this) attempt.fail("Root 服务未能连接，请重试。");
        }
        @Override public void onNullBinding(ComponentName name) { onServiceDisconnected(name); }
        @Override public void onBindingDied(ComponentName name) { onServiceDisconnected(name); }
        void close() {
            if (closed) return;
            closed = true;
            try { RootService.unbind(this); }
            catch (RuntimeException e) { Log.w("FoldSpaceRoot","Service unbind",e); }
        }
    }

    // Verify the kernel-provided calling UID via a per-attempt callback before
    // handing the service a Surface, input event or the selected application's data.
    private static boolean verify(IBinder service) {
        if (service == null) return false;
        AtomicBoolean seen = new AtomicBoolean();
        Binder witness = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code != HostProtocol.VERIFY_ROOT || Binder.getCallingUid() != 0) return false;
                data.enforceInterface(HostProtocol.TOKEN);
                seen.set(true);
                reply.writeNoException();
                return true;
            }
        };
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(HostProtocol.TOKEN);
            in.writeStrongBinder(witness);
            if (!service.transact(HostProtocol.VERIFY_ROOT, in, out, 0)) return false;
            out.readException();
            return seen.get() && out.readInt() == HostProtocol.SERVICE_VERSION;
        } catch (Exception e) { return false; }
        finally { in.recycle(); out.recycle(); }
    }
}
