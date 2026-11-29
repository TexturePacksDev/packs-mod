package gg.texturepacks.mod.social;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.ui.SharingController;

/** Thin client facade over {@link SharingController}. */
public final class Sharing {
    private static final SharingController CONTROLLER = new SharingController();

    private Sharing() {
    }

    public static boolean busy() {
        return CONTROLLER.busy();
    }

    public static void set(final boolean sharePack) {
        CONTROLLER.setSharePack(PacksClient.coreOrNull(), sharePack);
    }

    public static void reconcile(AuthDtos.Me me) {
        CONTROLLER.reconcile(PacksClient.coreOrNull(), me);
    }
}
