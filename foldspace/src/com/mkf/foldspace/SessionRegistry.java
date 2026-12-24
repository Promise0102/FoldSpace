package com.mkf.foldspace;

import java.util.*;

/** Worker-thread only. A stale display release cannot remove a replacement in the same slot. */
final class SessionRegistry<T> {
    // Android objects stay on the Java worker. Rust owns the complete display routing state.
    private T upper, lower;
    private long registry;

    T at(int slot) {
        check(slot);
        return slot == 0 ? upper : lower;
    }
    T get(int id) {
        int slot = HostNative.locate(registry, id);
        return slot < 0 ? null : (slot == 0 ? upper : lower);
    }
    void put(int slot, int id, T value) {
        if (value == null) throw new IllegalArgumentException("Missing display");
        long next = HostNative.attach(registry, slot, id);
        if (next < 0) throw new IllegalArgumentException("Invalid or occupied display slot");
        if (slot == 0) upper = value;
        else lower = value;
        registry = next;
    }
    T remove(int id) {
        int slot = HostNative.locate(registry, id);
        if (slot < 0) return null;
        T removed = slot == 0 ? upper : lower;
        registry = HostNative.detach(registry, id);
        if (slot == 0) upper = null;
        else lower = null;
        return removed;
    }
    List<T> values() {
        List<T> snapshot = new ArrayList<>(2);
        if (upper != null) snapshot.add(upper);
        if (lower != null) snapshot.add(lower);
        return snapshot;
    }
    boolean isEmpty() { return registry == 0; }
    static void check(int slot) {
        if (!HostNative.validSlot(slot)) throw new IllegalArgumentException("Only upper and lower slots are supported");
    }
}
