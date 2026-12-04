package gg.texturepacks.mod.gui.library;

import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * The installed packs as a scrolling list in the vanilla Resource Packs list's language: each row
 * a dark strip with a 32 px pack icon, the title, an Applied or Off line and one quiet detail line,
 * the row's actions as vanilla button faces on the right, and a 1 px white frame on hover or
 * focus. Section titles are upper case. Rows are laid out once per data or width change; a frame
 * draws only the visible ones. Keyboard: Up/Down between rows, Left/Right between a row's
 * buttons, Enter presses.
 */
public final class LibraryPanel extends PacksWidget {
    /** What a row's buttons do; the tab implements it. */
    public interface Actions {
        void primary(Row row);

        void page(Row row);

        void delete(Row row);

        /** Takes an applied pack out of the stack (its own button while Update is the main one). */
        void remove(Row row);
    }

    public static final int A_PRIMARY = 0;
    public static final int A_PAGE = 2;
    public static final int A_DELETE = 3;
    public static final int A_REMOVE = 4;

    private static final int ROW_H = 36;
    private static final int HEADER_H = 18;
    private static final int GAP = 4;
    /** Inset of the icon and the buttons inside a row's strip. */
    private static final int INSET = 2;
    private static final int ICON = 32;

    /** A laid-out button of a row, x relative to the panel. */
    static final class Face {
        int action;
        Component label;
        Component tooltip;
        int x;
        int w;
        boolean active = true;
    }

    /** One row (a pack) or a section header. */
    public static final class Row {
        public LibraryScan.Item item;
        public boolean applied;
        public boolean liked;
        public boolean compatible = true;
        Component header;
        /** The header upper-cased once for {@link Theme#sectionTitle}. */
        String headerText;
        int y;
        String title;
        Component status;
        int statusColor;
        String detail;
        final List<Face> faces = new ArrayList<Face>(4);

        boolean isHeader() {
            return header != null;
        }
    }

    private final Font font;
    private final Actions actions;
    private final List<Row> rows = new ArrayList<Row>();
    private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(1);
    private List<Row> source = new ArrayList<Row>();
    private Component empty = Component.empty();
    private int contentH;
    private double scroll;
    private int focusRow = -1;
    private int focusFace;
    private boolean dragging;
    private double grabOffset;

    public LibraryPanel(Font font, Actions actions) {
        super(0, 0, 100, 100, Component.translatable("packs.tab.library"));
        this.font = font;
        this.actions = actions;
    }

    /** New rows (packs first, then the player's own); keeps the scroll and the focused file. */
    public void setRows(List<Row> packs, Component emptyText) {
        String focusedFile = focusRow >= 0 && focusRow < rows.size() && !rows.get(focusRow).isHeader()
                ? rows.get(focusRow).item.file : null;
        this.source = packs;
        this.empty = emptyText;
        rebuild();
        focusRow = -1;
        if (focusedFile != null) {
            for (int i = 0; i < rows.size(); i++) {
                if (!rows.get(i).isHeader() && rows.get(i).item.file.equals(focusedFile)) focusRow = i;
            }
        }
    }

    @Override
    public void setWidth(int width) {
        if (width != this.width) {
            super.setWidth(width);
            rebuild();
        }
    }

    @Override
    public void setHeight(int height) {
        super.setHeight(height);
        setScroll(scroll);
    }

    private int listW() {
        return Math.min(width - Ui.SCROLLBAR_W - 8, 440);
    }

    /** Left edge of the list inside the panel (the tab lines its buttons up with it). */
    public int listLeft() {
        return listX();
    }

    /** Width of the list (rows, without the scrollbar). */
    public int listWidth() {
        return listW();
    }

    private int listX() {
        return (width - listW() - Ui.SCROLLBAR_W - 6) / 2;
    }

    private void rebuild() {
        rows.clear();
        int y = 2;
        boolean managedHeader = false;
        boolean otherHeader = false;
        int w = listW();
        for (Row r : source) {
            if (r.item.managed() && !managedHeader) {
                managedHeader = true;
                y = header(Component.translatable("packs.library.section.packs"), y);
            }
            if (!r.item.managed() && !otherHeader) {
                otherHeader = true;
                y = header(Component.translatable("packs.library.section.other"), y);
            }
            r.y = y;
            layoutRow(r, w);
            rows.add(r);
            y += ROW_H + GAP;
        }
        contentH = y;
        setScroll(scroll);
    }

