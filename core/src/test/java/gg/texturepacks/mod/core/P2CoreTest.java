package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Descriptions;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** P2 (pack page redesign): description cleaning, gallery image priority and lasting failures, fixture images. */
class P2CoreTest {
    private PacksExecutors executors;
    private final ManualClock clock = new ManualClock();

    @BeforeEach
    void setUp() {
        executors = new PacksExecutors();
    }

    @AfterEach
    void tearDown() {
        executors.shutdown();
    }

    // ------------------------------------------------------------------ descriptions

    @Test
    void importNotesNeverReachTheGame() {
        String text = "Imported automatically from Discord harvest.\n"
                + "Source: https://www.mediafire.com/file/abc/pack.zip\n"
                + "Message: https://discord.com/channels/1/2/3\n"
                + "Shared in the Packs Discord\n\n"
                + "A clean 16x pack for bedwars.";
        assertEquals("A clean 16x pack for bedwars.", Descriptions.clean("Some Pack", text));
        assertEquals("", Descriptions.clean("Some Pack", "Imported automatically from Discord harvest.\nSource: https://www.mediafire.com/x"));
    }

    @Test
    void titleLineHeadingsAndEmojiGo() {
        String flxme = "Flxme 50k\nA pack designed by Soyyee.\n\nUpdates\nDesigned by @soyyee.\n\nTerms of Use\nPersonal use only.";
        assertEquals("A pack designed by Soyyee.\n\nDesigned by @soyyee.\n\nPersonal use only.", Descriptions.clean("Flxme 50k", flxme));
        String spawners = "📦 In This Pack\n\nThis pack adds icons.";
        // A heading followed by a blank line is not "right above text": only the emoji goes.
        assertEquals("In This Pack\n\nThis pack adds icons.", Descriptions.clean("Spawners", spawners));
        assertEquals("This pack adds icons.", Descriptions.clean("Spawners", "📦 In This Pack\nThis pack adds icons."));
        // A title-only description stays (nothing else would be left), and creator text is untouched.
        assertEquals("Flxme 50k", Descriptions.clean("Flxme 50k", "Flxme 50k"));
        assertEquals("Updates every week!", Descriptions.clean("X", "Updates every week!"));
        assertEquals("by Yukki\n\nline", Descriptions.clean("Ketsueki", "by Yukki\n\n\n\nline\n"));
        assertEquals("first\nsecond", Descriptions.firstParagraph("first\nsecond\n\nthird"));
    }

    /** Critic, P2 round 1: live dewier-140k showed "-ausm", dewier-190k a raw release video URL. */
    @Test
    void linksSignaturesAndCreatorLinesGo() {
        java.util.List<String> dewier = java.util.Arrays.asList("dewier");
        assertEquals("Dewier's 190k subscriber pack, made by Cassepeia.", Descriptions.clean("Dewier 190k",
                "Dewier's 190k subscriber pack, made by Cassepeia.\n\nRelease video: https://youtu.be/lXoiq7jjZDI", dewier));
        assertEquals("", Descriptions.clean("Dewier 140k", "-ausm", java.util.Arrays.asList("ausm")));
        assertEquals("", Descriptions.clean("Dewier 140k", "-ausm"));
        assertEquals("", Descriptions.clean("Wheezy Priv", "deepsky", java.util.Arrays.asList("deepsky")));
        assertEquals("", Descriptions.clean("Aquatica 32x", "By SirAsia", java.util.Arrays.asList("SirAsia")));
        assertEquals("", Descriptions.clean("X", "https://www.youtube.com/watch?v=abc"));
        assertEquals("", Descriptions.clean("X", "www.example.com/pack"));
        assertEquals("", Descriptions.clean("X", "Source link: https://cdn.discordapp.com/attachments/1/2/p.zip?ex=1&"));
        assertEquals("Red sky.", Descriptions.clean("X", "Red sky.\n~ drak\nshowcase https://www.youtube.com/watch?v=x"));
        // Kept: a link inside a sentence, a long label, a list item, another person's name, the 2-argument form.
        assertEquals("Watch https://youtu.be/x for the showcase", Descriptions.clean("X", "Watch https://youtu.be/x for the showcase"));
        assertEquals("Everything about this pack is explained in this video: https://youtu.be/x",
                Descriptions.clean("X", "Everything about this pack is explained in this video: https://youtu.be/x"));
        assertEquals("- Red swords\n- Blue sky", Descriptions.clean("X", "- Red swords\n- Blue sky"));
        assertEquals("by Yukki", Descriptions.clean("Ketsueki", "by Yukki", java.util.Arrays.asList("ausm")));
        assertEquals("by Yukki", Descriptions.clean("Ketsueki", "by Yukki"));
    }

    // ------------------------------------------------------------------ image priority

