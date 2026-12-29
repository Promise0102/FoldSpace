package com.mkf.foldspace;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** One main-thread subscription per process, with separate dwell state per consumer. */
public final class FoldMonitor {
    public interface Listener { void onFold(float angle, boolean hovering, boolean sensorAvailable); }
    private static Source source;
    private final Listener listener;
    private final FoldPolicy.Tracker policy = new FoldPolicy.Tracker();
    private final Runnable commit = this::commitCandidate;
    private float angle = Float.NaN;
    private boolean started, scheduled;

    public FoldMonitor(Context context, Listener listener) {
        if (source == null) source = new Source(context.getApplicationContext());
        this.listener = listener;
    }
    public void start() {
        if (started) return;
        started = true;
        source.add(this);
    }
    public void stop() {
        if (!started) return;
        started = false;
        source.remove(this);
        if (scheduled) source.main.removeCallbacks(commit);
        scheduled = false;
        policy.reset();
        angle = Float.NaN;
    }
    public float angle() { return angle; }
    public boolean hovering() { return policy.hovering(); }
    public boolean available() { return started && source.registered; }

    private void commitCandidate() {
        scheduled = false;
        if (!available()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (policy.advance(now)) listener.onFold(angle,policy.hovering(),true);
        schedule(now);
    }
    private void schedule(long now) {
        if (!started || scheduled == policy.pending()) return;
        if (scheduled) source.main.removeCallbacks(commit);
        scheduled = policy.pending();
        if (scheduled) source.main.postDelayed(commit,Math.max(1,policy.delay(now)));
    }
    private void sample(float value,long now,boolean initial) {
        if (!started) return;
        boolean changed = initial || Float.isNaN(value) != Float.isNaN(angle)
                || Math.round(value) != Math.round(angle);
        boolean pending = policy.pending();
        angle = value;
        boolean transition = policy.accept(angle,now);
        schedule(now);
        if (changed || transition || pending!=policy.pending()) listener.onFold(angle,policy.hovering(),available());
    }

    private static final class Source {
        final SensorManager manager;
        final Handler main = new Handler(Looper.getMainLooper());
        final java.util.ArrayList<FoldMonitor> subscribers = new java.util.ArrayList<>(2);
        SensorEventListener subscription;
        boolean registered;
        float last = Float.NaN;

        Source(Context context) { manager = context.getSystemService(SensorManager.class); }
        void add(FoldMonitor monitor) {
            subscribers.add(monitor);
            if (!registered) register();
            monitor.sample(last,android.os.SystemClock.elapsedRealtime(),true);
        }
        void register() {
            if (manager == null) return;
            Sensor hinge = manager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE, true);
            if (hinge == null) hinge = manager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE);
            if (hinge == null) hinge = manager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE,false);
            if (hinge == null) return;
            // A queued event from before sleep cannot contribute to the next dwell.
            subscription = new SensorEventListener() {
                @Override public void onSensorChanged(SensorEvent event) {
                    if (subscription != this || !registered || event.values.length == 0) return;
                    float raw = event.values[0];
                    float value = raw >= 0 && raw <= 180 ? raw : Float.NaN;
                    if (Float.compare(value,last) == 0) return;
                    last = value;
                    long now = android.os.SystemClock.elapsedRealtime();
                    for (int i=subscribers.size()-1; i>=0; --i) subscribers.get(i).sample(value,now,false);
                }
                @Override public void onAccuracyChanged(Sensor sensor,int accuracy) {}
            };
            try { registered = manager.registerListener(subscription,hinge,SensorManager.SENSOR_DELAY_NORMAL,main); }
            catch (SecurityException e) { Log.w("FoldSpaceSensor","Hinge access unavailable",e); }
        }
        void remove(FoldMonitor monitor) {
            subscribers.remove(monitor);
            if (!subscribers.isEmpty()) return;
            registered = false;
            SensorEventListener previous = subscription;
            subscription = null;
            last = Float.NaN;
            if (previous != null) manager.unregisterListener(previous);
        }
    }
}
