package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.ui.SiteLinks;
import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;

import java.net.URI;

/** Thin Minecraft UI wrapper over {@link SiteLinks}. */
public final class Links {
    private Links() {
    }

    public static String site() {
        return SiteLinks.site(PacksClient.coreOrNull());
    }

    public static String enthusiasts() {
        return SiteLinks.enthusiasts(PacksClient.coreOrNull());
    }

    public static String privacy() {
        return SiteLinks.privacy(PacksClient.coreOrNull());
    }

    public static String packPage(String slug) {
        return SiteLinks.packPage(PacksClient.coreOrNull(), slug);
    }

    public static String userPage(String username) {
        return SiteLinks.userPage(PacksClient.coreOrNull(), username);
    }

    public static URI safe(String url) {
        return SiteLinks.safe(url);
    }

    /** Vanilla's "open this link?" screen, returning to {@code from}. */
    public static void confirm(Screen from, String url) {
        ConfirmLinkScreen.confirmLinkNow(from, safe(url));
    }

    /** Opens the browser at once (the player pressed a button that says so). */
    public static void openNow(String url) {
        Mc.openUri(safe(url));
    }
}
