package gg.texturepacks.mod.gui.tex;

import com.mojang.blaze3d.platform.NativeImage;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.compat.TexCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Remote images as GPU textures (SPEC section 5):
 * <ul>
 *   <li>{@link #get} is a map lookup on the render thread; a missing image is requested from the
 *       core's {@link ImageService} (disk cache, network and decode all on workers);</li>
 *   <li>decoded pixels wait in a queue and at most {@value #UPLOADS_PER_FRAME} images or about
 *       1 ms of uploads happen per frame ({@link #beginFrame});</li>
 *   <li>an LRU keeps at most {@value #MAX_TEXTURES} textures and {@value #MAX_BYTES} bytes; images
 *       not drawn for a while are released first, and requests for images that scrolled away are
 *       cancelled before their fetch starts;</li>
 *   <li>{@link #trim} releases all but the most recent textures when the Packs screens close.</li>
 * </ul>
 * Render thread only.
 */
public final class Textures {
    public static final int UPLOADS_PER_FRAME = 8;
    public static final long UPLOAD_BUDGET_NANOS = 2_500_000L;
    public static final int MAX_TEXTURES = 256;
    public static final long MAX_BYTES = 64L << 20;
    public static final int KEEP_ON_CLOSE = 96;
    /** Frames after which an unused, still loading request is cancelled. */
    private static final int STALE_REQUEST_FRAMES = 45;
    /**
     * A failed image is tried again, sooner at first (a cold render, a dropped packet, a slow
     * link): 2.5 s, 5 s, 10 s, then every 15 s while it is on screen. Only a lasting failure
     * (404, not a picture) stops the retries.
     */
    private static final long RETRY_MS = 15_000L;
    private static final long FIRST_RETRY_MS = 2_500L;
    /** How long a fresh texture fades in (0 with reduce motion). */
    public static final long FADE_MS = 90L;

    private static final Textures INSTANCE = new Textures();

    /** One image: its state and, once uploaded, the texture to draw. */
    public static final class Tex implements ImageService.Listener {
        public static final int NONE = 0;
        public static final int LOADING = 1;
        public static final int READY = 2;
        public static final int FAILED = 3;

        public final String url;
        final boolean linear;
        int state = NONE;
        Identifier id;
        /** Releases the registered texture; set while {@link #state} is READY. */
        Runnable release;
        int width;
        int height;
        long bytes;
        long readyAt;
        long failedAt;
        /** Failed answers in a row, and whether the last one can never pass (404, not a picture). */
        int failures;
        boolean lasting;
        /** When the first request went out and when the picture was uploaded (gallery timing logs). */
        long requestedAt;
        /** The priority the pending request was made at (lower is sooner). */
        int priority = Integer.MAX_VALUE;
        long uploadSeq;
        int lastFrame;
        ImageService.Request request;
        DecodedImage pending;

        Tex(String url, boolean linear) {
            this.url = url;
            this.linear = linear;
        }

        public boolean ready() {
            return state == READY;
        }

        /** The image could not be had (missing on the server, not an image): draw a stand-in. */
        public boolean failed() {
            return state == FAILED;
        }

        /**
         * The image is gone for good: the server has none or the bytes are no picture. A gallery
         * leaves such a screenshot out rather than show an empty tile. A timeout or a dropped
         * connection is never "gone", however often it happens (a slow or flaky link): the
         * placeholder stays and the image is asked for again.
         */
        public boolean gone() {
            return state == FAILED && lasting;
        }

        /** Failed answers in a row (tests, logs). */
        public int failures() {
            return failures;
        }

        /** Milliseconds from the first request to the upload, or -1 while not ready (tests, logs). */
        public long loadMillis() {
            return state == READY && requestedAt > 0 ? readyAt - requestedAt : -1;
        }

        public Identifier id() {
            return id;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        /** 0..1 fade-in progress after the upload (1 with reduce motion). */
        public float alpha(long nowMs, boolean reduceMotion) {
            if (reduceMotion || FADE_MS <= 0) return 1f;
            long age = nowMs - readyAt;
            return age >= FADE_MS ? 1f : Math.max(0f, age / (float) FADE_MS);
        }

        @Override
        public void onImage(String url, DecodedImage image) {
            request = null;
            if (state != LOADING) return;
            pending = image;
            uploadSeq = ++INSTANCE.uploadCounter;
            INSTANCE.uploads.add(this);
        }

        @Override
        public void onError(String url, Exception error) {
            request = null;
            if (state != LOADING) return;
            state = FAILED;
            failedAt = System.currentTimeMillis();
            failures++;
            lasting = ImageService.isPermanent(error);
        }
    }

    private final Map<String, Tex> byUrl = new HashMap<String, Tex>();
    /** Priority-ordered upload queue: visible cards always upload before offscreen prefetches. */
    private final PriorityQueue<Tex> uploads = new PriorityQueue<Tex>(64, new Comparator<Tex>() {
        @Override
        public int compare(Tex a, Tex b) {
            int cmp = Integer.compare(a.priority, b.priority);
            return cmp != 0 ? cmp : Long.compare(a.uploadSeq, b.uploadSeq);
        }
    });
    private final List<Tex> scratch = new ArrayList<Tex>();
    private int frame;
    private int counter;
    private long uploadCounter;
    private boolean closeCheck;
    private int liveTextures;
    private long liveBytes;

    private Textures() {
    }

    public static Textures get() {
        return INSTANCE;
    }

    /**
     * The texture for an image URL, requesting it when needed. Never blocks; check
     * {@link Tex#ready()} and draw a placeholder until then. Calling it marks the image as in use
     * this frame (keeps it from eviction and keeps its request alive).
     *
     * @param priority lower loads first ({@link PacksExecutors#PRIORITY_VISIBLE}, {@code _NEAR}, {@code _PREFETCH})
     * @param linear smooth filtering (screenshots) instead of crisp pixels (icons, items, heads)
     */
    public Tex get(String url, int priority, boolean linear) {
        if (url == null || url.isEmpty()) return null;
        String key = linear ? url + "|L" : url + "|N";
        Tex tex = byUrl.get(key);
        if (tex == null) {
            tex = new Tex(url, linear);
            byUrl.put(key, tex);
        }
        tex.lastFrame = frame;
        if (tex.state == Tex.LOADING && priority < tex.priority) {
            if (tex.pending != null) {
                // Already decoded and waiting to upload: promote in the upload queue immediately.
                if (uploads.remove(tex)) {
                    tex.priority = priority;
                    uploads.add(tex);
                } else {
                    tex.priority = priority;
                }
            } else if (tex.request != null) {
                // Asked for ahead of time (the next screenful, a neighbour) and now on screen: ask again
                // at the new priority so it does not wait behind the other prefetches.
                tex.request.cancel();
                request(tex, priority);
            }
        } else if (tex.state == Tex.NONE
                || (tex.state == Tex.FAILED && !tex.lasting && System.currentTimeMillis() - tex.failedAt > retryDelay(tex.failures))) {
            request(tex, priority);
        }
        return tex;
    }

    /** 2.5 s after the first failure, then 5 s, 10 s and 15 s from then on. */
    static long retryDelay(int failures) {
        if (failures <= 1) return FIRST_RETRY_MS;
        if (failures == 2) return 2 * FIRST_RETRY_MS;
        if (failures == 3) return 4 * FIRST_RETRY_MS;
        return RETRY_MS;
    }

    /** Asks for an image ahead of time without drawing it (rows just below the viewport). */
    public void prefetch(String url, boolean linear) {
        get(url, PacksExecutors.PRIORITY_NEAR, linear);
    }

    private void request(Tex tex, int priority) {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return; // not started yet: asked again next frame
        tex.state = Tex.LOADING;
        tex.priority = priority;
        if (tex.requestedAt == 0) tex.requestedAt = System.currentTimeMillis();
        // Fast path: decoded pixels already in core's RAM cache -> enqueue directly (or upload right now if small & visible).
        DecodedImage cached = core.images().peek(tex.url);
        if (cached != null) {
            tex.pending = cached;
            tex.request = null;
            if (priority <= PacksExecutors.PRIORITY_VISIBLE && cached.width <= 128 && cached.height <= 128) {
                upload(tex);
                return;
            }
            tex.uploadSeq = ++uploadCounter;
            uploads.add(tex);
            return;
        }
        tex.request = core.images().load(tex.url, priority, tex);
    }

    /** Once per frame, before drawing: uploads within the budget, cancels stale requests, evicts. */
    public void beginFrame() {
        frame++;
        if (!uploads.isEmpty()) {
            long start = System.nanoTime();
            int done = 0;
            while (!uploads.isEmpty() && done < UPLOADS_PER_FRAME) {
                if (done > 0 && System.nanoTime() - start > UPLOAD_BUDGET_NANOS) break;
                Tex tex = uploads.poll();
                if (tex.pending == null || tex.state != Tex.LOADING) continue;
                upload(tex);
                done++;
            }
        }
        if ((frame & 15) == 0) housekeeping();
    }

    private void upload(Tex tex) {
        DecodedImage image = tex.pending;
        tex.pending = null;
        try {
            NativeImage pixels = TexCompat.toNativeImage(image);
            Identifier id = Identifier.fromNamespaceAndPath("packs", "remote/" + Integer.toHexString(++counter));
            try {
                tex.release = TexCompat.register(id, pixels, tex.linear);
            } catch (RuntimeException e) {
                pixels.close(); // the texture never took ownership of the native memory
                throw e;
            }
            tex.id = id;
            tex.width = image.width;
            tex.height = image.height;
            tex.bytes = image.bytes();
            tex.readyAt = System.currentTimeMillis();
            tex.state = Tex.READY;
            tex.failures = 0;
            tex.lasting = false;
            liveTextures++;
            liveBytes += tex.bytes;
            if (liveTextures > MAX_TEXTURES || liveBytes > MAX_BYTES) evict(MAX_TEXTURES, MAX_BYTES, 2);
        } catch (RuntimeException e) {
            Log.warn("texture upload failed: " + e);
            tex.state = Tex.FAILED;
            tex.failedAt = System.currentTimeMillis();
            tex.failures++;
        }
    }

    private void housekeeping() {
        Iterator<Tex> it = byUrl.values().iterator();
        while (it.hasNext()) {
            Tex tex = it.next();
            if (tex.state == Tex.LOADING && frame - tex.lastFrame > STALE_REQUEST_FRAMES) {
                // Scrolled away before it arrived: drop the request (the fetch is skipped if not started).
                if (tex.request != null) tex.request.cancel();
                tex.request = null;
                tex.pending = null;
                tex.state = Tex.NONE;
            }
            if (tex.state != Tex.READY && tex.state != Tex.LOADING && frame - tex.lastFrame > 600) it.remove();
        }
    }

    /** Releases least recently drawn textures until within the limits, sparing the last {@code spareFrames}. */
    private void evict(int maxCount, long maxBytes, int spareFrames) {
        scratch.clear();
        for (Tex tex : byUrl.values()) {
            if (tex.state == Tex.READY && frame - tex.lastFrame >= spareFrames) scratch.add(tex);
        }
        scratch.sort((a, b) -> Integer.compare(a.lastFrame, b.lastFrame));
        for (Tex tex : scratch) {
            if (liveTextures <= maxCount && liveBytes <= maxBytes) break;
            release(tex);
        }
        scratch.clear();
    }

    private void release(Tex tex) {
        if (tex.state != Tex.READY) return;
        tex.release.run();
        tex.release = null;
        liveTextures--;
        liveBytes -= tex.bytes;
        tex.id = null;
        tex.state = Tex.NONE;
    }

    /** A Packs screen was removed; {@link #afterTick} decides whether Packs was left. */
    public void screenClosed() {
        closeCheck = true;
    }

    /** Every client tick: when the last Packs screen went away, trim. */
    public void afterTick(boolean packsScreenOpen) {
        if (!closeCheck) return;
        closeCheck = false;
        if (!packsScreenOpen) trim();
    }

    /** The Packs screens closed: keep only the most recently drawn textures. */
    public void trim() {
        evict(KEEP_ON_CLOSE, Long.MAX_VALUE, 0);
        uploads.clear();
        for (Tex tex : byUrl.values()) {
            if (tex.state == Tex.LOADING) {
                if (tex.request != null) tex.request.cancel();
                tex.request = null;
                tex.pending = null;
                tex.state = Tex.NONE;
            }
        }
    }

    public int liveTextures() {
        return liveTextures;
    }

    public long liveBytes() {
        return liveBytes;
    }

    public int queuedUploads() {
        return uploads.size();
    }
}
