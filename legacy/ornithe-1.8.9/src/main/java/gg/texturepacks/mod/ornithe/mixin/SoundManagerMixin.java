package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.sound.system.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Packs reload in which no pack ships sounds keeps the sound system running. Done here because
 * the reload listeners sit behind OSL's resource loader, not in the game's own list. Optional:
 * without it the sound system restarts as usual.
 */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
    @Inject(method = "reload(Lnet/minecraft/client/resource/manager/ResourceManager;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void packs$keepSounds(ResourceManager manager, CallbackInfo ci) {
        if (OrnitheApplier.keepingSounds()) ci.cancel();
    }
}
