package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.util.Log;

/**
 * Shared presence-sharing state controller (modern, legacy, Ornithe): keeps {@code showMyIcon}
 * enabled and syncs {@code sharePack} locally and with {@code PUT /mod/v1/me/presence}.
 */
public final class SharingController {
    private volatile boolean busy;
    private String lastReconcile;
    private long lastReconcileAt;

    /** True while an update is on its way to the server. */
    public boolean busy() {
        return busy;
    }

    /** Saves {@code sharePack} locally at once and pushes to the server when signed in. */
    public void setSharePack(final PacksCore core, final boolean sharePack) {
        if (core == null) return;
        core.editSettings(s -> {
            s.showMyIcon = true;
            s.sharePack = sharePack;
        });
        push(core, true, sharePack);
    }

    /** Reconciles server {@code /me} presence flags with local settings (icon always stays on). */
    public void reconcile(final PacksCore core, AuthDtos.Me me) {
        if (core == null || me == null || me.presence == null || busy) return;
        boolean localShare = core.settings().sharePack;
        final boolean share = localShare && me.presence.sharePack;
        if (!core.settings().showMyIcon || share != localShare) {
            core.editSettings(s -> {
                s.showMyIcon = true;
                s.sharePack = share;
            });
        }
        if (!me.presence.visible || share != me.presence.sharePack) {
            String key = "true/" + share;
            long now = System.currentTimeMillis();
            if (key.equals(lastReconcile) && now - lastReconcileAt < 5 * 60_000L) return;
            lastReconcile = key;
            lastReconcileAt = now;
            push(core, true, share);
        }
    }

    private void push(final PacksCore core, final boolean icon, final boolean share) {
        if (!(core.auth().state().phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken())) return;
        busy = true;
        core.executors().api(() -> {
            try {
                core.api().putPresenceSettings(icon, share);
            } catch (ApiException e) {
                Log.debug("presence settings failed: " + e.code);
            } finally {
                core.mainThread().execute(() -> {
                    busy = false;
                    core.auth().refreshMe();
                });
            }
            return null;
        });
    }
}
