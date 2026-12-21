package gg.texturepacks.mod.core.images;

import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.cache.LruCache;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Image pipeline: memory LRU of decoded pixels, then the disk cache, then the network, then an
 * ImageIO decode on a low priority worker. Requests for the same URL share one job; a job whose
 * requests were all cancelled stops before the next stage. Lower priority numbers run first
 * (see {@link PacksExecutors#PRIORITY_VISIBLE}). Results and errors arrive on the main thread.
 * A failed job is forgotten so the next request retries (a short negative cache avoids hammering).
 */
public final class ImageService {
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024;

    /** Called on the main thread. */
    public interface Listener {
        void onImage(String url, DecodedImage image);

        void onError(String url, Exception error);
    }

    /** One caller's interest in an image. Cancel when the card scrolls away or the screen closes. */
    public final class Request implements Cancellable {
        private final Listener listener;
        private volatile boolean cancelled;
        private Job job;

        Request(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void cancel() {
            cancelled = true;
            synchronized (lock) {
                if (job != null) job.requests.remove(this);
            }
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }

    private final class Job {
        final String url;
        final List<Request> requests = new ArrayList<Request>();
        int priority;
        /** The priority of the newest fetch task queued for this job. */
        int queuedAt;
        /** A fetch task took the job (later queued copies return at once). */
        boolean started;
        boolean decode;

        Job(String url, int priority) {
            this.url = url;
            this.priority = priority;
        }
    }

    private final HttpPipeline http;
    private final DiskCache disk;
    private final ImageDecoder decoder;
    private final PacksExecutors executors;
    private final MainThread main;
    private final Clock clock;
    private final Object lock = new Object();
    private final Map<String, Job> jobs = new HashMap<String, Job>();
    private final Map<String, Long> failedUntil = new HashMap<String, Long>();
    /** The answer that put a URL in {@link #failedUntil} when it is final (not found, not a picture). */
    private final Map<String, IOException> failedFinal = new HashMap<String, IOException>();
    private final LruCache<String, DecodedImage> memory;

    public ImageService(HttpPipeline http, DiskCache disk, ImageDecoder decoder, PacksExecutors executors,
                        MainThread main, Clock clock, long memoryBytes) {
        this.http = http;
        this.disk = disk;
        this.decoder = decoder;
        this.executors = executors;
        this.main = main;
        this.clock = clock;
        this.memory = new LruCache<String, DecodedImage>(1024, memoryBytes, new LruCache.Weigher<DecodedImage>() {
            @Override
            public long weigh(DecodedImage value) {
                return value.bytes();
            }
        });
    }

    /** Decoded pixels in memory, or null. Render-thread safe. */
    public DecodedImage peek(String url) {
        return url == null ? null : memory.get(url);
    }

    /** Requests a decoded image. Delivers synchronously-soon from memory when cached. */
    public Request load(final String url, int priority, final Listener listener) {
        final Request request = new Request(listener);
        final DecodedImage cached = memory.get(url);
        if (cached != null) {
            main.execute(new Runnable() {
                @Override
                public void run() {
                    if (!request.cancelled) listener.onImage(url, cached);
                }
            });
            return request;
        }
        synchronized (lock) {
            Long until = failedUntil.get(url);
            if (until != null && until > clock.now()) {
                IOException last = failedFinal.get(url);
                final IOException error = last != null ? last : new IOException("recently failed");
                main.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (!request.cancelled) listener.onError(url, error);
                    }
                });
                return request;
            }
            Job job = jobs.get(url);
            if (job == null) {
                job = new Job(url, priority);
                jobs.put(url, job);
                submitFetch(job, priority);
            }
            job.decode = true;
            job.priority = Math.min(job.priority, priority);
            // A job queued at prefetch priority would keep its place behind every other prefetch
            // even after something on screen asks for it: queue it again at the new priority (the
            // first copy to run takes the job, the other returns at once).
            if (!job.started && priority < job.queuedAt) submitFetch(job, priority);
            job.requests.add(request);
            request.job = job;
        }
        return request;
    }

    /**
     * Fetches and decodes into the memory cache at prefetch priority, so a later {@link #load} is
     * answered from memory (the title-screen prewarm).
     */
    public void warm(String url) {
        if (url == null || memory.containsKey(url)) return;
        load(url, PacksExecutors.PRIORITY_PREFETCH, NO_LISTENER);
    }

    private static final Listener NO_LISTENER = new Listener() {
        @Override
        public void onImage(String url, DecodedImage image) {
        }

        @Override
        public void onError(String url, Exception error) {
        }
    };

    /** Fetches into the disk cache only (no decode), at prefetch priority. */
    public void prefetch(String url) {
        if (url == null || memory.containsKey(url)) return;
        synchronized (lock) {
            Long until = failedUntil.get(url);
            if (until != null && until > clock.now()) return;
            if (jobs.containsKey(url)) return;
            Job job = new Job(url, PacksExecutors.PRIORITY_PREFETCH);
            jobs.put(url, job);
            submitFetch(job, PacksExecutors.PRIORITY_PREFETCH);
        }
    }

    /** Number of URLs being fetched or decoded (diagnostics, tests). */
    public int pendingJobs() {
        synchronized (lock) {
            return jobs.size();
        }
    }

    public void clearMemory() {
        memory.clear();
    }

    private void submitFetch(final Job job, int priority) {
        job.queuedAt = priority;
        executors.net(PacksExecutors.PRIORITY_VISIBLE + priority, new Callable<Void>() {
            @Override
            public Void call() {
                fetch(job);
                return null;
            }
        });
    }

    private void fetch(final Job job) {
        synchronized (lock) {
            if (job.started) return;
            job.started = true;
            if (job.decode && job.requests.isEmpty()) {
                jobs.remove(job.url);
                return;
            }
        }
        final byte[] bytes;
        try {
            bytes = bytes(job.url);
        } catch (Exception e) {
            fail(job, e);
            return;
        }
        int priority;
        synchronized (lock) {
            if (!job.decode || job.requests.isEmpty()) {
                jobs.remove(job.url);
                return;
            }
            priority = job.priority;
        }
        executors.decode(priority, new Callable<Void>() {
            @Override
            public Void call() {
                decode(job, bytes);
                return null;
            }
        });
    }

    private void decode(Job job, byte[] bytes) {
        synchronized (lock) {
            if (job.requests.isEmpty()) {
                jobs.remove(job.url);
                return;
            }
        }
        DecodedImage image;
        try {
            image = decoder.decode(bytes);
        } catch (Exception e) {
            disk.remove(job.url);
            fail(job, new BadImage(e));
            return;
        }
        memory.put(job.url, image);
        final List<Request> targets;
        synchronized (lock) {
            jobs.remove(job.url);
            targets = new ArrayList<Request>(job.requests);
            job.requests.clear();
        }
        final DecodedImage result = image;
        final String url = job.url;
        main.execute(new Runnable() {
            @Override
            public void run() {
                for (Request r : targets) {
                    if (!r.cancelled) r.listener.onImage(url, result);
                }
            }
        });
    }

    private byte[] bytes(String url) throws IOException {
        byte[] cached = disk.get(url);
        if (cached != null) return cached;
        HttpRequest request = HttpRequest.get(url).maxBytes(MAX_IMAGE_BYTES).timeouts(10_000, 20_000).build();
        HttpResponse response = http.execute(request);
        if (response.status == 404) throw new NotFound(url);
        if (!response.ok() || response.body == null) throw new IOException("image HTTP " + response.status);
        String type = response.contentType();
        if (type.contains("html") || type.contains("json")) throw new IOException("not an image: " + type);
        disk.put(url, response.body);
        return response.body;
    }

    private void fail(Job job, final Exception error) {
        final List<Request> targets;
        synchronized (lock) {
            jobs.remove(job.url);
            targets = new ArrayList<Request>(job.requests);
            job.requests.clear();
            boolean last = isPermanent(error);
            // Callers pace their own retries (the modern screens ask again after 2.5 s, then 15 s);
            // the short back-off only absorbs a burst of requests for the same broken URL.
            long backoff = last ? 5 * 60_000L : 2_000L;
            if (failedUntil.size() > 1024) {
                failedUntil.clear();
                failedFinal.clear();
            }
            failedUntil.put(job.url, clock.now() + backoff);
            if (last) failedFinal.put(job.url, (IOException) error);
            else failedFinal.remove(job.url);
        }
        final String url = job.url;
        main.execute(new Runnable() {
            @Override
            public void run() {
                for (Request r : targets) {
                    if (!r.cancelled) r.listener.onError(url, error);
                }
            }
        });
    }

    /**
     * True when trying again will not help: the server has no such image, or its bytes are not a
     * picture the game can decode. A gallery leaves such a screenshot out instead of an empty tile.
     */
    public static boolean isPermanent(Exception error) {
        return error instanceof NotFound || error instanceof BadImage;
    }

    /** The bytes arrived but are not a picture the decoder can read. */
    public static final class BadImage extends IOException {
        private static final long serialVersionUID = 1L;

        BadImage(Exception cause) {
            super("not a readable image: " + cause.getMessage(), cause);
        }
    }

    /** The server has no such image. */
    public static final class NotFound extends IOException {
        private static final long serialVersionUID = 1L;

        NotFound(String url) {
            super("image not found");
        }
    }
}
