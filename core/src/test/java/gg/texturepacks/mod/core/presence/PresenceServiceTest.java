package gg.texturepacks.mod.core.presence;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresenceServiceTest {
    private final ManualClock clock = new ManualClock();
    private boolean showIcons = true;
    private boolean sharePack = true;
    private boolean signedIn = true;

    /** Answers every presence call: uuids starting with "aaaa" are Packs players. */
    private final FakeHttp fake = new FakeHttp(r -> {
        JsonObject body = Json.parseObjectOrNull(new String(r.body, Json.UTF8));
        StringBuilder users = new StringBuilder();
        for (JsonElement e : (JsonArray) body.get("uuids")) {
            String id = e.getAsString();
            if (!id.startsWith("aaaa")) continue;
            if (users.length() > 0) users.append(',');
            users.append('"').append(id).append("\":{\"t\":\"enthusiast\",\"c\":\"gold\",\"pack\":{\"slug\":\"flxme-50k\",\"title\":\"Flxme 50k\"}}");
        }
        return FakeHttp.json(200, "{\"ttl\":300,\"users\":{" + users + "}}");
    });

    private PresenceService service() {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install");
        PresenceService service = new PresenceService(api, clock, Runnable::run, MainThread.DIRECT, clock, new PresenceService.Preferences() {
            @Override
            public boolean showIconsOnOthers() {
                return showIcons;
            }

            @Override
            public boolean sharePack() {
                return sharePack;
            }

            @Override
            public boolean signedIn() {
                return signedIn;
            }
        });
        ModConfig config = ModConfig.defaults();
        config.presence.maxBatch = 50;
        service.setConfig(config);
        return service;
    }

    private static UUID v4(String prefix, int i) {
        String hex = String.format("%s%028x", prefix, i);
        hex = hex.substring(0, 32);
        // version 4, IETF variant
        String s = hex.substring(0, 12) + "4" + hex.substring(13, 16) + "8" + hex.substring(17);
        return UUID.fromString(s.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
    }

    private List<JsonArray> calls() {
        List<JsonArray> out = new ArrayList<JsonArray>();
        for (HttpRequest r : fake.requests) {
            out.add((JsonArray) Json.parseObjectOrNull(new String(r.body, Json.UTF8)).get("uuids"));
        }
        return out;
    }

    @Test
    void lookupsAreBatchedAndCached() {
        PresenceService presence = service();
        final int[] changes = {0};
        presence.addListener(() -> changes[0]++);
        UUID member = v4("aaaa", 1);
        UUID other = v4("bbbb", 2);
        assertNull(presence.get(member), "unknown yet: queued, not blocking");
        assertNull(presence.get(other));
        assertEquals(0, fake.calls.get());

        clock.advance(300);
        assertEquals(1, fake.calls.get(), "both lookups went out in one call");
        assertEquals(2, calls().get(0).size());
        assertEquals(1, changes[0]);
        assertNotNull(presence.get(member));
        assertTrue(presence.get(member).isEnthusiast());
        assertEquals("flxme-50k", presence.get(member).pack.slug);
        assertNull(presence.get(other), "absent means not a Packs player");

        // Cached (absent players too): no new call within the TTL.
        clock.advance(60_000);
        presence.get(member);
        presence.get(other);
        clock.advance(1_000);
        assertEquals(1, fake.calls.get());

        // After the TTL a lookup is queued again.
        clock.advance(300_000);
        presence.get(member);
        clock.advance(1_000);
        assertEquals(2, fake.calls.get());
    }

    @Test
    void batchesAreCappedAndRateLimited() {
        PresenceService service = service();
        service.onWorldJoin();
        List<UUID> crowd = new ArrayList<UUID>();
        for (int i = 0; i < 120; i++) crowd.add(v4("cccc", i));
        service.request(crowd);
        clock.advance(300);
        assertEquals(1, fake.calls.get());
        assertEquals(50, calls().get(0).size(), "maxBatch from config");

        clock.advance(1_000);
        assertEquals(1, fake.calls.get(), "at most one call every 6 s");
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS);
        assertEquals(2, fake.calls.get());
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS);
        assertEquals(3, fake.calls.get());
        assertEquals(20, calls().get(2).size());
        clock.advance(60_000);
        assertEquals(3, fake.calls.get(), "nothing left to look up");
    }

    @Test
    void onlyVersion4UuidsAreLookedUp() {
        PresenceService service = service();
        UUID npc = UUID.nameUUIDFromBytes("OfflinePlayer:Bot".getBytes()); // version 3
        assertNull(service.get(npc));
        service.request(Collections.singletonList(new UUID(0x1234L << 16 | 0x2000L, 0x8000000000000000L))); // version 2
        clock.advance(10_000);
        assertEquals(0, fake.calls.get());
    }

    @Test
    void optOutStopsLookups() {
        showIcons = false;
        PresenceService service = service();
        assertNull(service.get(v4("aaaa", 3)));
        clock.advance(10_000);
        assertEquals(0, fake.calls.get());
    }

    @Test
    void heartbeatAnnouncesOurPackOnlyWhenShared() {
        PresenceService service = service();
        service.setOwnPack("flxme-50k");
        service.onWorldJoin();
        clock.advance(300);
        assertEquals(1, fake.calls.get());
        assertTrue(new String(fake.last().body, Json.UTF8).contains("\"pack\":{\"slug\":\"flxme-50k\"}"));

        sharePack = false;
        clock.advance(90_000);
        assertEquals(2, fake.calls.get());
        assertFalse(new String(fake.last().body, Json.UTF8).contains("flxme-50k"));

        service.onWorldLeave();
        clock.advance(10 * 90_000);
        assertEquals(2, fake.calls.get(), "no heartbeat outside a world");
    }

    @Test
    void heartbeatsStopWithoutATokenOrWhenTheServerSwitchedPresenceOff() {
        PresenceService service = service();
        signedIn = false;
        service.onWorldJoin();
        clock.advance(5 * 90_000);
        assertEquals(0, fake.calls.get(), "a signed-out player with nothing to look up sends nothing");

        signedIn = true;
        ModConfig off = ModConfig.defaults();
        off.features.presence = false;
        service.setConfig(off);
        clock.advance(5 * 90_000);
        assertEquals(0, fake.calls.get(), "the kill switch stops heartbeats");

        service.setConfig(ModConfig.defaults());
        clock.advance(90_000);
        assertEquals(1, fake.calls.get(), "back on: heartbeats resume");
        service.onWorldLeave();
    }

    @Test
    void failuresBackOffAndRetry() {
        PresenceService service = service();
        service.onWorldJoin();
        fake.setHandler(r -> FakeHttp.withHeader(FakeHttp.json(429, "{\"error\":\"rate-limited\",\"retryAfterSeconds\":20}"), "Retry-After", "20"));
        UUID member = v4("aaaa", 9);
        service.get(member);
        clock.advance(300);
        assertEquals(1, fake.calls.get());
        clock.advance(10_000);
        assertEquals(1, fake.calls.get(), "paused for Retry-After");
        fake.setHandler(r -> FakeHttp.json(200, "{\"ttl\":300,\"users\":{\"" + member + "\":{\"t\":\"member\"}}}"));
        clock.advance(15_000);
        assertEquals(2, fake.calls.get());
        assertNotNull(service.get(member));
    }
}
