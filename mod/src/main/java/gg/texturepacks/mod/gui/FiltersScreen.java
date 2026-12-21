package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Filters popup over Discover: resolution and tag chips on one 4-column grid (vanilla buttons,
 * the chosen ones in yellow with a white frame), the Pack Enthusiasts choice (All or Only) as two chips across
 * that grid, and Reset and Done as plain vanilla buttons. It never offers a version filter.
 */
public final class FiltersScreen extends PacksPopupScreen {
    private static final int MODAL_W = 328;
    private static final int PAD = 10;
    private static final int CHIP_H = 20;
    private static final int GAP = 4;
    private static final int COLS = 4;
    /** A group label line (section title plus the space under it). */
    private static final int LABEL_H = 12;
    /** Space between groups. */
    private static final int GROUP_GAP = 8;
    /** The 1.5x popup title. */
    private static final int TITLE_H = 12;
    private static final int CLOSE = 14;
    private static final int MAX_TAGS = 12;

    private final PacksScreen parent;
    private Catalog.Filters filters;
    private boolean loading;

    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;
    private int titleX;
    private int titleY;
    private int resLabelY;
    private int tagsLabelY = -1;
    private int entLabelY;
    private SleekButton resetBtn;

    // Group labels, upper-cased once (Theme.sectionTitle then draws them without allocating)
    private final String resolutionLabel = upper("packs.filters.resolution");
    private final String tagsLabel = upper("packs.filters.tags");
    private final String enthusiastsLabel = upper("packs.filters.enthusiasts");

    public FiltersScreen(PacksScreen parent) {
        super(Component.translatable("packs.filters.title"));
        this.parent = parent;
    }

    private static String upper(String key) {
        return Component.translatable(key).getString().toUpperCase(Locale.ROOT);
    }

    @Override
    protected Screen popupParent() {
        return parent;
    }

    @Override
    protected Layout popupLayout() {
        return null;
    }

    @Override
    protected void drawPopupChrome(Gfx g) {
        if (modalW > 0 && modalH > 0) {
            Theme.modalSurface(g, modalX, modalY, modalW, modalH, 0);
        }
    }

    @Override
    protected int[] modalBounds() {
        return modalW > 0 && modalH > 0 ? new int[]{modalX, modalY, modalW, modalH} : null;
    }

