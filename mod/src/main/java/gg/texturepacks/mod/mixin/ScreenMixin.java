package gg.texturepacks.mod.mixin;

import gg.texturepacks.mod.gui.EntryPoints;
import gg.texturepacks.mod.gui.compat.ScreenWidgets;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?}

/**
 * Adding a widget to a screen outside its init (one that rebuilt its widgets by itself), and the
 * keys a custom client's own menu had no use for: those menus handle every key themselves and only
 * pass on what no text field took. Optional.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin implements ScreenWidgets.Adder {
    @Shadow
    protected abstract <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget);

    @Override
    public void packs$add(AbstractWidget widget) {
        addRenderableWidget(widget);
    }

    //? if >=1.21.9 {
    @Inject(method = "keyPressed", at = @At("HEAD"), require = 0)
    private void packs$unusedKey(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        EntryPoints.onUnusedKey((Screen) (Object) this, event, 0, 0);
    }
    //?} else {
    /*@Inject(method = "keyPressed", at = @At("HEAD"), require = 0)
    private void packs$unusedKey(int key, int scancode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        EntryPoints.onUnusedKey((Screen) (Object) this, null, key, scancode);
    }
    *///?}
}
