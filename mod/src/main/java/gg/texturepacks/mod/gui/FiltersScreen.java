package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The Filters popup over Discover, drawn like vanilla's PopupScreen.
 * Choices apply to Discover's state at once; closing shows the filtered list.
 */
public final class FiltersScreen extends PacksPopupScreen {
    private static final int COLUMN_W = 72;
    private static final int COLUMNS = 4;
    private static final int MAX_TAGS = 12;
    /** The popup panel reaches this far around the layout. */
    private static final int PANEL_PADDING = 18;

    private final PacksScreen parent;
    private LinearLayout layout = LinearLayout.vertical();
    private Catalog.Filters filters;
    private boolean loading;

    public FiltersScreen(PacksScreen parent) {
        super(Component.translatable("packs.filters.title"));
        this.parent = parent;
    }

    @Override
    protected Screen popupParent() {
        return parent;
    }

    @Override
    protected Layout popupLayout() {
        return layout;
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
                                if (first) rebuildWidgets();
                            }

                            @Override
                            public void onError(ApiException error, boolean hasData) {
                                loading = false;
                            }
                        });
            }
        }
        build();
    }

    /**
     * Builds the popup with as many tag rows as the window has room for (at 854x480 and GUI
     * scale 2 only 240 px are available), so Reset and Done are always on screen.
     */
    private void build() {
        int tagLimit = MAX_TAGS;
        while (true) {
            buildLayout(tagLimit);
            layout.arrangeElements();
            if (layout.getHeight() + 2 * PANEL_PADDING + 8 <= height || tagLimit <= 0) break;
            tagLimit -= COLUMNS;
        }
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    private void buildLayout(int tagLimit) {
        // A fresh layout every build: vanilla layouts only append.
        layout = LinearLayout.vertical();
        layout.spacing(6).defaultCellSetting().alignHorizontallyCenter();
        layout.addChild(new StringWidget(getTitle().copy().withStyle(ChatFormatting.BOLD), font));

        layout.addChild(label("packs.filters.resolution"), s -> s.alignHorizontallyLeft());
        GridLayout res = new GridLayout().spacing(4);
        GridLayout.RowHelper resRows = res.createRowHelper(COLUMNS);
        List<Integer> resolutions = filters != null && !filters.resolutions.isEmpty()
                ? filters.resolutions : Arrays.asList(16, 32, 64, 128, 256, 512);
        for (final Integer r : resolutions) {
            resRows.addChild(cell(Checkbox.builder(Component.literal(r + "x"), font)
                    .selected(DiscoverState.resolutions.contains(r))
                    .maxWidth(COLUMN_W)
                    .onValueChange((box, on) -> {
                        if (on) DiscoverState.resolutions.add(r);
                        else DiscoverState.resolutions.remove(r);
                    }).build()));
        }
        layout.addChild(res, s -> s.alignHorizontallyLeft());

        if (filters != null && !filters.tags.isEmpty() && tagLimit > 0) {
            layout.addChild(label("packs.filters.tags"), s -> s.alignHorizontallyLeft());
            GridLayout tags = new GridLayout().spacing(4);
            GridLayout.RowHelper tagRows = tags.createRowHelper(COLUMNS);
            List<Catalog.Tag> sorted = new ArrayList<Catalog.Tag>(filters.tags);
            sorted.sort((a, b) -> Integer.compare(b.count, a.count));
            int n = 0;
            for (final Catalog.Tag tag : sorted) {
                if (n++ >= tagLimit) break;
                tagRows.addChild(cell(Checkbox.builder(Component.literal(tag.label), font)
                        .selected(DiscoverState.tags.contains(tag.id))
                        .maxWidth(COLUMN_W)
                        .onValueChange((box, on) -> {
                            if (on) DiscoverState.tags.add(tag.id);
                            else DiscoverState.tags.remove(tag.id);
                        }).build()));
            }
            layout.addChild(tags, s -> s.alignHorizontallyLeft());
        } else if (filters == null) {
            layout.addChild(new StringWidget(Component.translatable("packs.discover.loading").withColor(Colors.SECONDARY), font),
                    s -> s.alignHorizontallyLeft());
        }

        Checkbox mine = Checkbox.builder(Component.translatable("packs.filters.my_version"), font)
                .selected(DiscoverState.myVersion)
                .maxWidth(COLUMNS * COLUMN_W)
                .tooltip(Tooltip.create(Component.translatable("packs.filters.my_version.tooltip")))
                .onValueChange((box, on) -> DiscoverState.myVersion = on).build();
        layout.addChild(mine, s -> s.alignHorizontallyLeft());

        CycleButton<String> enthusiasts = Widgets.cycle(Component.translatable("packs.filters.enthusiasts"),
                Arrays.asList(DiscoverState.ENTHUSIASTS_ALL, DiscoverState.ENTHUSIASTS_ONLY, DiscoverState.ENTHUSIASTS_HIDE),
                DiscoverState.enthusiasts, v -> Component.translatable("packs.filters.enthusiasts." + v),
                COLUMNS * COLUMN_W + (COLUMNS - 1) * 4, (button, value) -> DiscoverState.enthusiasts = value);
        layout.addChild(enthusiasts);

        LinearLayout buttons = LinearLayout.horizontal().spacing(6);
        int buttonW = (COLUMNS * COLUMN_W + (COLUMNS - 1) * 4 - 6) / 2;
        buttons.addChild(Button.builder(Component.translatable("packs.filters.reset"), b -> {
            DiscoverState.clearFilters();
            rebuildWidgets();
        }).width(buttonW).build());
        buttons.addChild(Button.builder(Component.translatable("gui.done"), b -> onClose()).width(buttonW).build());
        layout.addChild(buttons);
    }

    /** A checkbox in a fixed-width cell, so resolution and tag columns line up. */
    private static FrameLayout cell(Checkbox box) {
        FrameLayout frame = new FrameLayout(COLUMN_W, 20);
        frame.addChild(box, s -> s.alignHorizontallyLeft());
        return frame;
    }

    private StringWidget label(String key) {
        return new StringWidget(Component.translatable(key).withColor(Colors.SECONDARY), font);
    }

    @Override
    protected void repositionElements() {
        resizeParent();
        layout.arrangeElements();
        FrameLayout.centerInRectangle(layout, getRectangle());
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
        parent.filtersChanged();
    }
}
