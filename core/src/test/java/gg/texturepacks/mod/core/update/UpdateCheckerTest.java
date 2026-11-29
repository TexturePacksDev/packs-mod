package gg.texturepacks.mod.core.update;

import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerTest {
    private static GameInfo game(final String modVersion, final String mcVersion, final String loader) {
        return new GameInfo() {
            @Override public String modVersion() { return modVersion; }
            @Override public String mcVersion() { return mcVersion; }
            @Override public int packFormat() { return 97; }
            @Override public String loader() { return loader; }
            @Override public String loaderVersion() { return "0.20.1"; }
            @Override public File gameDir() { return new File("."); }
        };
    }

    @Test
    void comparesSemverWithBuildMetadataAndPrereleases() {
        assertTrue(UpdateChecker.compareVersions("0.1.0", "0.2.0") < 0);
        assertTrue(UpdateChecker.compareVersions("0.1.0+fabric-26.3", "0.1.10+fabric-26.3") < 0);
        assertTrue(UpdateChecker.compareVersions("0.2.0-beta.1", "0.2.0") < 0);
        assertTrue(UpdateChecker.compareVersions("0.2.0-beta.1", "0.2.0-beta.2") < 0);
        assertEquals(0, UpdateChecker.compareVersions("0.1.0", "v0.1.0+neoforge-1.21.11"));
        assertEquals(0, UpdateChecker.compareVersions("dev", "0.2.0"));
    }

    @Test
    void detectsNewerMatchingModrinthReleaseAndSkipsIncompatible() {
        String body = "["
                + "{\"id\":\"beta123\",\"version_number\":\"0.3.0-beta.1+fabric-26.3\",\"version_type\":\"beta\",\"status\":\"listed\",\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"]},"
                + "{\"id\":\"otherMc\",\"version_number\":\"0.4.0+fabric-1.21.11\",\"version_type\":\"release\",\"status\":\"listed\",\"loaders\":[\"fabric\"],\"game_versions\":[\"1.21.11\"]},"
                + "{\"id\":\"otherLoader\",\"version_number\":\"0.5.0+neoforge-26.3\",\"version_type\":\"release\",\"status\":\"listed\",\"loaders\":[\"neoforge\"],\"game_versions\":[\"26.3\"]},"
                + "{\"id\":\"archivedId\",\"version_number\":\"0.6.0+fabric-26.3\",\"version_type\":\"release\",\"status\":\"archived\",\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"]},"
                + "{\"id\":\"abc123XY\",\"version_number\":\"0.2.0+fabric-26.3\",\"version_type\":\"release\",\"status\":\"listed\",\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"]},"
                + "{\"id\":\"oldVer\",\"version_number\":\"0.1.0+fabric-26.3\",\"version_type\":\"release\",\"status\":\"listed\",\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"]}"
                + "]";
        FakeHttp fake = new FakeHttp(req -> FakeHttp.json(200, body));
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/0.1.0", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        PacksExecutors exec = new PacksExecutors();
        try {
            UpdateChecker checker = new UpdateChecker(game("0.1.0", "26.3", "fabric"), http, exec, true);
            UpdateChecker.UpdateInfo info = checker.checkNow();
            assertNotNull(info);
            assertEquals("0.1.0", info.currentVersion);
            assertEquals("0.2.0", info.latestVersion);
            assertEquals("abc123XY", info.versionId);
            assertEquals("https://modrinth.com/mod/packs/version/abc123XY", info.url);
            assertNull(fake.last().header("Authorization"));
            assertNull(fake.last().header("X-Packs-Install"));

            Settings settings = new Settings();
            assertNotNull(checker.shouldPrompt(settings));

            // Skipping the detected version suppresses prompting.
            settings.skippedUpdateVersion = "0.2.0";
            assertNull(checker.shouldPrompt(settings));

            // Different skipped version still prompts until markPrompted() is called.
            settings.skippedUpdateVersion = "0.1.5";
            assertNotNull(checker.shouldPrompt(settings));
            checker.markPrompted();
            assertNull(checker.shouldPrompt(settings));
        } finally {
            exec.shutdown();
        }
    }

    @Test
    void returnsNullWhenUpToDateOrOffline() {
        String body = "[{\"id\":\"CLIsohTJ\",\"version_number\":\"0.1.0+fabric-26.3\",\"version_type\":\"release\",\"status\":\"listed\",\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"]}]";
        FakeHttp upToDate = new FakeHttp(req -> FakeHttp.json(200, body));
        HttpPipeline http = new HttpPipeline(upToDate, "PacksMod/0.1.0", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        PacksExecutors exec = new PacksExecutors();
        try {
            UpdateChecker checker = new UpdateChecker(game("0.1.0", "26.3", "fabric"), http, exec, true);
            assertNull(checker.checkNow());
            assertNull(checker.available());

            FakeHttp offline = new FakeHttp(req -> { throw new IOException("offline"); });
            HttpPipeline offlineHttp = new HttpPipeline(offline, "PacksMod/0.1.0", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
            UpdateChecker offlineChecker = new UpdateChecker(game("0.1.0", "26.3", "fabric"), offlineHttp, exec, true);
            assertNull(offlineChecker.checkNow());
            assertNull(offlineChecker.available());
        } finally {
            exec.shutdown();
        }
    }
}
