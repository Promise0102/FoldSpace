package com.mkf.foldspace;
import android.content.Context;
final class AppCatalog {
    static Boolean mode;
    static final AppCatalog instance = new AppCatalog();
    static AppCatalog prefs(Context c) {
        return instance;
    }
    boolean getBoolean(String key, boolean d) {
        return mode == null ? d : mode;
    }
    AppCatalog edit() {
        return this;
    }
    AppCatalog putBoolean(String key, boolean v) {
        mode = v;
        return this;
    }
    void apply() {}
}
final class SpacePanel {
    int calls;
    void backendChanged() {
        calls++;
    }
}
final class ShellHostService {}
final class RootHostService {}
