package gg.texturepacks.mod.ornithe;

import java.util.concurrent.ConcurrentLinkedQueue;

/** Runs a task on the client thread at the end of the current client tick. */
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
