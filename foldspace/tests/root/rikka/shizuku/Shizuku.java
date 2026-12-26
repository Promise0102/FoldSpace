package rikka.shizuku;
import android.content.*;
import android.os.*;
public class Shizuku {
    public static volatile int binds, unbinds;
    public static boolean pingBinder() {
        return true;
    }
    public static int checkSelfPermission() {
        return 0;
    }
    public static class UserServiceArgs {
        public UserServiceArgs(ComponentName n) {}
        public UserServiceArgs daemon(boolean d) {
            if (d)
                throw new AssertionError();
            return this;
        }
        public UserServiceArgs tag(String t) {
            return this;
        }
        public UserServiceArgs version(int v) {
            return this;
        }
        public UserServiceArgs processNameSuffix(String t) {
            return this;
        }
    }
    public static void bindUserService(UserServiceArgs args, ServiceConnection c) {
        binds++;
        c.onServiceConnected(null, new Binder());
    }
    public static void unbindUserService(UserServiceArgs args, ServiceConnection c, boolean stop) {
        unbinds++;
    }
}