    private int header(Component text, int y) {
        Row h = new Row();
        h.header = text;
        h.headerText = text.getString().toUpperCase(java.util.Locale.ROOT);
        h.y = y + (y > 2 ? 6 : 0);
        rows.add(h);
        return h.y + HEADER_H;
    }

    private void layoutRow(Row r, int w) {
        r.faces.clear();
        int right = w - INSET - 2;
        LibraryScan.Item it = r.item;
        String slug = it.slug();
        if (it.managed()) right = face(r, A_DELETE, Component.translatable("packs.library.delete"), null, right, 50);
        if (slug != null) {
            right = face(r, A_PAGE, Component.translatable("packs.library.page"), Component.translatable("packs.pack.site.tooltip"), right, 40);
        }
        // An update is the main action even for the applied pack; Remove then gets its own button.
        if (r.applied && it.updateAvailable) right = face(r, A_REMOVE, Component.translatable("packs.get.remove"), null, right, 56);
        String primary = it.updateAvailable ? "packs.get.update" : (r.applied ? "packs.get.remove" : "packs.get.apply");
        right = face(r, A_PRIMARY, Component.translatable(primary), null, right, 56);
        // Faces were added right to left: show them left to right.
        java.util.Collections.reverse(r.faces);
        int textW = Math.max(40, right - textOffset() - 6);
        r.title = Ui.trim(font, it.title(), textW);
        if (r.applied) {
            r.status = Component.translatable("packs.get.applied");
            r.statusColor = Theme.GREEN;
        } else {
            r.status = Component.translatable("packs.library.off");
            r.statusColor = Theme.TEXT_SECONDARY;
        }
        if (it.updateAvailable) {
            r.status = r.status.copy().append(Component.translatable("packs.separator")).append(Component.translatable("packs.library.update_available"));
        }
        StringBuilder detail = new StringBuilder();
        String sep = Component.translatable("packs.separator").getString();
        if (it.card != null && it.card.res > 0) detail.append(it.card.res).append('x');
        // Never a version line ("made for", "converted"): every pack works on every version.
        if (it.managed() && it.entry.color != null) {
            if (detail.length() > 0) detail.append(sep);
            detail.append(Component.translatable("packs.library.recolored", gg.texturepacks.mod.get.GetFlow.colorName(it.entry.color)).getString());
        }
        if (it.size > 0) {
            if (detail.length() > 0) detail.append(sep);
            detail.append(Ui.size(it.size));
        }
        if (it.card == null && !it.managed()) {
            if (detail.length() > 0) detail.append(sep);
            detail.append(it.folder ? Component.translatable("packs.library.folder").getString() : it.file);
        }
        r.detail = Ui.trim(font, detail.toString(), textW);
    }

    /** Left edge of a row's text, relative to the list. */
    private static int textOffset() {
        return INSET + ICON + 6;
    }

    private static int face(Row r, int action, Component label, Component tooltip, int right, int w) {
        Face f = new Face();
        f.action = action;
        f.label = label;
        f.tooltip = tooltip;
        f.w = w;
        f.x = right - w;
        r.faces.add(f);
        return f.x - 4;
    }

    // ------------------------------------------------------------------ scrolling

    private int maxScroll() {
        return Math.max(0, contentH - height);
    }

    private void setScroll(double value) {
        scroll = Math.max(0, Math.min(maxScroll(), value));
    }

