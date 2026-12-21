package gg.texturepacks.mod.core.state;

import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The packs the signed-in player liked on texturepacks.gg: the one list behind the heart, the
 * Library's "Show: Liked" and the quick switcher (favourites are gone; likes are the same thing
 * and live on the account).
 *
 * <p>Kept per Minecraft account in {@code <gameDir>/packs/likes.json} (slugs newest first plus the
 * last card of each), so the Library and the switcher show them at once, offline too. The server
 * list comes from {@code GET /mod/v1/me/likes?limit=200} with the stored ETag ({@link #refresh}, on
 * sign-in and when the Library opens); an older backend without that route (404) keeps the local
 * list. {@link #toggle} is optimistic: the list changes at once, {@code PUT|DELETE
 * /mod/v1/me/likes/<slug>} runs on the API pool, and a failure puts it back and tells the
 * listeners (the mod shows a toast). Signed out the list is empty and {@link #contains} is false.
 *
 * <p>On the first signed-in start an old {@code favorites.json} is migrated: every slug in it is
 * liked, then the file is deleted.
 */
public final class Likes {
    /** File shape: one entry per Minecraft account uuid. */
    public static class Data {
        public Map<String, Account> accounts = new LinkedHashMap<String, Account>();
    }

    public static class Account {
        public List<String> slugs = new ArrayList<String>();
        /** The last card seen per liked slug (the switcher fetches packs that are not installed). */
        public Map<String, ModCard> cards = new HashMap<String, ModCard>();
        public String etag;
        public long refreshedAt;
    }

    /** Called on the main thread. */
    public interface Listener {
        /** The list changed (a toggle, a refresh, a revert). */
        void onLikesChanged();

        /** A like or unlike failed and was put back. */
        void onLikeFailed(String slug, boolean wanted, ApiException error);
    }

    /** Old favourites file shape (migration only). */
    static class OldFavorites {
        public List<String> slugs = new ArrayList<String>();
    }

    public static final int LIMIT = 200;
    public static final int MAX_ACCOUNTS = 8;

    private final JsonFile<Data> file;
    private final ApiClient api;
    private final PacksExecutors executors;
    private final MainThread main;
    private final File oldFavorites;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    /** Requests in flight per slug: a refresh keeps the local state of these. */
    private final Map<String, Integer> pending = new HashMap<String, Integer>();
    private volatile String uuid;
    private boolean refreshing;
    /** Bumped on every local change: a refresh that started before one is not applied. */
    private int changes;
    private volatile int version;
    private boolean migrating;

    public Likes(JsonFile<Data> file, ApiClient api, PacksExecutors executors, MainThread main, File oldFavorites) {
        this.file = file;
        this.api = api;
        this.executors = executors;
        this.main = main;
        this.oldFavorites = oldFavorites;
    }

    /** Reads the file (worker thread). After this every call is memory only. */
    public void preload() {
        synchronized (file) {
            data();
        }
    }

    /** Writes any pending state to disk immediately (shutdown). */
    public void flush() {
        file.writeNow();
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * The signed-in Minecraft account, or null when signed out. A new account refreshes from the
     * server and migrates an old favourites file.
     */
    public void setAccount(String uuid) {
        String before = this.uuid;
        this.uuid = uuid;
        if (uuid == null ? before == null : uuid.equals(before)) return;
        fire();
        if (uuid != null) {
            refresh();
            migrateFavorites();
        }
    }

    public boolean signedIn() {
        return uuid != null;
    }

    public boolean contains(String slug) {
        if (slug == null) return false;
        synchronized (file) {
            Account a = account(false);
            return a != null && a.slugs.contains(slug);
        }
    }

    /** The liked slugs, most recent first (empty when signed out). */
    public List<String> list() {
        synchronized (file) {
            Account a = account(false);
            return a == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<String>(a.slugs));
        }
    }

    /** The last card seen of a liked pack, or null. */
    public ModCard card(String slug) {
        synchronized (file) {
            Account a = account(false);
            return a == null || slug == null ? null : a.cards.get(slug);
        }
    }

    /**
     * Likes or unlikes at once and tells the server; returns true when the pack is now liked.
     * Signed out nothing changes and false is returned (the caller asks the player to sign in).
     */
    public boolean toggle(String slug) {
        return toggle(slug, null);
    }

    /** {@link #toggle(String)} with the card to keep for the switcher. */
    public boolean toggle(final String slug, ModCard card) {
        if (!ModCard.isValidSlug(slug) || uuid == null) return false;
        final boolean now;
        synchronized (file) {
            Account a = account(true);
            now = !a.slugs.contains(slug);
            apply(a, slug, now, card);
            begin(slug);
        }
        file.save();
        fire();
        send(slug, now);
        return now;
    }

    /** Takes a liked state the server reported elsewhere (the pack page's own check) without a request. */
    public void learn(String slug, boolean liked, ModCard card) {
        learn(slug, liked, card, -1);
    }

    /**
     * Like {@link #learn(String, boolean, ModCard)}, but ignored when {@code expectedVersion >= 0}
     * and the local list version changed (or a toggle for this slug is pending) while the check
     * was in flight.
     */
    public void learn(String slug, boolean liked, ModCard card, int expectedVersion) {
        if (!ModCard.isValidSlug(slug) || uuid == null) return;
        boolean changed;
        synchronized (file) {
            if (pending.containsKey(slug)) return;
            if (expectedVersion >= 0 && version != expectedVersion) return;
            Account a = account(true);
            changed = a.slugs.contains(slug) != liked;
            if (changed) apply(a, slug, liked, card);
            else if (liked && card != null) a.cards.put(slug, card);
        }
        file.save();
        if (changed) fire();
    }

    /** True while a like/unlike request for this slug is in flight. */
    public boolean isPending(String slug) {
        if (slug == null) return false;
        synchronized (file) {
            return pending.containsKey(slug);
        }
    }

    /** Asks the server for the list (ETag); 304 and 404 keep the local list. Safe from any thread. */
    public void refresh() {
        final String account = uuid;
        if (account == null) return;
        final String etag;
        final int startedAt;
        synchronized (file) {
            if (refreshing) return;
            refreshing = true;
            startedAt = changes;
            Account a = account(false);
            etag = a == null ? null : a.etag;
        }
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    ApiClient.Fetched<Catalog.Cards> got = api.likes(LIMIT, etag);
                    if (got.value != null) store(account, got.value.items, got.etag, startedAt);
                } catch (ApiException e) {
                    if (e.status == 404) Log.debug("likes list not on this backend, keeping the local list");
                    else Log.debug("likes refresh failed: " + e.code);
                } finally {
                    synchronized (file) {
                        refreshing = false;
                    }
                }
                return null;
            }
        });
    }

    /** Signed-in start: likes every slug of an old favorites.json, then deletes it. */
    void migrateFavorites() {
        if (oldFavorites == null || !oldFavorites.isFile()) return;
        synchronized (file) {
            if (migrating) return;
            migrating = true;
        }
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    migrateNow();
                } finally {
                    synchronized (file) {
                        migrating = false;
                    }
                }
                return null;
            }
        });
    }

    private void migrateNow() {
        List<String> slugs;
        try {
            String text = Io.readTextOrNull(oldFavorites, 1024 * 1024);
            OldFavorites old = text == null ? null : Json.parse(text, OldFavorites.class);
            slugs = old == null || old.slugs == null ? new ArrayList<String>() : old.slugs;
        } catch (Exception e) {
            Log.warn("favorites.json unreadable, deleting it");
            slugs = new ArrayList<String>();
        }
        boolean keepFile = false;
        // Oldest first, so the newest favourite ends up first in the likes.
        for (int i = slugs.size() - 1; i >= 0; i--) {
            String slug = slugs.get(i);
            if (uuid == null) {
                // Signed out halfway: the rest moves on the next signed-in start.
                keepFile = true;
                break;
            }
            if (!ModCard.isValidSlug(slug)) continue;
            if (contains(slug)) continue;
            try {
                api.setLiked(slug, true);
                synchronized (file) {
                    Account a = account(true);
                    if (a != null) apply(a, slug, true, null);
                }
            } catch (ApiException e) {
                // Offline, rate limited or a server error: try again next start. A pack that is gone
                // (404) or refused stays out.
                if (e.isOffline() || e.isRateLimited() || e.status >= 500 || e.isUnauthorized()) {
                    keepFile = true;
                    break;
                }
            }
        }
        file.save();
        fireLater();
        if (!keepFile) {
            if (!oldFavorites.delete()) Log.warn("could not delete favorites.json");
            else Log.info("favourites moved to likes (" + slugs.size() + ")");
        }
    }

    // ------------------------------------------------------------------ internals

    private void send(final String slug, final boolean liked) {
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                ApiException failure = null;
                try {
                    api.setLiked(slug, liked);
                } catch (ApiException e) {
                    failure = e;
                }
                boolean reverted = false;
                synchronized (file) {
                    end(slug);
                    if (failure != null) {
                        Account a = account(false);
                        if (a != null && a.slugs.contains(slug) == liked) {
                            apply(a, slug, !liked, null);
                            reverted = true;
                        }
                    }
                }
                if (failure != null) {
                    Log.debug("like failed: " + failure.code);
                    if (reverted) file.save();
                    final ApiException error = failure;
                    main.execute(new Runnable() {
                        @Override
                        public void run() {
                            version++;
                            for (Listener l : listeners) l.onLikesChanged();
                            for (Listener l : listeners) l.onLikeFailed(slug, liked, error);
                        }
                    });
                }
                return null;
            }
        });
    }

    private void store(String account, List<ModCard> items, String etag, int startedAt) {
        synchronized (file) {
            // Another account by now, or a local change after the request left: the local list is newer.
            if (!account.equals(uuid) || changes != startedAt) return;
            Account a = account(true);
            List<String> slugs = new ArrayList<String>();
            Map<String, ModCard> cards = new HashMap<String, ModCard>();
            for (ModCard c : items) {
                if (c == null || !ModCard.isValidSlug(c.slug) || slugs.contains(c.slug)) continue;
                slugs.add(c.slug);
                cards.put(c.slug, c);
            }
            // A toggle still on its way wins over the list the server sent before it.
            for (String slug : pending.keySet()) {
                boolean local = a.slugs.contains(slug);
                if (local && !slugs.contains(slug)) {
                    slugs.add(0, slug);
                    ModCard kept = a.cards.get(slug);
                    if (kept != null) cards.put(slug, kept);
                } else if (!local) {
                    slugs.remove(slug);
                    cards.remove(slug);
                }
            }
            a.slugs = slugs;
            a.cards = cards;
            a.etag = etag;
            a.refreshedAt = System.currentTimeMillis();
        }
        file.save();
        fireLater();
    }

    /** Hold the file lock. */
    private void apply(Account a, String slug, boolean liked, ModCard card) {
        changes++;
        a.slugs.remove(slug);
        if (liked) {
            a.slugs.add(0, slug);
            if (card != null) a.cards.put(slug, card);
            while (a.slugs.size() > LIMIT * 5) a.cards.remove(a.slugs.remove(a.slugs.size() - 1));
        } else {
            a.cards.remove(slug);
        }
        // The server's list changed: the next refresh must not be answered from the old ETag.
        a.etag = null;
    }

    private void begin(String slug) {
        Integer n = pending.get(slug);
        pending.put(slug, n == null ? 1 : n + 1);
    }

    private void end(String slug) {
        Integer n = pending.get(slug);
        if (n == null || n <= 1) pending.remove(slug);
        else pending.put(slug, n - 1);
    }

    /** The current account's entry (created when {@code create}); null when signed out. Hold the file lock. */
    private Account account(boolean create) {
        String id = uuid;
        if (id == null) return null;
        Data d = data();
        Account a = d.accounts.get(id);
        if (a == null && create) {
            a = new Account();
            d.accounts.put(id, a);
            while (d.accounts.size() > MAX_ACCOUNTS) d.accounts.remove(d.accounts.keySet().iterator().next());
        }
        if (a != null) {
            if (a.slugs == null) a.slugs = new ArrayList<String>();
            if (a.cards == null) a.cards = new HashMap<String, ModCard>();
        }
        return a;
    }

    private Data data() {
        Data d = file.get();
        if (d.accounts == null) d.accounts = new LinkedHashMap<String, Account>();
        return d;
    }

    /** Goes up whenever the list or the account changed (screens rebuild on a new value). */
    public int version() {
        return version;
    }

    private void fire() {
        version++;
        for (Listener l : listeners) l.onLikesChanged();
    }

    private void fireLater() {
        main.execute(new Runnable() {
            @Override
            public void run() {
                fire();
            }
        });
    }
}
