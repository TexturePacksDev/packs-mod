package gg.texturepacks.mod.legacy.social;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiPlayerInfo;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.UUID;

/**
 * The Packs icon before a Packs player's name in the 1.7.10 tab list (green, gold for Pack
 * Enthusiasts), without mixins or access transformers.
 * <p>
 * 1.7.10 has no {@code GuiPlayerTabOverlay}; Forge posts {@code RenderGameOverlayEvent.Pre}
 * with {@code ElementType.PLAYER_LIST} right before {@code GuiIngameForge.renderPlayerList}
 * draws the list. If another mod already canceled that event, Packs steps aside and records the
 * status; otherwise Packs cancels vanilla's draw and renders the exact same 1.7.10 grid with the
 * 8 px Packs icon placed left of Packs players' names (resolved via {@link Presence#uuidForName}).
 */
public final class TabIcons {
    private static String status = "not in a world yet";
    private static boolean active;
    private static int drawn;

    public TabIcons() {
    }

    /** No-op in 1.7.10 (kept for compatibility with the shared legacy callers). */
    public static void ensure(Minecraft mc) {
    }

    /** No-op in 1.7.10 (kept for compatibility with smoke checks). */
    public static void forget() {
    }

    /** "on", or why the icons are off (diagnostics). */
    public static String status() {
        return status;
    }

    /** Icons drawn this session (smoke checks). */
    public static int drawn() {
        return drawn;
    }

    /** True when Packs handled the most recent tab list render without cancellation. */
    public static boolean active() {
        return active;
    }

    /** Compatibility alias for {@link #active()}. */
    public static boolean installed() {
        return active;
    }

    /** 0 not a Packs player (or icons off), 1 Packs player, 2 Pack Enthusiast. */
    static int tier(GuiPlayerInfo info) {
        if (info == null || info.name == null) return 0;
        UUID id = Presence.uuidForName(info.name);
        PresenceDtos.User user = Presence.user(id);
        if (user == null) return 0;
        return user.isEnthusiast() ? 2 : 1;
    }

    @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
    public void onRenderPlayerList(RenderGameOverlayEvent.Pre event) {
        if (event.type != RenderGameOverlayEvent.ElementType.PLAYER_LIST) return;
        if (event.isCanceled()) {
            active = false;
            status = "off (canceled by another mod)";
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null || mc.thePlayer.sendQueue == null) return;
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || !core.settings().showIconsOnOthers) {
            active = false;
            status = core == null ? "off (not ready)" : "off (setting disabled)";
            return;
        }
        active = true;
        status = "on";
        event.setCanceled(true);
        try {
            renderPlayerList(mc, event.resolution.getScaledWidth());
        } finally {
            MinecraftForge.EVENT_BUS.post(new RenderGameOverlayEvent.Post(event, RenderGameOverlayEvent.ElementType.PLAYER_LIST));
        }
    }

    private static void renderPlayerList(Minecraft mc, int width) {
        ScoreObjective scoreobjective = mc.theWorld.getScoreboard().func_96539_a(0);
        NetHandlerPlayClient handler = mc.thePlayer.sendQueue;
        FontRenderer font = mc.fontRenderer;

        mc.mcProfiler.startSection("playerList");
        List players = handler.playerInfoList;
        int maxPlayers = handler.currentServerMaxPlayers;
        int rows = maxPlayers;
        int columns = 1;

        for (columns = 1; rows > 20; rows = (maxPlayers + columns - 1) / columns) {
            columns++;
        }

        int columnWidth = 300 / columns;
        if (columnWidth > 150) {
            columnWidth = 150;
        }

        int left = (width - columns * columnWidth) / 2;
        byte border = 10;
        Gui.drawRect(left - 1, border - 1, left + columnWidth * columns, border + 9 * rows, Integer.MIN_VALUE);

        for (int i = 0; i < maxPlayers; i++) {
            int xPos = left + i % columns * columnWidth;
            int yPos = border + i / columns * 9;
            Gui.drawRect(xPos, yPos, xPos + columnWidth - 1, yPos + 8, 553648127);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glEnable(GL11.GL_ALPHA_TEST);

            if (i < players.size()) {
                GuiPlayerInfo player = (GuiPlayerInfo) players.get(i);
                ScorePlayerTeam team = mc.theWorld.getScoreboard().getPlayersTeam(player.name);
                String displayName = ScorePlayerTeam.formatPlayerName(team, player.name);

                int tier = tier(player);
                int nameX = xPos;
                if (tier > 0) {
                    mc.getTextureManager().bindTexture(Ui.BADGES);
                    GL11.glEnable(GL11.GL_BLEND);
                    OpenGlHelper.glBlendFunc(770, 771, 1, 0);
                    GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                    Ui.drawModalRectWithCustomSizedTexture(xPos + 1, yPos, tier == 2 ? 8 : 0, 0, 8, 8, 16, 8);
                    GL11.glDisable(GL11.GL_BLEND);
                    nameX = xPos + 11;
                    drawn++;
                }

                font.drawStringWithShadow(displayName, nameX, yPos, 16777215);

                if (scoreobjective != null) {
                    int endX = nameX + font.getStringWidth(displayName) + 5;
                    int maxX = xPos + columnWidth - 12 - 5;

                    if (maxX - endX > 5) {
                        Score score = scoreobjective.getScoreboard().func_96529_a(player.name, scoreobjective);
                        String scoreDisplay = EnumChatFormatting.YELLOW + "" + score.getScorePoints();
                        font.drawStringWithShadow(scoreDisplay, maxX - font.getStringWidth(scoreDisplay), yPos, 16777215);
                    }
                }

                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                mc.getTextureManager().bindTexture(Gui.icons);
                int pingIndex = 4;
                int ping = player.responseTime;
                if (ping < 0) pingIndex = 5;
                else if (ping < 150) pingIndex = 0;
                else if (ping < 300) pingIndex = 1;
                else if (ping < 600) pingIndex = 2;
                else if (ping < 1000) pingIndex = 3;

                drawPingIcon(xPos + columnWidth - 12, yPos, 0, 176 + pingIndex * 8, 10, 8, 100.0D);
            }
        }
        mc.mcProfiler.endSection();
    }

    private static void drawPingIcon(int x, int y, int u, int v, int w, int h, double z) {
        float f = 0.00390625F;
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(x, y + h, z, u * f, (v + h) * f);
        tessellator.addVertexWithUV(x + w, y + h, z, (u + w) * f, (v + h) * f);
        tessellator.addVertexWithUV(x + w, y, z, (u + w) * f, v * f);
        tessellator.addVertexWithUV(x, y, z, u * f, v * f);
        tessellator.draw();
    }
}
