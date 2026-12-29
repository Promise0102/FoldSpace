package com.mkf.foldspace;

/** A late command from an old controller must never affect a reused display id. */
final class HostSessionKey {
    private HostSessionKey() {}
    static boolean owns(Object actual, Object expected) {
        return expected != null && actual == expected;
    }
}
