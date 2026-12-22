package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The manifest of packs the mod installed ({@code <gameDir>/packs/library.json}). Only files in
 * this manifest may ever be deleted or replaced by the mod; everything else in resourcepacks/
 * belongs to the player. Thread-safe; load and save touch disk (worker threads).
 */
public final class Library {
    /** One installed file. Public fields for Gson. */
    public static final class Entry {
        public String slug;
        public String title;
        /** File name inside resourcepacks/. */
        public String file;
        public String sha256;
        public long size;
        /** Pack format the file was built for. */
        public int fmt;
        /** base, creator-build, creator-recolor, converted, recolored */
        public String kind;
        public String color;
        public long installedAt;
        /** The catalog's {@code updated} stamp at install time (update detection). */
        public long updated;
        /**
         * The catalog card of the pack as last seen, so the Downloads row paints offline and the
         * overlay tag is known without the network. Null on installs from before it was kept.
         */
        public ModCard card;
    }

    private static final class Manifest {
        int version = 1;
        List<Entry> packs = new ArrayList<Entry>();
        /**
         * Files the mod made and no longer needs that could not be deleted yet (Windows keeps a
         * selected zip open until the next reload). Tried again after every reload and at start.
         */
        List<String> pendingDeletes = new ArrayList<String>();
    }

    private final File file;
    private Manifest manifest;
    /** Bumped on every change (screens redo their per-pack lines only when it moves). */
    private volatile int version;

    public Library(File file) {
        this.file = file;
    }

    public synchronized void load() {
        if (manifest != null) return;
        manifest = new Manifest();
        try {
            String text = Io.readTextOrNull(file, 8L * 1024 * 1024);
            if (text != null) {
                Manifest m = Json.parse(text, Manifest.class);
                if (m.packs != null) {
                    for (Entry e : m.packs) {
                        if (e == null || e.file == null || e.slug == null || !FileNames.isPlainName(e.file)) continue;
                        if (e.card != null) {
                            if (e.slug.equals(e.card.slug)) e.card.normalize();
                            else e.card = null;
                        }
                        manifest.packs.add(e);
                    }
                }
                if (m.pendingDeletes != null) {
                    for (String f : m.pendingDeletes) {
                        if (f != null && FileNames.isPlainName(f)) manifest.pendingDeletes.add(f);
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("library.json unreadable, starting empty: " + Log.safe(String.valueOf(e.getMessage())));
        }
        version++;
    }

    /** Changes whenever an entry or a pending delete was added, changed or removed. */
    public int version() {
        return version;
    }

    public synchronized List<Entry> entries() {
        load();
        return Collections.unmodifiableList(new ArrayList<Entry>(manifest.packs));
    }

    public synchronized Entry byFile(String fileName) {
        load();
        for (Entry e : manifest.packs) {
            if (e.file.equalsIgnoreCase(fileName)) return e;
        }
        return null;
    }

    /** The most recent install of a slug, or null. */
    public synchronized Entry bySlug(String slug) {
        load();
        Entry best = null;
        for (Entry e : manifest.packs) {
            if (e.slug.equals(slug) && (best == null || e.installedAt > best.installedAt)) best = e;
        }
        return best;
    }

    /**
     * The installed file for exactly this pack, game format and colour, when it still exists on
     * disk (worker threads: touches the file system).
     */
    public synchronized Entry installed(String slug, int fmt, String color, File resourcePacksDir) {
        load();
        Entry best = null;
        for (Entry e : manifest.packs) {
            if (!e.slug.equals(slug) || e.fmt != fmt) continue;
            if (color == null ? e.color != null : !color.equals(e.color)) continue;
            if (best != null && e.installedAt <= best.installedAt) continue;
            if (new File(resourcePacksDir, e.file).isFile()) best = e;
        }
        return best;
    }

    /** Every install of a slug, newest first. */
    public synchronized List<Entry> allOf(String slug) {
        load();
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : manifest.packs) {
            if (e.slug.equals(slug)) out.add(e);
        }
        Collections.sort(out, new java.util.Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return Long.compare(b.installedAt, a.installedAt);
            }
        });
        return out;
    }

    /** True when the mod created this file (and so may delete or replace it). */
    public synchronized boolean isManaged(String fileName) {
        return byFile(fileName) != null;
    }

