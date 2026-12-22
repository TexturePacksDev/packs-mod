package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumChatFormatting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Wires the core's PresenceService to 1.7.10 (API.md "Presence"): on joining a world our
 * presence goes out, then a heartbeat while we stay; once a second the world players are handed
 * over for lookup (batched by the core, version 4 UUIDs only, 5 minute cache). Because 1.7.10's
 * {@code GuiPlayerInfo} holds only a player name (no {@code GameProfile}/UUID), we also keep a
 * per-world lowercase-name to UUID map so the tab list can resolve Packs players.
 */
public final class Presence {
    private static final int COLLECT_EVERY_TICKS = 20;

    private static boolean inWorld;
    private static int ticks;
    private static final List<UUID> seen = new ArrayList<UUID>(64);
    private static final Map<String, UUID> nameToUuid = new HashMap<String, UUID>(64);
    private static boolean listening;

    private Presence() {
    }

    /** Clears per-world presence state. */
    public static void reset() {
        inWorld = false;
        ticks = 0;
        seen.clear();
        nameToUuid.clear();
        LookAtCard.reset();
        LookAtCard.clearCombat();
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
                nameToUuid.clear();
                updateOwnPack();
                core.auth().restoreOrRenew();
                core.presence().onWorldJoin();
            } else {
                nameToUuid.clear();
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
        if (mc.thePlayer != null) {
            UUID selfId = mc.thePlayer.getUniqueID();
            registerNameUuid(mc.thePlayer.getCommandSenderName(), selfId);
            if (selfId != null && !seen.contains(selfId)) seen.add(selfId);
        }
        if (mc.theWorld != null && mc.theWorld.playerEntities != null) {
            for (Object o : mc.theWorld.playerEntities) {
                if (!(o instanceof EntityPlayer)) continue;
                EntityPlayer p = (EntityPlayer) o;
                UUID id = p.getUniqueID();
                registerNameUuid(p.getCommandSenderName(), id);
                if (id != null && !seen.contains(id)) seen.add(id);
            }
        }
        if (!seen.isEmpty()) core.presence().request(seen);
    }

    private static String normalizeName(String name) {
        if (name == null) return null;
        String stripped = EnumChatFormatting.getTextWithoutFormattingCodes(name);
        return stripped == null ? null : stripped.toLowerCase(Locale.ROOT);
    }

    /** Records a player name to UUID mapping for the current world (used by tab list icons). */
    public static void registerNameUuid(String name, UUID id) {
        String key = normalizeName(name);
        if (key == null || id == null) return;
        nameToUuid.put(key, id);
    }

    /** Resolves a UUID for a player name seen in the current world, or null if unknown. */
    public static UUID uuidForName(String name) {
        String key = normalizeName(name);
        if (key == null) return null;
        return nameToUuid.get(key);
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
