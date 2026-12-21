package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What is in resourcepacks/ for the Library tab: the packs the mod installed (with fresh cards
 * from {@code /packs/batch}, so updates show) and the player's own files, recognised through
 * {@code /packs/identify} by SHA-256. Worker threads only: it lists the folder, hashes zips (once
 * per file size and date, remembered in {@code packs/hashes.json}) and calls the API.
 * <p>
 * Nothing here deletes, renames or writes in resourcepacks/.
 */
public final class LibraryScan {
    /** A file is asked about again after this long when the server did not know it. */
    static final long IDENTIFY_AGAIN_MS = 24 * 3600_000L;
    private static final long MAX_HASH_BYTES = 2L * 1024 * 1024 * 1024;

    /** One file or folder in resourcepacks/. Public fields, read by the UI on the main thread. */
    public static final class Item {
        public String file;
        public boolean folder;
        public long size;
        public long modified;
        /** SHA-256 of a zip, null for folders and unreadable files. */
        public String sha256;
        /** The mod's install record, null for the player's own files. */
        public Library.Entry entry;
        /** What the server knows about it (identified or batch-fresh), or null. */
        public ModCard card;
        /** The server has a newer file than the one installed (mod installs only). */
        public boolean updateAvailable;

        public boolean managed() {
            return entry != null;
        }

        /**
         * The name to show: a recolor's own title ("Dewier 140k (Red)"), the card's title, the
         * install's title, else the file name without .zip.
         */
        public String title() {
            if (entry != null && entry.color != null && entry.title != null && !entry.title.isEmpty()) return entry.title;
            if (card != null && card.title != null && !card.title.isEmpty()) return card.title;
            if (entry != null && entry.title != null && !entry.title.isEmpty()) return entry.title;
            return file.toLowerCase(Locale.ROOT).endsWith(".zip") ? file.substring(0, file.length() - 4) : file;
        }

        public String slug() {
            if (entry != null) return entry.slug;
            return card == null ? null : card.slug;
        }

        /** A snapshot for the UI (the scan keeps filling in its own items on the worker thread). */
        Item copy() {
            Item c = new Item();
            c.file = file;
            c.folder = folder;
            c.size = size;
            c.modified = modified;
            c.sha256 = sha256;
            c.entry = entry;
            c.card = card;
            c.updateAvailable = updateAvailable;
            return c;
        }
    }

    /** Gets the quick listing (names, sizes, what is already known) before hashing and the server. */
    public interface Progress {
        void onListed(List<Item> items);
    }

    /** What we remember per file name (hashes.json). */
    static final class Known {
        long size;
        long modified;
        String sha256;
        ModCard card;
        long checkedAt;
    }

    static final class KnownFile {
        Map<String, Known> files = new LinkedHashMap<String, Known>();
    }

    private final File dir;
    private final Library library;
    private final ApiClient api;
    private final File knownFile;
    private KnownFile known;

    public LibraryScan(File resourcePacksDir, Library library, ApiClient api, File knownFile) {
        this.dir = resourcePacksDir;
        this.library = library;
        this.api = api;
        this.knownFile = knownFile;
    }

    /**
     * Lists, hashes and identifies. Mod installs come first (newest first), then the player's own
     * packs by name. {@code online} false skips the API (offline: names and sizes only).
     */
    public synchronized List<Item> scan(boolean online, long now) {
        return scan(online, now, null);
    }

