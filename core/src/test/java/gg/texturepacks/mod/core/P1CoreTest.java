package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.tasks.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 core changes: Mojang's own refusals (multiplayer off in the Xbox settings, banned from online
 * play, session server down) get their own codes; the sign-in lives per OS user outside the game
 * folder and an instance file of an older Packs moves there; the fixture server answers a Pack
 * Enthusiasts member's Get of a private pack like the backend (weekly pick, next pick).
 */
class P1CoreTest {
    @TempDir
    File temp;

    @AfterEach
    void clear() {
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        System.clearProperty("packs.fixtures.pick");
    }

    // ------------------------------------------------------------------ Mojang refusals (review item 14)

    /** Named like authlib's exceptions (the core matches them by class name). */
    static final class InsufficientPrivilegesException extends Exception {
        private static final long serialVersionUID = 1L;
    }

    static final class UserBannedException extends Exception {
        private static final long serialVersionUID = 1L;
    }

    static class AuthenticationException extends Exception {
        private static final long serialVersionUID = 1L;
    }

    static final class AuthenticationUnavailableException extends AuthenticationException {
        private static final long serialVersionUID = 1L;
    }

    static final class InvalidCredentialsException extends AuthenticationException {
        private static final long serialVersionUID = 1L;
    }

    @Test
    void mojangRefusalsGetTheirOwnCodes() {
        assertEquals(AuthService.ERR_MULTIPLAYER_OFF, AuthService.joinRefusal(new InsufficientPrivilegesException()));
        assertEquals(AuthService.ERR_BANNED, AuthService.joinRefusal(new UserBannedException()));
        assertEquals(AuthService.ERR_MOJANG_UNAVAILABLE, AuthService.joinRefusal(new AuthenticationUnavailableException()));
        assertEquals(AuthService.ERR_JOIN, AuthService.joinRefusal(new InvalidCredentialsException()));
        assertEquals(AuthService.ERR_JOIN, AuthService.joinRefusal(new Exception("anything else")));
        // Wrapped (a launcher's session service may wrap authlib's exception).
        assertEquals(AuthService.ERR_BANNED, AuthService.joinRefusal(new RuntimeException(new UserBannedException())));
    }

