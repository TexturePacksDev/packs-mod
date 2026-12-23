package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.PacksOrnitheMod;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import gg.texturepacks.mod.ornithe.gui.Tex;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Per-frame texture upload budget at frame start, plus the Applying overlay and achievement-style
 * notes drawn at frame end over any screen.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "render(FJ)V", at = @At("HEAD"))
    private void packs$beforeFrame(float tickDelta, long nanoTime, CallbackInfo ci) {
        Tex.get().beginFrame();
        EntryPoints.beforeFrame();
    }

    @Inject(method = "render(FJ)V", at = @At("TAIL"))
    private void packs$afterFrame(float tickDelta, long nanoTime, CallbackInfo ci) {
        EntryPoints.afterFrame();
        OrnitheApplier.get().renderOverlay();
        Toasts.render();
        PacksOrnitheMod.afterFrame();
    }
}
