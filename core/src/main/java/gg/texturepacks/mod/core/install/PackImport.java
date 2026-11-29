package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Drag and drop: copies pack zips the player dropped on a Packs screen into resourcepacks/. A copy,
 * never a move, and never over an existing file: the name is reserved first ({@code Name (2).zip}
 * when taken), the bytes go to a temporary file next to it and replace the placeholder in one move.
 * Only real packs are taken: a zip with {@code pack.mcmeta} that passes the zip-bomb checks.
 * The files are the player's own (not Packs installs), so the Library identifies them by hash like
 * any other file in the folder. Worker threads only.
 */
public final class PackImport {
    public static final int MAX_FILES = 20;
    public static final long MAX_BYTES = 1024L * 1024 * 1024;

    /** What happened to the dropped files. */
    public static final class Result {
        /** File names created in resourcepacks/. */
        public final List<String> imported = new ArrayList<String>();
        /** Dropped files that were not packs (or could not be read). */
        public int skipped;
    }

    private PackImport() {
    }

    public static Result importZips(List<File> dropped, File resourcePacksDir) {
        Result result = new Result();
        int n = 0;
        for (File src : dropped) {
            if (n++ >= MAX_FILES) {
                result.skipped++;
                continue;
            }
            try {
                String imported = importOne(src, resourcePacksDir);
                if (imported != null) result.imported.add(imported);
                else result.skipped++;
            } catch (ZipCheck.Rejected e) {
                Log.debug("dropped file is not a pack: " + Log.safe(e.getMessage()));
                result.skipped++;
            } catch (IOException e) {
                Log.warn("import of a dropped file failed: " + Log.safe(e.getMessage()));
                result.skipped++;
            } catch (RuntimeException e) {
                Log.debug("dropped file is not a pack: " + e);
                result.skipped++;
            }
        }
        return result;
    }

    private static String importOne(File src, File dir) throws IOException {
        if (!src.isFile() || !src.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) return null;
        if (src.length() <= 0 || src.length() > MAX_BYTES) return null;
        if (!ZipCheck.hasZipMagic(src)) return null;
        ZipCheck.check(src);
        if (PackMeta.read(src) == null) return null;
        File canonicalDir = dir.getCanonicalFile();
        if (src.getCanonicalFile().getParentFile() != null && src.getCanonicalFile().getParentFile().equals(canonicalDir)) {
            return null; // already in the folder
        }
        Io.mkdirs(dir);
        File target = FileNames.reserve(dir, FileNames.sanitize(src.getName(), "pack"));
        File part = new File(dir, target.getName() + ".import.part");
        boolean ok = false;
        try {
            Files.copy(src.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Io.moveAtomic(part, target);
            ok = true;
            return target.getName();
        } finally {
            if (!ok) {
                part.delete();
                target.delete();
            }
        }
    }
}