    @Test
    void aRefusedJoinShowsWhyThroughTheFixtureSession() throws Exception {
        File fixtures = new File(temp, "fixtures");
        assertTrue(new File(fixtures, "packs").mkdirs());
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        AuthService auth = new AuthService(api, new FixtureSession(DEV), GAME, "install-1", TokenStore.inMemory(),
                Runnable::run, MainThread.DIRECT, Clock.SYSTEM);
        api.setTokenProvider(auth);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "multiplayer-off");
        AuthService.State state = auth.signIn().get(5, TimeUnit.SECONDS);
        assertEquals(AuthService.Phase.ERROR, state.phase);
        assertEquals(AuthService.ERR_MULTIPLAYER_OFF, state.errorCode);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "banned");
        state = auth.signIn().get(5, TimeUnit.SECONDS);
        assertEquals(AuthService.ERR_BANNED, state.errorCode);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "refused");
        state = auth.signIn().get(5, TimeUnit.SECONDS);
        assertEquals(AuthService.ERR_JOIN, state.errorCode);
    }

    // ------------------------------------------------------------------ sign-in outside the game folder (review item 15)

    @Test
    void theSignInMovesOutOfTheGameFolderAndIsSharedByInstances() throws Exception {
        File user = new File(temp, "home/.texturepacks/mod/auth.json");
        System.setProperty(TokenStore.FILE_PROPERTY, user.getPath());
        try {
            File instanceA = new File(temp, "a/packs/auth.json");
            File instanceB = new File(temp, "b/packs/auth.json");
            assertTrue(instanceA.getParentFile().mkdirs());
            assertTrue(instanceB.getParentFile().mkdirs());
            Files.write(instanceA.toPath(), ("{\"accounts\":{\"uuid-1\":{\"token\":\"old-a\",\"expiresAt\":1000},"
                    + "\"uuid-2\":{\"token\":\"tok-2\",\"expiresAt\":5000}}}").getBytes("UTF-8"));
            Files.write(instanceB.toPath(), "{\"accounts\":{\"uuid-1\":{\"token\":\"new-b\",\"expiresAt\":9000}}}".getBytes("UTF-8"));

            TokenStore a = TokenStore.forInstance(instanceA);
            assertEquals(user.getAbsoluteFile(), a.file().getAbsoluteFile());
            assertEquals("old-a", a.get("uuid-1").token);
            assertFalse(instanceA.exists(), "the instance copy is gone after the move");
            assertTrue(user.isFile());

            // The second instance merges its newer token for the same account.
            TokenStore b = TokenStore.forInstance(instanceB);
            assertEquals("new-b", b.get("uuid-1").token);
            assertEquals("tok-2", b.get("uuid-2").token, "both instances' accounts end up in one file");
            assertFalse(instanceB.exists());

            // A change in one game is seen by the other (one file for all instances).
            Thread.sleep(20);
            b.put("uuid-3", new TokenStore.Saved("tok-3", 7000));
            assertTrue(user.setLastModified(System.currentTimeMillis() + 2000));
            assertEquals("tok-3", a.get("uuid-3").token);
            a.clear("uuid-2");
            assertTrue(user.setLastModified(System.currentTimeMillis() + 4000));
            assertNull(b.get("uuid-2"));
            assertNotNull(b.get("uuid-3"), "a write keeps the other game's accounts");
        } finally {
            System.clearProperty(TokenStore.FILE_PROPERTY);
        }
    }

    @Test
    void theDefaultLocationIsInTheUserHomeNotTheGameFolder() {
        File f = TokenStore.userFile();
        assertNotNull(f);
        assertEquals(new File(new File(new File(System.getProperty("user.home"), ".texturepacks"), "mod"), "auth.json"), f);
    }

    // ------------------------------------------------------------------ Pack Enthusiasts private packs (review item 4)

    @Test
    void aMemberIsOfferedTheWeeklyPickNotTheSubscription() throws Exception {
        File fixtures = new File(temp, "fx");
        assertTrue(new File(fixtures, "packs").mkdirs());
        Files.write(new File(fixtures, "cards.json").toPath(),
                "[{\"slug\":\"gold-pack\",\"title\":\"Gold Pack\",\"enthusiast\":true}]".getBytes("UTF-8"));
        Files.write(new File(fixtures, "me-member.json").toPath(), "{\"membership\":{\"active\":true}}".getBytes("UTF-8"));
        Files.write(new File(fixtures, "me-free.json").toPath(), "{\"membership\":{\"active\":false}}".getBytes("UTF-8"));
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        AuthService auth = new AuthService(api, new FixtureSession(DEV), GAME, "install-1", TokenStore.inMemory(),
                Runnable::run, MainThread.DIRECT, Clock.SYSTEM);
        api.setTokenProvider(auth);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
        assertEquals(AuthService.Phase.SIGNED_IN, auth.signIn().get(5, TimeUnit.SECONDS).phase);
        ApiException e = install(api);
        assertEquals(403, e.status);
        assertEquals("enthusiasts-only", e.code);
        assertTrue(e.body.get("member").getAsBoolean());
        assertTrue(e.body.get("unlockable").getAsBoolean());
        assertTrue(e.body.get("nextPickAt").isJsonNull());

        System.setProperty("packs.fixtures.pick", "used");
        e = install(api);
        assertFalse(e.body.get("unlockable").getAsBoolean());
        assertNotNull(e.stringField("nextPickAt"));

        auth.signOut().get(5, TimeUnit.SECONDS);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "free");
        assertEquals(AuthService.Phase.SIGNED_IN, auth.signIn().get(5, TimeUnit.SECONDS).phase);
        e = install(api);
        assertFalse(e.body.get("member").getAsBoolean());
    }

    private static ApiException install(ApiClient api) {
        try {
            api.install("gold-pack", 97, null, 0);
        } catch (ApiException e) {
            return e;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("a private pack must be refused");
    }

    // ------------------------------------------------------------------ test game

    private static final MinecraftSession DEV = new MinecraftSession() {
        @Override
        public UUID profileId() {
            return UUID.fromString("5f1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f00");
        }

        @Override
        public String name() {
            return "PacksDev";
        }

        @Override
        public boolean isOnlineAccount() {
            return false;
        }

        @Override
        public void joinServer(String serverId) {
        }
    };

    private static final GameInfo GAME = new GameInfo() {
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
}
