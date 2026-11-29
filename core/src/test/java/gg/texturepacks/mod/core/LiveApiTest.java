package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.http.UrlConnectionHttp;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.tasks.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public {@code /mod/v1} routes on the live server, through the same pipeline the game uses.
 * Skipped unless {@code -Ppacks.live=true} ({@code ./gradlew :core:test --tests '*LiveApiTest' -Ppacks.live=true}).
 * Read-only apart from one prepare call (never counts against a cap) and one sign-in challenge
 * (a 30 second Redis key). Prints what it saw, so the run log is the evidence.
 */
@EnabledIfSystemProperty(named = "packs.live", matches = "true")
class LiveApiTest {
    private static final String UA = "PacksMod/0.1.0 (Minecraft 26.3; fabric; +https://texturepacks.gg)";

    private final HttpPipeline http = new HttpPipeline(new UrlConnectionHttp(), UA,
            Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
    private final ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, UUID.randomUUID().toString());

    private static void log(String line) {
        System.out.println("[live] " + line);
    }

    @Test
    void publicRoutesAnswerInTheContractShapes() throws Exception {
        ModConfig config = api.config();
        log("config minModVersion=" + config.minModVersion + " install=" + config.features.install
                + " free=" + config.limits.free.packs + " member=" + config.limits.member.packs + " site=" + config.links.site);
        assertNotNull(config.minModVersion);
        assertTrue(ModConfig.isTrustedLink(config.links.site));

        Catalog.Home home = api.home(97);
        StringBuilder sections = new StringBuilder();
        for (Catalog.Section s : home.sections) {
            sections.append(s.id).append('(').append(s.title).append(", ").append(s.items.size())
                    .append(s.query != null ? ", query" : "").append(") ");
        }
        log("home fmt=97: " + sections);
        assertFalse(home.sections.isEmpty());

        Catalog.Page page = api.packs(PackQuery.popular().withLimit(2));
        log("packs popular limit=2: total=" + page.total + " first=" + page.items.get(0).slug + " next=" + (page.next != null));
        assertEquals(2, page.items.size());
        assertNotNull(page.next);
        Catalog.Page second = api.packs(PackQuery.popular().withLimit(2).withCursor(page.next));
        log("page 2: " + second.items.get(0).slug + ", " + second.items.get(1).slug);
        assertFalse(second.items.get(0).slug.equals(page.items.get(0).slug));

        Catalog.Page search = api.packs(PackQuery.popular().withQuery("dewier").withLimit(5));
        log("search dewier: total=" + search.total);
        assertTrue(search.total > 0);

        Catalog.Detail detail = api.pack("dewier-140k", 97);
        log("detail dewier-140k fmt=97: install=" + detail.install.mode + "/" + detail.install.ready + " size=" + detail.size
                + " shots=" + detail.screenshots.size() + " items=" + detail.items.size() + " related=" + detail.related.size());
        assertEquals("convert", detail.install.mode);
        log("detail dewier-140k description: " + detail.description);
        String text = detail.description == null ? "" : detail.description.toLowerCase(java.util.Locale.ROOT);
        assertFalse(text.contains("harvest") || text.contains("discord.com/channels") || text.contains("mediafire"),
                "the Discord import note must not reach the game");

        for (String url : Arrays.asList(detail.card.thumb, detail.card.icon)) {
            HttpResponse img = http.execute(HttpRequest.get(url).build());
            DecodedImage decoded = new ImageIoDecoder().decode(img.body);
            log("img " + img.status + " " + img.contentType() + " " + img.body.length + " B " + decoded.width + "x" + decoded.height
                    + " cache=" + img.header("cache-control"));
            assertEquals(200, img.status);
        }

        InstallDtos.Prepare prepare = api.prepare("dewier-140k", 97, null);
        log("prepare dewier-140k fmt=97 (no token): state=" + prepare.state + " eta=" + prepare.etaSeconds);
        assertNotNull(prepare.state);

        try {
            api.install("dewier-140k", 97, null, 0);
            throw new AssertionError("install without a token must be refused");
        } catch (ApiException e) {
            log("install without a token: " + e.status + " " + e.code);
            assertEquals(401, e.status);
            assertEquals("sign-in-required", e.code);
        }

        Catalog.Identify identify = api.identify(Collections.singletonList(detail.card.sha256));
        ModCard match = identify.matches.get(detail.card.sha256);
        log("identify " + detail.card.sha256.substring(0, 12) + "...: " + (match == null ? "no match" : match.slug));

        Catalog.Filters filters = api.filters();
        log("filters: resolutions=" + filters.resolutions.size() + " tags=" + filters.tags.size() + " sorts=" + filters.sortIds);
        assertTrue(filters.sortIds.contains("popular"));
    }

    /** The sign-in join id: does the server compute the same value the mod joins with (API.md step 2)? */
    @Test
    void challengeJoinIdMatchesTheContract() throws Exception {
        AuthDtos.ChallengeRequest request = new AuthDtos.ChallengeRequest();
        request.uuid = "069a79f4-44e9-4726-a5be-fca90e38aaf5";
        request.name = "Notch";
        request.installId = UUID.randomUUID().toString();
        request.client = new AuthDtos.Client();
        request.client.mc = "26.3";
        request.client.loader = "fabric";
        request.client.loaderVersion = "0.20.1";
        request.client.mod = "0.1.0";
        request.client.os = "windows";
        AuthDtos.Challenge challenge = api.authChallenge(request);
        String ours = AuthService.serverIdFor(challenge.challengeId);
        boolean same = ours.equals(challenge.serverId);
        log("challenge id length " + challenge.challengeId.length() + ", expiresIn " + challenge.expiresIn
                + ", server join id " + (same ? "MATCHES" : "DIFFERS FROM") + " minecraftDigest(\"texturepacks.gg/mod:\" + challengeId)");
        assertTrue(challenge.challengeId.matches("[A-Za-z0-9._~-]{8,256}"));
        // Fixed on the backend 2026-11-08 (packs-backend ef68eea): a mismatch means real sign-in is broken again.
        assertTrue(same, "the server's join id must be minecraftDigest(texturepacks.gg/mod: + challengeId)");
    }
}
