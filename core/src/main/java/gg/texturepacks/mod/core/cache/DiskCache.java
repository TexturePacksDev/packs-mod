package gg.texturepacks.mod.core.cache;

import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A size-capped directory of files named by the SHA-1 of their key, two-level fanout
 * ({@code ab/abcdef...}). Writes are atomic (temp file then move), so a crash never leaves a
 * half-written entry. Least recently used entries (by last-modified time, refreshed on read) are
 * evicted when the cache grows past its cap. All methods do disk IO: worker threads only.
 */
public final class DiskCache {
    private static final long MAX_ENTRY = 64L * 1024 * 1024;
    static final long TOUCH_INTERVAL_MS = 30 * 60_000L;

    private final File dir;
    private volatile long maxBytes;
    private final Object lock = new Object();
    /** name -> {size, lastUsed}; built lazily on first use. */
    private Map<String, long[]> index;
    /** Touch timestamps recorded while {@link #index} is not yet built, merged in {@link #ensureIndex}. */
    private final Map<String, Long> pendingTouches = new HashMap<String, Long>();
    private long totalBytes;

    public DiskCache(File dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = maxBytes;
    }

    public File dir() {
        return dir;
    }

    public void setMaxBytes(long maxBytes) {
        this.maxBytes = maxBytes;
        trim();
    }

    /** Returns the stored bytes or null, and marks the entry as recently used. */
    public byte[] get(String key) {
        File f = fileFor(key);
        if (!f.isFile()) return null;
        try {
            byte[] data = readFile(f);
            long now = System.currentTimeMillis();
            long lastMod = f.lastModified();
            if (lastMod <= 0 || now - lastMod >= TOUCH_INTERVAL_MS) {
                f.setLastModified(now);
            }
            synchronized (lock) {
                if (index != null) {
                    long[] meta = index.get(f.getName());
                    if (meta != null) meta[1] = now;
                } else {
                    if (pendingTouches.size() >= 4096) pendingTouches.clear();
                    pendingTouches.put(f.getName(), now);
                }
            }
            return data;
        } catch (IOException e) {
            Log.debug("cache read failed " + f.getName() + ": " + e);
            return null;
        }
    }

