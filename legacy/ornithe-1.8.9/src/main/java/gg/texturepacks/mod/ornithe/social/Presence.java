package gg.texturepacks.mod.ornithe.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.entity.living.player.PlayerEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wires {@code PresenceService} to Ornithe 1.8.9 worlds and tab lists. */
public final class Presence {
    private static final int COLLECT_EVERY_TICKS = 20;

    private static boolean inWorld;
    private static int ticks;
    private static final List<UUID> seen = new ArrayList<UUID>(64);
    private static boolean listening;

    private Presence() {
    }

    public static void tick(Minecraft mc) {
        boolean now = mc.world != null && mc.player != null && mc.getNetworkHandler() != null;
        PacksCore core = OrnitheClient.coreOrNull();
        if (now && core == null) {
            OrnitheClient.start();
            return;
        }
        if (core == null) return;
        if (!listening) {
            listening = true;
            OrnitheApplier.get().addListener(new Runnable() {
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
        collect(mc, core);
    }

    private static void collect(Minecraft mc, PacksCore core) {
        seen.clear();
        ClientPlayNetworkHandler net = mc.getNetworkHandler();
        if (net != null) {
            for (PlayerInfo info : net.getOnlinePlayers()) {
                UUID id = info.getProfile() == null ? null : info.getProfile().getId();
                if (id != null) seen.add(id);
            }
        }
        for (PlayerEntity p : mc.world.players) {
            UUID id = p.getUuid();
            if (!seen.contains(id)) seen.add(id);
        }
        if (!seen.isEmpty()) core.presence().request(seen);
    }

    public static void updateOwnPack() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return;
        List<String> stack = OrnitheApplier.get().stack();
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

    public static PresenceDtos.User user(UUID id) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null || id == null || !core.settings().showIconsOnOthers) return null;
        return core.presence().get(id);
    }
}
