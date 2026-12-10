package gg.texturepacks.mod.mixin;

import gg.texturepacks.mod.apply.SeamlessReload;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.packs.resources.ReloadInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.function.Consumer;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}

/**
 * Seamless apply ({@link SeamlessReload}): the loading overlay of a reload Packs started draws the
 * current screen (the game and HUD keep drawing underneath, as vanilla does under every overlay)
 * and a slim progress bar instead of the Mojang screen, and leaves as soon as the reload is done:
 * no fade in, no one second minimum, no fade out. The ending is vanilla's own (errors go to the
 * reload's callback, which rolls the packs back; the screen is initialised again for the new
 * resources). Optional ({@code require = 0}); any error inside hands the overlay back to vanilla.
 */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    @Final
    private ReloadInstance reload;
    @Shadow
    @Final
    private Consumer<Optional<Throwable>> onFinish;
    @Shadow
    private long fadeOutStart;
    @Shadow
    private long fadeInStart;

    @Unique
    private boolean packs$seamless;
    @Unique
    private float packs$progress;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void packs$claim(Minecraft mc, ReloadInstance reload, Consumer<Optional<Throwable>> onFinish, boolean fadeIn, CallbackInfo ci) {
        if (!fadeIn || !SeamlessReload.claim()) return;
        packs$seamless = true;
        // Vanilla lets a finished reload end only a second after its fade-in started (tick() on
        // 1.21.9+): that clock starts in the past, so the end comes with the reload itself.
        fadeInStart = System.nanoTime() / 1_000_000L - 2_000L;
    }

    //? if >=26.4 {
    /*@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void packs$render(GuiGraphicsExtractor graphics, CallbackInfo ci) {
    *///?} elif >=26.1 {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void packs$render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
    //?} else {
    /*@Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void packs$render(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
    *///?}
        if (!packs$seamless) return;
        SeamlessReload.frames++;
        try {
            if (fadeOutStart == -1L && reload.isDone()) {
                // Vanilla's ending: errors go to the callback (it rolls the packs back).
                try {
                    reload.checkExceptions();
                    onFinish.accept(Optional.empty());
                } catch (Throwable t) {
                    onFinish.accept(Optional.of(t));
                }
                fadeOutStart = System.nanoTime() / 1_000_000L;
                Screen screen = Screens.current(minecraft);
                // The new fonts and sprites may measure differently: lay the screen out again.
                if (screen != null) {
                    //? if >=1.21.11 {
                    screen.init(minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight());
                    //?} else {
                    /*screen.init(minecraft, minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight());
                    *///?}
                }
            }
            Screen screen = Screens.current(minecraft);
            if (screen != null) {
                //? if >=26.4 {
                /*screen.extractRenderStateWithTooltipAndSubtitles(graphics);
                graphics.nextStratum();
                *///?} elif >=26.1 {
                screen.extractRenderStateWithTooltipAndSubtitles(graphics, mouseX, mouseY, delta);
                graphics.nextStratum();
                //?} elif >=1.21.9 {
                /*screen.renderWithTooltipAndSubtitles(graphics, mouseX, mouseY, delta);
                graphics.nextStratum();
                *///?} elif >=1.21.6 {
                /*screen.renderWithTooltip(graphics, mouseX, mouseY, delta);
                graphics.nextStratum();
                *///?} else {
                /*screen.render(graphics, mouseX, mouseY, delta);
                *///?}
            }
            if (fadeOutStart != -1L) {
                // Done: leave at once (a rollback may have put its own overlay up meanwhile).
                if (Screens.overlay(minecraft) == (Object) this) Screens.setOverlay(minecraft, null);
                SeamlessReload.finished++;
            } else {
                packs$progress = Math.max(0f, Math.min(1f, packs$progress * 0.95f + reload.getActualProgress() * 0.05f));
                SeamlessReload.drawBar(Gfx.wrap(graphics), minecraft.getWindow().getGuiScaledWidth(), packs$progress);
            }
            ci.cancel();
        } catch (Throwable t) {
            // Vanilla's loading screen from here on.
            packs$seamless = false;
            SeamlessReload.fallbacks++;
            Log.warn("seamless apply fell back to the loading screen: " + t);
        }
    }
}
