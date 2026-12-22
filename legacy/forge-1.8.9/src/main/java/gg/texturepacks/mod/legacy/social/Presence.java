package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.player.EntityPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wires the core's PresenceService to 1.8.9 (API.md "Presence"): on joining a world our
 * presence goes out, then a heartbeat while we stay; once a second the tab list and world
 * players are handed over for lookup (batched by the core, version 4 UUIDs only, 5 minute cache).
 * Nothing happens outside a world. The pack we share is the top Packs pack of the stack.
 */
public final class Presence {
    private static final int COLLECT_EVERY_TICKS = 20;

    private static boolean inWorld;
    private static int ticks;
    private static final List<UUID> seen = new ArrayList<UUID>(64);
    private static boolean listening;

    private Presence() {
    }

    /** Every client tick (end phase). */
    public static void tick(Minecraft mc) {
        boolean now = mc.theWorld != null && mc.thePlayer != null && mc.getNetHandler() != null;
        PacksCore core = LegacyClient.coreOrNull();
        if (now && core == null) {
            LegacyClient.start();
            return;
        }
        if (core == null) return;
        if (!listening) {
            listening = true;
            LegacyApplier.get().addListener(new Runnable() {
                @Override
                public void run() {
                    updateOwnPack();
                }
            });
        }
        if (now != inWorld) {
            inWorld = now;
            ticks = 0;
            if (now) {
                updateOwnPack();
                core.auth().restoreOrRenew();
                core.presence().onWorldJoin();
            } else {
                core.presence().onWorldLeave();
                LookAtCard.reset();
                LookAtCard.clearCombat();
            }
        }
        if (!now || ticks++ % COLLECT_EVERY_TICKS != 0) return;
        TabIcons.ensure(mc);
        collect(mc, core);
    }

    private static void collect(Minecraft mc, PacksCore core) {
        seen.clear();
        NetHandlerPlayClient net = mc.getNetHandler();
        if (net != null) {
            for (NetworkPlayerInfo info : net.getPlayerInfoMap()) {
                UUID id = info.getGameProfile() == null ? null : info.getGameProfile().getId();
                if (id != null) seen.add(id);
            }
        }
        for (EntityPlayer p : mc.theWorld.playerEntities) {
            UUID id = p.getUniqueID();
            if (!seen.contains(id)) seen.add(id);
        }
        if (!seen.isEmpty()) core.presence().request(seen);
    }

    /** The slug of the top Packs pack in the selected stack (what Share My Pack shares), or null. */
    public static void updateOwnPack() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        List<String> stack = LegacyApplier.get().stack();
        String slug = null;
        for (int i = stack.size() - 1; i >= 0 && slug == null; i--) {
            String file = PackStack.fileName(stack.get(i));
            if (file == null) continue;
            Library.Entry e = core.library().byFile(file);
            if (e != null && ModCard.isValidSlug(e.slug)) slug = e.slug;
        }
        core.presence().setOwnPack(slug);
    }

    public static boolean inWorld() {
        return inWorld;
    }

    /** The Packs player behind a UUID right now, or null (a map read; queues a lookup when unknown). */
    public static PresenceDtos.User user(UUID id) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || id == null || !core.settings().showIconsOnOthers) return null;
        return core.presence().get(id);
    }
}