    public double scroll() {
        return scroll;
    }

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        int x0 = getX() + listX();
        for (Row r : rows) {
            if (r.isHeader()) continue;
            int fy = getY() + r.y - (int) scroll + (ROW_H - 20) / 2;
            for (Face face : r.faces) {
                if (face.active) addVisible(out, r.title + ": " + face.label.getString(), x0 + face.x, fy, face.w, 20, getY(), getY() + height, expectOf(r, face));
            }
        }
        if (contentH > height) out.add(scrollBarTarget("scroll bar", getX() + listX() + listW() + 6, getY(), height, Ui.SCROLLBAR_W));
        return out;
    }

    @Override
    public TestTarget focusedTargetForTest() {
        if (focusRow < 0 || focusRow >= rows.size() || rows.get(focusRow).isHeader()) return null;
        Row r = rows.get(focusRow);
        if (focusFace < 0 || focusFace >= r.faces.size()) return null;
        Face face = r.faces.get(focusFace);
        int fy = getY() + r.y - (int) scroll + (ROW_H - 20) / 2;
        return new TestTarget(r.title + ": " + face.label.getString(), getX() + listX() + face.x, fy, face.w, 20, expectOf(r, face));
    }

    /** What a face's press must do (tests): apply, remove or update the file, its page, or the delete question. */
    private static String expectOf(Row r, Face face) {
        String file = r.item.file;
        switch (face.action) {
            case A_PRIMARY:
                if (r.item.updateAvailable) return "update:" + r.item.slug();
                return (r.applied ? "remove:" : "apply:") + file;
            case A_PAGE:
                return "link:/packs/" + r.item.slug();
            case A_REMOVE:
                return "remove:" + file;
            case A_DELETE:
                return "screen:ConfirmScreen";
            default:
                return null;
        }
    }

    @Override
    public String stateForTest() {
        StringBuilder s = new StringBuilder("scroll " + Math.round(scroll));
        for (Row r : rows) {
            if (r.isHeader()) continue;
            s.append(" | ").append(r.title).append(' ').append(r.applied).append(' ').append(r.liked)
                    .append(' ').append(r.status == null ? "" : r.status.getString());
            for (Face face : r.faces) s.append(" [").append(face.label.getString()).append(face.active ? "" : " off").append(']');
        }
        return s.toString();
    }

    public int rowCount() {
        int n = 0;
        for (Row r : rows) if (!r.isHeader()) n++;
        return n;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x0 = getX() + listX();
        int y0 = getY();
        long now = System.currentTimeMillis();
        if (rows.isEmpty()) {
            g.centeredText(empty, getX() + width / 2, y0 + Math.max(8, height / 6), Theme.TEXT_SECONDARY);
            return;
        }
        int lw = listW();
        boolean inside = isMouseOver(mouseX, mouseY);
        g.scissor(getX(), y0, getX() + width, y0 + height);
        Face hoverFace = null;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int ry = y0 + r.y - (int) scroll;
            if (ry + ROW_H < y0) continue;
            if (ry > y0 + height) break;
            if (r.isHeader()) {
                Theme.sectionTitle(g, x0, ry + 5, r.headerText);
                continue;
            }
            boolean rowHot = (inside && mouseX >= x0 && mouseX < x0 + lw && mouseY >= ry && mouseY < ry + ROW_H)
                    || (isFocused() && focusRow == i);
            g.fill(x0, ry, x0 + lw, ry + ROW_H, Theme.STRIP);
            if (rowHot) Theme.hoverFrame(g, x0, ry, lw, ROW_H);
            Ui.packIcon(g, r.item.card != null ? r.item.card.icon : null, PacksExecutors.PRIORITY_VISIBLE, x0 + INSET, ry + INSET, ICON, now);
            int tx = x0 + textOffset();
            g.text(r.title, tx, ry + 3, Theme.TEXT_PRIMARY, true);
            g.text(r.status, tx, ry + 14, r.statusColor, true);
            g.text(r.detail, tx, ry + 25, Theme.TEXT_SECONDARY, true);
            for (int f = 0; f < r.faces.size(); f++) {
                Face face = r.faces.get(f);
                int fx = x0 + face.x;
                int fy = ry + (ROW_H - 20) / 2;
                boolean over = inside && mouseX >= fx && mouseX < fx + face.w && mouseY >= fy && mouseY < fy + 20;
                boolean focused = isFocused() && focusRow == i && focusFace == f;
                if (over) hoverFace = face;
                Ui.buttonFace(g, fx, fy, face.w, 20, face.label, over || focused, face.active);
            }
        }
        g.endScissor();
        Ui.scrollbar(g, x0 + listW() + 6, y0, height, scroll, contentH);
        if (hoverFace != null && hoverFace.tooltip != null) {
            tooltip.clear();
            tooltip.add(hoverFace.tooltip.getVisualOrderText());
            g.tooltip(tooltip, mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------ input

    private boolean overBar(double mx) {
        int bx = getX() + listX() + listW() + 6;
        return contentH > height && mx >= bx && mx < bx + Ui.SCROLLBAR_W;
    }

    @Override
    protected boolean mouseDown(double mx, double my, int button) {
        if (button != 0) return false;
        if (overBar(mx)) {
            double top = Ui.scrollerTop(getY(), height, scroll, contentH);
            int scrollerH = Math.max(32, Math.min(height - 8, (int) ((long) height * height / Math.max(1, contentH))));
            grabOffset = (my >= top && my < top + scrollerH) ? my - top : scrollerH / 2.0;
            dragging = true;
            setScroll(Ui.scrollForDrag(my, getY(), height, contentH, grabOffset));
            return true;
        }
        int x0 = getX() + listX();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.isHeader()) continue;
            int ry = getY() + r.y - (int) scroll;
            int fy = ry + (ROW_H - 20) / 2;
            if (my < fy || my >= fy + 20) continue;
            for (int f = 0; f < r.faces.size(); f++) {
                Face face = r.faces.get(f);
                if (mx >= x0 + face.x && mx < x0 + face.x + face.w && face.active) {
                    focusRow = i;
                    focusFace = f;
                    click();
                    press(r, face);
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        if (!dragging) return false;
        setScroll(Ui.scrollForDrag(y, getY(), height, contentH, grabOffset));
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
        if (contentH <= height) return false;
        setScroll(scroll - amount * 40);
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (rows.isEmpty()) return false;
        if (focusRow < 0 || focusRow >= rows.size() || rows.get(focusRow).isHeader()) focusRow = nextRow(-1, 1);
        if (focusRow < 0) return false;
        Row r = rows.get(focusRow);
        if (Keys.isActivate(key)) {
            if (focusFace < r.faces.size() && r.faces.get(focusFace).active) {
                click();
                press(r, r.faces.get(focusFace));
            }
            return true;
        }
        if (key == Keys.LEFT && focusFace > 0) {
            focusFace--;
            return true;
        }
        if (key == Keys.RIGHT && focusFace < r.faces.size() - 1) {
            focusFace++;
            return true;
        }
        if (key == Keys.UP || key == Keys.DOWN) {
            int next = nextRow(focusRow, key == Keys.UP ? -1 : 1);
            if (next < 0) return false; // the edge: vanilla moves focus on
            focusRow = next;
            focusFace = Math.min(focusFace, rows.get(next).faces.size() - 1);
            reveal(rows.get(next));
            return true;
        }
        return false;
    }

    private int nextRow(int from, int dir) {
        for (int i = from + dir; i >= 0 && i < rows.size(); i += dir) {
            if (!rows.get(i).isHeader()) return i;
        }
        return -1;
    }

    private void reveal(Row r) {
        if (r.y - 4 < scroll) setScroll(r.y - 4);
        else if (r.y + ROW_H + 4 > scroll + height) setScroll(r.y + ROW_H + 4 - height);
    }

    private void press(Row r, Face face) {
        switch (face.action) {
            case A_PRIMARY:
                actions.primary(r);
                break;
            case A_PAGE:
                actions.page(r);
                break;
            case A_REMOVE:
                actions.remove(r);
                break;
            case A_DELETE:
                actions.delete(r);
                break;
            default:
                break;
        }
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused && (focusRow < 0 || focusRow >= rows.size() || rows.get(focusRow).isHeader())) {
            focusRow = nextRow(-1, 1);
            focusFace = 0;
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        if (focusRow >= 0 && focusRow < rows.size() && !rows.get(focusRow).isHeader()) {
            Row r = rows.get(focusRow);
            output.add(NarratedElementType.TITLE, Component.literal(r.item.title()).append(", ").append(r.status));
            if (focusFace < r.faces.size()) {
                Face f = r.faces.get(focusFace);
                output.add(NarratedElementType.USAGE, f.tooltip != null ? f.tooltip : f.label);
            }
            return;
        }
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
