package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Non-invasive screen hooks for the Packs entry points (title icon, Resource Packs / Packed Packs
 * Browse button, tooltip, and Packs hotkey on menu screens). Never mixins directly into
 * ResourcePacksScreen so custom pack screens stay intact.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Shadow
    protected List<ButtonWidget> buttons;

    @Inject(method = "init(Lnet/minecraft/client/Minecraft;II)V", at = @At("TAIL"))
    private void packs$onInit(Minecraft mc, int width, int height, CallbackInfo ci) {
        EntryPoints.onInit((Screen) (Object) this, this.buttons);
    }

    @Inject(method = "render(IIF)V", at = @At("TAIL"))
    private void packs$onRender(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        EntryPoints.onDraw((Screen) (Object) this, mouseX, mouseY);
    }

    @Inject(method = "buttonClicked(Lnet/minecraft/client/gui/widget/ButtonWidget;)V", at = @At("TAIL"))
    private void packs$onButtonClicked(ButtonWidget button, CallbackInfo ci) {
        EntryPoints.onAction((Screen) (Object) this, button);
    }

    @Inject(method = "handleKeyboard()V", at = @At("TAIL"))
    private void packs$onKeyboard(CallbackInfo ci) {
        EntryPoints.onKey((Screen) (Object) this);
    }

    @Inject(method = "handleMouse()V", at = @At("TAIL"))
    private void packs$onMouse(CallbackInfo ci) {
        EntryPoints.onMouse((Screen) (Object) this);
    }
}
