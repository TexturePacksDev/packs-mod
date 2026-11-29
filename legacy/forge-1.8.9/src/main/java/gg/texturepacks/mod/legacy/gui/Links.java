package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiConfirmOpenLink;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiYesNoCallback;

/** Links through vanilla 1.8.9's "open this link?" screen; only trusted texturepacks.gg links. */
public final class Links {
    private Links() {
    }

    /** Vanilla's confirm screen for {@code url}, returning to {@code from}. */
    public static void confirm(final GuiScreen from, String url) {
        final String safe = Ui.safe(url).toString();
        GuiYesNoCallback callback = new GuiYesNoCallback() {
            @Override
            public void confirmClicked(boolean result, int id) {
                if (result) Ui.openLink(safe);
                Minecraft.getMinecraft().displayGuiScreen(from);
            }
        };
        GuiConfirmOpenLink screen = new GuiConfirmOpenLink(callback, safe, 0, true);
        screen.disableSecurityWarning();
        Minecraft.getMinecraft().displayGuiScreen(screen);
    }
}
