package gg.texturepacks.mod.core.cache;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.CancelToken;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;

import java.util.concurrent.Callable;

/**
 * Stale-while-revalidate for public API reads. A screen first paints whatever is in memory
 * ({@link #peek}, render-thread safe), then {@link #load} delivers the disk copy (if memory was
 * empty) and, when it is older than {@code maxAgeMs}, revalidates with the server (ETag) and
 * delivers again only if the content changed. No flash of default values: listeners only ever
 * see real data, in order.
 */
public final class JsonCache {
    /** Results arrive on the main thread. */
    public interface Listener<T> {
        /**
         * @param fresh true when the data is confirmed by the server or younger than the max age
         */
        void onData(T data, boolean fresh);

        /**
         * Revalidation failed. {@code hasData} tells whether a cached copy was delivered. When the
         * network is down and the stored copy was served, this is called with an
         * {@link ApiException#OFFLINE} error and {@code hasData = true}, so a screen can say it is
         * showing saved results.
         */
        void onError(ApiException error, boolean hasData);
    }

    private static final class Slot {
        final Object value;
        final long storedAt;
        final String etag;

        Slot(Object value, long storedAt, String etag) {
            this.value = value;
            this.storedAt = storedAt;
            this.etag = etag;
        }
    }

    private final ApiClient api;
    private final PacksExecutors executors;
    private final MainThread main;
    private final Clock clock;
    private final LruCache<String, Slot> memory = new LruCache<String, Slot>(256, Long.MAX_VALUE, null);

    public JsonCache(ApiClient api, PacksExecutors executors, MainThread main, Clock clock) {
        this.api = api;
        this.executors = executors;
        this.main = main;
        this.clock = clock;
    }

    /** The value in memory for this path, or null. Never touches disk or network. */
    public <T> T peek(String path, Class<T> type) {
        Slot slot = memory.get(path);
        return slot != null && type.isInstance(slot.value) ? type.cast(slot.value) : null;
    }

    /**
     * When the copy in memory was last confirmed by the server (a 200 or a 304), or
     * {@code Long.MIN_VALUE / 2} when there is none. An offline fallback keeps the old time.
     */
    public long confirmedAt(String path) {
        Slot slot = memory.get(path);
        return slot == null ? Long.MIN_VALUE / 2 : slot.storedAt;
    }

    /** Puts a value into memory (for example the home JSON fetched by the prewarm). */
    public void remember(String path, Object value, String etag) {
        memory.put(path, new Slot(value, clock.now(), etag));
    }

    /**
     * Loads {@code path}: memory, then disk, then the network when older than {@code maxAgeMs}.
     * Cancel to drop pending deliveries (for example when the screen closes).
     */
    public <T> Cancellable load(final String path, final Class<T> type, final long maxAgeMs, final Listener<T> listener) {
        final CancelToken token = new CancelToken();
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                run(path, type, maxAgeMs, listener, token);
                return null;
            }
        });
        return token;
    }

    /** Synchronous variant for worker threads (prewarm): returns the freshest value or throws. */
    public <T> T loadNow(String path, Class<T> type, long maxAgeMs) throws ApiException {
        Slot slot = memory.get(path);
        if (slot == null) {
            ApiClient.Stored<T> stored = api.stored(path, type);
            if (stored != null) {
                slot = new Slot(stored.value, stored.storedAt, stored.etag);
                memory.put(path, slot);
            }
        }
        if (slot != null && type.isInstance(slot.value) && clock.now() - slot.storedAt < maxAgeMs) {
            return type.cast(slot.value);
        }
        ApiClient.Fetched<T> fetched = api.fetch(path, type);
        // An offline fallback is the old copy, not a confirmation: keep its age.
        long storedAt = fetched.offline && slot != null ? slot.storedAt : clock.now();
        if (!fetched.offline || slot == null) memory.put(path, new Slot(fetched.value, storedAt, fetched.etag));
        return fetched.value;
    }

    private <T> void run(String path, Class<T> type, long maxAgeMs, Listener<T> listener, CancelToken token) {
        if (token.isCancelled()) return;
        Object delivered = null;
        String deliveredEtag = null;
        Slot slot = memory.get(path);
        if (slot == null) {
            ApiClient.Stored<T> stored = api.stored(path, type);
            if (stored != null) {
                slot = new Slot(stored.value, stored.storedAt, stored.etag);
                memory.put(path, slot);
            }
        }
        if (slot != null && type.isInstance(slot.value)) {
            boolean young = clock.now() - slot.storedAt < maxAgeMs;
            deliver(listener, type.cast(slot.value), young, token);
            delivered = slot.value;
            deliveredEtag = slot.etag;
            if (young) return;
        }
        if (token.isCancelled()) return;
        try {
            ApiClient.Fetched<T> fetched = api.fetch(path, type);
            if (fetched.offline) {
                // The network failed and the stored body came back: not fresh, keep its age, and
                // tell the screen it is offline (once it has the saved data on screen).
                if (delivered == null) {
                    deliver(listener, fetched.value, false, token);
                    delivered = fetched.value;
                }
                final ApiException offline = ApiException.offline(new java.io.IOException("offline, showing saved copy"));
                main.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (!token.isCancelled()) listener.onError(offline, true);
                    }
                });
                return;
            }
            boolean unchanged = delivered != null
                    && (fetched.fromCache || (deliveredEtag != null && deliveredEtag.equals(fetched.etag)));
            if (unchanged) {
                memory.put(path, new Slot(delivered, clock.now(), deliveredEtag));
                return;
            }
            memory.put(path, new Slot(fetched.value, clock.now(), fetched.etag));
            deliver(listener, fetched.value, !fetched.fromCache, token);
        } catch (final ApiException e) {
            final boolean hasData = delivered != null;
            main.execute(new Runnable() {
                @Override
                public void run() {
                    if (!token.isCancelled()) listener.onError(e, hasData);
                }
            });
        }
    }

    private <T> void deliver(final Listener<T> listener, final T value, final boolean fresh, final CancelToken token) {
        main.execute(new Runnable() {
            @Override
            public void run() {
                if (!token.isCancelled()) listener.onData(value, fresh);
            }
        });
    }

    public void clearMemory() {
        memory.clear();
    }

    /**
     * Marks every list in memory as old, so the next load shows it and then asks the server again
     * (tests of offline mode; a screen that must revalidate at once).
     */
    public void expireAll() {
        for (String path : memory.keys()) {
            Slot s = memory.get(path);
            if (s != null) memory.put(path, new Slot(s.value, Long.MIN_VALUE / 2, s.etag));
        }
    }
}
