package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Tracks the parent of Resource Packs screens and swaps in a fresh one when returning from Browse
 * Packs after Packs changed the selected resource packs.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @ModifyVariable(method = "openScreen", at = @At("HEAD"), argsOnly = true)
    private Screen packs$onOpenScreen(Screen screen) {
        return EntryPoints.onOpen(screen);
    }
}