    /**
     * Owner, 1.8.9: "bottom images not loading?". A picture now on screen whose fetch was queued at
     * prefetch priority (title prewarm, the next screenful) must not wait behind every other
     * image: a visible request moves it to the front of the net queue.
     */
    @Test
    void aVisibleRequestOvertakesItsOwnQueuedPrefetch() throws Exception {
        final Map<String, CountDownLatch> holds = new ConcurrentHashMap<String, CountDownLatch>();
        final List<String> order = Collections.synchronizedList(new ArrayList<String>());
        FakeHttp fake = new FakeHttp(request -> {
            order.add(request.url);
            CountDownLatch hold = holds.get(request.url);
            if (hold != null) {
                try {
                    hold.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return FakeHttp.json(404, "{\"error\":\"not-found\"}");
        });
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), null, clock);
        File cache = Files.createTempDirectory("img").toFile();
        ImageService images = new ImageService(http, new DiskCache(cache, 1 << 20), new ImageIoDecoder(), executors,
                MainThread.DIRECT, clock, 1 << 20);
        String base = "https://api.texturepacks.gg/mod/v1/img/480/published/1/";
        // Eight slow images take every net thread.
        int netThreads = 8;
        List<CountDownLatch> latches = new ArrayList<CountDownLatch>();
        for (int i = 0; i < netThreads; i++) {
            CountDownLatch l = new CountDownLatch(1);
            latches.add(l);
            holds.put(base + "busy" + i + ".jpg", l);
            images.load(base + "busy" + i + ".jpg", PacksExecutors.PRIORITY_VISIBLE, NOOP);
        }
        waitFor(() -> order.size() == netThreads);
        // The thumbnail was warmed first (prefetch priority), then a screenful of nearby images queued.
        String thumb = base + "thumb2.jpg";
        images.warm(thumb);
        for (int i = 0; i < 6; i++) images.load(base + "near" + i + ".jpg", PacksExecutors.PRIORITY_NEAR, NOOP);
        // Now the strip draws it.
        images.load(thumb, PacksExecutors.PRIORITY_VISIBLE, NOOP);
        latches.get(0).countDown();
        waitFor(() -> order.size() >= netThreads + 1);
        assertEquals(thumb, order.get(netThreads), "the visible thumbnail is fetched next, not after the nearby images");
        for (CountDownLatch l : latches) l.countDown();
        waitFor(() -> images.pendingJobs() == 0);
        int fetches = 0;
        for (String u : new ArrayList<String>(order)) if (u.equals(thumb)) fetches++;
        assertEquals(1, fetches, "the job queued twice still fetches once");
    }

    @Test
    void missingAndUndecodableImagesAreLastingFailures() throws Exception {
        FakeHttp fake = new FakeHttp(request -> {
            if (request.url.contains("broken")) return FakeHttp.bytes(200, "not a picture".getBytes(Json.UTF8), "image/jpeg");
            if (request.url.contains("down")) return FakeHttp.json(502, "{}");
            return FakeHttp.json(404, "{\"error\":\"not-found\"}");
        });
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), null, clock);
        ImageService images = new ImageService(http, new DiskCache(Files.createTempDirectory("img").toFile(), 1 << 20),
                new ImageIoDecoder(), executors, MainThread.DIRECT, clock, 1 << 20);
        String base = "https://api.texturepacks.gg/mod/v1/img/480/published/1/";
        assertTrue(ImageService.isPermanent(error(images, base + "gone.jpg")), "404");
        assertTrue(ImageService.isPermanent(error(images, base + "broken.jpg")), "not decodable");
        assertFalse(ImageService.isPermanent(error(images, base + "down.jpg")), "a 502 may pass");
        // Asked again inside the back-off: the answer keeps its kind.
        assertTrue(ImageService.isPermanent(error(images, base + "gone.jpg")), "404 remembered");
        assertFalse(ImageService.isPermanent(error(images, base + "down.jpg")), "502 remembered as passing");
    }

    // ------------------------------------------------------------------ fixtures

    /**
     * Every image a fixture pack names is served by the fixture server (any recorded width of the
     * same key), so a gallery test sees the gaps a real player would see and no others. Skipped
     * when the gitignored fixtures/img folder is not there (fresh clone; scripts/record_fixtures.py --fill-images).
     */
    @Test
    void fixturePacksHaveEveryImageTheyName() throws Exception {
        File fixtures = new File("../fixtures");
        assumeTrue(new File(fixtures, "img").isDirectory(), "fixtures/img not recorded here");
        File[] packs = new File(fixtures, "packs").listFiles((dir, name) -> name.endsWith(".json"));
        assertTrue(packs != null && packs.length > 50);
        FixtureHttp server = new FixtureHttp(fixtures, "api.texturepacks.gg", 0);
        Pattern path = Pattern.compile("https://api\\.texturepacks\\.gg/mod/v1/(img/.+)$");
        List<String> missing = new ArrayList<String>();
        int checked = 0;
        for (File f : packs) {
            Catalog.Detail d;
            try (Reader r = new InputStreamReader(new FileInputStream(f), Json.UTF8)) {
                d = Json.GSON.fromJson(r, Catalog.Detail.class);
            }
            List<String> urls = new ArrayList<String>();
            for (Catalog.Screenshot s : d.screenshots) {
                urls.add(s.small());
                urls.add(s.best());
            }
            if (d.card != null && d.card.thumb != null) urls.add(d.card.thumb);
            for (String u : urls) {
                Matcher m = path.matcher(u);
                if (!m.matches()) continue;
                checked++;
                HttpResponse r = server.send(HttpRequest.get(u).build());
                if (r.status != 200) missing.add(f.getName() + " " + m.group(1));
            }
        }
        assertTrue(checked > 300, "checked " + checked);
        assertTrue(missing.isEmpty(), missing.size() + " fixture images missing, run scripts/record_fixtures.py --fill-images: " + missing);
    }

    // ------------------------------------------------------------------ helpers

    private static final ImageService.Listener NOOP = new ImageService.Listener() {
        @Override
        public void onImage(String url, DecodedImage image) {
        }

        @Override
        public void onError(String url, Exception error) {
        }
    };

    private static Exception error(ImageService images, String url) throws Exception {
        final CompletableFuture<Exception> out = new CompletableFuture<Exception>();
        images.load(url, PacksExecutors.PRIORITY_VISIBLE, new ImageService.Listener() {
            @Override
            public void onImage(String u, DecodedImage image) {
                out.complete(null);
            }

            @Override
            public void onError(String u, Exception error) {
                out.complete(error);
            }
        });
        return out.get(10, TimeUnit.SECONDS);
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("timed out");
            Thread.sleep(5);
        }
    }
}
