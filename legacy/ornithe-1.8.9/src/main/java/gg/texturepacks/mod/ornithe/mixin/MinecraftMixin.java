package gg.texturepacks.mod.ornithe.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sees every screen the game opens before other mods swap it for their own (a high priority puts
 * this wrapper outside theirs): Packs then knows which screen stands in for Resource Packs, and
 * gives a fresh one when returning from Browse Packs after Packs changed the selected packs.
 */
@Mixin(value = Minecraft.class, priority = 2000)
public abstract class MinecraftMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void packs$beforeShow(CallbackInfo ci) {
        EntryPoints.beforeShow();
    }

    @WrapMethod(method = "openScreen")
    private void packs$openScreen(Screen screen, Operation<Void> original) {
        Screen open = EntryPoints.beforeOpen(screen);
        try {
            original.call(open);
        } finally {
            EntryPoints.afterOpen();
        }
    }
}
