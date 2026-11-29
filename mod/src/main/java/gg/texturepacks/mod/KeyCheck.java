package gg.texturepacks.mod;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The Packs key on a first start: B is a common default (Xaero's Minimap's "New Waypoint", for
 * one). When another key mapping already uses the Packs key, the Packs key is left unbound so
 * neither mod loses a key press, and one toast says where to set it. The title screen icon and
 * Browse Packs keep opening Packs. Checked once per game folder (Settings.keyChecked); a key the
 * player chose is never touched.
 */
public final class KeyCheck {
    private KeyCheck() {
    }

    /** The first other mapping on the same key as {@code ours}, or null. */
    public static KeyMapping conflict(KeyMapping ours, KeyMapping[] all) {
        if (ours == null || ours.isUnbound() || all == null) return null;
        for (KeyMapping k : all) {
            if (k == null || k == ours || k.isUnbound()) continue;
            // Vanilla's F3 combos (26.x lists them as key mappings, F3+B among them) only work
            // with F3 held: no clash.
            if (k.getName().startsWith("key.debug.")) continue;
            if (k.same(ours)) return k;
        }
        return null;
    }

    /**
     * Unbinds {@code ours} when another mapping uses its key and says so in a toast; returns the
     * other mapping, or null when there was no clash.
     */
    public static KeyMapping resolve(Minecraft mc, KeyMapping ours, KeyMapping[] all) {
        KeyMapping other = conflict(ours, all);
        if (other == null) return null;
        Component key = ours.getTranslatedKeyMessage();
        ours.setKey(InputConstants.UNKNOWN);
        KeyMapping.resetMapping();
        mc.options.save();
        Log.info("Packs key left unbound: " + key.getString() + " is used by " + other.getName());
        Mc.toast(Component.translatable("packs.key.unbound.title"),
                Component.translatable("packs.key.unbound.detail", key, Component.translatable(other.getName())));
        return other;
    }

    /** Once per game folder, when the core is ready: the first start's check. */
    public static void firstStart(Minecraft mc, PacksCore core) {
        if (core.settings().keyChecked) return;
        core.editSettings(s -> s.keyChecked = true);
        KeyMapping ours = ClientHooks.openKey();
        // A key the player picked is theirs, clash or not.
        if (ours == null || !ours.isDefault()) return;
        resolve(mc, ours, mc.options.keyMappings);
    }
}
