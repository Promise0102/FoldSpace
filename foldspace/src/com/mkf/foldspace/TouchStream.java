package com.mkf.foldspace;

/** Ignore the tail of a gesture started during loading or on the other input surface. */
final class TouchStream {
    private int surface = -1;
    private long started;

    boolean accept(int source, long down, boolean first, boolean last, boolean ready) {
        if (first) {
            if (!ready || surface != -1) return false;
            surface = source;
            started = down;
        }
        if (surface != source || started != down || !ready) return false;
        if (last) reset();
        return true;
    }
    boolean active() { return surface != -1; }
    boolean superseded(int source,long down) { return surface==source && down>started; }
    void reset() { surface = -1; }
}
