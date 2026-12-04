package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * One colour of the recolor popup: a flat square of the colour with a black edge. The chosen one
 * has a 1 px white frame around it, a hovered one a gray frame.
 */
public final class Swatch extends PacksWidget {
    public static final int SIZE = 22;

    final String name;
    private final int rgb;
    private final Consumer<Swatch> onPick;
    boolean selected;

    public Swatch(String name, int rgb, Component label, Consumer<Swatch> onPick) {
        super(0, 0, SIZE, SIZE, label);
        this.name = name;
        this.rgb = rgb;
        this.onPick = onPick;
        setTooltip(Tooltip.create(label));
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x = getX();
        int y = getY();
        boolean hot = isHoveredOrFocused();
        g.fill(x, y, x + SIZE, y + SIZE, 0xFF000000);
        g.fill(x + 1, y + 1, x + SIZE - 1, y + SIZE - 1, 0xFF000000 | rgb);
        if (selected) Theme.hoverFrame(g, x, y, SIZE, SIZE);
        else if (hot) g.outline(x - 1, y - 1, SIZE + 2, SIZE + 2, Theme.TEXT_SECONDARY);
    }

    @Override
    public String stateForTest() {
        return selected ? "selected" : "";
    }

    @Override
    public java.util.List<TestTarget> clickTargetsForTest() {
        if (!active || !visible) return java.util.List.of();
        return java.util.List.of(new TestTarget(getMessage().getString(), getX(), getY(), SIZE, SIZE, "swatch:" + name));
    }

    @Override
    public TestTarget focusedTargetForTest() {
        return new TestTarget(getMessage().getString(), getX(), getY(), SIZE, SIZE, "swatch:" + name);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        click();
        onPick.accept(this);
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!Keys.isActivate(key)) return false;
        click();
        onPick.accept(this);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, selected
                ? Component.translatable("packs.recolor.selected", getMessage()) : getMessage());
    }
}
