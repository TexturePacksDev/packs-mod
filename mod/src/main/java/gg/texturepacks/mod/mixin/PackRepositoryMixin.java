package gg.texturepacks.mod.mixin;

import gg.texturepacks.mod.apply.RepositoryHook;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * After the repository scanned the folders, a pack file Packs just downloaded can be selected
 * (see {@link RepositoryHook}). Optional: without it the applier scans once more itself.
 */
@Mixin(PackRepository.class)
public abstract class PackRepositoryMixin implements RepositoryHook.Hooked {
    @Inject(method = "reload", at = @At("TAIL"), require = 0)
    private void packs$afterDiscover(CallbackInfo ci) {
        RepositoryHook.afterDiscover((PackRepository) (Object) this);
    }
}
