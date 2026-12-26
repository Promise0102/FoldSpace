package com.mkf.foldspace;

import android.content.Intent;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;
import com.topjohnwu.superuser.ipc.RootService;

/** libsu loads this in a non-daemon process. It is never exported in the manifest. */
public final class RootHostService extends RootService {
    private ShellHostService host;

    @Override public IBinder onBind(Intent intent) {
        try {
            if (Process.myUid() != 0) throw new SecurityException("Not running as root");
            if (host == null) host = new ShellHostService();
            return host;
        } catch (Exception | LinkageError error) {
            Log.e("FoldSpaceRoot", "Host initialization failed", error);
            // A null binding is not tracked by libsu and cannot be unbound by the caller.
            new android.os.Handler(getMainLooper()).post(this::stopSelf);
            return null;
        }
    }

    @Override public void onDestroy() {
        if (host != null) host.closeRootHost();
        host = null;
        super.onDestroy();
    }
}
