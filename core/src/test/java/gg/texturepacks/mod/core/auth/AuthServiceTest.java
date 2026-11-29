package gg.texturepacks.mod.core.auth;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTest {
    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String ME = "{\"user\":{\"username\":\"flxme\",\"displayName\":\"Flxme\",\"badges\":[\"enthusiast\"]},"
            + "\"minecraft\":{\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\",\"name\":\"Notch\"},"
            + "\"membership\":{\"active\":true},\"limits\":{\"packs\":{\"used\":3,\"limit\":250}},\"presence\":{\"visible\":true,\"sharePack\":true}}";

    private final ManualClock clock = new ManualClock();
    private final Executor direct = Runnable::run;

    static final class FakeSession implements MinecraftSession {
        boolean online = true;
        boolean refuse;
        final List<String> joined = new ArrayList<String>();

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
            return online;
        }

        @Override
        public void joinServer(String serverId) throws Exception {
            if (refuse) throw new Exception("InvalidCredentials");
            joined.add(serverId);
        }
    }

    static final GameInfo GAME = new GameInfo() {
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
            return new File(".");
        }
    };

    private ApiClient api(FakeHttp fake) {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        return new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
    }

    private AuthService auth(ApiClient api, FakeSession session, TokenStore store) {
        AuthService auth = new AuthService(api, session, GAME, "install-1", store, direct, MainThread.DIRECT, clock);
        auth.setPollPacing(1, 1);
        api.setTokenProvider(auth);
        return auth;
    }

    private static boolean is(HttpRequest r, String path) {
        return r.url.contains("/mod/v1" + path);
    }

    @Test
    void handshakeSignsInWithoutSendingTheMinecraftToken() throws Exception {
        FakeHttp fake = new FakeHttp(r -> {
            if (is(r, "/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_0001\",\"serverId\":\"-4f2a9\",\"expiresIn\":30}");
            if (is(r, "/auth/verify")) return FakeHttp.json(200, "{\"state\":\"signed-in\",\"token\":\"jwt1\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":" + ME + "}");
            return FakeHttp.json(404, "{}");
        });
        FakeSession session = new FakeSession();
        TokenStore store = TokenStore.inMemory();
        ApiClient api = api(fake);
        AuthService auth = auth(api, session, store);
        final List<AuthService.Phase> seen = new ArrayList<AuthService.Phase>();
        auth.addListener(s -> seen.add(s.phase));

        AuthService.State state = auth.signIn().get();
        assertEquals(AuthService.Phase.SIGNED_IN, state.phase);
        assertEquals("flxme", state.me.user.username);
        assertTrue(state.me.isMember());
        // The join id is derived from the challenge on the client, never the server's raw value.
        assertEquals(Collections.singletonList(AuthService.serverIdFor("chal_0001")), session.joined);
        assertTrue(!session.joined.contains("-4f2a9"));
        assertEquals("jwt1", auth.token());
        assertEquals("jwt1", store.get(PLAYER.toString()).token);
        assertEquals(AuthService.Phase.WORKING, seen.get(0));
        // The challenge carries the claimed identity and client info, never an access token.
        String challengeBody = new String(fake.requests.get(0).body, "UTF-8");
        assertTrue(challengeBody.contains("\"uuid\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\""));
        assertTrue(challengeBody.contains("\"mc\":\"26.3\""));
        assertTrue(challengeBody.contains("\"installId\":\"install-1\""));
        assertTrue(!challengeBody.toLowerCase().contains("accesstoken"));
    }

    @Test
    void linkRequiredPollsUntilSignedIn() throws Exception {
        final AtomicInteger polls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (is(r, "/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_0001\",\"serverId\":\"abc\",\"expiresIn\":30}");
            if (is(r, "/auth/verify")) return FakeHttp.json(200, "{\"state\":\"link-required\",\"link\":{\"code\":\"KQ7M2XRD\","
                    + "\"url\":\"https://texturepacks.gg/link/KQ7M2XRD\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"pollToken\":\"poll_1\"}}");
            if (is(r, "/auth/link/poll_1")) {
                assertTrue(r.url.endsWith("?wait=25"));
                return polls.incrementAndGet() < 3
                        ? FakeHttp.json(200, "{\"state\":\"pending\"}")
                        : FakeHttp.json(200, "{\"state\":\"signed-in\",\"token\":\"jwt2\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":" + ME + "}");
            }
            return FakeHttp.json(404, "{}");
        });
        ApiClient api = api(fake);
        AuthService auth = auth(api, new FakeSession(), TokenStore.inMemory());
        final List<AuthService.State> seen = new ArrayList<AuthService.State>();
        auth.addListener(seen::add);

        auth.signIn().get();
        // With a direct executor the long poll ran to completion inside signIn.
        assertEquals(3, polls.get());
        assertEquals(AuthService.Phase.SIGNED_IN, auth.state().phase);
        assertEquals("jwt2", auth.token());
        AuthService.State link = null;
        for (AuthService.State s : seen) if (s.phase == AuthService.Phase.LINK_REQUIRED) link = s;
        assertNotNull(link);
        assertEquals("KQ7M2XRD", link.link.code);
    }

    @Test
    void deniedAndExpiredLinksEndInErrors() throws Exception {
        for (String terminal : new String[]{"denied", "expired"}) {
            FakeHttp fake = new FakeHttp(r -> {
                if (is(r, "/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_0002\",\"serverId\":\"s\",\"expiresIn\":30}");
                if (is(r, "/auth/verify")) return FakeHttp.json(200, "{\"state\":\"link-required\",\"link\":{\"code\":\"A\",\"url\":\"u\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"pollToken\":\"p\"}}");
                return FakeHttp.json(200, "{\"state\":\"" + terminal + "\"}");
            });
            AuthService auth = auth(api(fake), new FakeSession(), TokenStore.inMemory());
            auth.signIn().get();
            assertEquals(AuthService.Phase.ERROR, auth.state().phase);
            assertEquals("denied".equals(terminal) ? AuthService.ERR_LINK_DENIED : AuthService.ERR_LINK_EXPIRED, auth.state().errorCode);
            assertNull(auth.token());
        }
    }

    @Test
    void offlineAccountsStayBrowseOnlyAndNeverCallTheServer() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(500, "{}"));
        FakeSession session = new FakeSession();
        session.online = false;
        AuthService auth = auth(api(fake), session, TokenStore.inMemory());
        assertEquals(AuthService.Phase.OFFLINE_ACCOUNT, auth.signIn().get().phase);
        assertEquals(0, fake.calls.get());
    }

    @Test
    void mojangRefusalAndServerErrorsAreReported() throws Exception {
        FakeHttp fake = new FakeHttp(r -> is(r, "/auth/challenge")
                ? FakeHttp.json(200, "{\"challengeId\":\"chal_0002\",\"serverId\":\"s\",\"expiresIn\":30}")
                : FakeHttp.json(401, "{\"error\":\"not-verified\",\"message\":\"Mojang said no\"}"));
        FakeSession session = new FakeSession();
        session.refuse = true;
        AuthService auth = auth(api(fake), session, TokenStore.inMemory());
        assertEquals(AuthService.ERR_JOIN, auth.signIn().get().errorCode);

        session.refuse = false;
        assertEquals("not-verified", auth.signIn().get().errorCode);

        fake.setHandler(r -> FakeHttp.json(503, "{\"error\":\"mojang-unavailable\",\"retryAfterSeconds\":30}"));
        AuthService.State down = auth.signIn().get();
        assertEquals("mojang-unavailable", down.errorCode);
        assertEquals(30, down.retryAfterSeconds);
    }

    @Test
    void storedTokenIsReusedAndRehandshakesNearExpiry() throws Exception {
        final AtomicInteger verifies = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (is(r, "/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_0002\",\"serverId\":\"s\",\"expiresIn\":30}");
            if (is(r, "/auth/verify")) {
                verifies.incrementAndGet();
                return FakeHttp.json(200, "{\"state\":\"signed-in\",\"token\":\"fresh\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":" + ME + "}");
            }
            if (is(r, "/me")) return FakeHttp.json(200, ME);
            return FakeHttp.json(404, "{}");
        });
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("stored", clock.now() + 10 * 3600_000L));
        ApiClient api = api(fake);
        AuthService auth = auth(api, new FakeSession(), store);

        assertEquals(AuthService.Phase.SIGNED_IN, auth.signIn().get().phase);
        assertEquals(0, verifies.get(), "a valid stored token needs no handshake");
        assertEquals("stored", auth.token());
        assertNotNull(auth.state().me, "me is refreshed in the background");

        clock.advance(9 * 3600_000L + 30 * 60_000L); // 30 minutes left: inside the refresh window
        String during = auth.token();
        assertEquals("stored", during, "the old token keeps working while the new one is fetched");
        assertEquals(1, verifies.get());
        assertEquals("fresh", auth.token());
    }

    @Test
    void unauthorizedAnswerSignsOutAndClearsTheStoredToken() throws Exception {
        FakeHttp fake = new FakeHttp(r -> is(r, "/me/history")
                ? FakeHttp.json(401, "{\"error\":\"sign-in-required\"}")
                : FakeHttp.json(200, ME));
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("revoked", clock.now() + 48 * 3600_000L));
        ApiClient api = api(fake);
        AuthService auth = auth(api, new FakeSession(), store);
        auth.signIn().get();
        assertEquals("revoked", auth.token());
        try {
            api.history(10);
        } catch (Exception expected) {
            // 401
        }
        assertEquals(AuthService.Phase.SIGNED_OUT, auth.state().phase);
        assertNull(auth.token());
        assertNull(store.get(PLAYER.toString()));
    }

    @Test
    void serverIdIsTheMinecraftDigestOfTheDomainSeparatedChallenge() {
        // BigInteger(sha1).toString(16) form, as vanilla servers and the backend's minecraftDigest write it.
        String id = AuthService.serverIdFor("abc12345");
        assertEquals(gg.texturepacks.mod.core.util.Hashing.minecraftDigest("texturepacks.gg/mod:abc12345"), id);
        assertTrue(id.matches("-?[0-9a-f]{1,40}"));
        // Known vector: Notch's digest from wiki.vg.
        assertEquals("4ed1f46bbe04bc756bcb17c0c7ce3e4632f06a48", gg.texturepacks.mod.core.util.Hashing.minecraftDigest("Notch"));
        assertEquals("-7c9d5b0044c130109a5d7b5fb5c317c02b4e28c1", gg.texturepacks.mod.core.util.Hashing.minecraftDigest("jeb_"));
    }

    @Test
    void malformedChallengeIdsAreRefused() throws Exception {
        FakeHttp fake = new FakeHttp(r -> is(r, "/auth/challenge")
                ? FakeHttp.json(200, "{\"challengeId\":\"../x\",\"serverId\":\"abc\",\"expiresIn\":30}")
                : FakeHttp.json(404, "{}"));
        FakeSession session = new FakeSession();
        AuthService auth = auth(api(fake), session, TokenStore.inMemory());
        AuthService.State state = auth.signIn().get();
        assertEquals(AuthService.Phase.ERROR, state.phase);
        assertTrue(session.joined.isEmpty(), "never joins with an unexpected challenge");
    }

    @Test
    void instantPendingAnswersArePacedAndUnknownStatesBackOff() throws Exception {
        final AtomicInteger polls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (is(r, "/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_0003\",\"serverId\":\"abc\",\"expiresIn\":30}");
            if (is(r, "/auth/verify")) return FakeHttp.json(200, "{\"state\":\"link-required\",\"link\":{\"code\":\"KQ7M2XRD\","
                    + "\"url\":\"https://texturepacks.gg/link/KQ7M2XRD\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"pollToken\":\"poll_2\"}}");
            if (is(r, "/auth/link/poll_2")) {
                int n = polls.incrementAndGet();
                if (n < 3) return FakeHttp.json(200, "{\"state\":\"pending\"}");
                if (n < 5) return FakeHttp.json(200, "{\"state\":\"weird\"}");
                return FakeHttp.json(200, "{\"state\":\"denied\"}");
            }
            return FakeHttp.json(404, "{}");
        });
        AuthService auth = auth(api(fake), new FakeSession(), TokenStore.inMemory());
        auth.setPollPacing(60, 40);
        long start = System.nanoTime();
        auth.signIn().get();
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(5, polls.get());
        assertEquals(AuthService.ERR_LINK_DENIED, auth.state().errorCode);
        // 4 gaps of at least 60 ms between poll starts.
        assertTrue(elapsed >= 4 * 60 - 10, "polls were paced, took " + elapsed + " ms");
    }
}
