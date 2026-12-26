package android.os;
public interface IBinder {
    boolean isBinderAlive();
    boolean transact(int code, Parcel data, Parcel reply, int flags);
}
