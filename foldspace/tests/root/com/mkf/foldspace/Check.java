package com.mkf.foldspace;
import android.content.*;
import android.os.*;
import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;
import rikka.shizuku.Shizuku;
public class Check {
    static final Context c = new Context();
    static final SpacePanel p = new SpacePanel();
    static volatile boolean noCallback;
    static volatile int version = HostProtocol.SERVICE_VERSION;
    static class Target extends Binder {
        @Override
        protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
            if (code != HostProtocol.VERIFY_ROOT)
                throw new AssertionError("unexpected binder transaction");
            in.enforceInterface(HostProtocol.TOKEN);
            Parcel proof = Parcel.obtain(), answer = Parcel.obtain();
            proof.writeInterfaceToken(HostProtocol.TOKEN);
            if (!noCallback)
                in.readStrongBinder().transact(code, proof, answer, 0);
            out.writeNoException();
            out.writeInt(version);
            return true;
        }
    }
    static class Client implements ServiceConnection {
        IBinder binder;
        int calls, lost;
        public void onServiceConnected(ComponentName n, IBinder b) {
            calls++;
            binder = b;
        }
        public void onServiceDisconnected(ComponentName n) {
            lost++;
        }
    }
    static void ok(boolean v, String message) {
        if (!v)
            throw new AssertionError(message);
    }
    static void start() {
        RootAccess.request(c);
        RootAccess.request(c);
    }
    static void completion() throws Exception {
        Handler.pump(() -> !RootAccess.requesting());
        Handler.drain();
    }
    static void settle() throws Exception {
        Handler.pump(() -> Shell.closes == Shell.builds);
        Handler.drain();
    }
    static void grant() throws Exception {
        start();
        completion();
        settle();
        ok(RootAccess.ready() && RootAccess.selected(c), "missing grant");
    }
    static void reject() throws Exception {
        start();
        completion();
        settle();
        ok(!RootAccess.ready() && !RootAccess.selected(c) && !RootAccess.failure().isEmpty(),
                "bad rejection");
    }
    static void run(String t) throws Exception {
        RootAccess.attach(p);
        RootService.target = new Target();
        HostBinding original = new HostBinding(c);
        Client a = new Client(), b = new Client();
        switch (t) {
            case "sharedShizuku": {
                HostBinding game=new HostBinding(c);
                original.bind(a);game.bind(b);
                ok(Shizuku.binds==1 && a.binder==b.binder,"different service instances");
                original.unbind(a);
                ok(Shizuku.unbinds==0 && b.lost==0,"ended the game on video switch");
                Shizuku.callback.onServiceDisconnected(null);
                ok(a.lost==0 && b.lost==1,"wrong death notification");
                game.unbind(b);
                break;
            }
            case "lateShizuku": {
                Shizuku.deferred=true;
                HostBinding game=new HostBinding(c);
                original.bind(a);game.bind(b);
                original.unbind(a);
                ServiceConnection old=Shizuku.callback;
                Binder service=new Binder();
                old.onServiceConnected(null,service);
                old.onServiceConnected(null,service);
                ok(a.calls==0 && b.calls==1 && Shizuku.binds==1,"late bind or duplicate");
                game.unbind(b);
                ok(Shizuku.unbinds==1,"missed final unbind");
                Shizuku.deferred=false;
                HostBinding next=new HostBinding(c);
                next.bind(a);
                old.onServiceDisconnected(null);
                old.onServiceConnected(null,new Binder());
                ok(a.calls==1 && a.lost==0 && b.calls==1,"stale callback");
                next.unbind(a);
                ok(Shizuku.unbinds==2,"wrong unbind count");
                break;
            }
            case "preflight":
                Shizuku.online=false;
                ok(!HostBinding.available(c) && !original.online(),"offline service");
                AppCatalog.mode=true;
                Shizuku.online=true;
                ok(!HostBinding.available(c) && Shell.builds==0,"must not request or fallback");
                break;
            case "default":
                RootAccess.monitor(true);
                ok(original.online() && original.granted() && !original.root, "default");
                original.bind(a);
                original.unbind(a);
                ok(a.calls == 1 && Shizuku.binds == 1 && Shizuku.unbinds == 1 && Shell.builds == 0
                                && RootService.binds == 0,
                        "unexpected root");
                break;
            case "granted":
                grant();
                ok(Shell.builds == 1 && Shell.closes == 1 && Shell.tasks == 1 && RootService.binds == 1
                                && p.calls == 1 && Shizuku.binds == 0,
                        "duplicate");
                break;
            case "dual": {
                grant();
                HostBinding x = new HostBinding(c), y = new HostBinding(c);
                x.bind(a);
                y.bind(b);
                ok(a.binder == RootService.target && b.binder == a.binder && Shell.builds == 1
                                && RootService.binds == 1,
                        "shared host");
                RootAccess.useShizuku(c);
                ok(HostBinding.draining() && RootService.unbinds == 0 && !RootAccess.selected(c)
                                && !new HostBinding(c).online(),
                        "early unbind");
                x.unbind(a);
                x.unbind(a);
                ok(HostBinding.draining() && RootService.unbinds == 0, "first unbind");
                y.unbind(b);
                Handler.drain();
                ok(!HostBinding.draining() && RootService.unbinds == 1 && Shizuku.unbinds == 0
                                && !RootAccess.ready() && new HostBinding(c).online(),
                        "last unbind");
                break;
            }
            case "toRoot":
                original.bind(a);
                grant();
                ok(HostBinding.draining() && !new HostBinding(c).online(), "busy expected");
                original.unbind(a);
                ok(Shizuku.unbinds == 1 && RootService.unbinds == 0 && new HostBinding(c).online(),
                        "delivery");
                break;
            case "denied":
                Shell.allowed = false;
                reject();
                ok(Shell.builds == 1 && RootService.binds == 0, "denial");
                break;
            case "nosu":
                Shell.missing = true;
                start();
                completion();
                ok(!RootAccess.ready() && !RootAccess.selected(c) && !RootAccess.failure().isEmpty(),
                        "missing su");
                break;
            case "wrongUid":
                Binder.uid = 2000;
                reject();
                ok(RootService.unbinds == 1, "bad UID retained");
                break;
            case "wrongVersion":
                version = 0;
                reject();
                ok(RootService.unbinds == 1, "bad version retained");
                break;
            case "noCallback":
                noCallback = true;
                reject();
                ok(RootService.unbinds == 1, "unverified");
                break;
            case "queuedRetry":
                Shell.gate = new java.util.concurrent.CountDownLatch(1);
                start();
                Handler.pump(() -> Shell.builds == 1);
                RootAccess.cancel();
                start();
                Shell.gate.countDown();
                completion();
                settle();
                ok(Shell.builds == 2 && Shell.closes == 2 && RootService.binds == 1 && Shell.tasks == 1
                                && RootAccess.ready() && p.calls == 1,
                        "queued retry");
                break;
            case "pendingRetry":
                RootService.automatic = false;
                start();
                Handler.pump(() -> Shell.tasks == 1);
                RootAccess.cancel();
                start();
                Handler.pump(() -> Shell.tasks == 2);
                RootService.connect();
                completion();
                settle();
                ok(Shell.builds == 2 && Shell.closes == 2 && RootService.binds == 1 && Shell.tasks == 2
                                && RootAccess.ready() && p.calls == 1,
                        "new grant with pending service");
                break;
            case "earlyRetry":
                RootService.automatic = false;
                start();
                Handler.pump(() -> Shell.tasks == 1);
                RootAccess.cancel();
                Shell.gate = new java.util.concurrent.CountDownLatch(1);
                start();
                Handler.pump(() -> Shell.builds == 2);
                RootService.connect();
                Handler.drain();
                ok(!RootAccess.ready() && !RootAccess.selected(c) && RootService.unbinds == 1,
                        "old callback accepted before consent");
                RootService.automatic = true;
                Shell.gate.countDown();
                completion();
                settle();
                ok(Shell.builds == 2 && Shell.closes == 2 && RootService.binds == 2 && RootAccess.ready()
                                && p.calls == 1,
                        "regrant after early callback");
                break;
            case "deniedRetry":
                RootService.automatic = false;
                start();
                Handler.pump(() -> Shell.tasks == 1);
                RootAccess.cancel();
                Shell.allowed = false;
                reject();
                RootService.connect();
                Handler.drain();
                ok(!RootAccess.ready() && !RootAccess.selected(c) && RootService.unbinds == 1
                                && Shell.builds == 2 && Shell.closes == 2 && RootService.binds == 1
                                && p.calls == 0,
                        "old callback accepted on denial");
                break;
            case "duplicateConnection":
                grant();
                RootService.connect();
                Handler.drain();
                ok(RootService.unbinds == 0 && RootAccess.ready() && p.calls == 1,
                        "duplicate callback closed verified session");
                break;
            case "leaveDuringPrompt":
                RootAccess.monitor(true);
                Shell.gate = new java.util.concurrent.CountDownLatch(1);
                start();
                Handler.pump(() -> Shell.builds == 1);
                RootAccess.detach(p);
                Shell.gate.countDown();
                settle();
                ok(!RootAccess.requesting() && !RootAccess.selected(c) && !RootAccess.ready()
                        && RootService.binds == 0, "prompt outlived all UI");
                start();
                ok(!RootAccess.requesting() && Shell.builds == 1, "monitor requested root without UI");
                break;
            case "doubleCancel":
                Shell.gate = new java.util.concurrent.CountDownLatch(1);
                start();
                Handler.pump(() -> Shell.builds == 1);
                RootAccess.cancel();
                start();
                RootAccess.cancel();
                Shell.gate.countDown();
                Handler.pump(() -> Shell.closes >= 1);
                Thread.sleep(100);
                Handler.drain();
                ok(Shell.builds == 1 && !RootAccess.ready() && !RootAccess.selected(c),
                        "cancelled queued request invoked su " + Shell.builds + " times");
                break;
            case "cancelBefore":
                Shell.gate = new java.util.concurrent.CountDownLatch(1);
                start();
                Handler.pump(() -> Shell.builds == 1);
                RootAccess.cancel();
                Shell.gate.countDown();
                Handler.pump(() -> Shell.closes == 1);
                ok(!RootAccess.ready() && RootService.binds == 0 && !RootAccess.selected(c),
                        "late su grant");
                break;
            case "cancelLate":
            case "timeout":
            case "retry":
                RootService.automatic = false;
                start();
                Handler.pump(() -> Shell.tasks == 1);
                if (t.equals("cancelLate"))
                    RootAccess.cancel();
                else
                    Handler.timeout();
                settle();
                ok(!RootAccess.ready() && !RootAccess.requesting() && !RootAccess.selected(c),
                        "pending still active");
                if (t.equals("retry")) {
                    RootService.automatic = true;
                    grant();
                    ok(RootService.binds == 1 && Shell.tasks == 2, "duplicate pending");
                } else {
                    RootService.connect();
                    Handler.drain();
                    ok(RootService.unbinds == 1 && !RootAccess.selected(c) && !RootAccess.ready(),
                            "late reactivation");
                }
                break;
            case "disconnect":
            case "disconnectedReconnect": {
                grant();
                HostBinding x = new HostBinding(c), y = new HostBinding(c);
                x.bind(a);
                y.bind(b);
                RootService.disconnect();
                Handler.drain();
                ok(a.lost == 1 && b.lost == 1 && !RootAccess.ready() && RootAccess.selected(c)
                                && !new HostBinding(c).online() && Shell.builds == 1,
                        "disconnection");
                x.unbind(a);
                y.unbind(b);
                if (t.equals("disconnectedReconnect")) {
                    grant();
                    ok(Shell.builds == 2 && RootService.binds == 2, "restart");
                }
                break;
            }
            case "idle":
                RootAccess.monitor(true);
                grant();
                RootAccess.detach(p);
                ok(RootAccess.ready(), "early close");
                RootAccess.monitor(false);
                Handler.drain();
                ok(!RootAccess.ready() && RootService.unbinds == 1, "leak");
                break;
            case "secondary":
                android.os.Process.user = new UserHandle();
                start();
                ok(!RootAccess.requesting() && !RootAccess.selected(c) && Shell.builds == 0,
                        "secondary user");
                break;
            case "oldSession":
                AppCatalog.mode = true;
                RootAccess.monitor(true);
                ok(!new HostBinding(c).online() && Shell.builds == 0 && RootService.binds == 0,
                        "automatic su");
                RootAccess.useShizuku(c);
                ok(!RootAccess.selected(c) && new HostBinding(c).online(), "revert");
                break;
            case "nullBinding":
                RootService.target = null;
                reject();
                break;
            case "dead":
                ((Target) RootService.target).alive = false;
                reject();
                break;
            case "launchFail":
                Shell.launchFail = true;
                reject();
                break;
            default:
                throw new AssertionError("No test " + t);
        }
    }
    public static void main(String[] args) {
        try {
            run(args[0]);
            System.out.println("OK " + args[0]);
            System.exit(0);
        } catch (Throwable e) {
            System.err.println("FAILED " + args[0]);
            e.printStackTrace();
            System.exit(1);
        }
    }
}
