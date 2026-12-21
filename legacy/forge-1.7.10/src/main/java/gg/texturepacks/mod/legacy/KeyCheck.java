package gg.texturepacks.mod.legacy;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * The Packs key (B by default) against the other mods' keys, once per game folder. 1.7.10 keeps
 * one binding per key code ({@code KeyBinding.hash}), so two mods on B means one of them silently
 * stops working (Xaero's Minimap uses B for a new waypoint). The first time the core is ready,
 * when the Packs key still has its default and another binding already uses that key, the Packs
 * key is left unbound and a note says so once; the title screen icon and Browse Packs still open
 * Packs, and the player can bind a key in Controls. A key the player chose is never changed.
 */
public final class KeyCheck {
    private static boolean done;
    private static String lastClash;

    private KeyCheck() {
    }

    /** Client tick: runs once, as soon as the core (and so the saved settings) exists. */
    public static void tick(KeyBinding ours) {
        if (done) return;
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        done = true;
        if (core.settings().keyChecked) return;
        core.editSettings(new PacksCore.SettingsEditor() {
            @Override
            public void edit(Settings s) {
                s.keyChecked = true;
            }
        });
        int code = ours.getKeyCode();
        if (code == 0 || code != ours.getKeyCodeDefault()) return;
        Minecraft mc = Minecraft.getMinecraft();
        KeyBinding clash = null;
        for (KeyBinding kb : mc.gameSettings.keyBindings) {
            if (kb != ours && kb.getKeyCode() == code) {
                clash = kb;
                break;
            }
        }
        if (clash == null) return;
        String keyName = GameSettings.getKeyDisplayString(code);
        String other = I18n.format(clash.getKeyDescription());
        lastClash = clash.getKeyDescription();
        ours.setKeyCode(Keyboard.KEY_NONE);
        KeyBinding.resetKeyBindingArrayAndHash();
        mc.gameSettings.saveOptions();
        Log.info("Packs: " + keyName + " is already used by " + Log.safe(clash.getKeyDescription()) + ", the Packs key is left unbound");
        Toasts.show(Ui.tr("packs.keys.conflict.title"), Ui.tr("packs.keys.conflict", keyName, other));
    }

    /** The binding that took the default key at the check, or null (smoke checks, diagnostics). */
    public static String lastClash() {
        return lastClash;
    }
}
