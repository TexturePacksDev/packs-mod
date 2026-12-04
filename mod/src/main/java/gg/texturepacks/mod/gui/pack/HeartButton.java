package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * The Like button: a vanilla button with a small pixel heart before its white label. A white
 * heart and "Like" while not liked; a red heart and "Liked" once liked.
 */
public final class HeartButton extends PacksWidget {
    /** The pixel heart: 7 wide, 6 tall (plus its 1 px shadow, like text). */
    private static final int HEART = 7;
    private static final int HEART_H = 6;
    private static final int HEART_GAP = 4;

    private final Runnable onPress;
    private boolean liked;
    /** The word after the heart ("Like" or "Liked"), set with the state, never per frame. */
    private Component word;

    public HeartButton(Runnable onPress) {
        super(0, 0, 20, 20, Component.translatable("packs.pack.like"));
        this.onPress = onPress;
        this.word = Component.translatable("packs.pack.like");
        setTooltip(Tooltip.create(Component.translatable("packs.pack.like")));
    }

    public void setLiked(boolean liked) {
        this.liked = liked;
        setMessage(Component.translatable(liked ? "packs.pack.unlike" : "packs.pack.like"));
        word = Component.translatable(liked ? "packs.pack.liked" : "packs.pack.like");
        setTooltip(Tooltip.create(getMessage()));
    }

    public boolean liked() {
        return liked;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x = getX();
        int y = getY();
        boolean hot = active && isHoveredOrFocused();
        g.sprite(!active ? Ui.BUTTON_OFF : (hot ? Ui.BUTTON_HOT : Ui.BUTTON), x, y, width, height);
        int wordW = g.font().width(word);
        boolean withWord = width >= HEART + HEART_GAP + wordW + 10;
        int total = withWord ? HEART + HEART_GAP + wordW : HEART;
        int hx = x + (width - total) / 2;
        int ty = y + (height - 8) / 2;
        int heartColor = !active ? Theme.TEXT_SECONDARY : (liked ? Theme.RED : Theme.TEXT_PRIMARY);
        // The same shadow text has: a quarter of the colour, 1 px down and right.
        heart(g, hx + 1, ty + 2, 0xFF000000 | ((heartColor & 0xFCFCFC) >> 2));
        heart(g, hx, ty + 1, heartColor);
        if (withWord) {
            g.text(word, hx + HEART + HEART_GAP, ty, active ? Theme.TEXT_PRIMARY : Theme.TEXT_SECONDARY, true);
        }
    }

    /** A 7x6 pixel heart with its top left corner at x, y. */
    private static void heart(Gfx g, int x, int y, int color) {
        g.fill(x + 1, y, x + 3, y + 1, color);
        g.fill(x + 4, y, x + 6, y + 1, color);
        g.fill(x, y + 1, x + HEART, y + 3, color);
        g.fill(x + 1, y + 3, x + 6, y + 4, color);
        g.fill(x + 2, y + 4, x + 5, y + 5, color);
        g.fill(x + 3, y + 5, x + 4, y + HEART_H, color);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0 || !active) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!active || !Keys.isActivate(key)) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
