package android.os;
public class Binder implements IBinder {
    public static volatile int uid;
    public boolean alive = true;
    public static int getCallingUid() {
        return uid;
    }
    public boolean isBinderAlive() {
        return alive;
    }
    public boolean transact(int code, Parcel data, Parcel reply, int flags) {
        return onTransact(code, data, reply, flags);
    }
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        return false;
    }
}
