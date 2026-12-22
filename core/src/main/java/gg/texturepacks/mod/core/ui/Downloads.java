package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.state.Recents;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The packs the mod downloaded into this install, newest first, one card per pack: Discover's
 * Downloads row. Comes from the Library alone, so it works signed out and offline. Cards are the
 * ones kept with each install; installs without one take the recently viewed card, and the server
 * is asked (anonymously) for the rest.
 */
public final class Downloads {
    private static final long ASK_AGAIN_MS = 60_000L;

    private final Library library;
    private final Recents recents;
    private final File resourcePacks;
    private volatile List<ModCard> cards = Collections.emptyList();
    private volatile int revision;
    private volatile int seen = -1;
    private volatile boolean reading;
    private String signature = "";
    private final Map<String, Long> asked = new HashMap<String, Long>();

    public Downloads(Library library, Recents recents, File resourcePacksDir) {
        this.library = library;
        this.recents = recents;
        this.resourcePacks = resourcePacksDir;
    }

    /** What to show now, newest first (memory only). */
    public List<ModCard> cards() {
        return cards;
    }

    /** Moves when {@link #cards} changed: screens redraw then. */
    public int revision() {
        return revision;
    }

    /** True when the Library changed since the last read (cheap, for every tick). */
    public boolean stale() {
        return !reading && library.version() != seen;
    }

    /** Reads the list again on the IO thread (a file may be gone), and fetches cards still missing. */
    public void refresh(final PacksCore core) {
        if (reading) return;
        reading = true;
        core.executors().io(new Runnable() {
            @Override
            public void run() {
                List<String> missing = Collections.emptyList();
                try {
                    missing = read(core.clock().now());
                } finally {
                    reading = false;
                }
                if (!missing.isEmpty()) fetch(core, missing);
            }
        });
    }

    /**
     * Builds the list from the Library (worker threads; touches the file system).
     *
     * @return slugs the server should be asked about
     */
    public synchronized List<String> read(long now) {
        int version = library.version();
        List<Library.Entry> entries = new ArrayList<Library.Entry>(library.entries());
        Collections.sort(entries, new Comparator<Library.Entry>() {
            @Override
            public int compare(Library.Entry a, Library.Entry b) {
                return Long.compare(b.installedAt, a.installedAt);
            }
        });
        List<ModCard> next = new ArrayList<ModCard>();
        List<String> missing = new ArrayList<String>();
        Set<String> slugs = new HashSet<String>();
        StringBuilder sig = new StringBuilder();
        for (Library.Entry e : entries) {
            if (slugs.contains(e.slug) || !new File(resourcePacks, e.file).exists()) continue;
            slugs.add(e.slug);
            ModCard card = e.card != null ? e.card : recents.card(e.slug);
            boolean bare = card == null || card.thumb == null;
            if (card == null) card = stub(e);
            else if (e.card == null) remember(card);
            if (bare && ModCard.isValidSlug(e.slug) && missing.size() < 100) {
                Long last = asked.get(e.slug);
                if (last == null || now - last >= ASK_AGAIN_MS) {
                    asked.put(e.slug, now);
                    missing.add(e.slug);
                }
            }
            next.add(card);
            sig.append(e.slug).append(':').append(card.title).append(':').append(card.thumb).append(';');
        }
        seen = version;
        if (!sig.toString().equals(signature)) {
            signature = sig.toString();
            cards = Collections.unmodifiableList(next);
            revision++;
        }
        return missing;
    }

    private void remember(ModCard card) {
        try {
            library.remember(card);
        } catch (Exception e) {
            Log.debug("could not keep a card: " + e);
        }
    }

    private void fetch(final PacksCore core, final List<String> slugs) {
        core.executors().api(new java.util.concurrent.Callable<Void>() {
            @Override
            public Void call() {
                try {
                    Catalog.Cards batch = core.api().batch(slugs, false);
                    if (batch != null && batch.items != null) {
                        for (ModCard c : batch.items) {
                            if (c != null && c.slug != null) remember(c);
                        }
                    }
                } catch (ApiException e) {
                    Log.debug("downloads batch failed: " + e.code);
                }
                return null;
            }
        });
    }

    private static ModCard stub(Library.Entry e) {
        ModCard c = new ModCard();
        c.slug = e.slug;
        c.title = e.title != null && !e.title.isEmpty() ? e.title
                : e.file.toLowerCase(Locale.ROOT).endsWith(".zip") ? e.file.substring(0, e.file.length() - 4) : e.file;
        c.normalize();
        return c;
    }
}
