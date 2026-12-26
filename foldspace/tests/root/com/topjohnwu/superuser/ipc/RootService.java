package com.topjohnwu.superuser.ipc;
import android.content.*;
import android.os.*;
import com.topjohnwu.superuser.Shell;
import java.util.concurrent.Executor;
public class RootService {
    public static volatile int binds, unbinds;
    public static IBinder target;
    public static Executor executor;
    public static volatile ServiceConnection conn;
    public static volatile boolean automatic = true;
    public static Shell.Task bindOrTask(Intent i, Executor e, ServiceConnection sc) {
        binds++;
        executor = e;
        conn = sc;
        return () -> {
            if (automatic)
                connect();
        };
    }
    public static void connect() {
        ServiceConnection callback = conn;
        IBinder service = target;
        executor.execute(() -> {
            if (service == null)
                callback.onNullBinding(null);
            else
                callback.onServiceConnected(null, service);
        });
    }
    public static void unbind(ServiceConnection c) {
        unbinds++;
        executor.execute(() -> c.onServiceDisconnected(null));
    }
    public static void disconnect() {
        executor.execute(() -> conn.onServiceDisconnected(null));
    }
}
