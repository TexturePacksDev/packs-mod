package gg.texturepacks.mod.ornithe.mixin;

import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes {@link ButtonWidget#height} (protected in 1.8.9) for layout and hit-testing. */
@Mixin(ButtonWidget.class)
public interface ButtonWidgetAccessor {
    @Accessor("height")
    int packs$getHeight();
}
