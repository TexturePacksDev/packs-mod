package gg.texturepacks.mod.core.tasks;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The mod's worker threads. All daemon, all named {@code Packs-*}, created lazily by the JVM pool
 * (no thread exists until the first task). Never block the render thread on any of them.
 *
 * <ul>
 *   <li>api: 3 dedicated threads at normal priority so API calls never wait behind in-flight
 *       image downloads.</li>
 *   <li>net: 8 threads, priority queue, image fetches.</li>
 *   <li>decode: 2-4 low priority threads (scaled to CPU cores), priority queue, image decoding.</li>
 *   <li>io: 1 thread, disk writes of state files and cache trimming.</li>
 *   <li>install: 2 threads, long running install and download jobs only.</li>
 *   <li>auth: up to 3 threads for sign-in (the Mojang handshake, the link long poll of up to 10
 *       minutes, /me), so a waiting link never holds up an install or the Library.</li>
 *   <li>scan: 1 low priority thread for the Library's folder listing and hashing.</li>
 *   <li>timer: 1 thread for delays (batching, heartbeats, retries).</li>
 * </ul>
 */
public final class PacksExecutors implements Scheduler {
    public static final int PRIORITY_API = 0;
    public static final int PRIORITY_VISIBLE = 10;
    public static final int PRIORITY_NEAR = 20;
    public static final int PRIORITY_PREFETCH = 50;

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final ThreadPoolExecutor apiPool;
    private final ThreadPoolExecutor net;
    private final ThreadPoolExecutor decode;
    private final ExecutorService io;
    private final ExecutorService install;
    private final ThreadPoolExecutor auth;
    private final ExecutorService scan;
    private final ScheduledExecutorService timer;

    public PacksExecutors() {
        apiPool = priorityPool("Packs-API", 3, Thread.NORM_PRIORITY);
        net = priorityPool("Packs-Net", 8, Thread.NORM_PRIORITY - 1);
        int decodeThreads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        decode = priorityPool("Packs-Decode", decodeThreads, Thread.NORM_PRIORITY - 2);
        io = Executors.newSingleThreadExecutor(factory("Packs-IO", Thread.NORM_PRIORITY - 1));
        install = Executors.newFixedThreadPool(2, factory("Packs-Install", Thread.NORM_PRIORITY - 1));
        auth = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(),
                factory("Packs-Auth", Thread.NORM_PRIORITY - 1));
        auth.allowCoreThreadTimeOut(true);
        scan = Executors.newSingleThreadExecutor(factory("Packs-Scan", Thread.MIN_PRIORITY));
        timer = Executors.newSingleThreadScheduledExecutor(factory("Packs-Timer", Thread.NORM_PRIORITY - 1));
    }

    /** Runs a network task with the given priority (lower runs first). */
    public <T> CompletableFuture<T> net(int priority, Callable<T> task) {
        return submit(net, priority, task);
    }

    /** Runs an API call on the dedicated API pool so thumbnails never block it. */
    public <T> CompletableFuture<T> api(Callable<T> task) {
        return submit(apiPool, PRIORITY_API, task);
    }

    /** Runs a decode task with the given priority (lower runs first). */
    public <T> CompletableFuture<T> decode(int priority, Callable<T> task) {
        return submit(decode, priority, task);
    }

    public void io(Runnable task) {
        io.execute(task);
    }

    public <T> CompletableFuture<T> install(final Callable<T> task) {
        final CompletableFuture<T> future = new CompletableFuture<T>();
        install.execute(new Runnable() {
            @Override
            public void run() {
                complete(future, task);
            }
        });
        return future;
    }

    /** Sign-in work: the handshake, the link long poll, /me, sign-out. */
    public void auth(Runnable task) {
        auth.execute(task);
    }

    /** The Library's folder scan (listing, hashing, identify), at low priority. */
    public void scan(Runnable task) {
        scan.execute(task);
    }

    @Override
    public Cancellable schedule(Runnable task, long delayMillis) {
        final ScheduledFuture<?> f = timer.schedule(task, Math.max(0, delayMillis), TimeUnit.MILLISECONDS);
        return new Cancellable() {
            @Override
            public void cancel() {
                f.cancel(false);
            }

            @Override
            public boolean isCancelled() {
                return f.isCancelled();
            }
        };
    }

    /** Executor view of the net pool at a fixed priority (for HTTP clients that want an Executor). */
    public java.util.concurrent.Executor netExecutor(final int priority) {
        return new java.util.concurrent.Executor() {
            @Override
            public void execute(Runnable command) {
                net.execute(new Prioritized(priority, command));
            }
        };
    }

    public void shutdown() {
        apiPool.shutdownNow();
        net.shutdownNow();
        decode.shutdownNow();
        io.shutdown();
        install.shutdownNow();
        auth.shutdownNow();
        scan.shutdownNow();
        timer.shutdownNow();
    }

    private static <T> CompletableFuture<T> submit(ThreadPoolExecutor pool, int priority, final Callable<T> task) {
        final CompletableFuture<T> future = new CompletableFuture<T>();
        pool.execute(new Prioritized(priority, new Runnable() {
            @Override
            public void run() {
                if (future.isDone()) return; // cancelled while queued
                complete(future, task);
            }
        }));
        return future;
    }

    private static <T> void complete(CompletableFuture<T> future, Callable<T> task) {
        try {
            future.complete(task.call());
        } catch (Throwable t) {
            future.completeExceptionally(t);
        }
    }

    private static ThreadPoolExecutor priorityPool(String name, int threads, int threadPriority) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS,
                new PriorityBlockingQueue<Runnable>(64), factory(name, threadPriority));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static ThreadFactory factory(final String name, final int priority) {
        final AtomicInteger counter = new AtomicInteger();
        return new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + counter.incrementAndGet());
                t.setDaemon(true);
                t.setPriority(priority);
                return t;
            }
        };
    }

    /** A runnable ordered by priority, then by submission order. */
    static final class Prioritized implements Runnable, Comparable<Prioritized> {
        final int priority;
        final long sequence = SEQUENCE.incrementAndGet();
        final Runnable task;

        Prioritized(int priority, Runnable task) {
            this.priority = priority;
            this.task = task;
        }

        @Override
        public void run() {
            task.run();
        }

        @Override
        public int compareTo(Prioritized o) {
            if (priority != o.priority) return priority < o.priority ? -1 : 1;
            return sequence < o.sequence ? -1 : (sequence == o.sequence ? 0 : 1);
        }
    }
}
