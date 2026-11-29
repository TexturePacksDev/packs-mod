package gg.texturepacks.mod.legacy.gui;

/** Vertical scroll of a list area: wheel, vanilla scrollbar, drag. Client thread. */
public final class Scroll {
    public static final int STEP = 24;

    public float value;
    public int content;
    public int view;
    private boolean dragging;

    public int max() {
        return Math.max(0, content - view);
    }

    public void clamp() {
        if (value > max()) value = max();
        if (value < 0) value = 0;
    }

    public void set(int content, int view) {
        this.content = content;
        this.view = view;
        clamp();
    }

    public void wheel(int direction) {
        value -= direction * STEP;
        clamp();
    }

    public void draw(int x, int top, int bottom) {
        Ui.scrollbar(x, top, bottom, content, value);
    }

    /** A press on the scrollbar column starts a drag. */
    public boolean press(int mouseX, int mouseY, int x, int top, int bottom) {
        if (max() <= 0 || mouseX < x || mouseX >= x + 6 || mouseY < top || mouseY >= bottom) return false;
        dragging = true;
        drag(mouseY, top, bottom);
        return true;
    }

    public void drag(int mouseY, int top, int bottom) {
        if (!dragging) return;
        int view = bottom - top;
        int thumb = Math.max(32, Math.min(view - 8, view * view / Math.max(1, content)));
        float f = (mouseY - top - thumb / 2f) / Math.max(1f, view - thumb);
        value = f * max();
        clamp();
    }

    public void release() {
        dragging = false;
    }

    public boolean dragging() {
        return dragging;
    }
}
