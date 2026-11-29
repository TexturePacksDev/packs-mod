package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.UUID;

/**
 * The Packs icon before a Packs player's name in the 1.8.9 tab list (green, gold for Pack
 * Enthusiasts), without mixins or access transformers.
 * <p>
 * The HUD ({@code GuiIngame}, Forge's {@code GuiIngameForge}) keeps its tab list in one field and
 * calls it through virtual methods. Once a second in a world, if that field holds exactly
 * vanilla's {@code GuiPlayerTabOverlay} (not a subclass another mod put there), Packs puts its own
 * subclass in its place, copying the old one's state (the server's header and footer). The
 * subclass changes two things and only while the list is drawn: {@code getPlayerName} puts three
 * spaces (12 px in the vanilla font) before a Packs player's name, so vanilla measures and lays
 * out the columns with room for the icon; {@code drawPing}, which vanilla calls last for every
 * row with the row's left edge, draws the 8 px icon in that room. Everything else is vanilla's
 * code. If another mod replaced the tab list (before or after), or the field cannot be found,
 * there are no tab list icons and nothing else changes.
 */
public final class TabIcons {
    /** Three spaces: 12 px, an 8 px icon with 1 px before it and 3 px before the name. */
    static final String PAD = "   ";

    private static Field field;
    private static boolean broken;
    /** The HUD we last looked at, and what we found there. */
    private static GuiIngame checked;
    private static String status = "not in a world yet";
    private static int drawn;

    private TabIcons() {
    }

    /** Once a second in a world (client thread). */
    public static void ensure(Minecraft mc) {
        if (broken) return;
        GuiIngame gui = mc.ingameGUI;
        if (gui == null) return;
        try {
            if (field == null) field = findField();
            if (field == null) {
                broken = true;
                status = "off (the HUD has no tab list field)";
                Log.info("Packs: no tab list icons (the HUD has no tab list field)");
                return;
            }
            Object current = field.get(gui);
            if (current instanceof Overlay) {
                checked = gui;
                status = "on";
                return;
            }
            if (gui == checked) {
                // Already decided for this HUD: another mod's list stays, also one put there after ours.
                if ("on".equals(status)) {
                    status = "off (another mod's tab list: " + (current == null ? "none" : current.getClass().getName()) + ")";
                    Log.info("Packs: no tab list icons, " + status);
                }
                return;
            }
            checked = gui;
            if (current == null || current.getClass() != GuiPlayerTabOverlay.class) {
                status = "off (another mod's tab list: " + (current == null ? "none" : current.getClass().getName()) + ")";
                Log.info("Packs: no tab list icons, " + status);
                return;
            }
            Overlay ours = new Overlay(mc, gui);
            copyState((GuiPlayerTabOverlay) current, ours);
            field.set(gui, ours);
            if (field.get(gui) != ours || gui.getTabList() != ours) {
                field.set(gui, current);
                status = "off (the tab list could not be replaced)";
                broken = true;
                return;
            }
            status = "on";
            Log.info("Packs: tab list icons on");
        } catch (Throwable t) {
            broken = true;
            status = "off (" + t.getClass().getSimpleName() + ")";
            Log.warn("Packs: no tab list icons: " + t);
        }
    }

    /** The HUD's tab list field, found by type (its name differs between dev and SRG names). */
    private static Field findField() {
        for (Field f : GuiIngame.class.getDeclaredFields()) {
            if (f.getType() == GuiPlayerTabOverlay.class && !Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    /** Copies the per-world state (header, footer, timers) of vanilla's list into ours. */
    private static void copyState(GuiPlayerTabOverlay from, GuiPlayerTabOverlay to) throws IllegalAccessException {
        for (Field f : GuiPlayerTabOverlay.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isStatic(m) || Modifier.isFinal(m)) continue;
            f.setAccessible(true);
            f.set(to, f.get(from));
        }
    }

    /** Forgets the HUD that was looked at, so the next {@link #ensure} decides again (smoke checks). */
    public static void forget() {
        checked = null;
    }

    /** "on", or why the icons are off (diagnostics). */
    public static String status() {
        return status;
    }

    /** Icons drawn this session (smoke checks). */
    public static int drawn() {
        return drawn;
    }

    /** True when the tab list in the HUD is ours (smoke checks). */
    public static boolean installed() {
        GuiIngame gui = Minecraft.getMinecraft().ingameGUI;
        return gui != null && gui.getTabList() instanceof Overlay;
    }

    /** 0 not a Packs player (or icons off), 1 Packs player, 2 Pack Enthusiast. */
    static int tier(NetworkPlayerInfo info) {
        if (info == null || info.getGameProfile() == null) return 0;
        UUID id = info.getGameProfile().getId();
        PresenceDtos.User user = Presence.user(id);
        if (user == null) return 0;
        return user.isEnthusiast() ? 2 : 1;
    }

    /** Vanilla's tab list with room for the Packs icon before Packs players' names. */
    static final class Overlay extends GuiPlayerTabOverlay {
        private final Minecraft mc;
        private boolean rendering;

        Overlay(Minecraft mc, GuiIngame gui) {
            super(mc, gui);
            this.mc = mc;
        }

        @Override
        public void renderPlayerlist(int width, Scoreboard scoreboard, ScoreObjective objective) {
            rendering = true;
            try {
                super.renderPlayerlist(width, scoreboard, objective);
            } finally {
                rendering = false;
            }
        }

        @Override
        public String getPlayerName(NetworkPlayerInfo info) {
            String name = super.getPlayerName(info);
            // Only while the list is drawn: other callers get vanilla's name.
            return rendering && tier(info) > 0 ? PAD + name : name;
        }

        /** Vanilla calls this last for each row, with the row's left edge (before the head). */
        @Override
        protected void drawPing(int columnWidth, int x, int y, NetworkPlayerInfo info) {
            super.drawPing(columnWidth, x, y, info);
            if (!rendering) return;
            int tier = tier(info);
            if (tier == 0) return;
            // Heads are drawn on a singleplayer world or an online-mode (encrypted) server, as in
            // renderPlayerlist; the name, and our room, start 9 px further then.
            boolean heads = mc.isIntegratedServerRunning()
                    || (mc.getNetHandler() != null && mc.getNetHandler().getNetworkManager().getIsencrypted());
            int ix = x + (heads ? 9 : 0) + 1;
            mc.getTextureManager().bindTexture(Ui.BADGES);
            GlStateManager.enableBlend();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            Gui.drawModalRectWithCustomSizedTexture(ix, y, tier == 2 ? 8 : 0, 0, 8, 8, 16, 8);
            drawn++;
        }
    }
}
