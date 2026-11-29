package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * The Like button: a 20 px vanilla button face with the game's own heart sprites (empty heart
 * container, filled when liked), so a resource pack's hearts show here too.
 */
public final class HeartButton extends PacksWidget {
    private final Runnable onPress;
    private boolean liked;

    public HeartButton(Runnable onPress) {
        super(0, 0, 20, 20, Component.translatable("packs.pack.like"));
        this.onPress = onPress;
        setTooltip(Tooltip.create(Component.translatable("packs.pack.like")));
    }

    public void setLiked(boolean liked) {
        this.liked = liked;
        setMessage(Component.translatable(liked ? "packs.pack.unlike" : "packs.pack.like"));
        setTooltip(Tooltip.create(getMessage()));
    }

    public boolean liked() {
        return liked;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        g.sprite(!active ? Ui.BUTTON_OFF : (isHoveredOrFocused() ? Ui.BUTTON_HOT : Ui.BUTTON), getX(), getY(), width, height);
        // Wide enough (the pack page's equal buttons): the heart and a short word, centred together.
        Component word = Component.translatable(liked ? "packs.pack.liked" : "packs.pack.like");
        int wordW = g.font().width(word);
        boolean withWord = width >= 9 + 4 + wordW + 8;
        int total = withWord ? 9 + 4 + wordW : 9;
        int hx = getX() + (width - total) / 2;
        int hy = getY() + (height - 9) / 2;
        g.sprite(Ui.HEART_CONTAINER, hx, hy, 9, 9);
        if (liked) g.sprite(Ui.HEART, hx, hy, 9, 9);
        if (withWord) g.text(word, hx + 13, getY() + (height - 8) / 2, active ? gg.texturepacks.mod.gui.Colors.TEXT : gg.texturepacks.mod.gui.Colors.SECONDARY, true);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!Keys.isActivate(key)) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
