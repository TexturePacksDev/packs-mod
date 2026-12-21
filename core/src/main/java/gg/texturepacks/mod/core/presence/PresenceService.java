package gg.texturepacks.mod.core.presence;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.Scheduler;
import gg.texturepacks.mod.core.util.Log;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Which players around us are Packs players (API.md "Presence"). {@link #get} is a map read,
 * safe for name tag rendering; unknown players are queued and looked up in batches of at most
 * {@code maxBatch}, never more often than once every {@link #MIN_CALL_INTERVAL_MS} (the server
 * allows 10 calls a minute). Answers are cached for {@code lookupTtlSeconds}, absent players too.
 * While in a world a heartbeat every {@code heartbeatSeconds} announces our own presence.
 * Only version 4 UUIDs are looked up (real accounts; server NPCs use other versions).
 */
public final class PresenceService {
    public static final long MIN_CALL_INTERVAL_MS = 6_000L;
    private static final long FIRST_FLUSH_DELAY_MS = 250L;
    private static final long LOOKING_TIMEOUT_MS = 30_000L;

    /** What the player allows (read live, so toggles apply at once). */
    public interface Preferences {
        /** Look up and show icons on other players. */
        boolean showIconsOnOthers();

        /** Share the pack we are using with players who look at us. */
        boolean sharePack();

        /** True while a mod token exists: only then does a heartbeat announce anything. */
        boolean signedIn();

        /**
         * Show my Packs icon to others. When off, no call carries the token, so the server never
         * refreshes our presence (lookups of other players still work).
         */
        default boolean showMyIcon() {
            return true;
        }
    }

    /** Called on the main thread after new answers arrive. */
    public interface Listener {
        void onPresenceChanged();
    }

    private static final class Slot {
        final PresenceDtos.User user;
        final long expiresAt;
        final boolean looking;

        Slot(PresenceDtos.User user, long expiresAt, boolean looking) {
            this.user = user;
            this.expiresAt = expiresAt;
            this.looking = looking;
        }
    }

    private final ApiClient api;
    private final Scheduler scheduler;
    private final Executor background;
    private final MainThread main;
    private final Clock clock;
    private final Preferences prefs;
    private final ConcurrentHashMap<UUID, Slot> cache = new ConcurrentHashMap<UUID, Slot>();
    private final LinkedHashSet<UUID> pending = new LinkedHashSet<UUID>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private final Object lock = new Object();

    private volatile ModConfig config = ModConfig.defaults();
    private volatile String ownPack;
    private volatile boolean inWorld;
    private Cancellable flushTask;
    private Cancellable heartbeatTask;
    private long lastCallAt = Long.MIN_VALUE / 2;
    private long pausedUntil;
    private boolean calling;
    /**
     * A heartbeat that could not go out yet (a call was in flight, the 6 s spacing or a pause): it
     * goes out as soon as the spacing allows, never 90 s later. Any call that announces us clears it.
     */
    private boolean heartbeatDue;
    /**
     * A heartbeat found no usable sign-in (a world-join renewal still running, or signed out).
     * When the sign-in arrives, {@link #onSignedIn()} announces at once instead of 90 s later.
     */
    private boolean skippedSignedOut;

    public PresenceService(ApiClient api, Scheduler scheduler, Executor background, MainThread main, Clock clock, Preferences prefs) {
        this.api = api;
        this.scheduler = scheduler;
        this.background = background;
        this.main = main;
        this.clock = clock;
        this.prefs = prefs;
    }

    public void setConfig(ModConfig config) {
        if (config != null) this.config = config.normalized();
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** The slug of the Packs pack we use now (top of the stack), or null. */
    public void setOwnPack(String slug) {
        ownPack = slug;
    }

    /**
     * The Packs player behind this UUID, or null when they are not one (or not known yet, in which
     * case a lookup is queued). Never blocks.
     */
    public PresenceDtos.User get(UUID id) {
        if (id == null || !enabled()) return null;
        Slot slot = cache.get(id);
        long now = clock.now();
        if (slot != null) {
            if (slot.looking && now < slot.expiresAt) return null;
            if (!slot.looking && now < slot.expiresAt) return slot.user;
        }
        if (id.version() == 4) enqueue(id);
        return slot == null || slot.looking ? null : slot.user;
    }

    /** Queues lookups for many players at once (world join, tab list). */
    public void request(Collection<UUID> ids) {
        if (!enabled()) return;
        long now = clock.now();
        for (UUID id : ids) {
            if (id == null || id.version() != 4) continue;
            Slot slot = cache.get(id);
            if (slot == null || now >= slot.expiresAt) enqueue(id);
        }
    }

    public void onWorldJoin() {
        synchronized (lock) {
            inWorld = true;
            if (heartbeatTask != null) heartbeatTask.cancel();
            heartbeatTask = scheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    heartbeat();
                }
            }, FIRST_FLUSH_DELAY_MS);
        }
    }

    /**
     * Our sign-in became usable (a silent renewal or a sign-in finished). When a heartbeat was
     * skipped for want of it in this world, we announce now: players who looked us up at join
     * would otherwise cache us as absent until the next heartbeat.
     */
    public void onSignedIn() {
        synchronized (lock) {
            if (!inWorld || !skippedSignedOut || !config.features.presence) return;
            skippedSignedOut = false;
            heartbeatDue = true;
        }
        call(false);
    }

    public void onWorldLeave() {
        synchronized (lock) {
            inWorld = false;
            heartbeatDue = false;
            skippedSignedOut = false;
            if (heartbeatTask != null) heartbeatTask.cancel();
            heartbeatTask = null;
            if (flushTask != null) flushTask.cancel();
            flushTask = null;
            pending.clear();
        }
    }

    /** Forgets everything (sign-out, opt-out). */
    public void clear() {
        cache.clear();
        synchronized (lock) {
            pending.clear();
        }
    }

    public int cachedCount() {
        return cache.size();
    }

    /** True while a heartbeat waits for the call spacing or a pause to end (tests). */
    public boolean heartbeatDue() {
        synchronized (lock) {
            return heartbeatDue;
        }
    }

    private boolean enabled() {
        return config.features.presence && prefs.showIconsOnOthers();
    }

    private void enqueue(UUID id) {
        synchronized (lock) {
            if (!pending.add(id)) return;
            scheduleFlushLocked(FIRST_FLUSH_DELAY_MS);
        }
    }

    private void scheduleFlushLocked(long minDelay) {
        if (flushTask != null || calling) return;
        if (pending.isEmpty() && !heartbeatDue) return;
        long now = clock.now();
        long earliest = Math.max(lastCallAt + MIN_CALL_INTERVAL_MS, pausedUntil);
        long delay = Math.max(minDelay, earliest - now);
        flushTask = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                synchronized (lock) {
                    flushTask = null;
                }
                call(false);
            }
        }, delay);
    }

    private void heartbeat() {
        synchronized (lock) {
            heartbeatTask = null;
            if (!inWorld) return;
        }
        // Nothing to announce without a token, and nothing at all while the server switched presence
        // off: skip the call (pending lookups still go out through their own flush when enabled).
        if (config.features.presence && prefs.showMyIcon()) {
            if (prefs.signedIn()) {
                call(true);
            } else {
                synchronized (lock) {
                    skippedSignedOut = true;
                }
            }
        }
        synchronized (lock) {
            // The next heartbeat counts from now; a due one still goes out through the flush.
            if (inWorld && heartbeatTask == null) {
                heartbeatTask = scheduler.schedule(new Runnable() {
                    @Override
                    public void run() {
                        heartbeat();
                    }
                }, config.presence.heartbeatSeconds * 1000L);
            }
        }
    }

    /**
     * One presence call on the background executor: a batch of lookups, and our own presence when
     * we announce. Every call that carries the token also carries our pack (when shared): the
     * server rewrites our entry on every tokened call, so a lookup without the pack would erase it.
     * A heartbeat that cannot go out now is kept due and sent as soon as the spacing allows.
     */
    private void call(final boolean heartbeat) {
        final List<UUID> batch = new ArrayList<UUID>();
        final boolean announcing;
        synchronized (lock) {
            long now = clock.now();
            if (heartbeat && inWorld && config.features.presence) heartbeatDue = true;
            if (calling) return; // send() schedules the next flush when it ends
            if (now < pausedUntil || now - lastCallAt < MIN_CALL_INTERVAL_MS) {
                scheduleFlushLocked(0);
                return;
            }
            boolean due = heartbeatDue && inWorld && config.features.presence;
            if (!due && pending.isEmpty()) return;
            if (enabled()) {
                Iterator<UUID> it = pending.iterator();
                while (it.hasNext() && batch.size() < config.presence.maxBatch) {
                    UUID id = it.next();
                    it.remove();
                    batch.add(id);
                    cache.put(id, new Slot(null, now + LOOKING_TIMEOUT_MS, true));
                }
            } else {
                pending.clear();
            }
            if (!due && batch.isEmpty()) return;
            // Only a signed-in player who shows their icon announces anything: every other call goes
            // without the token (and without the install id), a plain lookup the server cannot tie to us.
            announcing = prefs.signedIn() && prefs.showMyIcon() && config.features.presence;
            if (announcing) {
                heartbeatDue = false;
                skippedSignedOut = false;
            } else if (batch.isEmpty()) {
                heartbeatDue = false; // nothing to announce and nothing to look up
                return;
            }
            calling = true;
            lastCallAt = now;
        }
        final String pack = announcing && prefs.sharePack() ? ownPack : null;
        background.execute(new Runnable() {
            @Override
            public void run() {
                send(batch, pack, announcing);
            }
        });
    }

    private void send(List<UUID> batch, String pack, boolean announce) {
        List<String> ids = new ArrayList<String>(batch.size());
        for (UUID id : batch) ids.add(id.toString());
        try {
            PresenceDtos.Response response = api.presence(ids, pack, announce);
            long expires = clock.now() + Math.max(30, response.ttl > 0 ? response.ttl : config.presence.lookupTtlSeconds) * 1000L;
            Map<String, PresenceDtos.User> users = response.users;
            for (UUID id : batch) {
                PresenceDtos.User user = users.get(id.toString());
                // The shared pack's title is drawn in name tags, cards and the Players tab.
                if (user != null && user.pack != null) user.pack.title = gg.texturepacks.mod.core.util.Texts.plain(user.pack.title);
                cache.put(id, new Slot(user, expires, false));
            }
            if (!batch.isEmpty()) notifyListeners();
        } catch (ApiException e) {
            for (UUID id : batch) cache.remove(id);
            synchronized (lock) {
                if (e.isRateLimited()) pausedUntil = clock.now() + Math.max(10, e.retryAfterSeconds) * 1000L;
                else pausedUntil = clock.now() + 30_000L;
                if (inWorld && enabled()) pending.addAll(batch);
                // Our entry was not refreshed: announce again once the pause is over.
                if (announce && inWorld) heartbeatDue = true;
            }
            Log.debug("presence failed: " + e.code);
        } finally {
            synchronized (lock) {
                calling = false;
                if (inWorld) scheduleFlushLocked(0);
            }
        }
    }

    private void notifyListeners() {
        if (listeners.isEmpty()) return;
        main.execute(new Runnable() {
            @Override
            public void run() {
                for (Listener l : listeners) l.onPresenceChanged();
            }
        });
    }
}
