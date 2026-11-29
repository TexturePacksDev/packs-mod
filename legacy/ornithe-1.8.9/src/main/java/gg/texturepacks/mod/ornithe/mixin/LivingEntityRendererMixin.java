package gg.texturepacks.mod.ornithe.mixin;

import gg.texturepacks.mod.ornithe.social.NameTags;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the blue/gold Packs icon to the left of a Packs player's name tag. */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<T extends LivingEntity> {
    @Inject(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At("TAIL"))
    private void packs$renderNameTagIcon(T entity, double x, double y, double z, CallbackInfo ci) {
        NameTags.render(entity, x, y, z);
    }
}
