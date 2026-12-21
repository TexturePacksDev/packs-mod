package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.social.TabIcons;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the Packs icon before a Packs player's name in the tab list via surgical injects (never
 * replacing {@link PlayerTabOverlay}), so it coexists cleanly with VanillaHUD, TierTag, and
 * OneConfig.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Unique
    private boolean packs$rendering;
    @Unique
    private int packs$renderFrame = -1;

    @Inject(method = "render(ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreboardObjective;)V", at = @At("HEAD"))
    private void packs$beginRender(int width, Scoreboard scoreboard, ScoreboardObjective objective, CallbackInfo ci) {
        packs$rendering = true;
        packs$renderFrame = TabIcons.frame();
    }

    @Inject(method = "render(ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreboardObjective;)V", at = @At("RETURN"))
    private void packs$endRender(int width, Scoreboard scoreboard, ScoreboardObjective objective, CallbackInfo ci) {
        packs$rendering = false;
        packs$renderFrame = -1;
    }

    @Inject(method = "getDisplayName(Lnet/minecraft/client/network/PlayerInfo;)Ljava/lang/String;", at = @At("RETURN"), cancellable = true)
    private void packs$padDisplayName(PlayerInfo info, CallbackInfoReturnable<String> cir) {
        if (!packs$rendering || packs$renderFrame != TabIcons.frame()) {
            packs$rendering = false;
            return;
        }
        String padded = TabIcons.padName(info, cir.getReturnValue());
        if (padded != null) cir.setReturnValue(padded);
    }

    @Inject(method = "renderPing(IIILnet/minecraft/client/network/PlayerInfo;)V", at = @At("TAIL"))
    private void packs$drawTabIcon(int columnWidth, int x, int y, PlayerInfo info, CallbackInfo ci) {
        if (!packs$rendering || packs$renderFrame != TabIcons.frame()) {
            packs$rendering = false;
            return;
        }
        TabIcons.drawIcon(x, y, info);
    }
}
