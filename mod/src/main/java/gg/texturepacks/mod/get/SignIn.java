package gg.texturepacks.mod.get;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.Screens;
import net.minecraft.client.Minecraft;

/**
 * Gets a usable token for an action that needs one (Get, the Account tab's Sign in): a stored
 * token is used as is; otherwise the silent Mojang handshake runs; a player who has never linked
 * sees the LinkScreen, and the action continues by itself once the browser approved. Main thread.
 */
public final class SignIn {
    /** What happened, on the main thread. */
    public interface Result {
        void signedIn();

        /** Called just before {@link #signedIn()} when the player had to link in the browser first. */
        default void resumedAfterLink() {
        }

        /** Not signed in: offline account, refused, cancelled link, server error. */
        void failed(AuthService.State state);
    }

    private SignIn() {
    }

    public static void ensure(final Result result) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) {
            PacksClient.whenReady(() -> ensure(result));
            return;
        }
        AuthService auth = core.auth();
        if (auth.state().phase == AuthService.Phase.SIGNED_IN && auth.hasToken()) {
            result.signedIn();
            return;
        }
        if (auth.state().phase == AuthService.Phase.OFFLINE_ACCOUNT) {
            result.failed(auth.state());
            return;
        }
        auth.signIn().thenAccept(state -> Minecraft.getInstance().execute(() -> handle(core, state, result)));
    }

    private static void handle(PacksCore core, AuthService.State state, Result result) {
        switch (state.phase) {
            case SIGNED_IN:
                result.signedIn();
                break;
            case LINK_REQUIRED:
                Minecraft mc = Minecraft.getInstance();
                Screens.set(mc, new LinkScreen(Screens.current(mc), result));
                break;
            default:
                result.failed(state);
        }
    }
}
