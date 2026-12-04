package gg.texturepacks.mod.gui.players;

import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Packs players around you as a list in the Library's language: each row a dark strip with
 * the player's face, their name (with the gold mark for Pack Enthusiasts), the pack they share
 * with its icon, and Get and Page as vanilla button faces; a 1 px white frame on hover or focus.
 * Up/Down between rows, Left/Right between buttons, Enter presses.
 */
public final class PlayersPanel extends PacksWidget {
    /** What a row's buttons do; the tab implements it. */
    public interface Actions {
        void get(Row row);

        void page(Row row);
    }

    static final int ROW_H = 36;
    private static final int GAP = 4;
    private static final int GET_W = 70;
    private static final int PAGE_W = 40;
    /** Space between a row's strip edge and its right-hand button. */
    private static final int INSET = 4;

    /** One Packs player. Fields are prepared by the tab; a frame only draws them. */
    public static final class Row {
        public UUID id;
        public String name;
        public Object skin;
        public PresenceDtos.User user;
        public Component nameLine;
        public Component packLine;
        public int packColor = Colors.SECONDARY;
        public Component getLabel;
        public boolean getActive = true;
        public boolean hasPack;
        /** Set while the row shows a failed Get: its button runs this (Retry, Pack Enthusiasts, browser). */
        public Runnable action;
        String nameShown;
        String packShown;
        Component getShown;
        /** The Get button's width: wider when it carries an action such as Get Pack Enthusiasts. */
        int getW = GET_W;
        int y;
    }

    private final Font font;
    private final Actions actions;
    private final List<Row> rows = new ArrayList<Row>();
    private final Component pageLabel = Component.translatable("packs.library.page");
    private Component empty = Component.empty();
    private double scroll;
    private int focusRow = -1;
    private boolean dragging;
    private double grabOffset;
    private int focusFace;

    public PlayersPanel(Font font, Actions actions) {
        super(0, 0, 100, 100, Component.translatable("packs.tab.players"));
        this.font = font;
        this.actions = actions;
    }

