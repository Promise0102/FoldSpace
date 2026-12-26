package android.os;
public class Process {
    public static UserHandle user = UserHandle.owner;
    public static UserHandle myUserHandle() {
        return user;
    }
}
