package gg.texturepacks.mod.core.state;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-server pack profiles ({@code <gameDir>/packs/profiles.json}): the pack stack the player chose
 * for a server, keyed by the server's address as the player typed it (normalised), plus one
 * profile for singleplayer. The address stays on this computer: it is never sent anywhere.
 */
public final class Profiles {
    /** The key of the singleplayer profile. */
    public static final String SINGLEPLAYER = "singleplayer";
    public static final int MAX = 200;

    /** One saved stack. Public fields for Gson. */
    public static class Profile {
        /** The server list name when it was saved (for the toast), or null. */
        public String name;
        /** Pack ids bottom first, as the game selects them ({@code file/<name>.zip}, built-ins). */
        public List<String> stack = new ArrayList<String>();
        public long savedAt;
    }

    /** File shape. */
    public static class Data {
        public Map<String, Profile> servers = new LinkedHashMap<String, Profile>();
    }

    private final JsonFile<Data> file;

    public Profiles(JsonFile<Data> file) {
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

    /**
     * The key of a server address: lower case, no spaces, the default port dropped, so
     * "Play.Example.net:25565" and "play.example.net" share one profile. Null for a blank address.
     */
    public static String key(String address) {
        if (address == null) return null;
        String a = address.trim().toLowerCase(java.util.Locale.ROOT);
        if (a.isEmpty()) return null;
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        if (a.endsWith(".")) a = a.substring(0, a.length() - 1);
        return a.length() > 255 ? a.substring(0, 255) : a;
    }

    public Profile get(String key) {
        if (key == null) return null;
        synchronized (file) {
            Profile p = data().servers.get(key);
            if (p == null) return null;
            Profile copy = new Profile();
            copy.name = p.name;
            copy.stack = new ArrayList<String>(p.stack == null ? Collections.<String>emptyList() : p.stack);
            copy.savedAt = p.savedAt;
            return copy;
        }
    }

    /** Saves (or replaces) the stack of a server; the write happens on the IO thread. */
    public void put(String key, String name, List<String> stack, long now) {
        if (key == null) return;
        synchronized (file) {
            Map<String, Profile> servers = data().servers;
            Profile p = new Profile();
            p.name = name;
            p.stack = new ArrayList<String>(stack);
            p.savedAt = now;
            servers.remove(key);
            servers.put(key, p);
            while (servers.size() > MAX) servers.remove(servers.keySet().iterator().next());
        }
        file.save();
    }

    public boolean remove(String key) {
        boolean removed;
        synchronized (file) {
            removed = data().servers.remove(key) != null;
        }
        if (removed) file.save();
        return removed;
    }

    public int size() {
        synchronized (file) {
            return data().servers.size();
        }
    }

    private Data data() {
        Data d = file.get();
        if (d.servers == null) d.servers = new LinkedHashMap<String, Profile>();
        return d;
    }
}
