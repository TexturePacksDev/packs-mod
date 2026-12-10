package gg.texturepacks.mod.gui.compat;

import com.mojang.authlib.GameProfile;
import gg.texturepacks.mod.core.util.Log;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.net.URI;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Supplier;
//? if >=26.3 {
import com.mojang.blaze3d.Blaze3D;
//?} elif >=1.21.11 {
/*import net.minecraft.util.Util;
*///?} else {
/*import net.minecraft.Util;
*///?}
//? if >=26.1 {
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.world.entity.player.PlayerSkin;
//?} elif >=1.21.9 {
/*import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.world.entity.player.PlayerSkin;
*///?} else {
/*import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.PlayerSkin;
*///?}
//? if >=1.21.9 {
import net.minecraft.network.chat.FontDescription;
//?}

/**
 * Single version-compatibility gateway for Minecraft client APIs whose signatures or homes change
 * across versions: screens, overlays, narration, toasts, OS opener, Ctrl, player skins/profiles,
 * custom icon font styles, slot highlights, and version feature flags.
 */
public final class Mc {
    /** Our toasts stay 5 s, like vanilla's system toasts. */
    private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId(5000L);
    private static final Identifier HIGHLIGHT_BACK = Identifier.withDefaultNamespace("container/slot_highlight_back");
    private static final Identifier HIGHLIGHT_FRONT = Identifier.withDefaultNamespace("container/slot_highlight_front");

    private static GameProfile faceProfile;
    private static Supplier<PlayerSkin> faceSkin;

    private Mc() {
    }

    // ------------------------------------------------------------------ screens & overlays

    public static Screen currentScreen(Minecraft mc) {
        //? if >=26.2 {
        return mc.gui.screen();
        //?} else {
        /*return mc.screen;
        *///?}
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        //? if >=26.2 {
        mc.gui.setScreen(screen);
        //?} else {
        /*mc.setScreen(screen);
        *///?}
    }

    public static Overlay overlay(Minecraft mc) {
        //? if >=26.2 {
        return mc.gui.overlay();
        //?} else {
        /*return mc.getOverlay();
        *///?}
    }

    public static void setOverlay(Minecraft mc, Overlay overlay) {
        //? if >=26.2 {
        mc.gui.setOverlay(overlay);
        //?} else {
        /*mc.setOverlay(overlay);
        *///?}
    }

    public static boolean hasOverlay(Minecraft mc) {
        return overlay(mc) != null;
    }

    // ------------------------------------------------------------------ narration & feature flags

    public static void narrate(Component text) {
        if (text == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getNarrator() == null || !mc.getNarrator().isActive()) return;
        //? if >=1.21.6 {
        mc.getNarrator().saySystemNow(text);
        //?} else {
        /*mc.getNarrator().sayNow(text);
        *///?}
    }

