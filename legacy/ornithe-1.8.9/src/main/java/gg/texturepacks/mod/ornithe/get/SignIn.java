package gg.texturepacks.mod.ornithe.get;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.LinkScreen;
import net.minecraft.client.Minecraft;

/** Obtains a usable token via silent Mojang handshake or LinkScreen when linking is required. */
public final class SignIn {
    public interface Result {
        void signedIn();

        void resumedAfterLink();

        void failed(AuthService.State state);
    }

    private SignIn() {
    }

    public static void ensure(final Result result) {
        final PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) {
            OrnitheClient.whenReady(new Runnable() {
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
                Minecraft.getInstance().executeTask(new Runnable() {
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
                Minecraft mc = Minecraft.getInstance();
                mc.openScreen(new LinkScreen(mc.screen, result));
                break;
            default:
                result.failed(state);
        }
    }
}
