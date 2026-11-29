package gg.texturepacks.mod.core.state;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Likes against the fixture server: optimistic toggle, revert, refresh with ETag, 404, migration, accounts. */
class LikesTest {
    private static final String UUID_A = "0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11";
    private static final String UUID_B = "0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12";

    @TempDir
    File temp;

    private File fixtures;
    private FixtureHttp server;
    private ApiClient api;
    private PacksExecutors executors;
    private volatile String token = "fixture-member";
    private final List<String> events = Collections.synchronizedList(new ArrayList<String>());

    @BeforeEach
    void setUp() throws Exception {
        fixtures = new File(temp, "fixtures");
        assertTrue(fixtures.mkdirs());
        StringBuilder cards = new StringBuilder("[");
        for (String slug : new String[]{"alpha", "beta", "gamma", "delta"}) {
            if (cards.length() > 1) cards.append(',');
            cards.append("{\"slug\":\"").append(slug).append("\",\"title\":\"").append(slug.toUpperCase()).append("\"}");
        }
        cards.append(']');
        Files.write(new File(fixtures, "cards.json").toPath(), cards.toString().getBytes(StandardCharsets.UTF_8));
        server = new FixtureHttp(fixtures, "api.texturepacks.gg", 0);
        HttpPipeline http = new HttpPipeline(server, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        api.setTokenProvider(new ApiClient.TokenProvider() {
            @Override
            public String token() {
                return token;
            }

            @Override
            public void onUnauthorized(String t) {
            }
        });
        executors = new PacksExecutors();
    }

    @AfterEach
    void tearDown() {
        System.clearProperty("packs.fixtures.likeFails");
        System.clearProperty("packs.fixtures.likesMissing");
        executors.shutdown();
    }

    private Likes likes(File dir) {
        Executor io = Runnable::run;
        Likes likes = new Likes(new JsonFile<Likes.Data>(new File(dir, "likes.json"), Likes.Data.class, io), api, executors,
                MainThread.DIRECT, new File(dir, "favorites.json"));
        likes.preload();
        likes.addListener(new Likes.Listener() {
            @Override
            public void onLikesChanged() {
                events.add("changed");
            }

            @Override
            public void onLikeFailed(String slug, boolean wanted, ApiException error) {
                events.add("failed " + slug + " " + wanted);
            }
        });
        return likes;
    }

    private static void await(BooleanSupplier condition, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("timed out: " + what);
            Thread.sleep(10);
        }
    }

    @Test
    void signedOutThereAreNoLikesAndToggleDoesNothing() {
        Likes likes = likes(temp);
        assertFalse(likes.signedIn());
        assertFalse(likes.toggle("alpha"));
        assertFalse(likes.contains("alpha"));
        assertTrue(likes.list().isEmpty());
        assertTrue(server.likeCalls.isEmpty());
    }

    @Test
    void toggleIsOptimisticAndReachesTheServerMostRecentFirst() throws Exception {
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        assertTrue(likes.toggle("alpha"));
        assertTrue(likes.contains("alpha"), "liked at once, before the server answered");
        assertTrue(likes.toggle("beta"));
        assertEquals(Arrays.asList("beta", "alpha"), likes.list());
        await(() -> server.likeCalls.size() == 2, "two PUTs");
        assertEquals(Arrays.asList("PUT alpha", "PUT beta"), server.likeCalls);
        assertFalse(likes.toggle("alpha"));
        await(() -> server.likeCalls.contains("DELETE alpha"), "the DELETE");
        assertEquals(Collections.singletonList("beta"), server.likesOfAccount("member"));
        assertEquals(Collections.singletonList("beta"), likes.list());
    }

    @Test
    void aFailedLikeIsPutBackAndReported() throws Exception {
        System.setProperty("packs.fixtures.likeFails", "true");
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        assertTrue(likes.toggle("gamma"));
        await(() -> events.contains("failed gamma true"), "the failure");
        assertFalse(likes.contains("gamma"), "reverted");
    }

    @Test
    void refreshTakesTheServerListWithItsEtagAndAnOlderBackendKeepsTheLocalList() throws Exception {
        server.likesOfAccount("member").addAll(Arrays.asList("delta", "gamma"));
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        await(() -> likes.list().equals(Arrays.asList("delta", "gamma")), "the server list");
        assertEquals("GAMMA", likes.card("gamma").title, "cards are kept for the switcher");
        // Same list again: the stored ETag answers 304, nothing changes.
        likes.refresh();
        Thread.sleep(200);
        assertEquals(Arrays.asList("delta", "gamma"), likes.list());
        // A second core over the same file shows the list at once (no request).
        Likes again = likes(temp);
        System.setProperty("packs.fixtures.likesMissing", "true");
        again.setAccount(UUID_A);
        Thread.sleep(200);
        assertEquals(Arrays.asList("delta", "gamma"), again.list(), "404 from an older backend keeps the cache");
    }

    @Test
    void eachMinecraftAccountHasItsOwnList() throws Exception {
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        likes.toggle("alpha");
        await(() -> server.likeCalls.size() == 1, "the PUT");
        token = "fixture-free";
        likes.setAccount(UUID_B);
        await(() -> likes.list().isEmpty(), "the other account's (empty) list");
        assertFalse(likes.contains("alpha"));
        likes.setAccount(null);
        assertFalse(likes.contains("alpha"));
        token = "fixture-member";
        likes.setAccount(UUID_A);
        assertTrue(likes.contains("alpha"));
    }

    @Test
    void oldFavouritesBecomeLikesAndTheFileIsDeleted() throws Exception {
        File favs = new File(temp, "favorites.json");
        Files.write(favs.toPath(), "{\"slugs\":[\"beta\",\"alpha\",\"bad slug!\"]}".getBytes(StandardCharsets.UTF_8));
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        await(() -> !favs.exists(), "favorites.json deleted");
        await(() -> server.likesOfAccount("member").size() == 2, "both liked on the server");
        assertEquals(Arrays.asList("beta", "alpha"), server.likesOfAccount("member"), "newest favourite first");
        await(() -> likes.list().size() == 2, "local list");
        assertTrue(likes.contains("alpha") && likes.contains("beta"));
    }

    @Test
    void migrationWaitsForTheServerWhenItIsDown() throws Exception {
        File favs = new File(temp, "favorites.json");
        Files.write(favs.toPath(), "{\"slugs\":[\"alpha\"]}".getBytes(StandardCharsets.UTF_8));
        System.setProperty("packs.fixtures.likeFails", "true");
        Likes likes = likes(temp);
        likes.setAccount(UUID_A);
        Thread.sleep(300);
        assertTrue(favs.exists(), "kept for the next start while the server refuses (503)");
    }
}
