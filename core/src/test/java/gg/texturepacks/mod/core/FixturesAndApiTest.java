package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.cache.DiskEtagStore;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.install.FileNames;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fixture server and the API client together, the way the game uses them in fixture mode. */
class FixturesAndApiTest {
    private File fixtures;
    private PacksExecutors executors;
    private final ManualClock clock = new ManualClock();

    @BeforeEach
    void setUp() throws Exception {
        fixtures = Files.createTempDirectory("fixtures").toFile();
        String card = "{\"slug\":\"%s\",\"title\":\"%s\",\"author\":{\"name\":\"%s\"},\"res\":%d,\"fmt\":1,\"ver\":\"1.8.9\","
                + "\"tags\":[%s],\"downloads\":%d,\"likes\":%d,\"enthusiast\":%s,\"updated\":%d,"
                + "\"thumb\":\"https://api.texturepacks.gg/mod/v1/img/320/published/1/abc.jpg\"}";
        String cards = "[" + String.format(card, "alpha", "Alpha 16x", "Ann", 16, "\"pvp\"", 500, 1, "false", 100) + ","
                + String.format(card, "beta", "Beta 32x", "Bob", 32, "\"pvp\",\"bedwars\"", 900, 9, "false", 300) + ","
                + String.format(card, "gamma", "Gamma", "Cat", 16, "", 50, 20, "true", 200) + "]";
        write("cards.json", cards);
        write("home.json", "{\"sections\":[{\"id\":\"popular\",\"title\":\"Popular\",\"items\":" + cards + "}]}");
        write("config.json", "{\"minModVersion\":\"0.1.0\",\"presence\":{\"heartbeatSeconds\":5,\"maxBatch\":500}}");
        write("packs/beta.json", "{\"card\":" + String.format(card, "beta", "Beta 32x", "Bob", 32, "\"pvp\"", 900, 9, "false", 300)
                + ",\"description\":\"d\",\"versions\":{\"native\":1,\"creatorBuilds\":[75]},\"install\":{\"fmt\":97,\"mode\":\"convert\",\"ready\":false}}");
        BufferedImage img = new BufferedImage(32, 18, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 0xFF0000);
        File jpg = new File(fixtures, "img/320/published/1/abc.jpg");
        assertTrue(jpg.getParentFile().mkdirs());
        ImageIO.write(img, "png", jpg); // content type does not matter to ImageIO
        executors = new PacksExecutors();
    }

    @AfterEach
    void tearDown() {
        executors.shutdown();
    }

    private void write(String name, String text) throws Exception {
        File f = new File(fixtures, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes("UTF-8"));
    }

