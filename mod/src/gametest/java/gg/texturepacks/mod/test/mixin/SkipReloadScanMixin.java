package gg.texturepacks.mod.test.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import gg.texturepacks.mod.test.ClientWithoutReloadScan;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: while {@link ClientWithoutReloadScan#on} is set, the game's resource reload does not
 * scan resourcepacks/ first; while {@link ClientWithoutReloadScan#hideNew} is set it scans but
 * misses the files that just arrived. Lunar Client's reload behaves one of these ways.
 */
@Mixin(Minecraft.class)
public abstract class SkipReloadScanMixin {
    @WrapWithCondition(method = "reloadResourcePacks*", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;reload()V"))
    private boolean packsTest$scanOnReload(PackRepository repo) {
        if (ClientWithoutReloadScan.hideNew) {
            // Scans, but does not see the files that just arrived (Lunar Client's own scan).
            ClientWithoutReloadScan.scanWithoutNewFiles(repo);
            return false;
        }
        if (!ClientWithoutReloadScan.on) return true;
        ClientWithoutReloadScan.skipped++;
        return false;
    }
}
