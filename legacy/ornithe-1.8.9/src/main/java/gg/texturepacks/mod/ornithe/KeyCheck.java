package gg.texturepacks.mod.ornithe;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.resource.language.I18n;
import org.lwjgl.input.Keyboard;

/**
 * Checks the default Packs key (B) against other mods' bindings once per game folder, leaving
 * Packs unbound with a note if another mod already uses B.
 */
public final class KeyCheck {
    private static boolean done;
    private static String lastClash;

    private KeyCheck() {
    }

    public static void tick(KeyBinding ours) {
        if (done || ours == null) return;
        final PacksCore core = OrnitheClient.coreOrNull();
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
        if (code == 0 || code != ours.getDefaultKeyCode()) return;
        Minecraft mc = Minecraft.getInstance();
        KeyBinding clash = null;
        for (KeyBinding kb : mc.options.keyBindings) {
            if (kb != ours && kb.getKeyCode() == code) {
                clash = kb;
                break;
            }
        }
        if (clash == null) return;
        String keyName = GameOptions.getKeyName(code);
        String other = I18n.translate(clash.getName());
        lastClash = clash.getName();
        ours.setKeyCode(Keyboard.KEY_NONE);
        KeyBinding.resetMapping();
        mc.options.save();
        Log.info("Packs: " + keyName + " is already used by " + Log.safe(clash.getName()) + ", the Packs key is left unbound");
        Toasts.show(Ui.tr("packs.keys.conflict.title"), Ui.tr("packs.keys.conflict", keyName, other));
    }

    public static String lastClash() {
        return lastClash;
    }
}
