package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmationListener;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.ConfirmChatLinkScreen;

/** Opens trusted texturepacks.gg links through vanilla's confirm-link screen. */
public final class Links {
    private Links() {
    }

    public static void confirm(final Screen from, String url) {
        final String safe = Ui.safe(url).toString();
        ConfirmationListener callback = new ConfirmationListener() {
            @Override
            public void confirmResult(boolean result, int id) {
                if (result) Ui.openLink(safe);
                Minecraft.getInstance().openScreen(from);
            }
        };
        ConfirmChatLinkScreen screen = new ConfirmChatLinkScreen(callback, safe, 0, true);
        screen.noWarning();
        Minecraft.getInstance().openScreen(screen);
    }
}
