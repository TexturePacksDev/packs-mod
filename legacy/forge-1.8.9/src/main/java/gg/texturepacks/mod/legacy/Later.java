package gg.texturepacks.mod.legacy;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Runs a task on the client thread at the end of the current client tick. 1.8.9's
 * {@code addScheduledTask} runs at once when called on the client thread, which is too early for
 * work that must wait until a screen change finished.
 */
public final class Later {
    private static final ConcurrentLinkedQueue<Runnable> QUEUE = new ConcurrentLinkedQueue<Runnable>();

    private Later() {
    }

    public static void run(Runnable task) {
        QUEUE.add(task);
    }

    /** Client tick end. */
    public static void drain() {
        Runnable r;
        int n = 0;
        while (n++ < 64 && (r = QUEUE.poll()) != null) r.run();
    }
}
