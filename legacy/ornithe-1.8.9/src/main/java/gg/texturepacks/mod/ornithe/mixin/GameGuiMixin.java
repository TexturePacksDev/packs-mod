package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.social.LookAtCard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the look-at pack card after the HUD renders. */
@Mixin(GameGui.class)
public abstract class GameGuiMixin {
    @Inject(method = "render(F)V", at = @At("TAIL"))
    private void packs$renderLookAtCard(float tickDelta, CallbackInfo ci) {
        LookAtCard.render(new Window(Minecraft.getInstance()));
    }
}
