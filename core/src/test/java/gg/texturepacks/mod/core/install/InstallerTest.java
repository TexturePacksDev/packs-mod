package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.util.Hashing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstallerTest {
    private File gameDir;
    private File resourcePacks;
    private Library library;

    @BeforeEach
    void setUp() throws Exception {
        gameDir = Files.createTempDirectory("installer").toFile();
        resourcePacks = new File(gameDir, "resourcepacks");
        library = new Library(new File(gameDir, "packs/library.json"));
    }

    static byte[] packZip(String mcmeta) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        if (mcmeta != null) {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write(mcmeta.getBytes("UTF-8"));
            zip.closeEntry();
        }
        zip.putNextEntry(new ZipEntry("assets/minecraft/textures/item/diamond_sword.png"));
        zip.write(new byte[2048]);
        zip.closeEntry();
        zip.close();
        return bytes.toByteArray();
    }

    private Installer installer(FakeHttp fake) {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        api.setTokenProvider(new ApiClient.TokenProvider() {
            @Override
            public String token() {
                return "tok";
            }

            @Override
            public void onUnauthorized(String token) {
            }
        });
        return new Installer(api, http, library, resourcePacks, null, MainThread.DIRECT, Clock.SYSTEM);
    }

    private static String ready(byte[] zip, String sha, String fileName) {
        return "{\"state\":\"ready\",\"url\":\"https://r2.example.com/f.zip?sig=x\",\"fileName\":\"" + fileName + "\",\"size\":"
                + zip.length + ",\"sha256\":\"" + sha + "\",\"fmt\":97,\"kind\":\"converted\"}";
    }

    @Test
    void waitsForTheServerThenDownloadsVerifiesAndRecords() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}");
        final String sha = Hashing.sha256Hex(zip);
        final AtomicInteger installCalls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.contains("/install")) {
                if (installCalls.incrementAndGet() == 1) {
                    return FakeHttp.json(200, "{\"state\":\"processing\",\"position\":2,\"etaSeconds\":4,\"retryAfterMs\":10}");
                }
                return FakeHttp.json(200, ready(zip, sha.toUpperCase(), "Flxme 50k.zip"));
            }
            return FakeHttp.bytes(200, zip, "application/zip");
        });
        final List<Installer.Phase> phases = new ArrayList<Installer.Phase>();
        Installer.Job job = installer(fake).installNow("flxme-50k", "Flxme 50k", 97, null, 123L, j -> {
            if (phases.isEmpty() || phases.get(phases.size() - 1) != j.phase()) phases.add(j.phase());
        });

        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertEquals(2, installCalls.get());
        assertEquals(Installer.Phase.REQUESTING, phases.get(0));
        assertEquals(Installer.Phase.WAITING_SERVER, phases.get(1));
        assertTrue(phases.contains(Installer.Phase.DOWNLOADING));
        assertTrue(phases.contains(Installer.Phase.VERIFYING));
        File installed = new File(resourcePacks, "Flxme 50k.zip");
        assertTrue(installed.isFile());
        assertArrayEquals(zip, Files.readAllBytes(installed.toPath()));
        assertEquals(1f, job.progress());

        Library.Entry entry = library.bySlug("flxme-50k");
        assertNotNull(entry);
        assertEquals("Flxme 50k.zip", entry.file);
        assertEquals(sha, entry.sha256);
        assertEquals(97, entry.fmt);
        assertEquals("converted", entry.kind);
        assertEquals(123L, entry.updated);
        assertTrue(library.isManaged("flxme 50k.zip"));
        assertNoPartFiles();

        // The requests carried the token and long-polled immediately on the first call;
        // the download did not carry the token.
        assertEquals("Bearer tok", fake.requests.get(0).header("Authorization"));
        assertTrue(new String(fake.requests.get(0).body, "UTF-8").contains("\"wait\":20"));
        assertTrue(new String(fake.requests.get(1).body, "UTF-8").contains("\"wait\":20"));
        assertEquals(null, fake.last().header("Authorization"));
        assertEquals(2, job.timings().installCalls);
        assertEquals(zip.length, job.timings().downloadBytes);
    }

    @Test
    void firstInstallCallLongPollsImmediatelyWithoutExtraRoundTrip() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}");
        final String sha = Hashing.sha256Hex(zip);
        final AtomicInteger installCalls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.contains("/install")) {
                installCalls.incrementAndGet();
                String body = new String(r.body, "UTF-8");
                // Only returns ready when the client long-polls (wait > 0).
                if (body.contains("\"wait\":20")) {
                    return FakeHttp.json(200, ready(zip, sha, "Fast.zip"));
                }
                return FakeHttp.json(200, "{\"state\":\"processing\",\"position\":1,\"etaSeconds\":1,\"retryAfterMs\":1000}");
            }
            return FakeHttp.bytes(200, zip, "application/zip");
        });
        long t0 = System.nanoTime();
        Installer.Job job = installer(fake).installNow("fast", "Fast", 97, null, 1L, null);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertEquals(1, installCalls.get(), "single long-poll request, no wait=0 probe");
        assertEquals(1, job.timings().installCalls);
        assertTrue(elapsedMs < 500, "no 1000ms retryAfterMs sleep before long poll, took " + elapsedMs + "ms");
    }

    @Test
    void pendingAfterLongHoldRepollsWithoutExtraSleep() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}");
        final String sha = Hashing.sha256Hex(zip);
        final AtomicInteger installCalls = new AtomicInteger();
        final long[] callStart = new long[2];
        final long[] callEnd = new long[2];
        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.contains("/install")) {
                int idx = installCalls.getAndIncrement();
                if (idx < 2) callStart[idx] = System.nanoTime();
                if (idx == 0) {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    callEnd[0] = System.nanoTime();
                    return FakeHttp.json(200, "{\"state\":\"processing\",\"position\":1,\"etaSeconds\":1,\"retryAfterMs\":250}");
                }
                callEnd[1] = System.nanoTime();
                return FakeHttp.json(200, ready(zip, sha, "Slow.zip"));
            }
            return FakeHttp.bytes(200, zip, "application/zip");
        });
        Installer.Job job = installer(fake).installNow("slow", "Slow", 97, null, 1L, null);
        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertEquals(2, installCalls.get());
        long gapMs = (callStart[1] - callEnd[0]) / 1_000_000L;
        assertTrue(gapMs < 150, "re-polled immediately after a real hold (gap was " + gapMs + " ms)");
    }

    @Test
    void inlineSeeThroughRunsInSingleVerifyPassAndDetectsXray() throws Exception {
        // Opaque RGB stone texture (no alpha channel) -> clean pack
        java.awt.image.BufferedImage rgbImg = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream rgbPng = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(rgbImg, "png", rgbPng);
        assertTrue(SeeThrough.isOpaquePngHeader(rgbPng.toByteArray()), "opaque RGB PNG uses header fast path");

        // Transparent RGBA stone texture -> flagged x-ray pack
        java.awt.image.BufferedImage argbImg = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream argbPng = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(argbImg, "png", argbPng);
        assertFalse(SeeThrough.isOpaquePngHeader(argbPng.toByteArray()), "RGBA PNG must be decoded by ImageIO");

        // Indexed PNG with tRNS chunk (transparent palette index 0) -> must NOT skip ImageIO and MUST flag
        byte[] r = new byte[]{(byte) 0x55, (byte) 0x88};
        byte[] g = new byte[]{(byte) 0x55, (byte) 0x88};
        byte[] b = new byte[]{(byte) 0x55, (byte) 0x88};
        byte[] a = new byte[]{0, (byte) 0xFF};
        java.awt.image.IndexColorModel cm = new java.awt.image.IndexColorModel(8, 2, r, g, b, a);
        java.awt.image.BufferedImage idxTrans = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_BYTE_INDEXED, cm);
        ByteArrayOutputStream idxTransPng = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(idxTrans, "png", idxTransPng);
        assertFalse(SeeThrough.isOpaquePngHeader(idxTransPng.toByteArray()), "indexed PNG with tRNS must not use opaque fast path");
        assertTrue(SeeThrough.seeThrough(idxTransPng.toByteArray()), "transparent indexed PNG is detected as see-through");

        // Indexed PNG without transparency -> opaque fast path
        java.awt.image.IndexColorModel opaqueCm = new java.awt.image.IndexColorModel(8, 2, r, g, b);
        java.awt.image.BufferedImage idxOpaque = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_BYTE_INDEXED, opaqueCm);
        ByteArrayOutputStream idxOpaquePng = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(idxOpaque, "png", idxOpaquePng);
        assertTrue(SeeThrough.isOpaquePngHeader(idxOpaquePng.toByteArray()), "opaque indexed PNG without tRNS uses fast path");
        assertFalse(SeeThrough.seeThrough(idxOpaquePng.toByteArray()));

        // Clean pack installed with inline see-through configured
        byte[] cleanZip = packZipWithStone(rgbPng.toByteArray());
        String cleanSha = Hashing.sha256Hex(cleanZip);
        FakeHttp fakeClean = new FakeHttp(r2 -> r2.url.contains("/install")
                ? FakeHttp.json(200, ready(cleanZip, cleanSha, "Clean.zip"))
                : FakeHttp.bytes(200, cleanZip, "application/zip"));
        Installer cleanInst = installer(fakeClean);
        cleanInst.configureSeeThrough(true, false);
        Installer.Job cleanJob = cleanInst.installNow("clean", "Clean", 97, null, 1L, null);
        assertEquals(Installer.Phase.DONE, cleanJob.phase(), String.valueOf(cleanJob.failure()));
        assertNotNull(cleanJob.seeThrough());
        assertFalse(cleanJob.seeThrough().flagged());

        // X-ray pack installed with inline see-through configured
        byte[] xrayZip = packZipWithStone(argbPng.toByteArray());
        String xraySha = Hashing.sha256Hex(xrayZip);
        FakeHttp fakeXray = new FakeHttp(r2 -> r2.url.contains("/install")
                ? FakeHttp.json(200, ready(xrayZip, xraySha, "Xray.zip"))
                : FakeHttp.bytes(200, xrayZip, "application/zip"));
        Installer xrayInst = installer(fakeXray);
        xrayInst.configureSeeThrough(true, false);
        Installer.Job xrayJob = xrayInst.installNow("xray", "Xray", 97, null, 1L, null);
        assertEquals(Installer.Phase.DONE, xrayJob.phase(), String.valueOf(xrayJob.failure()));
        assertNotNull(xrayJob.seeThrough());
        assertTrue(xrayJob.seeThrough().flagged());
        assertEquals(Collections.singletonList("stone"), xrayJob.seeThrough().seeThrough);
    }

    private static byte[] packZipWithStone(byte[] stonePng) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        zip.putNextEntry(new ZipEntry("pack.mcmeta"));
        zip.write("{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}".getBytes("UTF-8"));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("assets/minecraft/textures/block/stone.png"));
        zip.write(stonePng);
        zip.closeEntry();
        zip.close();
        return bytes.toByteArray();
    }

    @Test
    void anOlderConversionCountsAsInstalledForTheFormatAskedFor() throws Exception {
        // A new game version the server has no conversion for yet: it answers fmt 97 for 104.
        final byte[] zip = packZip("{\"pack\":{\"min_format\":[97,0],\"max_format\":[2147483647,0]}}");
        final String sha = Hashing.sha256Hex(zip);
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(zip, sha, "Pack.zip"))
                : FakeHttp.bytes(200, zip, "application/zip"));
        Installer.Job job = installer(fake).installNow("pack", "Pack", 104, null, 1L, j -> {
        });

        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertEquals(104, library.bySlug("pack").fmt);
    }

    @Test
    void secondInstallGetsAUniqueNameAndNeverOverwrites() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97}}");
        final String sha = Hashing.sha256Hex(zip);
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(zip, sha, "Pack.zip"))
                : FakeHttp.bytes(200, zip, "application/zip"));
        assertTrue(resourcePacks.mkdirs());
        File playersOwn = new File(resourcePacks, "Pack.zip");
        Files.write(playersOwn.toPath(), new byte[]{9, 9, 9});

        Installer.Job job = installer(fake).installNow("pack", "Pack", 97, null, 0, null);
        assertEquals(Installer.Phase.DONE, job.phase());
        assertEquals("Pack (2).zip", job.result().file);
        assertArrayEquals(new byte[]{9, 9, 9}, Files.readAllBytes(playersOwn.toPath()), "the player's file is untouched");
        assertFalse(library.isManaged("Pack.zip"));
    }

    @Test
    void checksumMismatchFailsAndLeavesNothingBehind() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97}}");
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(zip, "00" + Hashing.sha256Hex(zip).substring(2), "P.zip"))
                : FakeHttp.bytes(200, zip, "application/zip"));
        Installer.Job job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals(Installer.Phase.FAILED, job.phase());
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertNoPackFiles();
        assertEquals(0, library.entries().size());
    }

    @Test
    void notAZipOrNoPackMetaIsRejected() throws Exception {
        final byte[] html = "<html>not a zip</html>".getBytes("UTF-8");
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(html, Hashing.sha256Hex(html), "P.zip"))
                : FakeHttp.bytes(200, html, "application/zip"));
        Installer.Job job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertNoPackFiles();

        final byte[] noMeta = packZip(null);
        fake.setHandler(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(noMeta, Hashing.sha256Hex(noMeta), "P.zip"))
                : FakeHttp.bytes(200, noMeta, "application/zip"));
        job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertTrue(job.failure().message.contains("pack.mcmeta"));
        assertNoPackFiles();
    }

    @Test
    void moreBytesThanAnnouncedAbortTheDownload() throws Exception {
        final byte[] zip = packZip("{\"pack\":{\"pack_format\":97}}");
        final byte[] bigger = new byte[zip.length + 10];
        System.arraycopy(zip, 0, bigger, 0, zip.length);
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready(zip, Hashing.sha256Hex(zip), "P.zip"))
                : FakeHttp.bytes(200, bigger, "application/zip"));
        Installer.Job job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertNoPackFiles();
    }

    @Test
    void dailyCapAndServerFailuresSurfaceTheirCodes() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(429,
                "{\"error\":\"daily-packs\",\"limit\":50,\"memberLimit\":250,\"member\":false,\"resetsAt\":\"2026-11-08T00:00:00Z\",\"retryAfterSeconds\":3600}"));
        Installer.Job job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals(Installer.Phase.FAILED, job.phase());
        assertEquals("daily-packs", job.failure().code);
        assertEquals(250, job.failure().api.intField("memberLimit", 0));
        assertEquals(1, fake.calls.get(), "a cap is not retried");

        fake.setHandler(r -> FakeHttp.json(200, "{\"state\":\"failed\",\"error\":\"convert-failed\",\"message\":\"Broken pack\"}"));
        job = installer(fake).installNow("p", "P", 97, null, 0, null);
        assertEquals("convert-failed", job.failure().code);
        assertEquals("Broken pack", job.failure().message);
    }

    @Test
    void cancelStopsWhileWaiting() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(200, "{\"state\":\"queued\",\"position\":5,\"retryAfterMs\":5000}"));
        final Installer.Job[] holder = new Installer.Job[1];
        Installer.Job job = installer(fake).installNow("p", "P", 97, null, 0, j -> {
            if (j.queuePosition() != null) j.cancel();
            holder[0] = j;
        });
        assertEquals(Installer.Phase.CANCELLED, job.phase());
        assertEquals(1, fake.calls.get());
    }

    @Test
    void zipChecksGuardPathsAndSizes() {
        assertTrue(ZipCheck.safeName("assets/minecraft/textures/a.png"));
        assertTrue(ZipCheck.safeName("assets/b..c/a.png"));
        assertFalse(ZipCheck.safeName(""));
        assertFalse(ZipCheck.safeName(".."));
        assertFalse(ZipCheck.safeName("a/.."));
        assertFalse(ZipCheck.safeName("../evil.txt"));
        assertFalse(ZipCheck.safeName("assets/../../evil.txt"));
        assertFalse(ZipCheck.safeName("/etc/passwd"));
        assertFalse(ZipCheck.safeName("\\etc\\passwd"));
        assertFalse(ZipCheck.safeName("C:/Windows/x"));
        assertFalse(ZipCheck.safeName("a\\..\\b"));
        assertFalse(ZipCheck.safeName("assets/\0bad.png"));
    }

    private void assertNoPartFiles() {
        String[] names = resourcePacks.list();
        if (names == null) return;
        for (String n : names) assertFalse(n.endsWith(".part"), "leftover " + n);
    }

    private void assertNoPackFiles() {
        String[] names = resourcePacks.list();
        assertTrue(names == null || names.length == 0, "resourcepacks should be empty");
    }

    @Test
    void reservedNamesAreDistinctUnderConcurrencyAndNeverReplaceFiles() throws Exception {
        File dir = Files.createTempDirectory("packs-reserve").toFile();
        File player = new File(dir, "Flxme 50k.zip");
        Files.write(player.toPath(), new byte[]{1, 2, 3});
        final List<File> got = Collections.synchronizedList(new ArrayList<File>());
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < 8; i++) {
            Thread t = new Thread(() -> {
                try {
                    got.add(FileNames.reserve(dir, "Flxme 50k.zip"));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            threads.add(t);
            t.start();
        }
        for (Thread t : threads) t.join(5_000);
        assertEquals(8, got.size());
        assertEquals(8, new java.util.HashSet<File>(got).size(), "every install got its own name");
        assertFalse(got.contains(player));
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(player.toPath()), "the player's file is untouched");
        for (File f : got) assertEquals(0, f.length(), "placeholders are empty until the download moves in");
    }
}
