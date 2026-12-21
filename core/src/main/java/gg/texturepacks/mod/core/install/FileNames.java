package gg.texturepacks.mod.core.install;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Safe, unique file names for packs. Windows keeps open zips locked, so the mod never overwrites
 * an existing file: a new version gets a new name and the old file is removed after the reload.
 */
public final class FileNames {
    private static final int MAX_BASE = 80;
    private static final String[] RESERVED = {
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9"};

    private FileNames() {
    }

    /** A name safe on Windows, macOS and Linux, ending in {@code .zip}. */
    public static String sanitize(String wanted, String fallback) {
        String base = wanted == null ? "" : wanted.trim();
        if (base.toLowerCase(Locale.ROOT).endsWith(".zip")) base = base.substring(0, base.length() - 4);
        StringBuilder sb = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c == '§') {
                // Strip Minecraft formatting codes (§b, §f, §8, §r, §x, etc.) instead of turning § into _.
                if (i + 1 < base.length() && "0123456789abcdefklmnorxABCDEFKLMNORX".indexOf(base.charAt(i + 1)) >= 0) {
                    i++;
                }
                continue;
            }
            if (c < 0x20 || c == 0x7f || "<>:\"/\\|?*".indexOf(c) >= 0) {
                sb.append('_');
            } else if (c == ' ') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String clean = sb.toString().trim();
        // No leading dots (hidden files) and no trailing dots or spaces (Windows strips them).
        while (clean.startsWith(".")) clean = clean.substring(1);
        while (clean.endsWith(".") || clean.endsWith(" ")) clean = clean.substring(0, clean.length() - 1);
        if (clean.length() > MAX_BASE) {
            int end = MAX_BASE;
            if (Character.isHighSurrogate(clean.charAt(end - 1))) end--;
            clean = clean.substring(0, end);
            while (clean.endsWith(".") || clean.endsWith(" ")) clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.isEmpty()) clean = fallback == null || fallback.isEmpty() ? "pack" : sanitize(fallback, "pack").replaceAll("\\.zip$", "");
        String lower = clean.toLowerCase(Locale.ROOT);
        for (String r : RESERVED) {
            if (lower.equals(r) || lower.startsWith(r + ".")) {
                clean = "_" + clean;
                break;
            }
        }
        return clean + ".zip";
    }

    /** {@code name}, or {@code name (2).zip}, {@code name (3).zip}, ... whichever does not exist in {@code dir}. */
    public static File unique(File dir, String name) {
        File candidate = new File(dir, name);
        if (!exists(candidate)) return candidate;
        String base = name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
        for (int i = 2; i < 10_000; i++) {
            candidate = new File(dir, base + " (" + i + ").zip");
            if (!exists(candidate)) return candidate;
        }
        return new File(dir, base + " " + System.nanoTime() + ".zip");
    }

    /**
     * Reserves a free name in {@code dir} by creating an empty file there (atomic create-new), so
     * nobody else (another install thread, the player, another program) can take it before the
     * download is moved over it. The caller replaces the empty placeholder with its own file and
     * deletes it on failure. One JVM-wide lock keeps the name search and the create together.
     */
    public static File reserve(File dir, String name) throws IOException {
        synchronized (FileNames.class) {
            String base = name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
            for (int i = 1; i < 10_000; i++) {
                File candidate = new File(dir, i == 1 ? base + ".zip" : base + " (" + i + ").zip");
                if (exists(candidate)) continue;
                try {
                    Files.createFile(candidate.toPath());
                    return candidate;
                } catch (FileAlreadyExistsException taken) {
                    // someone created it between the check and the create: try the next name
                }
            }
            File last = new File(dir, base + " " + System.nanoTime() + ".zip");
            Files.createFile(last.toPath());
            return last;
        }
    }

    /** A bare file name (no path separators, no {@code ..}): safe to resolve inside resourcepacks/. */
    public static boolean isPlainName(String name) {
        if (name == null || name.isEmpty() || name.length() > 255) return false;
        if (name.equals(".") || name.equals("..")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c < 0x20) return false;
        }
        return true;
    }

    private static boolean exists(File f) {
        // Also treat a case-insensitive match as taken (Windows, default macOS).
        if (f.exists()) return true;
        File dir = f.getParentFile();
        String[] names = dir == null ? null : dir.list();
        if (names == null) return false;
        for (String n : names) {
            if (n.equalsIgnoreCase(f.getName())) return true;
        }
        return false;
    }
}
