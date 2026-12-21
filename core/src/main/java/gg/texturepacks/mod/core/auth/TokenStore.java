package gg.texturepacks.mod.core.auth;

import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Mod tokens per Minecraft account (keyed by the account's UUID). A token is a Packs session
 * credential; it is never shown in the UI and never logged.
 * <p>
 * The file lives outside the game instance, per OS user: {@code <user home>/.texturepacks/mod/auth.json}
 * ({@link #forInstance}), so launcher modpack exports and shared instance folders never carry it.
 * One file serves every instance of that user, so several games may write it: every change reads
 * the file again first, and a read notices when another game changed it. An {@code auth.json}
 * left in the instance folder by an older Packs ({@code <gameDir>/packs/auth.json}) is merged in
 * and deleted on first use. When the user folder cannot be written, the instance file is used.
 */
public class TokenStore {
    /** Public fields for Gson. */
    public static final class Saved {
        public String token;
        /** Epoch millis. */
        public long expiresAt;
        /**
         * The last /me answer for this account, so the Account tab paints the real limits and
         * toggles at once on the next start instead of defaults that then jump (refreshed later).
         */
        public gg.texturepacks.mod.core.api.dto.AuthDtos.Me me;

        public Saved() {
        }

        public Saved(String token, long expiresAt) {
            this.token = token;
            this.expiresAt = expiresAt;
        }
    }

    private static final class FileShape {
        Map<String, Saved> accounts = new HashMap<String, Saved>();
    }

    /** Overrides the per-user file (tests, or a player who keeps it elsewhere). */
    public static final String FILE_PROPERTY = "packs.authFile";

    private final File file;
    /** An instance-folder auth.json of an older Packs, merged in once and then deleted. */
    private File legacy;
    private FileShape data;
    /** Size and date of the file when it was last read or written (another game may change it). */
    private long stamp = Long.MIN_VALUE;

    public TokenStore(File file) {
        this.file = file;
    }

    /** For tests: a store that never touches disk. */
    public static TokenStore inMemory() {
        return new TokenStore(null);
    }

    /**
     * The store for a game instance: the per-user file, with the instance's old {@code auth.json}
     * migrated into it; the instance file itself when the user folder cannot be written.
     */
    public static TokenStore forInstance(File instanceFile) {
        File user = userFile();
        if (user != null) {
            File dir = user.getAbsoluteFile().getParentFile();
            if (dir != null && (dir.isDirectory() || dir.mkdirs()) && dir.canWrite()) {
                restrictDir(dir);
                TokenStore store = new TokenStore(user);
                store.legacy = instanceFile;
                return store;
            }
            Log.warn("cannot write the user folder for the sign-in, keeping it in the game folder");
        }
        return new TokenStore(instanceFile);
    }

    /** {@code <user home>/.texturepacks/mod/auth.json}, or the {@code packs.authFile} override; null without a home. */
    public static File userFile() {
        String override = System.getProperty(FILE_PROPERTY);
        if (override != null && !override.trim().isEmpty()) return new File(override.trim());
        String home = System.getProperty("user.home");
        if (home == null || home.trim().isEmpty()) return null;
        return new File(new File(new File(home, ".texturepacks"), "mod"), "auth.json");
    }

    /** Where the tokens are kept (diagnostics, tests). */
    public File file() {
        return file;
    }

    public synchronized Saved get(String uuid) {
        refresh();
        return data.accounts.get(uuid);
    }

    public synchronized void put(String uuid, Saved saved) {
        refresh();
        data.accounts.put(uuid, saved);
        save();
    }

    /** Remembers the latest /me of an account that has a saved token. */
    public synchronized void putMe(String uuid, gg.texturepacks.mod.core.api.dto.AuthDtos.Me me) {
        refresh();
        Saved saved = data.accounts.get(uuid);
        if (saved == null || me == null) return;
        saved.me = me;
        save();
    }

    public synchronized void clear(String uuid) {
        refresh();
        if (data.accounts.remove(uuid) != null) save();
    }

    /** Reads the file again when another game wrote it since (one file serves every instance). */
    private void refresh() {
        if (data != null && file != null && stampOf(file) != stamp) data = null;
        load();
    }

    private void load() {
        if (data != null) return;
        data = new FileShape();
        if (file == null) return;
        read(file, data, false);
        stamp = stampOf(file);
        migrate();
    }

    /** Merges an older Packs' instance auth.json into the per-user file, then deletes it. */
    private void migrate() {
        File old = legacy;
        if (old == null || !old.isFile()) return;
        FileShape before = new FileShape();
        if (!read(old, before, true)) return;
        for (Map.Entry<String, Saved> e : before.accounts.entrySet()) {
            Saved mine = data.accounts.get(e.getKey());
            Saved theirs = e.getValue();
            if (theirs == null || theirs.token == null) continue;
            if (mine == null || mine.token == null || theirs.expiresAt > mine.expiresAt) data.accounts.put(e.getKey(), theirs);
        }
        if (save() && !old.delete()) old.deleteOnExit();
        legacy = null;
        Log.info("moved the Packs sign-in out of the game folder");
    }

    private static boolean read(File from, FileShape into, boolean quiet) {
        try {
            String text = Io.readTextOrNull(from, 256 * 1024);
            if (text != null) {
                FileShape read = Json.parse(text, FileShape.class);
                if (read != null && read.accounts != null) into.accounts.putAll(read.accounts);
            }
            return true;
        } catch (Exception e) {
            if (!quiet) Log.warn("auth.json unreadable, signing in again");
            return false;
        }
    }

    private boolean save() {
        if (file == null) return true;
        try {
            Io.writeAtomic(file, Json.GSON.toJson(data).getBytes(Json.UTF8));
            restrict(file);
            stamp = stampOf(file);
            return true;
        } catch (IOException e) {
            Log.warn("could not save auth.json: " + e);
            return false;
        }
    }

    private static long stampOf(File f) {
        return f.isFile() ? f.lastModified() * 31 + f.length() : -1;
    }

    private static void restrict(File f) {
        // Best effort: owner-only on POSIX systems. On Windows these calls toggle the read-only attribute.
        if (File.separatorChar != '/') return;
        f.setReadable(false, false);
        f.setReadable(true, true);
        f.setWritable(false, false);
        f.setWritable(true, true);
    }

    private static void restrictDir(File dir) {
        // POSIX only: on Windows these calls toggle the read-only attribute, and the profile is private anyway.
        if (File.separatorChar != '/') return;
        dir.setReadable(false, false);
        dir.setReadable(true, true);
        dir.setExecutable(false, false);
        dir.setExecutable(true, true);
        dir.setWritable(false, false);
        dir.setWritable(true, true);
    }
}
