package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * "What Packs sends" (SPEC section 2, Privacy): the complete list of what the mod sends to
 * texturepacks.gg, and what it never sends. Plain text in the vanilla options-screen frame (menu
 * background, centred white title, header and footer separators, vanilla buttons), with the
 * privacy policy one click away. Keep this list in step with the code: anything not here is not
 * sent.
 */
public final class WhatPacksSendsScreen extends PacksBaseScreen {
    private static final String[] SENT = {
            "packs.sends.account", "packs.sends.install", "packs.sends.game", "packs.sends.browse",
            "packs.sends.downloads", "packs.sends.presence", "packs.sends.players"};
    private static final String[] NEVER = {"packs.sends.never", "packs.sends.session"};

    private final Screen parent;
    private HeaderAndFooterLayout layout;
    private final List<FormattedCharSequence> lines = new ArrayList<FormattedCharSequence>();
    private final List<Integer> colors = new ArrayList<Integer>();
    /** Per line: x offset (wrapped item lines hang under the text), gap above, marker in front. */
    private final List<Integer> offsets = new ArrayList<Integer>();
    private final List<Integer> gaps = new ArrayList<Integer>();
    private final List<Boolean> markers = new ArrayList<Boolean>();
    private static final String MARKER = "- ";
    private static final int ITEM_GAP = 3;
    /** Space above the list and between the sent list and the notes. */
    private static final int GAP = 8;
    private int textX;
    private int textW;
    /** The list scrolls (wheel) when it is taller than the space between header and footer. */
    private double scroll;
    private int contentH;

    public WhatPacksSendsScreen(Screen parent) {
        super(Component.translatable("packs.sends.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layout = new HeaderAndFooterLayout(this);
        layout.addTitleHeader(getTitle(), font);
        LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(new SleekButton(150, 20, Component.translatable("packs.sends.privacy"), Theme.Style.SECONDARY,
                () -> Links.confirm(this, Links.privacy())));
        footer.addChild(new SleekButton(150, 20, CommonComponents.GUI_DONE, Theme.Style.SECONDARY, this::onClose));
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    @Override
    protected void drawMenuBackground(Gfx g) {
        menuBackground(0, 0, width, height);
        if (layout != null) {
            Theme.headerBar(g, width, layout.getHeaderHeight());
            Theme.footerBar(g, height - layout.getFooterHeight(), width, layout.getFooterHeight());
        }
    }

    @Override
    protected void repositionElements() {
        if (layout == null) return;
        layout.arrangeElements();
        textW = Math.min(360, width - 40);
        textX = (width - textW) / 2;
        lines.clear();
        colors.clear();
        offsets.clear();
        gaps.clear();
        markers.clear();
        // One item per entry: a "-" marker, wrapped lines indented under the text, a small gap
        // between items, so a wrapped line never reads like an item of its own.
        int indent = font.width(MARKER);
        for (String key : SENT) {
            boolean first = true;
            for (FormattedCharSequence line : font.split(Component.translatable(key), textW - indent)) {
                lines.add(line);
                offsets.add(indent);
                markers.add(first);
                gaps.add(first && lines.size() > 1 ? ITEM_GAP : 0);
                colors.add(Colors.TEXT);
                first = false;
            }
        }
        boolean firstNote = true;
        for (String key : NEVER) {
            boolean firstLine = true;
            for (FormattedCharSequence line : font.split(Component.translatable(key), textW)) {
                lines.add(line);
                offsets.add(0);
                markers.add(false);
                gaps.add(firstLine ? (firstNote ? GAP : ITEM_GAP + 3) : 0);
                colors.add(Colors.SECONDARY);
                firstLine = false;
                firstNote = false;
            }
        }
        contentH = GAP;
        for (int g : gaps) contentH += g;
        contentH += lines.size() * 11 + 4;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private int viewH() {
        return layout == null ? 0 : height - layout.getHeaderHeight() - layout.getFooterHeight();
    }

    private double maxScroll() {
        return Math.max(0, contentH - viewH());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - scrollY * 22));
        return true;
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
    }

    @Override
    public Component getNarrationMessage() {
        Component all = getTitle();
        for (String key : SENT) all = net.minecraft.network.chat.CommonComponents.joinForNarration(all, Component.translatable(key));
        for (String key : NEVER) all = net.minecraft.network.chat.CommonComponents.joinForNarration(all, Component.translatable(key));
        return all;
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        int top = layout.getHeaderHeight();
        int bottom = height - layout.getFooterHeight();
        int y = top + GAP - (int) Math.round(scroll);
        g.scissor(0, top, width, bottom);
        for (int i = 0; i < lines.size(); i++) {
            y += gaps.get(i);
            if (y > bottom) break;
            if (y + 9 >= top) {
                if (markers.get(i)) g.text(MARKER, textX, y, colors.get(i), true);
                g.text(lines.get(i), textX + offsets.get(i), y, colors.get(i), true);
            }
            y += 11;
        }
        g.endScissor();
        // Small windows: vanilla's scrollbar beside the text (the wheel scrolls).
        if (maxScroll() > 0) Ui.scrollbar(g, Math.min(width - Ui.SCROLLBAR_W - 2, textX + textW + 6), top + 2, bottom - top - 4, scroll, contentH);
    }
}
