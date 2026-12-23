package gg.texturepacks.mod.gui.compat;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//?}

/**
 * Base of the mod's own widgets: a vanilla {@link AbstractWidget} (so focus, narration, tab order
 * and controller mods work) whose drawing and input arrive through version-neutral methods.
 * Subclasses implement {@link #draw}; input methods receive GUI coordinates, the key codes of
 * {@link Keys} and mouse buttons numbered 0 left, 1 right, 2 middle on every version.
 */
public abstract class PacksWidget extends AbstractWidget {
    protected PacksWidget(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    /** Draws the widget. Called only while visible. */
    protected abstract void draw(Gfx g, int mouseX, int mouseY, float delta);

    /** A press inside the widget. Return true to consume it (and take focus). */
    protected boolean mouseDown(double x, double y, int button) {
        return false;
    }

    protected boolean mouseUp(double x, double y, int button) {
        return false;
    }

    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        return false;
    }

    protected boolean wheel(double x, double y, double amount) {
        return false;
    }

    /** Scroll with both axes (trackpad horizontal gestures + vertical mouse wheel). */
    protected boolean wheel(double x, double y, double scrollX, double scrollY) {
        return wheel(x, y, scrollY);
    }

    /** A key press while focused. {@code key} compares against {@link Keys}. */
    protected boolean key(int key, int modifiers) {
        return false;
    }

    /**
     * The game's mouse button as 0 left, 1 right, 2 middle. 26.3 moved to SDL numbering (1 left,
     * 2 middle, 3 right); before it the game used GLFW's (0 left, 1 right, 2 middle).
     */
    public static int button(int game) {
        if (game == InputConstants.MOUSE_BUTTON_LEFT) return 0;
        if (game == InputConstants.MOUSE_BUTTON_RIGHT) return 1;
        if (game == InputConstants.MOUSE_BUTTON_MIDDLE) return 2;
        //? if >=26.3 {
        return game - 1;
        //?} else {
        /*return game;
        *///?}
    }

    /**
     * A spot a player can click, for tests: its label, rectangle in GUI pixels and what a click
     * there must do ({@code expect}, read by the button walk: {@code pack:<slug>}, {@code results},
     * {@code gallery:<index>}, {@code scroll}, {@code apply:<file>} ...; null when the widget's
     * class says it, as for the heart or Get).
     */
    public record TestTarget(String label, int x, int y, int w, int h, String expect) {
        public TestTarget(String label, int x, int y, int w, int h) {
            this(label, x, y, w, h, null);
        }
    }

    /** Every spot of this widget a player can click right now (the button-walk gametest clicks each). */
    public java.util.List<TestTarget> clickTargetsForTest() {
        if (!active || !visible || !handlesClicks()) return java.util.List.of();
        return java.util.List.of(new TestTarget(getMessage().getString(), getX(), getY(), getWidth(), getHeight()));
    }

    /**
     * The spot Enter or Space acts on while this widget has keyboard focus (tests), or null when
     * the widget has one action (then it is the widget's own target).
     */
    public TestTarget focusedTargetForTest() {
        return null;
    }

    private static final ClassValue<Boolean> CLICKS = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return declares(type, "mouseDown", double.class, double.class, int.class);
        }
    };
    private static final ClassValue<Boolean> POINTER = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return CLICKS.get(type)
                    || declares(type, "wheel", double.class, double.class, double.class)
                    || declares(type, "wheel", double.class, double.class, double.class, double.class);
        }
    };

    private static boolean declares(Class<?> type, String name, Class<?>... params) {
        for (Class<?> c = type; c != PacksWidget.class && c != null; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod(name, params);
                return true;
            } catch (NoSuchMethodException ignored) {
            }
        }
        return false;
    }

    /** True when a subclass reacts to presses at all (pictures and text lines do not). */
    private boolean handlesClicks() {
        return CLICKS.get(getClass());
    }

    /**
     * A screen hands a press (and the wheel) to the first child whose box holds the pointer, even
     * when that child ignores it. Pictures and text (no {@link #mouseDown}, no {@link #wheel}) are
     * therefore never "under the pointer", so a control drawn on or beside them still gets the
     * click (P3: the Account tab's drawn header covered Get Pack Enthusiasts). Hover for tooltips
     * comes from the render pass and is not affected.
     */
    @Override
    public boolean isMouseOver(double x, double y) {
        return POINTER.get(getClass()) && super.isMouseOver(x, y);
    }

    /** What a click changes that the label does not show, for tests. */
    public String stateForTest() {
        return "";
    }

    /** Keeps a test target only when its middle is inside {@code [top, bottom)}. */
    protected static void addVisible(java.util.List<TestTarget> out, String label, int x, int y, int w, int h, int top, int bottom) {
        addVisible(out, label, x, y, w, h, top, bottom, null);
    }

    protected static void addVisible(java.util.List<TestTarget> out, String label, int x, int y, int w, int h, int top, int bottom, String expect) {
        int mid = y + Math.min(h, 30) / 2;
        if (mid >= top && mid < bottom) out.add(new TestTarget(label, x, y, w, h, expect));
    }

    /**
     * A scroll bar's track as a test target: a press low on the track (three quarters down) jumps
     * the list there, so the scroll position must change.
     */
    protected static TestTarget scrollBarTarget(String label, int x, int top, int height, int barW) {
        int y = top + height * 3 / 4 - 3;
        return new TestTarget(label, x, y, barW, 6, "scroll");
    }

    /** The vanilla button click sound (respects the volume sliders). */
    protected void click() {
        playDownSound(Minecraft.getInstance().getSoundManager());
    }

    //? if >=26.4 {
    /*@Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        draw(Gfx.wrap(graphics), graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
    }

    protected final boolean isHoveredOrFocused() {
        return isHighlighted();
    }
    *///?} elif >=26.1 {
    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        draw(Gfx.wrap(graphics), mouseX, mouseY, delta);
    }
    //?} else {
    /*@Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        draw(Gfx.wrap(graphics), mouseX, mouseY, delta);
    }
    *///?}

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (!visible || !isMouseOver(x, y)) return false;
        return wheel(x, y, scrollX, scrollY);
    }

    //? if >=1.21.9 {
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !isMouseOver(event.x(), event.y())) return false;
        return mouseDown(event.x(), event.y(), button(event.button()));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return mouseUp(event.x(), event.y(), button(event.button()));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return mouseDrag(event.x(), event.y(), button(event.button()), dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return active && visible && key(event.input(), event.modifiers());
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!active || !visible || !isMouseOver(x, y)) return false;
        return mouseDown(x, y, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return mouseUp(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return mouseDrag(x, y, button, dx, dy);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return active && visible && key(keyCode, modifiers);
    }
    *///?}
}
