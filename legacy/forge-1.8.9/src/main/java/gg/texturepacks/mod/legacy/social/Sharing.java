package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.ui.SharingController;
import gg.texturepacks.mod.legacy.LegacyClient;

/**
 * The sharing choice (Share My Pack), local and on the server, backed by {@link SharingController}.
 * The player's own Packs icon stays on whenever signed in.
 */
public final class Sharing {
    private static final SharingController CONTROLLER = new SharingController();

    private Sharing() {
    }

    public static boolean busy() {
        return CONTROLLER.busy();
    }

    /** The player changed Share My Pack: saved locally at once, and on the server when signed in. */
    public static void set(final boolean sharePack) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) CONTROLLER.setSharePack(core, sharePack);
    }

    /** /me arrived: keeps own icon on and reconciles Share My Pack (privacy wins). */
    public static void reconcile(AuthDtos.Me me) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) CONTROLLER.reconcile(core, me);
    }
}
