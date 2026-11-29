package gg.texturepacks.mod.core.tasks;

import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/** A cancellation flag that sleeping workers can wait on, so cancel wakes them at once. */
public final class CancelToken implements Cancellable {
    private volatile boolean cancelled;
    private final Object lock = new Object();

    @Override
    public void cancel() {
        synchronized (lock) {
            cancelled = true;
            lock.notifyAll();
        }
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    /** Throws {@link CancellationException} when cancelled. */
    public void throwIfCancelled() {
        if (cancelled) throw new CancellationException("cancelled");
    }

    /**
     * Sleeps up to {@code millis}, returning early when cancelled.
     *
     * @return false when the token was cancelled
     */
    public boolean sleep(long millis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        synchronized (lock) {
            while (!cancelled) {
                long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (left <= 0) return true;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }
}