    public void setRows(List<Row> next, Component emptyText) {
        UUID focused = focusRow >= 0 && focusRow < rows.size() ? rows.get(focusRow).id : null;
        rows.clear();
        rows.addAll(next);
        empty = emptyText;
        focusRow = -1;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            r.y = 2 + i * (ROW_H + GAP);
            if (r.id.equals(focused)) focusRow = i;
        }
        layoutTexts();
        setScroll(scroll);
    }

    public int rowCount() {
        return rows.size();
    }

    /** Presses a row's Get like a click (tests). */
    public void pressGet(int index) {
        if (index < 0 || index >= rows.size()) return;
        Row r = rows.get(index);
        if (r.hasPack && r.getActive) actions.get(r);
    }

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        int x0 = getX() + listX();
        int pageX = x0 + listW() - PAGE_W - INSET;
        for (Row r : rows) {
            if (!r.hasPack) continue;
            int fy = getY() + r.y - (int) scroll + (ROW_H - 20) / 2;
            if (r.getActive) addVisible(out, r.name + ": " + r.getLabel.getString(), pageX - GAP - r.getW, fy, r.getW, 20, getY(), getY() + height, getExpect(r));
            addVisible(out, r.name + ": " + Component.translatable("packs.library.page").getString(), pageX, fy, PAGE_W, 20, getY(), getY() + height, "pack:" + r.user.pack.slug);
        }
        if (contentH() > height) out.add(scrollBarTarget("scroll bar", x0 + listW() + 6, getY(), height, Ui.SCROLLBAR_W));
        return out;
    }

    @Override
    public TestTarget focusedTargetForTest() {
        if (focusRow < 0 || focusRow >= rows.size()) return null;
        Row r = rows.get(focusRow);
        if (!r.hasPack) return null;
        int x0 = getX() + listX();
        int pageX = x0 + listW() - PAGE_W - INSET;
        int fy = getY() + r.y - (int) scroll + (ROW_H - 20) / 2;
        if (focusFace == 0) {
            return r.getActive ? new TestTarget(r.name + ": " + r.getLabel.getString(), pageX - GAP - r.getW, fy, r.getW, 20, getExpect(r)) : null;
        }
        return new TestTarget(r.name + ": " + Component.translatable("packs.library.page").getString(), pageX, fy, PAGE_W, 20, "pack:" + r.user.pack.slug);
    }

    /** A row's Get: an install call for the shared pack, or the action of the problem it shows. */
    private static String getExpect(Row r) {
        if (r.action != null) return "action";
        // Installed already: the button puts it on (no install call).
        String key = r.getLabel != null && r.getLabel.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t ? t.getKey() : "";
        return "packs.get.apply".equals(key) ? "switch" : "get:" + r.user.pack.slug;
    }

    @Override
    public String stateForTest() {
        StringBuilder s = new StringBuilder("scroll " + Math.round(scroll));
        for (Row r : rows) {
            s.append(" | ").append(r.name).append(' ')
                    .append(r.packLine == null ? "" : r.packLine.getString()).append(' ')
                    .append(r.getLabel == null ? "" : r.getLabel.getString()).append(r.getActive ? "" : " off");
        }
        return s.toString();
    }

    private int listW() {
        return Math.min(width - Ui.SCROLLBAR_W - 8, 440);
    }

    private int listX() {
        return (width - listW() - Ui.SCROLLBAR_W - 6) / 2;
    }

    private int contentH() {
        return rows.isEmpty() ? 0 : 2 + rows.size() * (ROW_H + GAP);
    }

    @Override
    public void setWidth(int width) {
        boolean changed = width != this.width;
        super.setWidth(width);
        if (changed) layoutTexts();
    }

    @Override
    public void setHeight(int height) {
        super.setHeight(height);
        setScroll(scroll);
    }

    private void layoutTexts() {
        int maxGet = Math.max(GET_W, Math.min(150, listW() / 3));
        for (Row r : rows) {
            int labelW = r.getLabel == null ? 0 : font.width(r.getLabel);
            r.getW = Math.max(GET_W, Math.min(maxGet, labelW + 16));
            r.getShown = r.getLabel == null ? Component.empty()
                    : labelW + 8 > r.getW ? Component.literal(Ui.trim(font, r.getLabel.getString(), r.getW - 8)) : r.getLabel;
            int textW = Math.max(40, listW() - 38 - r.getW - PAGE_W - INSET - 2 * GAP - 6);
            r.nameShown = Ui.trim(font, r.name, textW - 12);
            r.packShown = Ui.trim(font, r.packLine.getString(), textW - (r.hasPack ? 12 : 0));
        }
    }

    private void setScroll(double value) {
        scroll = Math.max(0, Math.min(Math.max(0, contentH() - height), value));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x0 = getX() + listX();
        int y0 = getY();
        if (rows.isEmpty()) {
            g.centeredText(empty, getX() + width / 2, y0 + Math.max(8, height / 6), Theme.TEXT_SECONDARY);
            return;
        }
        long now = System.currentTimeMillis();
        int w = listW();
        boolean inside = isMouseOver(mouseX, mouseY);
        g.scissor(getX(), y0, getX() + width, y0 + height);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int ry = y0 + r.y - (int) scroll;
            if (ry + ROW_H < y0) continue;
            if (ry > y0 + height) break;
            boolean rowHot = (inside && mouseX >= x0 && mouseX < x0 + w && mouseY >= ry && mouseY < ry + ROW_H)
                    || (isFocused() && focusRow == i);
            g.fill(x0, ry, x0 + w, ry + ROW_H, Theme.STRIP);
            if (rowHot) Theme.hoverFrame(g, x0, ry, w, ROW_H);
            if (r.skin != null) Mc.face(g, r.skin, x0 + 6, ry + 6, 24);
            int tx = x0 + 38;
            // The same icon as in the name tag: green, gold for Pack Enthusiasts.
            g.text(Badges.icon(r.user), tx, ry + 7, Theme.TEXT_PRIMARY, true);
            g.text(r.nameShown, tx + 12, ry + 7, Theme.TEXT_PRIMARY, true);
            int px = tx;
            if (r.hasPack) {
                Ui.packIcon(g, r.user.pack.icon, PacksExecutors.PRIORITY_VISIBLE, tx, ry + 18, 9, now);
                px += 12;
            }
            g.text(r.packShown, px, ry + 19, r.packColor, true);
            int fy = ry + (ROW_H - 20) / 2;
            int pageX = x0 + w - PAGE_W - INSET;
            int getX = pageX - GAP - r.getW;
            if (r.hasPack) {
                face(g, getX, fy, r.getW, r.getShown, r.getActive, inside, mouseX, mouseY, i, 0);
                face(g, pageX, fy, PAGE_W, pageLabel, true, inside, mouseX, mouseY, i, 1);
            }
        }
        g.endScissor();
        Ui.scrollbar(g, x0 + w + 6, y0, height, scroll, contentH());
    }

    private void face(Gfx g, int x, int y, int w, Component label, boolean active, boolean inside, int mouseX, int mouseY, int row, int index) {
        boolean over = inside && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 20;
        boolean focused = isFocused() && focusRow == row && focusFace == index;
        Ui.buttonFace(g, x, y, w, 20, label, over || focused, active);
    }

    // ------------------------------------------------------------------ input

    private boolean overBar(double mx) {
        int bx = getX() + listX() + listW() + 6;
        return contentH() > height && mx >= bx && mx < bx + Ui.SCROLLBAR_W;
    }

    @Override
    protected boolean mouseDown(double mx, double my, int button) {
        if (button != 0) return false;
        if (overBar(mx)) {
            // The scroll bar drawn beside the list takes presses and drags like vanilla's lists.
            double top = Ui.scrollerTop(getY(), height, scroll, contentH());
            int scrollerH = Math.max(32, Math.min(height - 8, (int) ((long) height * height / Math.max(1, contentH()))));
            grabOffset = (my >= top && my < top + scrollerH) ? my - top : scrollerH / 2.0;
            dragging = true;
            setScroll(Ui.scrollForDrag(my, getY(), height, contentH(), grabOffset));
            return true;
        }
        int x0 = getX() + listX();
        int w = listW();
        int pageX = x0 + w - PAGE_W - INSET;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (!r.hasPack) continue;
            int getX = pageX - GAP - r.getW;
            int ry = getY() + r.y - (int) scroll;
            int fy = ry + (ROW_H - 20) / 2;
            if (my < fy || my >= fy + 20) continue;
            if (mx >= getX && mx < getX + r.getW && r.getActive) {
                focusRow = i;
                focusFace = 0;
                click();
                actions.get(r);
                return true;
            }
            if (mx >= pageX && mx < pageX + PAGE_W) {
                focusRow = i;
                focusFace = 1;
                click();
                actions.page(r);
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        if (!dragging) return false;
        setScroll(Ui.scrollForDrag(y, getY(), height, contentH(), grabOffset));
        return true;
    }

    @Override
    protected boolean mouseUp(double x, double y, int button) {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    @Override
    protected boolean wheel(double x, double y, double amount) {
        if (contentH() <= height) return false;
        setScroll(scroll - amount * 40);
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (rows.isEmpty()) return false;
        if (focusRow < 0 || focusRow >= rows.size()) focusRow = 0;
        Row r = rows.get(focusRow);
        if (Keys.isActivate(key)) {
            if (!r.hasPack) return true;
            click();
            if (focusFace == 0 && r.getActive) actions.get(r);
            else if (focusFace == 1) actions.page(r);
            return true;
        }
        if (key == Keys.LEFT && focusFace > 0) {
            focusFace--;
            return true;
        }
        if (key == Keys.RIGHT && focusFace < 1) {
            focusFace++;
            return true;
        }
        if (key == Keys.UP || key == Keys.DOWN) {
            int next = focusRow + (key == Keys.UP ? -1 : 1);
            if (next < 0 || next >= rows.size()) return false;
            focusRow = next;
            Row n = rows.get(next);
            if (n.y - 4 < scroll) setScroll(n.y - 4);
            else if (n.y + ROW_H + 4 > scroll + height) setScroll(n.y + ROW_H + 4 - height);
            return true;
        }
        return false;
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused && (focusRow < 0 || focusRow >= rows.size())) {
            // The first row with something to press (a row without a shared pack has no buttons).
            focusRow = rows.isEmpty() ? -1 : 0;
            focusFace = 0;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).hasPack) {
                    focusRow = i;
                    focusFace = rows.get(i).getActive ? 0 : 1;
                    break;
                }
            }
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        if (focusRow >= 0 && focusRow < rows.size()) {
            Row r = rows.get(focusRow);
            output.add(NarratedElementType.TITLE, CommonComponents.joinForNarration(r.nameLine, r.packLine));
            if (r.hasPack) output.add(NarratedElementType.USAGE, focusFace == 0 ? r.getLabel : Component.translatable("packs.library.page"));
            return;
        }
        output.add(NarratedElementType.TITLE, rows.isEmpty() ? empty : getMessage());
    }
}
