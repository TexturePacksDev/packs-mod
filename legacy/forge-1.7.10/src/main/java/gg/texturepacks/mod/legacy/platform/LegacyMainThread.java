package gg.texturepacks.mod.legacy.platform;

import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.util.Log;

import java.util.concurrent.ConcurrentLinkedQueue;

/** Runs core callbacks on the client thread (drained at the start of the next client tick). */
public final class LegacyMainThread implements MainThread {
    private static final ConcurrentLinkedQueue<Runnable> QUEUE = new ConcurrentLinkedQueue<Runnable>();

    @Override
    public void execute(Runnable task) {
        enqueue(task);
    }

    public static void enqueue(Runnable task) {
        if (task != null) QUEUE.add(task);
    }

    /** Client tick start: drains all queued tasks on the client thread. */
    public static void drain() {
        Runnable r;
        while ((r = QUEUE.poll()) != null) {
            try {
                r.run();
            } catch (Throwable t) {
                Log.error("Packs: main-thread task failed", t);
            }
        }
    }
}
