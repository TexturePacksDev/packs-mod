package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.util.Hashing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 (review item 13): downloads survive a bad connection. A dropped stream resumes with
 * {@code Range} from the byte it stopped at (hash state kept), a Get that gives up leaves the bytes
 * for the next Get of the same file (also with a new Installer, as after a restart), an expired
 * presigned link is replaced by a fresh install answer, and a server that ignores the range sends
 * the whole file again.
 */
class ResumeTest {
    private static final Pattern RANGE = Pattern.compile("bytes=(\\d+)-");

    private File gameDir;
    private File resourcePacks;
    private Library library;
    private byte[] zip;
    private String sha;

    @BeforeEach
    void setUp() throws Exception {
        gameDir = Files.createTempDirectory("resume").toFile();
        resourcePacks = new File(gameDir, "resourcepacks");
        library = new Library(new File(gameDir, "packs/library.json"));
        // Big enough for several reads of the 64 KB buffer.
        zip = bigPack();
        sha = Hashing.sha256Hex(zip);
    }

    private static byte[] bigPack() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(bytes);
        out.setLevel(0);
        out.putNextEntry(new java.util.zip.ZipEntry("pack.mcmeta"));
        out.write("{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}".getBytes("UTF-8"));
        out.closeEntry();
        out.putNextEntry(new java.util.zip.ZipEntry("assets/minecraft/textures/block/stone.png"));
        byte[] noise = new byte[400_000];
        new java.util.Random(7).nextBytes(noise);
        out.write(noise);
        out.closeEntry();
        out.close();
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
        Installer installer = new Installer(api, http, library, resourcePacks, null, MainThread.DIRECT, Clock.SYSTEM);
        installer.retryBaseMs = 1;
        return installer;
    }

    private String ready(String url) {
        return "{\"state\":\"ready\",\"url\":\"" + url + "\",\"fileName\":\"Big.zip\",\"size\":" + zip.length
                + ",\"sha256\":\"" + sha + "\",\"fmt\":97,\"kind\":\"base\"}";
    }

    /** Serves the file (honouring Range); breaks the stream after {@code dropAfter} bytes while {@code drops} is positive. */
    private final class Server implements FakeHttp.Handler {
        final AtomicInteger installs = new AtomicInteger();
        final List<String> ranges = Collections.synchronizedList(new ArrayList<String>());
        final List<String> urls = Collections.synchronizedList(new ArrayList<String>());
        volatile int drops;
        volatile long dropAfter = 100_000;
        /** Bytes a resumed (Range) answer sends before breaking; -1: as many as {@link #dropAfter}. */
        volatile long resumeDropAfter = -1;
        volatile boolean ignoreRange;
        /** Download URLs answered 403 (an expired presigned link). */
        final List<String> expired = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public HttpResponse handle(HttpRequest r) throws IOException {
            if (r.url.contains("/install")) {
                int n = installs.incrementAndGet();
                return FakeHttp.json(200, ready("https://r2.example.com/big.zip?sig=" + n));
            }
            urls.add(r.url);
            if (expired.contains(r.url)) return FakeHttp.json(403, "<Error><Code>AccessDenied</Code><Message>Request has expired</Message></Error>");
            String range = r.header("Range");
            ranges.add(range == null ? "full" : range);
            long from = 0;
            Matcher m = range == null ? null : RANGE.matcher(range);
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Content-Type", "application/zip");
            int status = 200;
            if (m != null && m.matches() && !ignoreRange) {
                from = Long.parseLong(m.group(1));
                status = 206;
                h.put("Content-Range", "bytes " + from + "-" + (zip.length - 1) + "/" + zip.length);
            }
            h.put("Content-Length", String.valueOf(zip.length - from));
            InputStream body = new ByteArrayInputStream(zip, (int) from, (int) (zip.length - from));
            if (drops > 0) {
                drops--;
                body = new Breaking(body, from > 0 && resumeDropAfter >= 0 ? resumeDropAfter : dropAfter);
            }
            return new HttpResponse(status, h, null, body, r.url, false);
        }
    }

    /** A connection that resets after a number of bytes. */
    private static final class Breaking extends java.io.FilterInputStream {
        private long left;

        Breaking(InputStream in, long after) {
            super(in);
            left = after;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) throw new SocketException("Connection reset");
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    @Test
    void aDroppedConnectionResumesWithRangeAndKeepsTheHash() throws Exception {
        Server server = new Server();
        server.drops = 2;
        FakeHttp fake = new FakeHttp(server);
        Installer installer = installer(fake);
        Installer.Job job = installer.installNow("big", "Big", 97, null, 0, null);

        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertArrayEquals(zip, Files.readAllBytes(new File(resourcePacks, "Big.zip").toPath()));
        assertEquals(sha, job.result().sha256);
        assertEquals(3, installer.downloadRequests.get(), "two breaks, two resumes");
        assertEquals("full", server.ranges.get(0));
        assertEquals("bytes=100000-", server.ranges.get(1));
        assertEquals("bytes=200000-", server.ranges.get(2));
        assertEquals(1, server.installs.get(), "the same link is used while it works");
        assertNoParts();
    }

    @Test
    void aGetThatGivesUpKeepsTheBytesForTheNextGetEvenAfterARestart() throws Exception {
        Server server = new Server();
        // Every attempt of the first Get breaks; after the first 100 000 bytes nothing new arrives.
        server.drops = 100;
        server.dropAfter = 100_000;
        server.resumeDropAfter = 0;
        FakeHttp fake = new FakeHttp(server);
        Installer.Job first = installer(fake).installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Phase.FAILED, first.phase());
        assertEquals("offline", first.failure().code, "a connection problem, Retry offered");
        InstallDtos.Install answer = new InstallDtos.Install();
        answer.sha256 = sha;
        answer.size = zip.length;
        File part = new File(resourcePacks, Installer.partName(answer));
        assertTrue(part.isFile(), "the bytes stay for the next Get");
        long kept = part.length();
        assertTrue(kept >= 100_000, "kept " + kept);

        // The next Get (a new Installer, like after a restart: the hash is read from the file again).
        server.drops = 0;
        server.ranges.clear();
        Installer.Job second = installer(fake).installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Phase.DONE, second.phase(), String.valueOf(second.failure()));
        assertEquals("bytes=" + kept + "-", server.ranges.get(0), "resumed, not started over");
        assertArrayEquals(zip, Files.readAllBytes(new File(resourcePacks, "Big.zip").toPath()));
        assertEquals(2, server.installs.get(), "each Get asks for its link (the server charges the cap once per file per day)");
        assertNoParts();
    }

    @Test
    void anExpiredLinkIsReplacedByAFreshInstallAnswer() throws Exception {
        Server server = new Server();
        server.drops = 1;
        server.expired.add("https://r2.example.com/big.zip?sig=1");
        // The first link works for the first attempt only: expire it once the stream broke.
        FakeHttp fake = new FakeHttp(new FakeHttp.Handler() {
            boolean first = true;

            @Override
            public HttpResponse handle(HttpRequest r) throws IOException {
                if (!r.url.contains("/install") && first) {
                    first = false;
                    server.expired.remove(r.url);
                    HttpResponse response = server.handle(r);
                    server.expired.add(r.url);
                    return response;
                }
                return server.handle(r);
            }
        });
        Installer installer = installer(fake);
        Installer.Job job = installer.installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertEquals(2, server.installs.get(), "one fresh link");
        assertTrue(server.urls.contains("https://r2.example.com/big.zip?sig=2"), server.urls.toString());
        assertEquals("bytes=100000-", server.ranges.get(server.ranges.size() - 1), "the fresh link resumes where the old one stopped");
        assertArrayEquals(zip, Files.readAllBytes(new File(resourcePacks, "Big.zip").toPath()));
        assertNoParts();
    }

    @Test
    void aServerThatIgnoresTheRangeSendsTheWholeFileAgain() throws Exception {
        Server server = new Server();
        server.drops = 1;
        server.ignoreRange = true;
        Installer.Job job = installer(new FakeHttp(server)).installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        assertArrayEquals(zip, Files.readAllBytes(new File(resourcePacks, "Big.zip").toPath()));
        assertEquals(sha, job.result().sha256);
    }

    @Test
    void damagedBytesAreNeverKeptAndOldPartsAreCleanedUp() throws Exception {
        assertTrue(resourcePacks.mkdirs());
        File stale = new File(resourcePacks, ".packs-0123456789abcdef-1000.zip.part");
        Files.write(stale.toPath(), new byte[1000]);
        assertTrue(stale.setLastModified(System.currentTimeMillis() - Installer.PART_MAX_AGE_MS - 60_000));
        File fresh = new File(resourcePacks, ".packs-fedcba9876543210-1000.zip.part");
        Files.write(fresh.toPath(), new byte[10]);

        // A wrong hash: the bytes are bad, nothing is kept.
        Server server = new Server();
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install")
                ? FakeHttp.json(200, ready("https://r2.example.com/x.zip").replace(sha, "00" + sha.substring(2)))
                : server.handle(r));
        Installer.Job job = installer(fake).installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertFalse(stale.exists(), "a part nobody resumed for three days is deleted");
        assertTrue(fresh.exists(), "a recent part of another file stays");
        String[] left = resourcePacks.list();
        for (String n : left) assertFalse(n.contains(sha.substring(2, 16)) || n.startsWith(".packs-00"), "bad bytes kept: " + n);
    }

    @Test
    void aShortCompleteAnswerIsASizeMismatchNotARetryLoop() throws Exception {
        final byte[] shorter = java.util.Arrays.copyOf(zip, zip.length - 10);
        FakeHttp fake = new FakeHttp(r -> r.url.contains("/install") ? FakeHttp.json(200, ready("https://r2.example.com/s.zip"))
                : FakeHttp.bytes(200, shorter, "application/zip"));
        Installer installer = installer(fake);
        Installer.Job job = installer.installNow("big", "Big", 97, null, 0, null);
        assertEquals(Installer.Failure.VERIFY, job.failure().code);
        assertEquals(1, installer.downloadRequests.get());
        assertNoParts();
        assertNull(library.bySlug("big"));
    }

    private void assertNoParts() {
        String[] names = resourcePacks.list();
        if (names == null) return;
        for (String n : names) assertFalse(n.endsWith(".part"), "leftover " + n);
    }
}
