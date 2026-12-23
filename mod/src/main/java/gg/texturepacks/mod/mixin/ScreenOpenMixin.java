package gg.texturepacks.mod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import gg.texturepacks.mod.gui.EntryPoints;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
import net.minecraft.client.gui.Gui;
//?} else {
/*import net.minecraft.client.Minecraft;
*///?}

/**
 * Which screen the game asked for, before mods and custom clients swap it for their own (wrapped
 * around the whole method, and last because of the priority, so this comes before all of them): {@link EntryPoints} recognises a replaced Resource Packs
 * screen by it. Optional: without it such screens are recognised by their names.
 */
//? if >=26.2 {
@Mixin(value = Gui.class, priority = 2000)
//?} else {
/*@Mixin(value = Minecraft.class, priority = 2000)
*///?}
public abstract class ScreenOpenMixin {
    @WrapMethod(method = "setScreen", require = 0)
    private void packs$open(Screen screen, Operation<Void> original) {
        EntryPoints.beforeOpen(screen);
        try {
            original.call(screen);
        } finally {
            EntryPoints.afterOpen();
        }
    }
}
