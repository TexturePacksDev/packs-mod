package gg.texturepacks.mod.gui.compat;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.function.Function;

/** Factories for vanilla widgets whose builders differ between versions. */
public final class Widgets {
    private Widgets() {
    }

    /** Whether a widget is shown (26.4 made the field private to the widget). */
    public static boolean isShown(AbstractWidget widget) {
        //? if >=26.4 {
        /*return widget.isVisible();
        *///?} else {
        return widget.visible;
        //?}
    }

    public static void setShown(AbstractWidget widget, boolean shown) {
        //? if >=26.4 {
        /*widget.setVisible(shown);
        *///?} else {
        widget.visible = shown;
        //?}
    }

    /** A vanilla CycleButton over {@code values}, starting at {@code initial}. */
    public static <T> CycleButton<T> cycle(Component label, List<T> values, T initial, Function<T, Component> names,
                                           int width, CycleButton.OnValueChange<T> onChange) {
        //? if >=1.21.11 {
        return CycleButton.builder(names, initial).withValues(values).create(0, 0, width, 20, label, onChange);
        //?} else {
        /*return CycleButton.builder(names).withValues(values).withInitialValue(initial).create(0, 0, width, 20, label, onChange);
        *///?}
    }

    /** An On/Off CycleButton with a tooltip, like vanilla options. */
    public static CycleButton<Boolean> toggle(Component label, boolean initial, Component tooltip, int width,
                                              CycleButton.OnValueChange<Boolean> onChange) {
        CycleButton<Boolean> button = CycleButton.onOffBuilder(initial).create(0, 0, width, 20, label, onChange);
        if (tooltip != null) button.setTooltip(Tooltip.create(tooltip));
        return button;
    }

    /** A square icon button with a GUI atlas sprite and a tooltip (the vanilla language button style). */
    public static SpriteIconButton icon(Component label, Identifier sprite, int spriteW, int spriteH, Button.OnPress onPress) {
        SpriteIconButton button = SpriteIconButton.builder(label, onPress, true)
                .width(20).sprite(sprite, spriteW, spriteH).build();
        button.setTooltip(Tooltip.create(label));
        return button;
    }

    /** A search field with vanilla's hint style. */
    public static EditBox search(net.minecraft.client.gui.Font font, int width, Component hint, Component narration) {
        EditBox box = new EditBox(font, 0, 0, width, 20, narration);
        box.setMaxLength(64);
        //? if >=1.21.11 {
        box.setHint(hint.copy().withStyle(EditBox.SEARCH_HINT_STYLE));
        //?} else {
        /*box.setHint(hint.copy().withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        *///?}
        return box;
    }

    /** Grey italic, vanilla's search hint style on every version. */
    static ChatFormatting[] hintFormats() {
        return new ChatFormatting[]{ChatFormatting.GRAY, ChatFormatting.ITALIC};
    }
}
