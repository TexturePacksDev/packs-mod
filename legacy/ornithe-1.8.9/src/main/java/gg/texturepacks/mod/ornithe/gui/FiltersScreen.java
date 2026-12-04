package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.discover.DiscoverState;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Discover filters popup: resolution and tag chips, Pack Enthusiasts, Reset and Done. */
public final class FiltersScreen extends OptionsGui {
    private static final int ID_DONE = 1;
    private static final int ID_RESET = 2;
    private static final int ID_ENTHUSIASTS = 4;
    private static final int ID_RES = 100;
    private static final int ID_TAG = 200;
    private static final List<Integer> DEFAULT_RES = Arrays.asList(8, 16, 32, 64, 128, 256, 512);

    private final Runnable onClose;
    private Catalog.Filters filters;
    private final List<Integer> resolutions = new ArrayList<Integer>();
    private final List<Catalog.Tag> tags = new ArrayList<Catalog.Tag>();
    private int resY;
    private int tagY;
    private String resLabel = "";
    private String tagLabel = "";

    public FiltersScreen(Screen parent, Runnable onClose) {
        super(parent, Ui.tr("packs.filters.title"));
        this.onClose = onClose;
    }

    @Override
    public void init() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && filters == null) {
            filters = core.json().peek(ApiClient.filtersPath(), Catalog.Filters.class);
            core.json().load(ApiClient.filtersPath(), Catalog.Filters.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Filters>() {
                @Override
                public void onData(Catalog.Filters data, boolean fresh) {
                    boolean changed = filters == null;
                    filters = data;
                    if (changed && minecraft.screen == FiltersScreen.this) init();
                }

                @Override
                public void onError(ApiException error, boolean hasData) {
                }
            });
        }
        buttons.clear();
        resolutions.clear();
        resolutions.addAll(filters != null && !filters.resolutions.isEmpty() ? filters.resolutions : DEFAULT_RES);
        tags.clear();
        if (filters != null) tags.addAll(filters.tags);

        int y = 40;
        resY = y;
        y += 12;
        int perRow = 4;
        for (int i = 0; i < resolutions.size(); i++) {
            int r = resolutions.get(i);
            int c = i % perRow;
            buttons.add(new ChipButton(ID_RES + i, cellX(c, perRow), y + (i / perRow) * 24, cellW(c, perRow), 20,
                    r + "x", DiscoverState.resolutions.contains(r)));
        }
        y += ((resolutions.size() + perRow - 1) / perRow) * 24 + 6;
        tagY = y;
        y += 12;
        int tagsPerRow = 3;
        int maxRows = Math.max(1, (height - 80 - y) / 24 - 1);
        int shown = Math.min(tags.size(), maxRows * tagsPerRow);
        for (int i = 0; i < shown; i++) {
            Catalog.Tag t = tags.get(i);
            int c = i % tagsPerRow;
            int w = cellW(c, tagsPerRow);
            buttons.add(new ChipButton(ID_TAG + i, cellX(c, tagsPerRow), y + (i / tagsPerRow) * 24, w, 20,
                    Ui.trim(t.label, w - 8), DiscoverState.tags.contains(t.id)));
        }
        if (shown > 0) y += ((shown + tagsPerRow - 1) / tagsPerRow) * 24 + 6;
        else y += 16;
        buttons.add(new ButtonWidget(ID_ENTHUSIASTS, col(0), y, COLUMN_W, 20,
                Ui.trim(Ui.tr("packs.filters.enthusiasts") + ": " + Ui.tr("packs.filters.enthusiasts." + DiscoverState.enthusiasts), COLUMN_W - 8)));
        resLabel = Ui.upper(Ui.tr("packs.filters.resolution"));
        tagLabel = Ui.upper(Ui.tr("packs.filters.tags"));
        int bottom = Math.min(height - 28, Math.max(y + 30, height / 6 + 168));
        buttons.add(new ButtonWidget(ID_RESET, col(0), bottom, 150, 20, Ui.tr("packs.filters.reset")));
        buttons.add(new ButtonWidget(ID_DONE, col(1), bottom, 150, 20, Ui.tr("gui.done")));
    }

    private int cellX(int column, int perRow) {
        return width / 2 - 155 + column * (310 + 4) / perRow;
    }

    private int cellW(int column, int perRow) {
        return (column + 1) * (310 + 4) / perRow - column * (310 + 4) / perRow - 4;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        Ui.sectionTitle(resLabel, width / 2 - 155, resY, Ui.WHITE);
        Ui.sectionTitle(tagLabel, width / 2 - 155, tagY, Ui.WHITE);
    }

    @Override
    protected void buttonClicked(ButtonWidget b) {
        if (b.id == ID_DONE) {
            close();
            return;
        }
        if (b.id == ID_RESET) {
            DiscoverState.clearFilters();
        } else if (b.id == ID_ENTHUSIASTS) {
            String e = DiscoverState.enthusiasts;
            DiscoverState.enthusiasts = DiscoverState.ENTHUSIASTS_ALL.equals(e) ? DiscoverState.ENTHUSIASTS_ONLY : DiscoverState.ENTHUSIASTS_ALL;
        } else if (b.id >= ID_RES && b.id < ID_RES + resolutions.size()) {
            Integer r = resolutions.get(b.id - ID_RES);
            if (!DiscoverState.resolutions.remove(r)) DiscoverState.resolutions.add(r);
        } else if (b.id >= ID_TAG && b.id < ID_TAG + tags.size()) {
            String t = tags.get(b.id - ID_TAG).id;
            if (!DiscoverState.tags.remove(t)) DiscoverState.tags.add(t);
        }
        init();
    }

    @Override
    protected void close() {
        if (DiscoverState.activeFilters() > 0) DiscoverState.browsing = true;
        minecraft.openScreen(parent);
        if (onClose != null) onClose.run();
    }
}
