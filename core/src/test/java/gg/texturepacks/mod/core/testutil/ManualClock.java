package gg.texturepacks.mod.core.testutil;

import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.Scheduler;

import java.util.ArrayList;
import java.util.List;

/** A clock and scheduler driven by the test: {@link #advance} runs due tasks in order. */
public final class ManualClock implements Clock, Scheduler {
    private long now = 1_000_000L;
    private final List<Task> tasks = new ArrayList<Task>();

    private static final class Task implements Cancellable {
        final long due;
        final Runnable run;
        boolean cancelled;

        Task(long due, Runnable run) {
            this.due = due;
            this.run = run;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }

    @Override
    public synchronized long now() {
        return now;
    }

    @Override
    public synchronized Cancellable schedule(Runnable task, long delayMillis) {
        Task t = new Task(now + Math.max(0, delayMillis), task);
        tasks.add(t);
        return t;
    }

    /** Moves time forward, running every task that becomes due (including ones they schedule). */
    public void advance(long millis) {
        long target;
        synchronized (this) {
            target = now + millis;
        }
        while (true) {
            Task next = null;
            synchronized (this) {
                for (Task t : tasks) {
                    if (!t.cancelled && t.due <= target && (next == null || t.due < next.due)) next = t;
                }
                if (next == null) {
                    now = target;
                    tasks.removeIf(t -> t.cancelled);
                    return;
                }
                tasks.remove(next);
                now = Math.max(now, next.due);
            }
            next.run.run();
        }
    }

    public synchronized int pending() {
        int n = 0;
        for (Task t : tasks) if (!t.cancelled) n++;
        return n;
    }
}