    public synchronized void add(Entry entry) throws IOException {
        load();
        for (int i = manifest.packs.size() - 1; i >= 0; i--) {
            if (manifest.packs.get(i).file.equalsIgnoreCase(entry.file)) manifest.packs.remove(i);
        }
        manifest.packs.add(entry);
        save();
    }

    /**
     * Keeps a pack's card on every install of it. A stub (no thumbnail and no tags, a page opened
     * from a player) never replaces a fuller card.
     */
    public synchronized void remember(ModCard card) throws IOException {
        load();
        if (card == null || card.slug == null) return;
        boolean changed = false;
        for (Entry e : manifest.packs) {
            if (!e.slug.equals(card.slug) || e.card == card) continue;
            if (e.card != null && card.thumb == null && card.tags == null) continue;
            if (e.card != null && Json.GSON.toJson(e.card).equals(Json.GSON.toJson(card))) continue;
            e.card = card;
            changed = true;
        }
        if (changed) save();
    }

    public synchronized Entry remove(String fileName) throws IOException {
        load();
        for (int i = 0; i < manifest.packs.size(); i++) {
            if (manifest.packs.get(i).file.equalsIgnoreCase(fileName)) {
                Entry removed = manifest.packs.remove(i);
                save();
                return removed;
            }
        }
        return null;
    }

    /**
     * Deletes a pack file the mod installed and drops it from the manifest. Refuses files the mod
     * did not create. A file that is still locked (Windows keeps a selected zip open until the next
     * reload) leaves the manifest and is queued: {@link #retryDeletes} removes it later.
     *
     * @return false when the file is not managed; true when it is gone or queued
     */
    public synchronized boolean deleteManaged(File resourcePacksDir, String fileName) throws IOException {
        if (!isManaged(fileName)) return false;
        File target = new File(resourcePacksDir, fileName);
        remove(fileName);
        if (target.exists() && !target.delete()) {
            queueDelete(fileName);
        }
        return true;
    }

    /** Remembers a file of ours to delete once it is no longer locked. */
    public synchronized void queueDelete(String fileName) throws IOException {
        load();
        if (!FileNames.isPlainName(fileName)) return;
        for (String f : manifest.pendingDeletes) {
            if (f.equalsIgnoreCase(fileName)) return;
        }
        manifest.pendingDeletes.add(fileName);
        save();
    }

    public synchronized List<String> pendingDeletes() {
        load();
        return Collections.unmodifiableList(new ArrayList<String>(manifest.pendingDeletes));
    }

    /**
     * Deletes queued files that are not in use. {@code inUse} holds file names the game still has
     * selected (never deleted). Returns how many were removed.
     */
    public synchronized int retryDeletes(File resourcePacksDir, java.util.Set<String> inUse) throws IOException {
        load();
        int removed = 0;
        boolean changed = false;
        for (int i = manifest.pendingDeletes.size() - 1; i >= 0; i--) {
            String name = manifest.pendingDeletes.get(i);
            if (inUse != null && containsIgnoreCase(inUse, name)) continue;
            if (isManagedLocked(name)) {
                // Installed again under the same name since it was queued: it is the player's pack now.
                manifest.pendingDeletes.remove(i);
                changed = true;
                continue;
            }
            File f = new File(resourcePacksDir, name);
            if (!f.exists() || f.delete()) {
                manifest.pendingDeletes.remove(i);
                removed++;
                changed = true;
            }
        }
        if (changed) save();
        return removed;
    }

    private boolean isManagedLocked(String fileName) {
        for (Entry e : manifest.packs) {
            if (e.file.equalsIgnoreCase(fileName)) return true;
        }
        return false;
    }

    private static boolean containsIgnoreCase(java.util.Set<String> names, String name) {
        for (String n : names) {
            if (n.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** Drops entries whose files no longer exist (the player deleted them by hand). */
    public synchronized int prune(File resourcePacksDir) throws IOException {
        load();
        int removed = 0;
        for (int i = manifest.packs.size() - 1; i >= 0; i--) {
            if (!new File(resourcePacksDir, manifest.packs.get(i).file).exists()) {
                manifest.packs.remove(i);
                removed++;
            }
        }
        if (removed > 0) save();
        return removed;
    }

    private void save() throws IOException {
        version++;
        Io.writeAtomic(file, Json.GSON.toJson(manifest).getBytes(Json.UTF8));
    }
}
