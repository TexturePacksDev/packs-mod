package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Which packs ship sounds. A resource reload on 1.8.9 and 1.7.10 shuts the sound system down and
 * starts it again, a large part of the freeze. When none of the packs before or after a change
 * ships a sound or a {@code sounds.json}, that restart would rebuild exactly what is loaded, so the
 * legacy appliers leave it out (Forge through {@link gg.texturepacks.mod.core.util.Listeners},
 * Ornithe through a mixin). Reads file lists only.
 */
public final class SoundPacks {
    private SoundPacks() {
    }

    /** True when no pack of {@code packs} (zips or folders) ships sounds. A pack that cannot be read counts as one that does. */
    public static boolean none(Iterable<File> packs) {
        for (File pack : packs) {
            if (ships(pack)) return false;
        }
        return true;
    }

    /** True when the pack has an {@code assets/<namespace>/sounds.json} or a file under {@code sounds/}, or cannot be read. */
    static boolean ships(File pack) {
        if (pack.isDirectory()) {
            File assets = new File(pack, "assets");
            File[] namespaces = assets.listFiles();
            if (namespaces == null) return assets.exists();
            for (File ns : namespaces) {
                if (new File(ns, "sounds.json").exists() || new File(ns, "sounds").exists()) return true;
            }
            return false;
        }
        if (!pack.isFile()) return true;
        ZipFile zip = null;
        try {
            zip = new ZipFile(pack);
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int seen = 0;
            while (entries.hasMoreElements()) {
                if (seen++ >= ZipCheck.MAX_ENTRIES) return true;
                if (isSound(entries.nextElement().getName())) return true;
            }
            return false;
        } catch (IOException e) {
            Log.debug("sound check could not read a pack: " + Log.safe(String.valueOf(e.getMessage())));
            return true;
        } catch (RuntimeException e) {
            Log.debug("sound check could not read a pack: " + e);
            return true;
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (IOException ignored) {
                    // read-only
                }
            }
        }
    }

    private static boolean isSound(String name) {
        if (!name.regionMatches(true, 0, "assets/", 0, 7)) return false;
        int slash = name.indexOf('/', 7);
        if (slash < 0) return false;
        int at = slash + 1;
        if (name.regionMatches(true, at, "sounds/", 0, 7)) return true;
        return name.length() - at == 11 && name.regionMatches(true, at, "sounds.json", 0, 11);
    }
}
