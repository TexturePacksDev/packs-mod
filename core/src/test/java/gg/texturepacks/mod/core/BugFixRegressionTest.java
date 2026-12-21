package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.install.FileNames;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.install.ZipCheck;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.presence.PresenceService;
import gg.texturepacks.mod.core.state.JsonFile;
import gg.texturepacks.mod.core.state.Recents;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BugFixRegressionTest {
    private static final String API = "https://api.texturepacks.gg/mod/v1";
    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String ME = "{\"user\":{\"username\":\"flxme\",\"displayName\":\"Flxme\",\"badges\":[]},"
            + "\"minecraft\":{\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\",\"name\":\"Notch\"},"
            + "\"membership\":{\"active\":false},\"limits\":{\"packs\":{\"used\":0,\"limit\":50}},\"presence\":{\"visible\":true,\"sharePack\":true}}";

    private static GameInfo gameInfo(final File dir) {
        return new GameInfo() {
            @Override
            public String modVersion() {
                return "0.1.0";
            }

            @Override
            public String mcVersion() {
                return "26.3";
            }

            @Override
            public int packFormat() {
                return 97;
            }

            @Override
            public String loader() {
                return "fabric";
            }

            @Override
            public String loaderVersion() {
                return "0.20.1";
            }

            @Override
            public File gameDir() {
                return dir;
            }
        };
    }

    private static MinecraftSession onlineSession() {
        return new MinecraftSession() {
            @Override
            public UUID profileId() {
                return PLAYER;
            }

            @Override
            public String name() {
                return "Notch";
            }

            @Override
            public boolean isOnlineAccount() {
                return true;
            }

            @Override
            public void joinServer(String serverId) {
            }
        };
    }

    private static byte[] packZip(String marker) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("pack.mcmeta"));
        zip.write(("{\"pack\":{\"pack_format\":97,\"description\":\"" + marker + "\"}}").getBytes(Json.UTF8));
        zip.closeEntry();
        zip.close();
        return out.toByteArray();
    }

    @Test
    void presenceDoesNotRequeueOrRescheduleAfterWorldLeave() throws Exception {
        final ManualClock clock = new ManualClock();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final FakeHttp fake = new FakeHttp(r -> {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FakeHttp.withHeader(FakeHttp.json(429, "{\"error\":\"rate-limited\",\"retryAfterSeconds\":10}"), "Retry-After", "10");
        });
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install");
        ExecutorService bg = Executors.newSingleThreadExecutor();
        try {
            PresenceService presence = new PresenceService(api, clock, bg, MainThread.DIRECT, clock, new PresenceService.Preferences() {
                @Override
                public boolean showIconsOnOthers() {
                    return true;
                }

                @Override
                public boolean sharePack() {
                    return true;
                }

                @Override
                public boolean signedIn() {
                    return true;
                }
            });
            presence.setConfig(ModConfig.defaults());
            presence.onWorldJoin();
            UUID other = UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001");
            presence.get(other);
            clock.advance(300);
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            presence.onWorldLeave();
            release.countDown();
            bg.shutdown();
            assertTrue(bg.awaitTermination(5, TimeUnit.SECONDS));

            clock.advance(60_000);
            assertEquals(1, fake.calls.get(), "must not retry or schedule flush after leaving world");
        } finally {
            release.countDown();
            bg.shutdownNow();
        }
    }

    @Test
    void authSignOutPreventsInFlightVerifyAndMeFromResurrectingSignedIn() throws Exception {
        final ManualClock clock = new ManualClock();
        final CountDownLatch verifyEntered = new CountDownLatch(1);
        final CountDownLatch verifyRelease = new CountDownLatch(1);
        final CountDownLatch meEntered = new CountDownLatch(1);
        final CountDownLatch meRelease = new CountDownLatch(1);

        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.contains("/auth/challenge")) {
                return FakeHttp.json(200, "{\"challengeId\":\"chal_0001\",\"serverId\":\"s\",\"expiresIn\":30}");
            }
            if (r.url.contains("/auth/verify")) {
                verifyEntered.countDown();
                try {
                    verifyRelease.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return FakeHttp.json(200, "{\"state\":\"signed-in\",\"token\":\"jwt-stale\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":" + ME + "}");
            }
            if (r.url.endsWith("/me")) {
                meEntered.countDown();
                try {
                    meRelease.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return FakeHttp.json(200, ME);
            }
            return FakeHttp.json(200, "{}");
        });

        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        TokenStore store = TokenStore.inMemory();
        ExecutorService bg = Executors.newCachedThreadPool();
        try {
            AuthService auth = new AuthService(api, onlineSession(), gameInfo(new File(".")), "install-1", store, bg, MainThread.DIRECT, clock);
            api.setTokenProvider(auth);

            CompletableFuture<AuthService.State> signIn = auth.signIn();
            assertTrue(verifyEntered.await(5, TimeUnit.SECONDS));
            auth.signOut().get(5, TimeUnit.SECONDS);
            verifyRelease.countDown();
            signIn.get(5, TimeUnit.SECONDS);

            assertEquals(AuthService.Phase.SIGNED_OUT, auth.state().phase);
            assertNull(auth.token());
            assertNull(store.get(PLAYER.toString()));

            // Also verify in-flight /me after sign-out does not resurrect SIGNED_IN or write me into store.
            store.put(PLAYER.toString(), new TokenStore.Saved("jwt-valid", clock.now() + 10 * 3600_000L));
            auth.restore().get(5, TimeUnit.SECONDS);
            assertTrue(meEntered.await(5, TimeUnit.SECONDS));
            auth.signOut().get(5, TimeUnit.SECONDS);
            meRelease.countDown();
            bg.shutdown();
            assertTrue(bg.awaitTermination(5, TimeUnit.SECONDS));

            assertEquals(AuthService.Phase.SIGNED_OUT, auth.state().phase);
            assertNull(auth.token());
            assertNull(store.get(PLAYER.toString()));
        } finally {
            verifyRelease.countDown();
            meRelease.countDown();
            bg.shutdownNow();
        }
    }

    @Test
    void diskCacheTrimSkipsReplacedEntryAndKeepsTotalBytesConsistent() throws Exception {
        File dir = Files.createTempDirectory("diskcache-trim").toFile();
        final DiskCache cache = new DiskCache(dir, 500);
        cache.put("a", new byte[200]);
        cache.put("b", new byte[200]);
        cache.put("c", new byte[100]); // total = 500, at cap

        final File fileA = cache.fileFor("a");
        final Field indexField = DiskCache.class.getDeclaredField("index");
        indexField.setAccessible(true);
        final Field totalField = DiskCache.class.getDeclaredField("totalBytes");
        totalField.setAccessible(true);
        final Field maxField = DiskCache.class.getDeclaredField("maxBytes");
        maxField.setAccessible(true);

        @SuppressWarnings("unchecked")
        final Map<String, long[]> realIndex = (Map<String, long[]>) indexField.get(cache);
        final long[] oldMetaA = realIndex.get(fileA.getName());
        assertNotNull(oldMetaA);
        // Simulate a concurrent put() overwriting "a" between trim()'s snapshot and eviction check.
        final Map<String, long[]> hookIndex = new HashMap<String, long[]>(realIndex) {
            private static final long serialVersionUID = 1L;
            private boolean swapped;

            @Override
            public java.util.Set<Map.Entry<String, long[]>> entrySet() {
                java.util.Set<Map.Entry<String, long[]>> snapshot = new java.util.LinkedHashSet<Map.Entry<String, long[]>>();
                for (Map.Entry<String, long[]> e : super.entrySet()) {
                    snapshot.add(new java.util.AbstractMap.SimpleEntry<String, long[]>(e.getKey(), e.getValue()));
                }
                if (!swapped) {
                    swapped = true;
                    // Replace "a" with a newer, larger entry (300 bytes) after snapshot is captured.
                    super.put(fileA.getName(), new long[]{300L, oldMetaA[1] + 10_000L});
                    try {
                        Files.write(fileA.toPath(), new byte[300]);
                        totalField.setLong(cache, totalField.getLong(cache) - oldMetaA[0] + 300L);
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                }
                return snapshot;
            }
        };
        // Make "a" look oldest in the snapshot so trim() tries to evict the stale "a" entry first.
        oldMetaA[1] = 1L;
        indexField.set(cache, hookIndex);
        maxField.setLong(cache, 400L); // target = 360

        cache.trim();

        // The freshly overwritten "a" must survive and totalBytes must match remaining files on disk.
        assertTrue(fileA.isFile(), "trim must not delete a concurrently overwritten entry");
        assertEquals(300L, fileA.length());
        long onDisk = 0;
        File[] buckets = dir.listFiles();
        if (buckets != null) {
            for (File bucket : buckets) {
                File[] files = bucket.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.getName().length() == 40) onDisk += f.length();
                    }
                }
            }
        }
        assertEquals(onDisk, cache.sizeBytes(), "totalBytes must stay consistent with files on disk");
    }

    @Test
    void zipCheckGuardsOverflowAndInvalidSizes() throws Exception {
        Method addEntrySize = ZipCheck.class.getDeclaredMethod("addEntrySize", long.class, long.class);
        addEntrySize.setAccessible(true);

        assertEquals(100L, ((Long) addEntrySize.invoke(null, 100L, -1L)).longValue(), "unknown size -1 allowed");
        assertEquals(ZipCheck.MAX_UNCOMPRESSED,
                ((Long) addEntrySize.invoke(null, ZipCheck.MAX_UNCOMPRESSED - 10L, 10L)).longValue());

        InvocationTargetException overflow = assertThrows(InvocationTargetException.class,
                () -> addEntrySize.invoke(null, 10L, Long.MAX_VALUE));
        assertTrue(overflow.getCause() instanceof ZipCheck.Rejected);

        InvocationTargetException overCap = assertThrows(InvocationTargetException.class,
                () -> addEntrySize.invoke(null, ZipCheck.MAX_UNCOMPRESSED - 10L, 11L));
        assertTrue(overCap.getCause() instanceof ZipCheck.Rejected);

        InvocationTargetException neg = assertThrows(InvocationTargetException.class,
                () -> addEntrySize.invoke(null, 0L, -2L));
        assertTrue(neg.getCause() instanceof ZipCheck.Rejected);
    }

    @Test
    void libraryScanPersistsHashesOfflineAndChunksOver100() throws Exception {
        File game = Files.createTempDirectory("scan-regress").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        Files.write(new File(packs, "offline.zip").toPath(), packZip("offline"));
        File knownFile = new File(game, "packs/hashes.json");

        FakeHttp noCalls = new FakeHttp(r -> {
            throw new AssertionError("no HTTP expected offline");
        });
        HttpPipeline offlineHttp = new HttpPipeline(noCalls, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, new ManualClock());
        ApiClient offlineApi = new ApiClient(ApiClient.DEFAULT_BASE, offlineHttp, EtagStore.NONE, "install-1");
        LibraryScan offlineScan = new LibraryScan(packs, new Library(new File(game, "packs/library.json")), offlineApi, knownFile);
        List<LibraryScan.Item> offlineItems = offlineScan.scan(false, 1_000L);
        assertEquals(1, offlineItems.size());
        assertNotNull(offlineItems.get(0).sha256);
        assertTrue(knownFile.isFile(), "offline scan must persist computed SHA-256 to hashes.json");
        String persisted = Io.readTextOrNull(knownFile, 1024 * 1024);
        assertTrue(persisted.contains(offlineItems.get(0).sha256));

        // Now verify chunking > 100 managed slugs and > 100 unknown hashes.
        File bigGame = Files.createTempDirectory("scan-chunk").toFile();
        File bigPacks = new File(bigGame, "resourcepacks");
        bigPacks.mkdirs();
        Library bigLib = new Library(new File(bigGame, "packs/library.json"));
        for (int i = 0; i < 105; i++) {
            String name = "managed-" + i + ".zip";
            Files.write(new File(bigPacks, name).toPath(), packZip("m" + i));
            Library.Entry e = new Library.Entry();
            e.slug = "pack-" + i;
            e.title = "Pack " + i;
            e.file = name;
            e.fmt = 97;
            bigLib.add(e);
            Files.write(new File(bigPacks, "unknown-" + i + ".zip").toPath(), packZip("u" + i));
        }
        final List<Integer> batchSizes = new ArrayList<Integer>();
        final List<Integer> identifySizes = new ArrayList<Integer>();
        FakeHttp chunkFake = new FakeHttp(r -> {
            if (r.url.endsWith("/packs/batch")) {
                int count = Json.parseObjectOrNull(new String(r.body, Json.UTF8)).getAsJsonArray("slugs").size();
                batchSizes.add(count);
                return FakeHttp.json(200, "{\"items\":[]}");
            }
            if (r.url.endsWith("/packs/identify")) {
                int count = Json.parseObjectOrNull(new String(r.body, Json.UTF8)).getAsJsonArray("sha256").size();
                identifySizes.add(count);
                return FakeHttp.json(200, "{\"matches\":{}}");
            }
            return FakeHttp.json(404, "{}");
        });
        HttpPipeline chunkHttp = new HttpPipeline(chunkFake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, new ManualClock());
        ApiClient chunkApi = new ApiClient(ApiClient.DEFAULT_BASE, chunkHttp, EtagStore.NONE, "install-1");
        new LibraryScan(bigPacks, bigLib, chunkApi, new File(bigGame, "packs/hashes.json")).scan(true, 1_000L);

        assertEquals(2, batchSizes.size());
        assertEquals(100, batchSizes.get(0).intValue());
        assertEquals(5, batchSizes.get(1).intValue());
        assertEquals(2, identifySizes.size());
        assertEquals(100, identifySizes.get(0).intValue());
        assertEquals(5, identifySizes.get(1).intValue());
    }

    @Test
    void fileNamesStripsTrailingDotsAndAvoidsSplittingSurrogatesAfterTruncation() {
        StringBuilder dotAt80 = new StringBuilder();
        for (int i = 0; i < 79; i++) dotAt80.append('a');
        dotAt80.append(".b");
        String sanitizedDot = FileNames.sanitize(dotAt80.toString(), "fallback");
        assertTrue(sanitizedDot.endsWith(".zip"));
        String baseDot = sanitizedDot.substring(0, sanitizedDot.length() - 4);
        assertFalse(baseDot.endsWith("."), "trailing dot exposed by truncation must be stripped: " + baseDot);
        assertEquals(79, baseDot.length());

        StringBuilder emojiAt80 = new StringBuilder();
        for (int i = 0; i < 79; i++) emojiAt80.append('a');
        emojiAt80.append("\uD83D\uDE00").append("xyz");
        String sanitizedEmoji = FileNames.sanitize(emojiAt80.toString(), "fallback");
        String baseEmoji = sanitizedEmoji.substring(0, sanitizedEmoji.length() - 4);
        assertFalse(Character.isHighSurrogate(baseEmoji.charAt(baseEmoji.length() - 1)),
                "must not split UTF-16 surrogate pair");
        assertEquals(79, baseEmoji.length());
    }

    @Test
    void httpPipelineHardeningFixes() throws Exception {
        final ManualClock clock = new ManualClock();
        // 1. Invalid redirect Location -> ApiException BAD_RESPONSE
        FakeHttp badRedirect = new FakeHttp(r -> {
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Location", "http://[::invalid");
            return HttpResponse.buffered(302, h, new byte[0], r.url);
        });
        HttpPipeline p1 = new HttpPipeline(badRedirect, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiException redirectErr = assertThrows(ApiException.class, () -> p1.execute(HttpRequest.get(API + "/config").build()));
        assertEquals(ApiException.BAD_RESPONSE, redirectErr.code);

        // 2. 429 without Retry-After header falls back to retryAfterSeconds in JSON body
        FakeHttp bodyRetry = new FakeHttp(r -> FakeHttp.json(429, "{\"error\":\"rate-limited\",\"retryAfterSeconds\":17}"));
        HttpPipeline p2 = new HttpPipeline(bodyRetry, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        assertEquals(429, p2.execute(HttpRequest.get(API + "/packs?q=a").build()).status);
        ApiException paused = assertThrows(ApiException.class, () -> p2.execute(HttpRequest.get(API + "/packs?q=b").build()));
        assertTrue(paused.isRateLimited());
        assertEquals(17, paused.retryAfterSeconds);

        // 3. Trusted local scheme enforces host boundary
        FakeHttp echo = new FakeHttp(r -> FakeHttp.json(200, "{}"));
        HttpPipeline p3 = new HttpPipeline(echo, "PacksMod/test", Collections.singleton("localhost.evil.com"), EtagStore.NONE, clock);
        p3.execute(HttpRequest.get("http://localhost.evil.com/x").header("Authorization", "Bearer secret").build());
        assertNull(echo.last().header("Authorization"), "localhost.evil.com must not receive identity headers over http");

        HttpPipeline p4 = new HttpPipeline(echo, "PacksMod/test", Collections.singleton("127.0.0.1.evil.com"), EtagStore.NONE, clock);
        p4.execute(HttpRequest.get("http://127.0.0.1.evil.com/x").header("Authorization", "Bearer secret").build());
        assertNull(echo.last().header("Authorization"), "127.0.0.1.evil.com must not receive identity headers over http");

        HttpPipeline p5 = new HttpPipeline(echo, "PacksMod/test", Collections.singleton("localhost"), EtagStore.NONE, clock);
        p5.execute(HttpRequest.get("http://localhost:8080/x").header("Authorization", "Bearer secret").build());
        assertEquals("Bearer secret", echo.last().header("Authorization"));

        // 4. Single-flight key separates conditional If-None-Match from unconditional GET
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        FakeHttp condFake = new FakeHttp(r -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return r.header("If-None-Match") != null
                    ? HttpResponse.buffered(304, null, new byte[0], r.url)
                    : FakeHttp.json(200, "{\"full\":true}");
        });
        HttpPipeline p6 = new HttpPipeline(condFake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        CompletableFuture<HttpResponse> conditional = CompletableFuture.supplyAsync(() -> {
            try {
                return p6.execute(HttpRequest.get(API + "/config").header("If-None-Match", "\"v1\"").build());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        HttpResponse unconditional = p6.execute(HttpRequest.get(API + "/config").build());
        release.countDown();
        assertEquals(304, conditional.get(5, TimeUnit.SECONDS).status);
        assertEquals(200, unconditional.status);
        assertEquals(2, calls.get());

        // 5. retryAfterSeconds uses supplied clock timestamp
        SimpleDateFormat fmt = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("GMT"));
        long base = 1_700_000_000_000L;
        String date = fmt.format(new Date(base + 45_000L));
        assertEquals(45, HttpPipeline.retryAfterSeconds(date, base));
    }

    @Test
    void recentsRejectsInvalidSlugsAndIoPreservesSourceOnMoveFailure() throws Exception {
        Recents recents = new Recents(new JsonFile<Recents.Data>(null, Recents.Data.class, Runnable::run));
        recents.push("../bad");
        recents.push("");
        recents.push((String) null);
        recents.push("valid-pack");
        assertEquals(Collections.singletonList("valid-pack"), recents.list());

        // Verify moveAtomic does not delete source on failure (moving onto a non-empty directory).
        File dir = Files.createTempDirectory("io-regress").toFile();
        File src = new File(dir, "src.zip");
        Files.write(src.toPath(), "data".getBytes(Json.UTF8));
        File nonEmptyDir = new File(dir, "target");
        nonEmptyDir.mkdirs();
        Files.write(new File(nonEmptyDir, "child").toPath(), "x".getBytes(Json.UTF8));
        assertThrows(IOException.class, () -> Io.moveAtomic(src, nonEmptyDir));
        assertTrue(src.isFile(), "transient moveAtomic failure must not delete source");
    }

    @Test
    void jsonCacheExpireAllUsesSafeSentinel() {
        ManualClock clock = new ManualClock();
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(200, "{}"));
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        PacksExecutors exec = new PacksExecutors();
        try {
            JsonCache cache = new JsonCache(api, exec, MainThread.DIRECT, clock);
            cache.remember("/config", new Object(), "\"e1\"");
            cache.expireAll();
            assertEquals(Long.MIN_VALUE / 2, cache.confirmedAt("/config"));
        } finally {
            exec.shutdown();
        }
    }
}