    /**
     * Like {@link #scan(boolean, long)}, handing {@code progress} the plain listing first: every
     * file with its size, the mod's install record and what earlier scans learned, before any new
     * zip is hashed or the server is asked. A folder of hundreds of packs shows at once.
     */
    public synchronized List<Item> scan(boolean online, long now, Progress progress) {
        loadKnown();
        try {
            library.prune(dir);
        } catch (IOException e) {
            Log.debug("library prune failed: " + e);
        }
        List<Item> items = new ArrayList<Item>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                String name = f.getName();
                if (name.startsWith(".") || name.endsWith(".part") || name.contains(".zip.tmp")) continue;
                boolean zip = f.isFile() && name.toLowerCase(Locale.ROOT).endsWith(".zip");
                boolean folder = f.isDirectory() && new File(f, "pack.mcmeta").isFile();
                if (!zip && !folder) continue;
                if (zip && f.length() == 0) continue; // a name the installer reserved a moment ago
                Item item = new Item();
                item.file = name;
                item.folder = folder;
                item.size = zip ? f.length() : 0;
                item.modified = f.lastModified();
                item.entry = library.byFile(name);
                if (zip) item.sha256 = knownHash(item);
                items.add(item);
            }
        }
        if (progress != null) {
            List<Item> listed = new ArrayList<Item>(items.size());
            for (Item item : items) {
                Item c = item.copy();
                Known k = known.files.get(c.file);
                if (k != null && k.card != null && c.card == null) c.card = k.card;
                listed.add(c);
            }
            sort(listed);
            progress.onListed(listed);
        }
        boolean changed = false;
        for (Item item : items) {
            if (item.sha256 == null && !item.folder) {
                item.sha256 = hash(new File(dir, item.file), item);
                if (item.sha256 != null) changed = true;
            }
        }
        // Forget what we knew about files that are gone.
        changed |= known.files.keySet().retainAll(names(items));
        if (online) changed |= ask(items, now);
        for (Item item : items) {
            Known k = known.files.get(item.file);
            if (k != null && k.card != null && item.card == null) item.card = k.card;
            if (item.entry != null && item.card != null) {
                item.updateAvailable = item.card.updated > 0 && item.entry.updated > 0 && item.card.updated > item.entry.updated;
            }
        }
        if (changed) saveKnown();
        sort(items);
        return items;
    }

    private static List<String> names(List<Item> items) {
        List<String> out = new ArrayList<String>(items.size());
        for (Item i : items) out.add(i.file);
        return out;
    }

    /** Batch for the mod's installs (fresh cards), identify for the player's unknown zips. */
    private boolean ask(List<Item> items, long now) {
        boolean changed = false;
        Set<String> slugSet = new LinkedHashSet<String>();
        for (Item item : items) {
            if (item.entry != null && item.entry.slug != null) slugSet.add(item.entry.slug);
        }
        if (!slugSet.isEmpty()) {
            List<String> slugs = new ArrayList<String>(slugSet);
            Map<String, ModCard> bySlug = new HashMap<String, ModCard>();
            for (int i = 0; i < slugs.size(); i += 100) {
                List<String> chunk = slugs.subList(i, Math.min(i + 100, slugs.size()));
                try {
                    for (ModCard c : api.batch(chunk).items) bySlug.put(c.slug, c);
                } catch (ApiException e) {
                    Log.debug("library batch failed: " + e.code);
                    break;
                }
            }
            for (Item item : items) {
                if (item.entry != null) item.card = bySlug.get(item.entry.slug);
            }
        }
        Set<String> unknownSet = new LinkedHashSet<String>();
        for (Item item : items) {
            if (item.entry != null || item.sha256 == null) continue;
            Known k = known.files.get(item.file);
            if (k != null && (k.card != null || (k.checkedAt > 0 && now - k.checkedAt < IDENTIFY_AGAIN_MS))) continue;
            unknownSet.add(item.sha256);
        }
        if (!unknownSet.isEmpty()) {
            List<String> unknown = new ArrayList<String>(unknownSet);
            for (int i = 0; i < unknown.size(); i += 100) {
                List<String> chunk = unknown.subList(i, Math.min(i + 100, unknown.size()));
                Set<String> chunkSet = new HashSet<String>(chunk);
                try {
                    Map<String, ModCard> matches = api.identify(chunk).matches;
                    Map<String, ModCard> lower = new HashMap<String, ModCard>();
                    for (Map.Entry<String, ModCard> e : matches.entrySet()) lower.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
                    for (Item item : items) {
                        if (item.entry != null || item.sha256 == null || !chunkSet.contains(item.sha256)) continue;
                        Known k = known.files.get(item.file);
                        if (k == null) continue;
                        k.card = lower.get(item.sha256);
                        k.checkedAt = now;
                        changed = true;
                    }
                } catch (ApiException e) {
                    Log.debug("identify failed: " + e.code);
                    break;
                }
            }
        }
        return changed;
    }

    /**
     * The SHA-256 already known without reading the file: from an earlier scan (same size and
     * date), or from the mod's own install record (verified while downloading). Null otherwise.
     */
    private String knownHash(Item item) {
        Known k = known.files.get(item.file);
        if (k != null && k.size == item.size && k.modified == item.modified && k.sha256 != null) return k.sha256;
        Library.Entry e = item.entry;
        if (e != null && e.sha256 != null && e.size == item.size && e.sha256.matches("[0-9a-fA-F]{64}")) {
            Known fresh = new Known();
            fresh.size = item.size;
            fresh.modified = item.modified;
            fresh.sha256 = e.sha256.toLowerCase(Locale.ROOT);
            if (k != null) {
                fresh.card = k.card;
                fresh.checkedAt = k.checkedAt;
            }
            known.files.put(item.file, fresh);
            return fresh.sha256;
        }
        return null;
    }

    /** SHA-256 of a zip, reused while its size and date are the same. */
    private String hash(File f, Item item) {
        String already = knownHash(item);
        if (already != null) return already;
        if (item.size > MAX_HASH_BYTES) return null;
        try {
            String sha = Hashing.sha256Hex(f);
            Known fresh = new Known();
            fresh.size = item.size;
            fresh.modified = item.modified;
            fresh.sha256 = sha;
            known.files.put(item.file, fresh);
            return sha;
        } catch (IOException e) {
            // Locked or unreadable right now: shown without an identity, tried again next scan.
            return null;
        }
    }

    static void sort(List<Item> items) {
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.managed() != b.managed()) return a.managed() ? -1 : 1;
                if (a.managed()) return Long.compare(b.entry.installedAt, a.entry.installedAt);
                return a.title().compareToIgnoreCase(b.title());
            }
        });
    }

    private void loadKnown() {
        if (known != null) return;
        known = new KnownFile();
        if (knownFile == null) return;
        try {
            String text = Io.readTextOrNull(knownFile, 8L * 1024 * 1024);
            if (text != null) {
                KnownFile read = Json.parse(text, KnownFile.class);
                if (read != null && read.files != null) {
                    for (Map.Entry<String, Known> e : read.files.entrySet()) {
                        Known k = e.getValue();
                        if (e.getKey() == null || k == null) continue;
                        if (k.card != null && !ModCard.isValidSlug(k.card.slug)) k.card = null;
                        if (k.card != null) k.card.normalize();
                        known.files.put(e.getKey(), k);
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("hashes.json unreadable, hashing again");
        }
    }

    private void saveKnown() {
        if (knownFile == null) return;
        try {
            Io.writeAtomic(knownFile, Json.GSON.toJson(known).getBytes(Json.UTF8));
        } catch (IOException e) {
            Log.debug("could not save hashes.json: " + e);
        }
    }

    /** For tests: the identity remembered for a file, or null. */
    synchronized ModCard knownCard(String file) {
        loadKnown();
        Known k = known.files.get(file);
        return k == null ? null : k.card;
    }
}
