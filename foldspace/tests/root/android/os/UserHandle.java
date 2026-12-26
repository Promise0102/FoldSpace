package android.os;
public class UserHandle {
    public static final UserHandle owner = new UserHandle();
    public static UserHandle getUserHandleForUid(int uid) {
        return owner;
    }
}
