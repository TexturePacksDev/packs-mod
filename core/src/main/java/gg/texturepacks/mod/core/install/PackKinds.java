package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Which packs are overlays (they sit on top of another pack) and which are full packs (they replace
 * one). Applying a full pack takes the other full packs out; see {@link PackStack#apply}.
 * <p>
 * The rule looks at the vanilla block and item textures a pack ships, the two things every real
 * pack changes. A full pack has at least {@link #SOME} of each, or at least {@link #MANY} of one.
 * Everything else (skies, GUI or crosshair changes, a few weapons, wool, ore outlines, X-ray) is an
 * overlay. The catalog tag "overlay" also marks an overlay, unless the content shows a full pack:
 * some creators tag complete PvP packs with it.
 * <p>
 * Reading lists file names only (the zip's central directory), off the game thread.
 */
public final class PackKinds {
    public enum Kind {
        /** Replaces the other full packs. */
        FULL,
        /** Goes on top; stays on when a full pack is applied. */
        OVERLAY,
        /** Could not be read: left where it is, and takes nothing out. */
        UNKNOWN
    }

    /** A full pack has this many block textures and this many item textures. */
    static final int SOME = 16;
    /** Or this many of one of them (a complete block or item set). */
    static final int MANY = 150;
    private static final int MAX_ENTRIES = 200_000;
    private static final String TEXTURES = "assets/minecraft/textures/";

    /** The selected file packs right now, as pack ids (read on the game thread). */
    public interface Ids {
        List<String> get();
    }

    /** Gets the answers on the game thread. */
    public interface Then {
        void run(Map<String, Kind> kinds);
    }

    private int pending;

    /** True while an apply waits for its answers (game thread). */
    public boolean busy() {
        return pending > 0;
    }

    /**
     * Finds out what {@code ids} are on the IO thread, then hands the answers to {@code then} on the
     * game thread. Packs selected meanwhile (a second click) are looked at too before it runs, and
     * calls finish in the order they were made. Call on the game thread.
     */
    public void when(PacksCore core, Ids ids, Then then) {
        pending++;
        ask(core, ids, new HashMap<String, Kind>(), then);
    }

    private void ask(final PacksCore core, final Ids ids, final Map<String, Kind> known, final Then then) {
        final List<String> missing = new ArrayList<String>();
        for (String id : ids.get()) {
            if (PackStack.fileName(id) != null && !known.containsKey(id)) missing.add(id);
        }
        core.executors().io(new Runnable() {
            @Override
            public void run() {
                final Map<String, Kind> found = new HashMap<String, Kind>();
                try {
                    for (String id : missing) {
                        String name = PackStack.fileName(id);
                        found.put(id, of(new File(core.game().resourcePacksDir(), name), taggedOverlay(core.library().byFile(name))));
                    }
                } catch (RuntimeException e) {
                    Log.debug("pack check failed: " + e);
                }
                core.mainThread().execute(new Runnable() {
                    @Override
                    public void run() {
                        for (String id : missing) {
                            Kind kind = found.get(id);
                            known.put(id, kind == null ? Kind.UNKNOWN : kind);
                        }
                        for (String id : ids.get()) {
                            if (PackStack.fileName(id) != null && !known.containsKey(id)) {
                                ask(core, ids, known, then);
                                return;
                            }
                        }
                        pending--;
                        then.run(known);
                    }
                });
            }
        });
    }

    /** True when the catalog card kept with an install carries the tag "overlay" or "overlays". */
    static boolean taggedOverlay(Library.Entry entry) {
        if (entry == null || entry.card == null) return false;
        for (String tag : entry.card.tagsOrEmpty()) {
            String t = tag.trim().toLowerCase(Locale.ROOT);
            if (t.equals("overlay") || t.equals("overlays")) return true;
        }
        return false;
    }

    /** What the zip or folder is. Touches disk: worker threads only. */
    public static Kind of(File pack, boolean taggedOverlay) {
        Set<String> blocks = new HashSet<String>();
        Set<String> items = new HashSet<String>();
        boolean read = false;
        try {
            if (pack.isDirectory()) read = readFolder(pack, blocks, items);
            else if (pack.isFile()) read = readZip(pack, blocks, items);
        } catch (IOException e) {
            Log.debug("pack check could not read a pack: " + Log.safe(String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            Log.debug("pack check could not read a pack: " + e);
        }
        if (!read) return taggedOverlay ? Kind.OVERLAY : Kind.UNKNOWN;
        boolean full = (blocks.size() >= SOME && items.size() >= SOME) || blocks.size() >= MANY || items.size() >= MANY;
        return full ? Kind.FULL : Kind.OVERLAY;
    }

    private static boolean readZip(File file, Set<String> blocks, Set<String> items) throws IOException {
        ZipFile zip = new ZipFile(file);
        try {
            if (zip.getEntry("pack.mcmeta") == null) return false;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            for (int n = 0; entries.hasMoreElements() && n < MAX_ENTRIES; n++) {
                count(entries.nextElement().getName(), blocks, items);
            }
            return true;
        } finally {
            zip.close();
        }
    }

    /** The pack's own assets and those of its overlay folders (one level down). */
    private static boolean readFolder(File dir, Set<String> blocks, Set<String> items) {
        if (!new File(dir, "pack.mcmeta").isFile()) return false;
        List<File> roots = new ArrayList<File>(Collections.singletonList(dir));
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && !child.getName().equals("assets")) roots.add(child);
            }
        }
        for (File root : roots) {
            for (String kind : new String[]{"block", "blocks", "item", "items"}) {
                walk(new File(root, TEXTURES + kind), TEXTURES + kind + "/", blocks, items, 0);
            }
        }
        return true;
    }

    private static void walk(File dir, String path, Set<String> blocks, Set<String> items, int depth) {
        File[] files = depth > 8 ? null : dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (blocks.size() >= MANY || items.size() >= MANY) return;
            if (f.isDirectory()) walk(f, path + f.getName() + "/", blocks, items, depth + 1);
            else count(path + f.getName(), blocks, items);
        }
    }

    /** Adds {@code name} to its set when it is a vanilla block or item texture. */
    private static void count(String name, Set<String> blocks, Set<String> items) {
        int at = name.indexOf(TEXTURES);
        if (at < 0 || !name.regionMatches(true, name.length() - 4, ".png", 0, 4)) return;
        String path = name.substring(at + TEXTURES.length());
        if (path.startsWith("block/") || path.startsWith("blocks/")) blocks.add(path);
        else if (path.startsWith("item/") || path.startsWith("items/")) items.add(path);
    }
}
