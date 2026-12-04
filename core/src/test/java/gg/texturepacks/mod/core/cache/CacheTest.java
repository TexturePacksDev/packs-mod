package gg.texturepacks.mod.core.cache;

import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.testutil.ManualClock;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheTest {
    @Test
    void lruEvictsLeastRecentlyUsedByCount() {
        LruCache<String, Integer> cache = new LruCache<String, Integer>(3, Long.MAX_VALUE, null);
        final List<String> evicted = new ArrayList<String>();
        cache.setEvictionListener((k, v) -> evicted.add(k));
        cache.put("a", 1);
        cache.put("b", 2);
        cache.put("c", 3);
        assertEquals(Integer.valueOf(1), cache.get("a")); // a is now most recent
        cache.put("d", 4);
        assertEquals(Arrays.asList("b"), evicted);
        assertNull(cache.get("b"));
        assertEquals(Arrays.asList("c", "a", "d"), cache.keys());
    }

    @Test
    void lruEvictsByWeight() {
        LruCache<String, byte[]> cache = new LruCache<String, byte[]>(100, 10, v -> v.length);
        cache.put("a", new byte[4]);
        cache.put("b", new byte[4]);
        cache.put("c", new byte[4]); // 12 > 10: a goes
        assertFalse(cache.containsKey("a"));
        assertEquals(8, cache.weight());
        cache.put("b", new byte[1]); // replacing updates the weight
        assertEquals(5, cache.weight());
        cache.trimToCount(1);
        assertEquals(1, cache.size());
        assertTrue(cache.containsKey("b"));
    }

    @Test
    void diskCacheRoundTripAndLruTrim() throws Exception {
        File dir = Files.createTempDirectory("diskcache").toFile();
        DiskCache cache = new DiskCache(dir, 1000);
        cache.put("one", new byte[400]);
        cache.put("two", new byte[400]);
        File one = cache.fileFor("one");
        File two = cache.fileFor("two");
        one.setLastModified(System.currentTimeMillis() - 60_000);
        two.setLastModified(System.currentTimeMillis() - 30_000);
        // Reading "one" refreshes it, so "two" becomes the least recently used.
        DiskCache reopened = new DiskCache(dir, 1000);
        assertNotNull(reopened.get("one"));
        reopened.put("three", new byte[400]); // 1200 > 1000: trim to 900
        assertNotNull(reopened.get("one"));
        assertNull(reopened.get("two"));
        assertNotNull(reopened.get("three"));
        assertTrue(reopened.sizeBytes() <= 1000);
    }

    @Test
    void diskCacheWritesAtomicallyAndCleansTempFiles() throws Exception {
        File dir = Files.createTempDirectory("diskcache").toFile();
        DiskCache cache = new DiskCache(dir, 1_000_000);
        cache.put("k", "hello".getBytes("UTF-8"));
        File f = cache.fileFor("k");
        File leftover = new File(f.getParentFile(), f.getName() + ".tmp123");
        assertTrue(leftover.createNewFile());
        DiskCache reopened = new DiskCache(dir, 1_000_000);
        assertEquals(5, reopened.sizeBytes());
        assertFalse(leftover.exists(), "crash leftovers are removed when the index is built");
        assertArrayEquals("hello".getBytes("UTF-8"), reopened.get("k"));
        reopened.remove("k");
        assertNull(reopened.get("k"));
        assertEquals(0, reopened.sizeBytes());
    }

    @Test
    void etagStoreSurvivesRestart() throws Exception {
        File dir = Files.createTempDirectory("etags").toFile();
        ManualClock clock = new ManualClock();
        DiskEtagStore store = new DiskEtagStore(new DiskCache(dir, 1_000_000), clock);
        store.put("https://x/home", "\"v1\"", "{}".getBytes("UTF-8"), "application/json");
        long first = store.get("https://x/home").storedAt;
        clock.advance(5000);
        store.touch("https://x/home");

        DiskEtagStore reopened = new DiskEtagStore(new DiskCache(dir, 1_000_000), clock);
        EtagStore.Entry e = reopened.get("https://x/home");
        assertNotNull(e);
        assertEquals("\"v1\"", e.etag);
        assertEquals("application/json", e.contentType);
        assertEquals(first + 5000, e.storedAt);
        assertNull(DiskEtagStore.decode(new byte[]{1, 2, 3}));
    }

    @Test
    void etagTouchRewritesOnlyTheStamp() throws Exception {
        File dir = Files.createTempDirectory("etag-touch").toFile();
        ManualClock clock = new ManualClock();
        DiskCache disk = new DiskCache(dir, 1 << 20);
        DiskEtagStore store = new DiskEtagStore(disk, clock);
        store.put("u", "\"e1\"", "{\"a\":1}".getBytes("UTF-8"), "application/json");
        long before = store.get("u").storedAt;
        clock.advance(5_000);
        store.touch("u");
        assertEquals(before + 5_000, store.get("u").storedAt);
        DiskEtagStore reopened = new DiskEtagStore(new DiskCache(dir, 1 << 20), clock);
        EtagStore.Entry e = reopened.get("u");
        assertEquals(before + 5_000, e.storedAt, "the stamp on disk moved");
        assertEquals("{\"a\":1}", new String(e.body, "UTF-8"));
        assertEquals("\"e1\"", e.etag);
    }

    @Test
    void diskCacheSkipsRecentTouchAndPresizesReads() throws Exception {
        File dir = Files.createTempDirectory("diskcache-touch").toFile();
        DiskCache cache = new DiskCache(dir, 1_000_000);
        byte[] payload = new byte[65_537];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 31 + 7);
        cache.put("big", payload);
        cache.put("empty", new byte[0]);

        File f = cache.fileFor("big");
        long fiveMinAgo = (System.currentTimeMillis() - 5 * 60_000L) / 1000L * 1000L;
        assertTrue(f.setLastModified(fiveMinAgo));
        long recorded = f.lastModified();

        assertArrayEquals(payload, cache.get("big"));
        assertArrayEquals(new byte[0], cache.get("empty"));
        assertEquals(recorded, f.lastModified(), "recent file should not trigger setLastModified syscall");

        long hourAgo = (System.currentTimeMillis() - 60 * 60_000L) / 1000L * 1000L;
        assertTrue(f.setLastModified(hourAgo));
        long stale = f.lastModified();
        assertArrayEquals(payload, cache.get("big"));
        assertTrue(f.lastModified() > stale, "stale file (>30 min) should refresh lastModified on disk");
    }
}