    /** True where the game chooses a block's render layer from its texture alpha (26.1+). */
    public static boolean textureAlphaRenderLayer() {
        //? if >=26.1 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /** True when the item is a spear (1.21.11+ item tag). */
    public static boolean isSpear(ItemStack stack) {
        //? if >=1.21.11 {
        return stack != null && stack.is(net.minecraft.tags.ItemTags.SPEARS);
        //?} else {
        /*return false;
        *///?}
    }

    // ------------------------------------------------------------------ font & profiles

    /** White shadowless style referencing a custom bitmap icon font (for tab list / name tags). */
    public static Style iconStyle(Identifier fontId) {
        //? if >=1.21.11 {
        return Style.EMPTY.withFont(new FontDescription.Resource(fontId)).withColor(ChatFormatting.WHITE).withoutShadow();
        //?} elif >=1.21.9 {
        /*return Style.EMPTY.withFont(new FontDescription.Resource(fontId)).withColor(ChatFormatting.WHITE).withShadowColor(0);
        *///?} elif >=1.21.4 {
        /*return Style.EMPTY.withFont(fontId).withColor(ChatFormatting.WHITE).withShadowColor(0);
        *///?} else {
        /*return Style.EMPTY.withFont(fontId).withColor(ChatFormatting.WHITE);
        *///?}
    }

    public static UUID profileId(PlayerInfo info) {
        //? if >=1.21.9 {
        return info.getProfile().id();
        //?} else {
        /*return info.getProfile().getId();
        *///?}
    }

    public static String profileName(PlayerInfo info) {
        //? if >=1.21.9 {
        return info.getProfile().name();
        //?} else {
        /*return info.getProfile().getName();
        *///?}
    }

    // ------------------------------------------------------------------ slot highlights

    public static void slotHighlightBack(Gfx g, int x, int y, int scale) {
        //? if >=1.21.2 {
        g.sprite(HIGHLIGHT_BACK, x - 3 * scale, y - 3 * scale, 24 * scale, 24 * scale);
        //?}
    }

    public static void slotHighlightFront(Gfx g, int x, int y, int slotSize, int scale) {
        //? if >=1.21.2 {
        g.sprite(HIGHLIGHT_FRONT, x - 3 * scale, y - 3 * scale, 24 * scale, 24 * scale);
        //?} else {
        /*g.fill(x + scale, y + scale, x + slotSize - scale, y + slotSize - scale, 0x80FFFFFF);
        *///?}
    }

    // ------------------------------------------------------------------ toasts & OS links

    public static void toast(Component title, Component message) {
        Minecraft mc = Minecraft.getInstance();
        //? if >=26.2 {
        var toasts = mc.gui.toastManager();
        //?} elif >=1.21.2 {
        /*var toasts = mc.getToastManager();
        *///?} else {
        /*var toasts = mc.getToasts();
        *///?}
        int needed = Math.max(160, 30 + Math.max(mc.font.width(title), message == null ? 0 : mc.font.width(message)));
        SystemToast mine = lastToast;
        boolean alive = mine != null && toasts.getToast(SystemToast.class, TOAST) != null;
        if (alive && mine.width() >= needed) {
            mine.reset(title, message);
            return;
        }
        if (alive) mine.forceHide();
        SystemToast fresh = new SystemToast(TOAST, title, message);
        toasts.addToast(fresh);
        lastToast = fresh;
    }

    private static SystemToast lastToast;

    /** Tests set this to see what would open (a folder or a link) without opening anything. */
    public static volatile java.util.function.Consumer<String> openedForTest;

    /** Opens a web page in the player's browser (callers validate the URL first). */
    public static void openUri(URI uri) {
        java.util.function.Consumer<String> sink = openedForTest;
        if (sink != null) {
            sink.accept("link " + uri);
            return;
        }
        try {
            //? if >=26.3 {
            Blaze3D.openUri(uri);
            //?} else {
            /*Util.getPlatform().openUri(uri);
            *///?}
        } catch (RuntimeException e) {
            Log.warn("could not open the browser: " + e);
        }
    }

    public static void openFolder(Path folder) {
        java.util.function.Consumer<String> sink = openedForTest;
        if (sink != null) {
            sink.accept("folder " + folder);
            return;
        }
        try {
            //? if >=26.3 {
            Blaze3D.openPath(folder);
            //?} else {
            /*Util.getPlatform().openPath(folder);
            *///?}
        } catch (RuntimeException e) {
            Log.warn("could not open the folder: " + e);
        }
    }

    /** True while the player hid the HUD (F1). */
    public static boolean hudHidden(Minecraft mc) {
        //? if >=26.2 {
        return mc.gui.hud.isHidden();
        //?} else {
        /*return mc.options.hideGui;
        *///?}
    }

    /** Ctrl (Cmd on macOS) is held right now. */
    public static boolean controlDown() {
        //? if >=1.21.9 {
        return Minecraft.getInstance().hasControlDown();
        //?} else {
        /*return Screen.hasControlDown();
        *///?}
    }

    /** Shift is held right now. */
    public static boolean shiftDown() {
        //? if >=1.21.9 {
        return Minecraft.getInstance().hasShiftDown();
        //?} else {
        /*return Screen.hasShiftDown();
        *///?}
    }

    // ------------------------------------------------------------------ player faces

    /** Another player's face (with the hat layer) from their tab list skin. */
    public static void face(Gfx g, Object skin, int x, int y, int size) {
        if (!(skin instanceof PlayerSkin ps)) return;
        //? if >=26.1 {
        PlayerFaceExtractor.extractRenderState(g.raw(), ps, x, y, size);
        //?} else {
        /*PlayerFaceRenderer.draw(g.raw(), ps, x, y, size);
        *///?}
    }

    /** The signed-in player's face (with the hat layer), from the game's own skin cache. */
    public static void playerFace(Gfx g, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        GameProfile profile = mc.getGameProfile();
        if (profile != faceProfile || faceSkin == null) {
            faceProfile = profile;
            //? if >=1.21.9 {
            faceSkin = mc.getSkinManager().createLookup(profile, false);
            //?} else {
            /*faceSkin = mc.getSkinManager().lookupInsecure(profile);
            *///?}
        }
        //? if >=26.1 {
        PlayerFaceExtractor.extractRenderState(g.raw(), faceSkin.get(), x, y, size);
        //?} else {
        /*PlayerFaceRenderer.draw(g.raw(), faceSkin.get(), x, y, size);
        *///?}
    }
    /** The text without styles (26.4 made {@code getString} take a length limit). */
    public static String plain(FormattedText text) {
        //? if >=26.4 {
        /*return text.getString(Integer.MAX_VALUE);
        *///?} else {
        return text.getString();
        //?}
    }
}
