package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.network.chat.Component;

/** Speaks a status change at once when the narrator is on (errors, Applied, waiting lines). */
public final class Narration {
    private Narration() {
    }

    public static void say(Component text) {
        Mc.narrate(text);
    }
}