    private ApiClient api(DiskEtagStore etags) {
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), etags, clock);
        return new ApiClient(ApiClient.DEFAULT_BASE, http, etags, "install");
    }

    @Test
    void packListFiltersSortsAndPages() throws Exception {
        ApiClient api = api(null);
        Catalog.Page all = api.packs(PackQuery.popular());
        assertEquals(3, all.total);
        assertEquals(Arrays.asList("beta", "alpha", "gamma"), Arrays.asList(all.items.get(0).slug, all.items.get(1).slug, all.items.get(2).slug));
        assertNull(all.next);

        Catalog.Page first = api.packs(PackQuery.popular().withLimit(2));
        assertEquals(2, first.items.size());
        assertEquals("2", first.next);
        Catalog.Page second = api.packs(PackQuery.popular().withLimit(2).withCursor(first.next));
        assertEquals("gamma", second.items.get(0).slug);

        assertEquals(1, api.packs(PackQuery.popular().withQuery("bob")).total, "matches the author");
        assertEquals(2, api.packs(PackQuery.popular().withResolutions(Arrays.asList(16))).total);
        assertEquals(1, api.packs(PackQuery.popular().withTags(Arrays.asList("pvp", "bedwars"))).total);
        assertEquals(1, api.packs(PackQuery.popular().withEnthusiast("only")).total);
        assertEquals("gamma", api.packs(PackQuery.popular().withSort(PackQuery.SORT_LIKED)).items.get(0).slug);
        assertEquals("beta", api.packs(PackQuery.popular().withSort(PackQuery.SORT_NEW)).items.get(0).slug);
    }

    @Test
    void detailConfigAndErrors() throws Exception {
        ApiClient api = api(null);
        Catalog.Detail beta = api.pack("beta", 97);
        assertEquals("Beta 32x", beta.card.title);
        assertEquals(1, beta.versions.nativeFormat);
        assertEquals(Arrays.asList(75), beta.versions.creatorBuilds);
        assertEquals("convert", beta.install.mode);

        ModConfig config = api.config();
        assertEquals(30, config.presence.heartbeatSeconds, "normalized to a sane minimum");
        assertEquals(200, config.presence.maxBatch);
        assertTrue(config.features.install, "missing fields keep their defaults");

        ApiException missing = assertThrows(ApiException.class, () -> api.pack("nope", 97));
        assertEquals(404, missing.status);
        assertEquals("not-found", missing.code);
        assertThrows(IllegalArgumentException.class, () -> api.pack("../config", 97));
        write("files/beta.zip", "dummy-zip-bytes");
        ApiException recolor = assertThrows(ApiException.class, () -> api.install("beta", 97, "red", 0));
        assertEquals("sign-in-required", recolor.code);
        assertEquals("ready", api.install("beta", 97, null, 0).state);
    }

    @Test
    void jsonCacheServesDiskThenRevalidatesWithoutReDelivering() throws Exception {
        DiskEtagStore etags = new DiskEtagStore(new DiskCache(new File(fixtures, "cache"), 1 << 20), clock);
        ApiClient api = api(etags);
        JsonCache cache = new JsonCache(api, executors, MainThread.DIRECT, clock);
        String path = ApiClient.homePath(97);
        assertNull(cache.peek(path, Catalog.Home.class));

        Catalog.Home first = cache.loadNow(path, Catalog.Home.class, 60_000);
        assertEquals(3, first.sections.get(0).items.size());
        assertNotNull(cache.peek(path, Catalog.Home.class), "memory has it for the next first frame");

        // A new cache (game restart) gets the disk copy first, then a 304 that delivers nothing new.
        JsonCache restarted = new JsonCache(api(etags), executors, MainThread.DIRECT, clock);
        clock.advance(120_000);
        final java.util.List<Boolean> deliveries = Collections.synchronizedList(new java.util.ArrayList<Boolean>());
        final CompletableFuture<Void> done = new CompletableFuture<Void>();
        restarted.load(path, Catalog.Home.class, 60_000, new JsonCache.Listener<Catalog.Home>() {
            @Override
            public void onData(Catalog.Home data, boolean fresh) {
                deliveries.add(fresh);
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                done.completeExceptionally(error);
            }
        });
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline && restarted.peek(path, Catalog.Home.class) == null) Thread.sleep(10);
        Thread.sleep(200);
        assertEquals(Arrays.asList(false), deliveries, "stale disk copy once; unchanged revalidation is silent");
    }

    @Test
    void imagesDecodeOffThreadAndCacheOnDisk() throws Exception {
        File cacheDir = new File(fixtures, "imgcache");
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), null, clock);
        ImageService images = new ImageService(http, new DiskCache(cacheDir, 1 << 20), new ImageIoDecoder(), executors,
                MainThread.DIRECT, clock, 1 << 20);
        final CompletableFuture<DecodedImage> result = new CompletableFuture<DecodedImage>();
        // 480 is not recorded: the fixture server answers with the closest width (320).
        String url = "https://api.texturepacks.gg/mod/v1/img/480/published/1/abc.jpg";
        images.load(url, PacksExecutors.PRIORITY_VISIBLE, new ImageService.Listener() {
            @Override
            public void onImage(String u, DecodedImage image) {
                assertFalse(Thread.currentThread().getName().startsWith("main"));
                result.complete(image);
            }

            @Override
            public void onError(String u, Exception error) {
                result.completeExceptionally(error);
            }
        });
        DecodedImage image = result.get(10, TimeUnit.SECONDS);
        assertEquals(32, image.width);
        assertEquals(18, image.height);
        assertEquals(0xFFFF0000, image.argb[0]);
        assertNotNull(images.peek(url));
        assertTrue(new DiskCache(cacheDir, 1 << 20).contains(url));

        final CompletableFuture<Exception> missing = new CompletableFuture<Exception>();
        images.load("https://api.texturepacks.gg/mod/v1/img/320/published/9/none.jpg", 10, new ImageService.Listener() {
            @Override
            public void onImage(String u, DecodedImage image) {
                missing.complete(null);
            }

            @Override
            public void onError(String u, Exception error) {
                missing.complete(error);
            }
        });
        assertTrue(missing.get(10, TimeUnit.SECONDS) instanceof ImageService.NotFound);
    }

    @Test
    void fileNamesAreSafeEverywhere() throws Exception {
        assertEquals("Flxme 50k.zip", FileNames.sanitize("Flxme 50k", "x"));
        assertEquals("Vaes15k dawn Edit-26.3.zip", FileNames.sanitize("§bVaes15k §fdawn Edit-26.3.zip", "x"));
        assertEquals("! Dewier [5k]-26.3.zip", FileNames.sanitize("! §bDewier §f[§35k§f]§8-26.3.zip", "x"));
        assertEquals("Gold Pack.zip", FileNames.sanitize("§6§lGold  Pack§r.zip", "x"));
        assertEquals("a_b_c_.zip", FileNames.sanitize("a/b\\c?", "x"));
        assertEquals("_CON.zip", FileNames.sanitize("CON", "x"));
        assertEquals("_nul.txt.zip", FileNames.sanitize("nul.txt", "x"));
        assertEquals("hidden.zip", FileNames.sanitize("...hidden...", "x"));
        assertEquals("fallback.zip", FileNames.sanitize("   ", "fallback"));
        assertEquals(84, FileNames.sanitize(new String(new char[200]).replace('\0', 'a'), "x").length());
        File dir = Files.createTempDirectory("names").toFile();
        assertTrue(new File(dir, "Pack.zip").createNewFile());
        assertEquals("Pack (2).zip", FileNames.unique(dir, "Pack.zip").getName());
        assertEquals("pack (2).zip", FileNames.unique(dir, "pack.zip").getName(), "taken case-insensitively (Windows, macOS)");
    }

    @Test
    void apiTargetParsing() {
        assertEquals(ApiClient.DEFAULT_BASE, ApiTarget.parse(null).base);
        ApiTarget fixturesTarget = ApiTarget.parse("fixtures:C:/x/fixtures");
        assertTrue(fixturesTarget.isFixtures());
        assertEquals("api.texturepacks.gg", fixturesTarget.identityHost);
        ApiTarget local = ApiTarget.parse("http://localhost:3000/");
        assertEquals("http://localhost:3000", local.base);
        assertEquals("localhost", local.identityHost);
        assertThrows(IllegalArgumentException.class, () -> ApiTarget.parse("ftp://x"));
        assertTrue(Json.GSON.toJson(new ModConfig()).contains("heartbeatSeconds"));
    }

    @Test
    void explicitNullsNeverReachTheScreen() throws Exception {
        write("home.json", "{\"sections\":[{\"id\":\"trending\",\"title\":null,\"items\":null},"
                + "{\"id\":null,\"items\":[null,{\"slug\":\"a\",\"title\":null,\"ver\":null}]},null]}");
        write("packs/nulls.json", "{\"card\":{\"slug\":\"nulls\"},\"description\":null,\"screenshots\":[null,{\"w480\":null}],"
                + "\"items\":null,\"authors\":[{\"username\":\"u\"}],\"related\":null}");
        ApiClient api = api(null);
        Catalog.Home home = api.home(97);
        assertEquals(1, home.sections.size(), "empty and null sections dropped");
        Catalog.Section section = home.sections.get(0);
        assertEquals("", section.id);
        assertEquals(1, section.items.size());
        assertEquals("a", section.items.get(0).title, "a null title falls back to the slug");
        assertEquals("", section.items.get(0).ver);
        Catalog.Detail detail = api.pack("nulls", 97);
        assertEquals("", detail.description);
        assertTrue(detail.screenshots.isEmpty());
        assertTrue(detail.items.isEmpty());
        assertTrue(detail.related.isEmpty());
        assertEquals("u", detail.authors.get(0).name);
    }

    @Test
    void offlineFallbackIsReportedAndKeepsItsAge() throws Exception {
        DiskEtagStore etags = new DiskEtagStore(new DiskCache(new File(fixtures, "cache"), 1 << 20), clock);
        String path = ApiClient.homePath(97);
        new JsonCache(api(etags), executors, MainThread.DIRECT, clock).loadNow(path, Catalog.Home.class, 60_000);
        long savedAt = etags.get(api(etags).url(path)).storedAt;

        // The network goes away: the transport throws for every call.
        HttpPipeline offlineHttp = new HttpPipeline(r -> {
            throw new java.net.ConnectException("down");
        }, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), etags, clock);
        ApiClient offlineApi = new ApiClient(ApiClient.DEFAULT_BASE, offlineHttp, etags, "install");
        JsonCache cache = new JsonCache(offlineApi, executors, MainThread.DIRECT, clock);
        clock.advance(120_000);
        final java.util.List<String> events = Collections.synchronizedList(new java.util.ArrayList<String>());
        cache.load(path, Catalog.Home.class, 60_000, new JsonCache.Listener<Catalog.Home>() {
            @Override
            public void onData(Catalog.Home data, boolean fresh) {
                events.add("data:" + fresh);
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                events.add("error:" + error.code + ":" + hasData);
            }
        });
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline && events.size() < 2) Thread.sleep(10);
        assertEquals(Arrays.asList("data:false", "error:offline:true"), events);
        assertEquals(savedAt, etags.get(api(etags).url(path)).storedAt, "an offline answer is not a confirmation");
    }

    @Test
    void prewarmWarmsHomeFiltersCategoriesAndUpTo24Thumbnails() throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            if (i > 0) items.append(',');
            String img = "https://api.texturepacks.gg/mod/v1/img/480/published/1/thumb-" + i + ".png";
            String icon = "https://api.texturepacks.gg/mod/v1/img/64/published/1/icon-" + i + ".png";
            items.append("{\"slug\":\"pack-").append(i).append("\",\"title\":\"Pack ").append(i)
                    .append("\",\"thumb\":\"").append(img).append("\",\"icon\":\"").append(icon).append("\"}");
            File thumbFile = new File(fixtures, "img/480/published/1/thumb-" + i + ".png");
            File iconFile = new File(fixtures, "img/64/published/1/icon-" + i + ".png");
            thumbFile.getParentFile().mkdirs();
            iconFile.getParentFile().mkdirs();
            BufferedImage bi = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
            ImageIO.write(bi, "png", thumbFile);
            ImageIO.write(bi, "png", iconFile);
        }
        write("home.json", "{\"sections\":[{\"id\":\"trending\",\"title\":\"Trending\",\"items\":[" + items + "]}]}");
        final File gameDir = Files.createTempDirectory("packs-prewarm-game").toFile();
        GameInfo game = new GameInfo() {
            @Override public String modVersion() { return "0.1.0"; }
            @Override public String mcVersion() { return "1.21.11"; }
            @Override public int packFormat() { return 75; }
            @Override public String loader() { return "fabric"; }
            @Override public String loaderVersion() { return "0.16.0"; }
            @Override public File gameDir() { return gameDir; }
        };
        MinecraftSession session = new MinecraftSession() {
            @Override public java.util.UUID profileId() { return java.util.UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"); }
            @Override public String name() { return "Dev"; }
            @Override public boolean isOnlineAccount() { return false; }
            @Override public void joinServer(String serverId) {}
        };
        ApiTarget target = ApiTarget.parse("fixtures:" + fixtures.getAbsolutePath());
        PacksCore core = new PacksCore(game, session, MainThread.DIRECT, null, new ImageIoDecoder(true), target, clock);
        try {
            core.prewarm();
            long deadline = System.currentTimeMillis() + 10_000;
            String lastCatPath = ApiClient.packsPath(PackQuery.popular()
                    .withTags(Collections.singletonList(DiscoverSections.CATEGORY_TAGS.get(DiscoverSections.CATEGORY_TAGS.size() - 1)))
                    .withLimit(16));
            String thumb23 = "https://api.texturepacks.gg/mod/v1/img/480/published/1/thumb-23.png";
            while (System.currentTimeMillis() < deadline
                    && (core.json().peek(lastCatPath, Catalog.Page.class) == null
                    || core.images().peek(thumb23) == null)) {
                Thread.sleep(10);
            }
            assertNotNull(core.json().peek(ApiClient.homePath(75), Catalog.Home.class), "home warmed");
            assertNotNull(core.json().peek(ApiClient.filtersPath(), Catalog.Filters.class), "filters warmed");
            for (String tag : DiscoverSections.CATEGORY_TAGS) {
                String path = ApiClient.packsPath(PackQuery.popular()
                        .withTags(Collections.singletonList(tag))
                        .withLimit(16));
                assertNotNull(core.json().peek(path, Catalog.Page.class), "category warmed: " + tag);
            }
            for (int i = 0; i < 24; i++) {
                assertNotNull(core.images().peek("https://api.texturepacks.gg/mod/v1/img/480/published/1/thumb-" + i + ".png"),
                        "thumb " + i + " warmed");
            }
            assertNull(core.images().peek("https://api.texturepacks.gg/mod/v1/img/480/published/1/thumb-24.png"),
                    "capped at 24 thumbnails");
        } finally {
            core.shutdown();
        }
    }
}
