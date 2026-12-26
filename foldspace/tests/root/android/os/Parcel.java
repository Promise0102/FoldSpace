package android.os;
public class Parcel {
    private IBinder b;
    private String token;
    private int value;
    private boolean ok;
    public static Parcel obtain() {
        return new Parcel();
    }
    public void writeStrongBinder(IBinder x) {
        b = x;
    }
    public IBinder readStrongBinder() {
        return b;
    }
    public void enforceInterface(String t) {
        if (!t.equals(token))
            throw new SecurityException();
    }
    public void writeInterfaceToken(String t) {
        token = t;
    }
    public void writeInt(int v) {
        value = v;
    }
    public int readInt() {
        return value;
    }
    public void writeNoException() {
        ok = true;
    }
    public void readException() {
        if (!ok)
            throw new IllegalStateException();
    }
    public void recycle() {}
}
