package gg.texturepacks.mod.core.state;

import gg.texturepacks.mod.core.api.dto.ModCard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Recently viewed packs, newest first, at most {@link #MAX} ({@code <gameDir>/packs/recents.json}).
 * The card seen last is kept with each slug, so the "Recently viewed" row paints from this file
 * alone (offline too). Nothing here leaves the computer.
 */
public final class Recents {
    /** File shape. */
    public static class Data {
        public List<String> slugs = new ArrayList<String>();
        /** The last card seen per slug (title, icon, thumbnail, facts). */
        public Map<String, ModCard> cards = new HashMap<String, ModCard>();
        /** Packs applied lately, newest first (the quick switcher while signed out). */
        public List<String> applied = new ArrayList<String>();
    }

    public static final int MAX = 50;

    private final JsonFile<Data> file;

    public Recents(JsonFile<Data> file) {
        this.file = file;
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

    public void push(String slug) {
        if (!ModCard.isValidSlug(slug)) return;
        synchronized (file) {
            List<String> slugs = data().slugs;
            slugs.remove(slug);
            slugs.add(0, slug);
            trim(data());
        }
        file.save();
    }

    /**
     * Moves the pack to the front and remembers its card. A stub card (a page opened from a
     * player, without a thumbnail) never replaces a fuller one already kept.
     */
    public void push(ModCard card) {
        if (card == null || !ModCard.isValidSlug(card.slug)) return;
        synchronized (file) {
            Data d = data();
            d.slugs.remove(card.slug);
            d.slugs.add(0, card.slug);
            ModCard kept = d.cards.get(card.slug);
            if (kept == null || card.thumb != null || kept.thumb == null) d.cards.put(card.slug, card);
            trim(d);
        }
        file.save();
    }

    /** Updates the kept card of a pack without moving it (the page's full card arrived). */
    public void remember(ModCard card) {
        if (card == null || !ModCard.isValidSlug(card.slug)) return;
        synchronized (file) {
            Data d = data();
            if (!d.slugs.contains(card.slug)) return;
            d.cards.put(card.slug, card);
        }
        file.save();
    }

    /** Moves a pack that was just applied to the front of the recently applied list. */
    public void applied(String slug) {
        if (!ModCard.isValidSlug(slug)) return;
        synchronized (file) {
            List<String> applied = data().applied;
            applied.remove(slug);
            applied.add(0, slug);
            while (applied.size() > MAX) applied.remove(applied.size() - 1);
        }
        file.save();
    }

    /** Packs applied lately, newest first. */
    public List<String> appliedList() {
        synchronized (file) {
            return Collections.unmodifiableList(new ArrayList<String>(data().applied));
        }
    }

    public void clear() {
        synchronized (file) {
            data().slugs.clear();
            data().cards.clear();
        }
        file.save();
    }

    public List<String> list() {
        synchronized (file) {
            return Collections.unmodifiableList(new ArrayList<String>(data().slugs));
        }
    }

    /** The kept cards, newest first, at most {@code limit} (slugs without a usable card are skipped). */
    public List<ModCard> cards(int limit) {
        synchronized (file) {
            Data d = data();
            List<ModCard> out = new ArrayList<ModCard>(Math.min(limit, d.slugs.size()));
            for (String slug : d.slugs) {
                if (out.size() >= limit) break;
                ModCard c = d.cards.get(slug);
                if (c != null && slug.equals(c.slug) && c.title != null) out.add(c);
            }
            return out;
        }
    }

    /** The kept card of a slug, or null. */
    public ModCard card(String slug) {
        synchronized (file) {
            return data().cards.get(slug);
        }
    }

    private static void trim(Data d) {
        while (d.slugs.size() > MAX) d.slugs.remove(d.slugs.size() - 1);
        if (d.cards.size() > d.slugs.size()) {
            Iterator<String> it = d.cards.keySet().iterator();
            while (it.hasNext()) {
                if (!d.slugs.contains(it.next())) it.remove();
            }
        }
    }

    private Data data() {
        Data d = file.get();
        if (d.slugs == null) d.slugs = new ArrayList<String>();
        if (d.cards == null) d.cards = new HashMap<String, ModCard>();
        if (d.applied == null) d.applied = new ArrayList<String>();
        return d;
    }
}
