package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.core.ui.PackScreens;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.lang.ref.WeakReference;

/**
 * Browse Packs on a Resource Packs screen that is not the game's own. It looks like a vanilla
 * button at any height, and knows whether the screen drew it: when it did not, {@link EntryPoints}
 * draws it over the screen and takes its clicks.
 */
final class EntryButton extends PacksWidget {
    static final int ICON_W = 20;
    private static final int ICON = 16;
    private static final int BADGE = 8;
    private static final int GAP = 4;
    private static final Identifier FACE = Identifier.withDefaultNamespace("widget/button");
    private static final Identifier FACE_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/button_highlighted");

    /** Weak: the buttons are kept by their screen (EntryPoints), and must not keep it. */
    private final WeakReference<Screen> screen;
    /** Drawn by the screen since the last {@link EntryPoints#afterRender}. */
    boolean drawn;
    /** The screen does not draw it: Packs does, and takes its clicks. */
    boolean overlay;
    /** No free place: it lies over another widget, which would get the click. */
    boolean covers;
    private boolean placed;

    EntryButton(Screen screen) {
        super(0, 0, ICON_W, 20, Component.translatable("packs.browse"));
        this.screen = new WeakReference<Screen>(screen);
    }

    static int fullWidth() {
        return ICON + GAP + Minecraft.getInstance().font.width(Component.translatable("packs.browse")) + 8;
    }

    void place(PackScreens.Box box) {
        if (box.x == getX() && box.y == getY() && box.w == getWidth() && box.h == getHeight() && placed) return;
        placed = true;
        setX(box.x);
        setY(box.y);
        setWidth(box.w);
        this.height = box.h;
        setTooltip(Tooltip.create(Component.translatable(iconOnly() ? "packs.browse" : "packs.browse.tooltip")));
    }

    boolean iconOnly() {
        return getWidth() <= ICON_W;
    }

    boolean contains(double x, double y) {
        return x >= getX() && y >= getY() && x < getX() + getWidth() && y < getY() + getHeight();
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        drawn = true;
        paint(g, mouseX, mouseY);
    }

    void paint(Gfx g, int mouseX, int mouseY) {
        int x = getX();
        int y = getY();
        g.sprite(contains(mouseX, mouseY) || isFocused() ? FACE_HIGHLIGHTED : FACE, x, y, getWidth(), getHeight());
        // The icon at its own size, or half of it in a low button.
        int size = getHeight() >= 20 ? ICON : BADGE;
        int textW = iconOnly() ? 0 : GAP + g.font().width(getMessage());
        int left = x + (getWidth() - size - textW) / 2;
        g.sprite(Ui.PACKS_ICON, left, y + (getHeight() - size) / 2, size, size);
        if (!iconOnly()) g.text(getMessage(), left + size + GAP, y + (getHeight() - 8) / 2, 0xFFFFFFFF, true);
    }

    void press() {
        click();
        Screen on = screen.get();
        if (on != null) EntryPoints.press(on);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        press();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!Keys.isActivate(key)) return false;
        press();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, Component.translatable("gui.narrate.button", getMessage()));
        output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.hovered"));
    }
}
