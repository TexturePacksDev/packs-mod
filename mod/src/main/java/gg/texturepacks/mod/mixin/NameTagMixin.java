package gg.texturepacks.mod.mixin;

import gg.texturepacks.mod.safety.Hooks;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
//? if >=1.21.2 {
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?} else {
/*import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
*///?}

/**
 * The Packs icon before a Packs player's name in the name tag. Optional ({@code require = 0}):
 * without it name tags are vanilla and the tab list still shows the icon.
 * 1.21.2 and later build the name tag once per frame in {@code getNameTag}; 1.21.1 passes it to
 * the player renderer's {@code renderNameTag} (the score line below the name is left alone).
 */
//? if >=1.21.2 {
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin {
    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true, require = 0)
    private void packs$icon(Entity entity, CallbackInfoReturnable<Component> cir) {
        Hooks.nameTagCalls++;
        Component decorated = Badges.nameTag(entity, cir.getReturnValue());
        if (decorated != null) cir.setReturnValue(decorated);
    }
}
//?} else {
/*@Mixin(PlayerRenderer.class)
public abstract class NameTagMixin {
    @ModifyVariable(method = "renderNameTag(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At("HEAD"), argsOnly = true, require = 0)
    private Component packs$icon(Component name, AbstractClientPlayer player) {
        Hooks.nameTagCalls++;
        Component decorated = Badges.nameTag(player, name);
        return decorated != null ? decorated : name;
    }
}
*///?}
