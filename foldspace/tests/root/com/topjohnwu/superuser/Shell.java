package com.topjohnwu.superuser;
import android.content.Context;
public class Shell implements AutoCloseable {
    public static volatile int builds, closes, tasks;
    public static volatile boolean allowed = true, missing = false, launchFail = false;
    public static java.util.concurrent.CountDownLatch gate;
    public boolean isRoot() {
        return allowed;
    }
    public interface Task {
        void run();
    }
    public void execTask(Task t) {
        tasks++;
        if (launchFail)
            throw new RuntimeException();
        t.run();
    }
    public void close() {
        closes++;
    }
    public static final class Builder {
        public static Builder create() {
            return new Builder();
        }
        public Builder setContext(Context c) {
            return this;
        }
        public Builder setCommands(String... cmd) {
            if (cmd.length != 1 || !"su".equals(cmd[0]))
                throw new AssertionError("unrecognized command");
            return this;
        }
        public Builder setTimeout(long t) {
            if (t <= 0 || t > 45)
                throw new AssertionError("timeout");
            return this;
        }
        public Shell build() {
            builds++;
            if (gate != null)
                try {
                    gate.await(2, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            if (missing)
                throw new IllegalStateException();
            return new Shell();
        }
    }
}
