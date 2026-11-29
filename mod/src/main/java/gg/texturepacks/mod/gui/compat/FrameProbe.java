package gg.texturepacks.mod.gui.compat;

import java.lang.management.ManagementFactory;
import java.util.Arrays;

/**
 * Measures the Packs screens' own share of a frame (SPEC section 5 budgets): the time spent in a
 * Packs screen's render pass and the bytes the render thread allocated during it
 * ({@code ThreadMXBean.getThreadAllocatedBytes}). Off unless a test switches it on; when off it
 * costs one field read per frame.
 */
public final class FrameProbe {
    private static volatile boolean on;
    private static long[] nanos = new long[0];
    private static long[] bytes = new long[0];
    private static int count;
    private static com.sun.management.ThreadMXBean threads;

    private FrameProbe() {
    }

    /** Starts recording up to {@code frames} frames (tests). */
    public static synchronized void start(int frames) {
        nanos = new long[frames];
        bytes = new long[frames];
        count = 0;
        if (threads == null) {
            java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean) {
                threads = (com.sun.management.ThreadMXBean) bean;
                if (!threads.isThreadAllocatedMemoryEnabled()) threads.setThreadAllocatedMemoryEnabled(true);
            }
        }
        on = true;
    }

    public static boolean on() {
        return on;
    }

    public static synchronized int count() {
        return count;
    }

    /** Bytes the current thread allocated so far, or -1 when the JVM cannot tell. */
    public static long allocated() {
        com.sun.management.ThreadMXBean t = threads;
        return t == null ? -1 : t.getThreadAllocatedBytes(Thread.currentThread().getId());
    }

    public static synchronized void record(long frameNanos, long frameBytes) {
        if (!on || count >= nanos.length) {
            on = false;
            return;
        }
        nanos[count] = frameNanos;
        bytes[count] = frameBytes;
        count++;
        if (count >= nanos.length) on = false;
    }

    /** "mean 0.412 ms, p99 0.910 ms, max 1.2 ms; allocation mean 812 B, p99 2048 B" over the recorded frames. */
    public static synchronized String summary() {
        if (count == 0) return "no frames";
        long[] t = Arrays.copyOf(nanos, count);
        long[] b = Arrays.copyOf(bytes, count);
        Arrays.sort(t);
        Arrays.sort(b);
        double meanT = 0;
        double meanB = 0;
        for (int i = 0; i < count; i++) {
            meanT += t[i];
            meanB += b[i];
        }
        meanT /= count;
        meanB /= count;
        int p99 = Math.min(count - 1, (int) Math.ceil(count * 0.99) - 1);
        int p50 = Math.min(count - 1, count / 2);
        return String.format(java.util.Locale.ROOT,
                "%d frames: render mean %.3f ms, median %.3f ms, p99 %.3f ms, max %.3f ms; allocation mean %.0f B, median %d B, p99 %d B, max %d B",
                count, meanT / 1e6, t[p50] / 1e6, t[p99] / 1e6, t[count - 1] / 1e6, meanB, b[p50], b[p99], b[count - 1]);
    }

    /** Mean and p99 render time in ms and mean allocation in bytes (tests check budgets). */
    public static synchronized double[] numbers() {
        if (count == 0) return new double[]{0, 0, 0};
        long[] t = Arrays.copyOf(nanos, count);
        Arrays.sort(t);
        double meanT = 0;
        double meanB = 0;
        for (int i = 0; i < count; i++) {
            meanT += nanos[i];
            meanB += bytes[i];
        }
        int p99 = Math.min(count - 1, (int) Math.ceil(count * 0.99) - 1);
        return new double[]{meanT / count / 1e6, t[p99] / 1e6, meanB / count};
    }
}
