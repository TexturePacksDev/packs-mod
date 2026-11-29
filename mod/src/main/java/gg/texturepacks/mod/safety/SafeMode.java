package gg.texturepacks.mod.safety;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Safe mode: when the last two crash reports in {@code crash-reports/} both name Packs (a stack
 * frame in {@code gg.texturepacks} or our mixin config), the game starts with the optional hooks
 * off: the name tag, tab list and pack repository mixins are not applied (decided by
 * {@code PacksMixinPlugin} before the game's classes load), and the look-at card stays hidden.
 * Packs itself (browsing, Get, Library) keeps working. Settings offers to turn the hooks back on;
 * that remembers the newest crash report, so the same two reports never trigger it again.
 * <p>
 * Plain Java only: the mixin plugin runs this before Minecraft is loaded.
 */
public final class SafeMode {
    /** Remembers the newest crash report the player already dealt with ({@code packs/safe-mode.txt}). */
    static final String CLEARED_FILE = "safe-mode.txt";
    /** The last verdict, keyed by the newest report's name ({@code packs/safe-mode-check.txt}). */
    static final String VERDICT_FILE = "safe-mode-check.txt";
    private static final int READ_LIMIT = 512 * 1024;

    private static Boolean on;
    private static String newestCrash;
    private static boolean restartNeeded;

    private SafeMode() {
    }

    /** True when the optional hooks are off this session. */
    public static synchronized boolean on() {
        if (on == null) {
            Path dir = gameDir();
            on = dir != null && detect(dir);
        }
        return on;
    }

    /** True once the player turned the hooks back on: the icons come back after a restart. */
    public static synchronized boolean restartNeeded() {
        return restartNeeded;
    }

    /**
     * Settings, "Turn Hooks Back On": remembers the newest crash report, so the next start applies
     * the hooks again. The look-at card comes back at once; name tag and tab list icons after a
     * restart (mixins cannot be added to classes that are already loaded).
     */
    public static synchronized void clear() {
        final Path dir = gameDir();
        final String newest = newestCrash;
        if (dir != null && newest != null) {
            // Written off the render thread (the Settings button calls this).
            Thread writer = new Thread(() -> write(dir.resolve("packs").resolve(CLEARED_FILE), newest), "Packs-SafeMode");
            writer.setDaemon(true);
            writer.start();
        }
        if (Boolean.TRUE.equals(on)) restartNeeded = true;
        on = false;
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.err.println("[Packs] could not save " + file.getFileName() + ": " + e);
        }
    }

    /** Tests: switch safe mode on or off for this session without crash reports. */
    public static synchronized void setForTest(boolean value) {
        on = value;
        restartNeeded = false;
    }

    /**
     * The decision for a game folder: the two newest {@code crash-*.txt} reports both name Packs,
     * and the newest is not one the player already cleared.
     */
    public static synchronized boolean detect(Path gameDir) {
        List<Path> reports = new ArrayList<Path>();
        Path crashes = gameDir.resolve("crash-reports");
        if (!Files.isDirectory(crashes)) return false;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(crashes, "crash-*.txt")) {
            for (Path p : stream) reports.add(p);
        } catch (IOException e) {
            return false;
        }
        if (reports.size() < 2) return false;
        // crash-YYYY-MM-DD_HH.MM.SS-client.txt: the name sorts by time.
        Collections.sort(reports, (a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString()));
        newestCrash = reports.get(0).getFileName().toString();
        String cleared = null;
        try {
            Path f = gameDir.resolve("packs").resolve(CLEARED_FILE);
            if (Files.isRegularFile(f)) cleared = new String(Files.readAllBytes(f), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            // unreadable: treated as never cleared
        }
        if (cleared != null && cleared.compareTo(newestCrash) >= 0) return false;
        // The reports do not change: the verdict for this newest report is read once and kept, so
        // a start does not read up to 1 MB of old crash reports every time.
        String key = newestCrash + "|" + reports.get(1).getFileName();
        Path verdictFile = gameDir.resolve("packs").resolve(VERDICT_FILE);
        try {
            if (Files.isRegularFile(verdictFile)) {
                String saved = new String(Files.readAllBytes(verdictFile), StandardCharsets.UTF_8).trim();
                if (saved.equals(key + "|yes")) return true;
                if (saved.equals(key + "|no")) return false;
            }
        } catch (IOException ignored) {
            // read it again below
        }
        boolean verdict = namesPacks(reports.get(0)) && namesPacks(reports.get(1));
        write(verdictFile, key + (verdict ? "|yes" : "|no"));
        return verdict;
    }

    /**
     * True when the report has a Packs stack frame ({@code at gg.texturepacks...}) or lists one of
     * our mixins in a frame ({@code packs.mixins.json:NameTagMixin}). Other mentions (the "Screen
     * name" line of a crash that happened while a Packs screen was open) do not count.
     */
    static boolean namesPacks(Path report) {
        try (InputStream in = Files.newInputStream(report)) {
            byte[] buf = new byte[READ_LIMIT];
            int n = 0;
            int r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            String text = new String(buf, 0, n, StandardCharsets.ISO_8859_1);
            for (String line : text.split("\n")) {
                String t = line.trim();
                if (t.startsWith("at gg.texturepacks.") || t.contains("packs.mixins.json:")) return true;
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    private static Path gameDir() {
        return gg.texturepacks.mod.platform.Loader.gameDir();
    }
}