    @Override
    protected void init() {
        initParent();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && filters == null) {
            filters = core.json().peek(ApiClient.filtersPath(), Catalog.Filters.class);
            if (filters == null && !loading) {
                loading = true;
                core.json().load(ApiClient.filtersPath(), Catalog.Filters.class, PacksCore.CONFIG_MAX_AGE_MS,
                        new JsonCache.Listener<Catalog.Filters>() {
                            @Override
                            public void onData(Catalog.Filters data, boolean fresh) {
                                boolean first = filters == null;
                                filters = data;
                                if (first && Screens.current(minecraft) == FiltersScreen.this) rebuildWidgets();
                            }

                            @Override
                            public void onError(ApiException error, boolean hasData) {
                                loading = false;
                            }
                        });
            }
        }
        buildModal();
    }

    private void buildModal() {
        clearWidgets();
        modalW = Math.min(MODAL_W, Math.max(240, width - 24));
        int innerW = modalW - 2 * PAD;

        List<Integer> resolutions = filters != null && !filters.resolutions.isEmpty()
                ? filters.resolutions : Arrays.asList(8, 16, 32, 64, 128, 256, 512, 1024);

        List<Catalog.Tag> sortedTags = new ArrayList<Catalog.Tag>();
        if (filters != null && !filters.tags.isEmpty()) {
            sortedTags.addAll(filters.tags);
            sortedTags.sort((a, b) -> Integer.compare(b.count, a.count));
        }

        // One 4-column grid for resolutions and tags; the Enthusiasts chips and the footer span it.
        int chipW = (innerW - (COLS - 1) * GAP) / COLS;
        int resRows = rows(resolutions.size());
        int fixedH = PAD + TITLE_H + GROUP_GAP
                + LABEL_H + gridH(resRows) + GROUP_GAP
                + LABEL_H + CHIP_H + GROUP_GAP
                + CHIP_H + PAD;

        // The popup stays between the header and the footer; a window too short for that uses the whole screen.
        int top = PacksScreen.HEADER_H + 6;
        int bottom = height - PacksScreen.FOOTER_H - 6;
        if (fixedH > bottom - top) {
            top = 6;
            bottom = height - 6;
        }

        // Tags in popularity order, as many rows as there is room for
        int maxTagRows = Math.max(0, (bottom - top - fixedH - LABEL_H - GROUP_GAP + GAP) / (CHIP_H + GAP));
        int shownTags = Math.min(Math.min(sortedTags.size(), MAX_TAGS), maxTagRows * COLS);
        int tagRows = rows(shownTags);

        modalH = fixedH + (tagRows > 0 ? LABEL_H + gridH(tagRows) + GROUP_GAP : 0);
        modalX = (width - modalW) / 2;
        modalY = Math.max(top, top + (bottom - top - modalH) / 2);

        int x0 = modalX + PAD;
        int y = modalY + PAD;
        titleX = x0;
        titleY = y;

        // Square close button in the top right corner
        SleekButton close = new SleekButton(CLOSE, CLOSE, Component.literal("\u2715"), Theme.Style.GHOST, this::onClose);
        close.setPosition(modalX + modalW - CLOSE - 6, modalY + 6);
        addRenderableWidget(close);

        y += TITLE_H + GROUP_GAP;

        // Resolution chips
        resLabelY = y;
        y += LABEL_H;
        for (int i = 0; i < resolutions.size(); i++) {
            final Integer r = resolutions.get(i);
            addRenderableWidget(gridChip(x0, y, i, chipW, innerW, r + "x",
                    () -> DiscoverState.resolutions.contains(r), () -> {
                        if (!DiscoverState.resolutions.add(r)) DiscoverState.resolutions.remove(r);
                        syncReset();
                    }));
        }
        y += gridH(resRows) + GROUP_GAP;

        // Tag chips on the same grid
        if (shownTags > 0) {
            tagsLabelY = y;
            y += LABEL_H;
            for (int i = 0; i < shownTags; i++) {
                final Catalog.Tag tag = sortedTags.get(i);
                addRenderableWidget(gridChip(x0, y, i, chipW, innerW, prettyTagLabel(tag.label),
                        () -> DiscoverState.tags.contains(tag.id), () -> {
                            if (!DiscoverState.tags.add(tag.id)) DiscoverState.tags.remove(tag.id);
                            syncReset();
                        }));
            }
            y += gridH(tagRows) + GROUP_GAP;
        } else {
            tagsLabelY = -1;
        }

        // Pack Enthusiasts: All or Only, two chips across the grid (they are never hidden)
        entLabelY = y;
        y += LABEL_H;
        String[] entVals = {DiscoverState.ENTHUSIASTS_ALL, DiscoverState.ENTHUSIASTS_ONLY};
        int segW = (innerW - (entVals.length - 1) * GAP) / entVals.length;
        for (int i = 0; i < entVals.length; i++) {
            final String val = entVals[i];
            int w = i == entVals.length - 1 ? innerW - i * (segW + GAP) : segW;
            String lbl = Component.translatable("packs.filters.enthusiasts." + val).getString();
            ChipToggle seg = new ChipToggle(x0 + i * (segW + GAP), y, w, CHIP_H, lbl, "filter-enthusiasts:" + val,
                    () -> val.equals(DiscoverState.enthusiasts),
                    () -> {
                        DiscoverState.enthusiasts = val;
                        syncReset();
                    });
            addRenderableWidget(seg);
        }
        y += CHIP_H + GROUP_GAP;

        // Footer: Reset (off when nothing is set) and Done, plain vanilla buttons across the grid
        int halfW = (innerW - GAP) / 2;
        resetBtn = new SleekButton(halfW, CHIP_H, Component.translatable("packs.filters.reset"),
                Theme.Style.SECONDARY, () -> {
            DiscoverState.clearFilters();
            rebuildWidgets();
        });
        resetBtn.setPosition(x0, y);
        syncReset();
        SleekButton done = new SleekButton(innerW - halfW - GAP, CHIP_H, CommonComponents.GUI_DONE,
                Theme.Style.SECONDARY, this::onClose);
        done.setPosition(x0 + halfW + GAP, y);
        addRenderableWidget(resetBtn);
        addRenderableWidget(done);
    }

    private static int rows(int count) {
        return (count + COLS - 1) / COLS;
    }

    private static int gridH(int rows) {
        return rows <= 0 ? 0 : rows * (CHIP_H + GAP) - GAP;
    }

    /** Chip {@code i} of a 4-column grid whose first row starts at {@code y}; the last column takes the rounding. */
    private static ChipToggle gridChip(int x0, int y, int i, int chipW, int innerW, String label,
                                       java.util.function.BooleanSupplier selected, Runnable onToggle) {
        int col = i % COLS;
        int row = i / COLS;
        int w = col == COLS - 1 ? innerW - col * (chipW + GAP) : chipW;
        return new ChipToggle(x0 + col * (chipW + GAP), y + row * (CHIP_H + GAP), w, CHIP_H, label, "filter-chip", selected, onToggle);
    }

    private void syncReset() {
        if (resetBtn != null) resetBtn.active = DiscoverState.activeFilters() > 0;
    }

    private static String prettyTagLabel(String label) {
        if (label == null) return "";
        if ("pvp".equalsIgnoreCase(label.trim())) return "PvP";
        return label;
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        int x0 = modalX + PAD;
        Theme.modalTitle(g, titleX, titleY, getTitle());
        Theme.sectionTitle(g, x0, resLabelY, resolutionLabel);
        if (tagsLabelY >= 0) Theme.sectionTitle(g, x0, tagsLabelY, tagsLabel);
        Theme.sectionTitle(g, x0, entLabelY, enthusiastsLabel);
    }

    @Override
    protected void repositionElements() {
        resizeParent();
        buildModal();
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
        parent.filtersChanged();
    }

    /** A filter chip (vanilla button face) backed by a live selection predicate. */
    private static final class ChipToggle extends PacksWidget {
        private final String label;
        private final String expect;
        private final java.util.function.BooleanSupplier selected;
        private final Runnable onToggle;

        ChipToggle(int x, int y, int w, int h, String label, String expect,
                   java.util.function.BooleanSupplier selected, Runnable onToggle) {
            super(x, y, w, h, Component.literal(label));
            this.label = label;
            this.expect = expect;
            this.selected = selected;
            this.onToggle = onToggle;
        }

        @Override
        public List<TestTarget> clickTargetsForTest() {
            if (!active || !Widgets.isShown(this)) return Collections.emptyList();
            return Collections.singletonList(new TestTarget(label, getX(), getY(), width, height, expect));
        }

        @Override
        protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
            Theme.chip(g, getX(), getY(), width, height, label, selected.getAsBoolean(), isHoveredOrFocused());
        }

        @Override
        protected boolean mouseDown(double x, double y, int button) {
            if (button != 0) return false;
            click();
            onToggle.run();
            return true;
        }

        @Override
        protected boolean key(int key, int modifiers) {
            if (!Keys.isActivate(key)) return false;
            click();
            onToggle.run();
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, CommonComponents.optionStatus(getMessage(), selected.getAsBoolean()));
        }
    }
}
