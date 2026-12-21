package gg.texturepacks.mod.legacy.get;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.LinkScreen;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import net.minecraft.client.Minecraft;

/**
 * Gets a usable token for an action that needs one: a stored token as is; otherwise the silent
 * Mojang handshake (the core computes the join id, the game's session service joins); a player
 * who never linked sees the LinkScreen and the action continues once the browser approved.
 */
public final class SignIn {
    public interface Result {
        void signedIn();

        /** Called just before {@link #signedIn()} when the player had to link in the browser first. */
        void resumedAfterLink();

        void failed(AuthService.State state);
    }

    private SignIn() {
    }

    public static void ensure(final Result result) {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) {
            LegacyClient.whenReady(new Runnable() {
                @Override
                public void run() {
                    ensure(result);
                }
            });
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
        auth.signIn().thenAccept(new java.util.function.Consumer<AuthService.State>() {
            @Override
            public void accept(final AuthService.State state) {
                LegacyMainThread.enqueue(new Runnable() {
                    @Override
                    public void run() {
                        handle(state, result);
                    }
                });
            }
        });
    }

    private static void handle(AuthService.State state, Result result) {
        switch (state.phase) {
            case SIGNED_IN:
                result.signedIn();
                break;
            case LINK_REQUIRED:
                Minecraft mc = Minecraft.getMinecraft();
                mc.displayGuiScreen(new LinkScreen(mc.currentScreen, result));
                break;
            default:
                result.failed(state);
        }
    }
}
