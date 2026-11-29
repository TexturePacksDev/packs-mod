package gg.texturepacks.mod.mixin;

import gg.texturepacks.mod.safety.Hooks;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Packs icon before a Packs player's name in the tab list (the list measures the same
 * component, so columns make room for it). Optional ({@code require = 0}).
 */
@Mixin(PlayerTabOverlay.class)
public abstract class TabListMixin {
    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true, require = 0)
    private void packs$icon(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        Hooks.tabListCalls++;
        Component decorated = Badges.tabName(info, cir.getReturnValue());
        if (decorated != null) cir.setReturnValue(decorated);
    }
}
