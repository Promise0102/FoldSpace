package com.mkf.foldspace;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * One producer (the UI thread) and one FIFO worker per display. A burst of moves
 * keeps its first sample and newest position. Never merge across a pointer change,
 * key, resize, gesture boundary or different input source. No waiting on IPC here.
 */
final class InputQueue<T> {
    private final Executor worker;
    private final Consumer<T> send, recycle;
    private Update tail;
    private boolean moving, closed;

    InputQueue(Executor worker, Consumer<T> send, Consumer<T> recycle) {
        this.worker = worker;
        this.send = send;
        this.recycle = recycle;
    }

    void offer(T event, boolean move) {
        if (closed) { recycle.accept(event); return; }
        if (move && moving && tail != null) {
            T obsolete = tail.replace(event);
            if (obsolete != null) { recycle.accept(obsolete); return; }
        }
        Update next = new Update(event);
        tail = move && moving ? next : null;
        moving = move;
        worker.execute(next);
    }

    void barrier() { tail = null; moving = false; }
    void close() { closed = true; barrier(); }

    private final class Update implements Runnable {
        private T pending;
        Update(T event) { pending = event; }

        synchronized T replace(T newer) {
            T previous = pending;
            if (previous != null) pending = newer;
            return previous;
        }
        @Override public void run() {
            T sending;
            synchronized (this) { sending = pending; pending = null; }
            try { send.accept(sending); }
            finally { recycle.accept(sending); }
        }
    }
}
