package gg.texturepacks.mod.ornithe.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.ui.SharingController;
import gg.texturepacks.mod.ornithe.OrnitheClient;

/** Share My Pack toggle backed by {@link SharingController}. */
public final class Sharing {
    private static final SharingController CONTROLLER = new SharingController();

    private Sharing() {
    }

    public static boolean busy() {
        return CONTROLLER.busy();
    }

    public static void set(final boolean sharePack) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null) CONTROLLER.setSharePack(core, sharePack);
    }

    public static void reconcile(AuthDtos.Me me) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null) CONTROLLER.reconcile(core, me);
    }
}
