package gg.texturepacks.mod.ornithe.social;

import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.platform.GlStateManager;

import java.util.UUID;

/**
 * Draws the blue/gold Packs icon before a Packs player's name in the 1.8.9 tab list, invoked from
 * {@code PlayerTabOverlayMixin}. Keeps the vanilla tab overlay class intact for VanillaHUD,
 * TierTag, and OneConfig compatibility.
 */
public final class TabIcons {
    static final String PAD = "   ";
    private static int drawn;
    private static int frame;

    private TabIcons() {
    }

    public static int frame() {
        return frame;
    }

    public static void endFrame() {
        frame++;
    }

    public static int drawn() {
        return drawn;
    }

    static int tier(PlayerInfo info) {
        if (info == null || info.getProfile() == null) return 0;
        UUID id = info.getProfile().getId();
        PresenceDtos.User user = Presence.user(id);
        if (user == null) return 0;
        return user.isEnthusiast() ? 2 : 1;
    }

    /** Returns padded display name when {@code info} is a Packs player, else null. */
    public static String padName(PlayerInfo info, String name) {
        if (name == null || tier(info) == 0) return null;
        return PAD + name;
    }

    /** Draws the 8x8 Packs icon in the leading pad space of the row. */
    public static void drawIcon(int x, int y, PlayerInfo info) {
        int tier = tier(info);
        if (tier == 0) return;
        Minecraft mc = Minecraft.getInstance();
        boolean heads = mc.isIntegratedServerRunning()
                || (mc.getNetworkHandler() != null
                && mc.getNetworkHandler().getConnection() != null
                && mc.getNetworkHandler().getConnection().isEncrypted());
        int ix = x + (heads ? 9 : 0) + 1;
        mc.getTextureManager().bind(Ui.BADGES);
        GlStateManager.enableBlend();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GuiElement.drawTexture(ix, y, tier == 2 ? 8 : 0, 0, 8, 8, 16, 8);
        drawn++;
    }
}
