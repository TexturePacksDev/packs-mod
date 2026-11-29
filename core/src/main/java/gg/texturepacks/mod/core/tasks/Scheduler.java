package gg.texturepacks.mod.core.tasks;

/** Delayed execution on a background thread, replaceable in tests. */
public interface Scheduler {
    Cancellable schedule(Runnable task, long delayMillis);
}
