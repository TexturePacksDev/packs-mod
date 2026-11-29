package gg.texturepacks.mod.social;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wires the core's {@code PresenceService} to the game (API.md "Presence"): on joining a world
 * our presence goes out and then a heartbeat every {@code heartbeatSeconds} while we stay; once a
 * second the players in the tab list and nearby are handed over for lookup (the service batches
 * them, version 4 UUIDs only, and caches answers for five minutes). Nothing happens outside a
 * world (title screen, menus). The pack we share is the top Packs pack of the selected stack.
 */
public final class PresenceClient {
    private static final int COLLECT_EVERY_TICKS = 20;

    private static boolean inWorld;
    private static int ticks;
    private static final List<UUID> seen = new ArrayList<UUID>(64);
    private static boolean listening;

    private PresenceClient() {
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        boolean now = mc.level != null && mc.player != null && mc.getConnection() != null;
        PacksCore core = PacksClient.coreOrNull();
        if (now && core == null) {
            // In a world the core is needed for icons; it builds on its own thread.
            PacksClient.start();
            return;
        }
        if (core == null) return;
        if (!listening) {
            listening = true;
            PackApplier.get().addListener(PresenceClient::updateOwnPack);
        }
        if (now != inWorld) {
            inWorld = now;
            ticks = 0;
            if (now) {
                updateOwnPack();
                // The server's switches and limits for this session (once; the prewarm may have done it).
                core.refreshConfigIfStale();
                // A stored sign-in lets the heartbeat announce us; one near or past its expiry is
                // renewed silently (Mojang join, never the browser), so the icon does not vanish a
                // day after Packs was last opened.
                core.auth().restoreOrRenew();
                core.presence().onWorldJoin();
            } else {
                core.presence().onWorldLeave();
                Badges.clear();
                LookAtCard.reset();
            }
        }
        if (!now || ticks++ % COLLECT_EVERY_TICKS != 0) return;
        collect(mc, core);
    }

    /** The players in the tab list and in the world, handed to the service for lookup. */
    private static void collect(Minecraft mc, PacksCore core) {
        seen.clear();
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            for (PlayerInfo info : connection.getOnlinePlayers()) {
                UUID id = Badges.profileId(info);
                if (id != null) seen.add(id);
            }
        }
        for (Player p : mc.level.players()) {
            UUID id = p.getUUID();
            if (!seen.contains(id)) seen.add(id);
        }
        if (!seen.isEmpty()) core.presence().request(seen);
    }

    /** The slug of the top Packs pack in the selected stack (what Share My Pack shares), or null. */
    public static void updateOwnPack() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        List<String> stack = PackApplier.get().stack();
        String slug = null;
        for (int i = stack.size() - 1; i >= 0 && slug == null; i--) {
            String file = PackStack.fileName(stack.get(i));
            if (file == null) continue;
            Library.Entry e = core.library().byFile(file);
            if (e != null && ModCard.isValidSlug(e.slug)) slug = e.slug;
        }
        core.presence().setOwnPack(slug);
    }

    /** True while in a world (tests, the Players tab). */
    public static boolean inWorld() {
        return inWorld;
    }

    /** The Packs player behind a UUID right now, or null (map read; queues a lookup when unknown). */
    public static PresenceDtos.User user(UUID id) {
        PacksCore core = PacksClient.coreOrNull();
        return core == null || id == null ? null : core.presence().get(id);
    }
}