    private static byte[] readFile(File f) throws IOException {
        long len = f.length();
        if (len > MAX_ENTRY) throw new IOException("cache entry larger than " + MAX_ENTRY + " bytes");
        InputStream in = new FileInputStream(f);
        try {
            if (len <= 0) {
                return Io.readAll(in, MAX_ENTRY);
            }
            int expected = (int) len;
            byte[] buf = new byte[expected];
            int offset = 0;
            while (offset < expected) {
                int n = in.read(buf, offset, expected - offset);
                if (n < 0) {
                    byte[] trimmed = new byte[offset];
                    System.arraycopy(buf, 0, trimmed, 0, offset);
                    return trimmed;
                }
                offset += n;
            }
            int extra = in.read();
            if (extra < 0) return buf;
            ByteArrayOutputStream out = new ByteArrayOutputStream(expected + 4096);
            out.write(buf, 0, expected);
            out.write(extra);
            byte[] tail = Io.readAll(in, MAX_ENTRY - expected - 1);
            out.write(tail);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /**
     * Overwrites {@code data} at {@code offset} of an existing entry in place (a header field) and
     * marks it recently used. Returns false when the entry is missing or too short.
     */
    public boolean overwrite(String key, long offset, byte[] data) {
        File f = fileFor(key);
        if (!f.isFile() || f.length() < offset + data.length) return false;
        try {
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "rw");
            try {
                raf.seek(offset);
                raf.write(data);
            } finally {
                raf.close();
            }
            long now = System.currentTimeMillis();
            f.setLastModified(now);
            synchronized (lock) {
                if (index != null) {
                    long[] meta = index.get(f.getName());
                    if (meta != null) meta[1] = now;
                }
            }
            return true;
        } catch (IOException e) {
            Log.debug("cache patch failed " + f.getName() + ": " + e);
            return false;
        }
    }

    public boolean contains(String key) {
        return fileFor(key).isFile();
    }

    public void put(String key, byte[] data) {
        if (data.length > MAX_ENTRY) return;
        File f = fileFor(key);
        try {
            Io.writeAtomic(f, data);
        } catch (IOException e) {
            // On Windows a file that another thread is reading (or a scanner holds open) cannot be
            // replaced; the entry is already there then, so this is not worth a warning.
            if (f.isFile()) Log.debug("cache entry busy, kept the existing copy: " + f.getName());
            else Log.warn("cache write failed: " + e);
            return;
        }
        boolean overCap;
        synchronized (lock) {
            ensureIndex();
            long[] old = index.put(f.getName(), new long[]{data.length, System.currentTimeMillis()});
            if (old != null) totalBytes -= old[0];
            totalBytes += data.length;
            overCap = totalBytes > maxBytes;
        }
        if (overCap) trim();
    }

    public void remove(String key) {
        File f = fileFor(key);
        synchronized (lock) {
            if (index != null) {
                long[] old = index.remove(f.getName());
                if (old != null) totalBytes -= old[0];
            } else {
                pendingTouches.remove(f.getName());
            }
        }
        f.delete();
    }

    public long sizeBytes() {
        synchronized (lock) {
            ensureIndex();
            return totalBytes;
        }
    }

    /** Evicts least recently used entries until the cache is at most 90% of its cap. */
    public void trim() {
        List<Map.Entry<String, long[]>> entries;
        long target = maxBytes * 9 / 10;
        synchronized (lock) {
            ensureIndex();
            if (totalBytes <= maxBytes) return;
            entries = new ArrayList<Map.Entry<String, long[]>>(index.entrySet());
        }
        Collections.sort(entries, new Comparator<Map.Entry<String, long[]>>() {
            @Override
            public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) {
                return a.getValue()[1] < b.getValue()[1] ? -1 : (a.getValue()[1] == b.getValue()[1] ? 0 : 1);
            }
        });
        for (Map.Entry<String, long[]> e : entries) {
            synchronized (lock) {
                if (totalBytes <= target) return;
                if (index.get(e.getKey()) != e.getValue()) continue;
                index.remove(e.getKey());
                totalBytes -= e.getValue()[0];
                new File(new File(dir, e.getKey().substring(0, 2)), e.getKey()).delete();
            }
        }
    }

    public void clear() {
        synchronized (lock) {
            ensureIndex();
            for (String name : index.keySet()) {
                new File(new File(dir, name.substring(0, 2)), name).delete();
            }
            index.clear();
            pendingTouches.clear();
            totalBytes = 0;
        }
    }

    public File fileFor(String key) {
        String name = Hashing.sha1Hex(key);
        return new File(new File(dir, name.substring(0, 2)), name);
    }

    private void ensureIndex() {
        if (index != null) return;
        index = new HashMap<String, long[]>();
        totalBytes = 0;
        File[] buckets = dir.listFiles();
        if (buckets == null) return;
        for (File bucket : buckets) {
            File[] files = bucket.isDirectory() ? bucket.listFiles() : null;
            if (files == null) continue;
            for (File f : files) {
                String name = f.getName();
                if (name.length() != 40) {
                    // Leftover temp file from a crash.
                    if (name.contains(".tmp")) f.delete();
                    continue;
                }
                index.put(name, new long[]{f.length(), f.lastModified()});
                totalBytes += f.length();
            }
        }
        if (!pendingTouches.isEmpty()) {
            for (Map.Entry<String, Long> e : pendingTouches.entrySet()) {
                long[] meta = index.get(e.getKey());
                if (meta != null && e.getValue() > meta[1]) {
                    meta[1] = e.getValue();
                }
            }
            pendingTouches.clear();
        }
    }
}
