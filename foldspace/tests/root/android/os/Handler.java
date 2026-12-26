package android.os;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
public class Handler {
    public static final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
    static final List<Runnable> delays = new ArrayList<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) {
        return queue.add(r);
    }
    public boolean postDelayed(Runnable r, long d) {
        delays.add(r);
        return true;
    }
    public void removeCallbacks(Runnable r) {
        delays.remove(r);
    }
    public static void timeout() {
        Runnable first = delays.remove(0);
        first.run();
    }
    public static void pump(BooleanSupplier done) throws Exception {
        long deadline = System.nanoTime() + 3000000000L;
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > deadline)
                throw new AssertionError("event loop timeout");
            Runnable next = queue.poll(5, TimeUnit.MILLISECONDS);
            if (next != null)
                next.run();
        }
    }
    public static void drain() {
        for (Runnable r; (r = queue.poll()) != null;) r.run();
    }
}
