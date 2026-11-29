package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.discover.DiscoverState;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Discover's filters as a vanilla options screen: resolutions and tags as ON/OFF buttons, Made
 * for My Version, Pack Enthusiasts (All, Only, Hide), Reset and Done. Applied when it closes.
 */
public final class FiltersScreen extends OptionsGui {
    private static final int ID_DONE = 1;
    private static final int ID_RESET = 2;
    private static final int ID_VERSION = 3;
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

    public FiltersScreen(GuiScreen parent, Runnable onClose) {
        super(parent, Ui.tr("packs.filters.title"));
        this.onClose = onClose;
    }

    @Override
    public void initGui() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && filters == null) {
            filters = core.json().peek(ApiClient.filtersPath(), Catalog.Filters.class);
            core.json().load(ApiClient.filtersPath(), Catalog.Filters.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Filters>() {
                @Override
                public void onData(Catalog.Filters data, boolean fresh) {
                    boolean changed = filters == null;
                    filters = data;
                    if (changed && mc.currentScreen == FiltersScreen.this) initGui();
                }

                @Override
                public void onError(ApiException error, boolean hasData) {
                }
            });
        }
        buttonList.clear();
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
            buttonList.add(new GuiButton(ID_RES + i, cellX(c, perRow), y + (i / perRow) * 24, cellW(c, perRow), 20,
                    onOff(r + "x", DiscoverState.resolutions.contains(r))));
        }
        y += ((resolutions.size() + perRow - 1) / perRow) * 24 + 6;
        tagY = y;
        y += 12;
        // Tags, three to a row: as many rows as fit above the bottom buttons.
        int tagsPerRow = 3;
        int maxRows = Math.max(1, (height - 80 - y) / 24 - 1);
        int shown = Math.min(tags.size(), maxRows * tagsPerRow);
        String off = ": " + Ui.tr("options.off");
        for (int i = 0; i < shown; i++) {
            Catalog.Tag t = tags.get(i);
            int c = i % tagsPerRow;
            int w = cellW(c, tagsPerRow);
            buttonList.add(new GuiButton(ID_TAG + i, cellX(c, tagsPerRow), y + (i / tagsPerRow) * 24, w, 20,
                    onOff(Ui.trim(t.label, w - 8 - Ui.width(off)), DiscoverState.tags.contains(t.id))));
        }
        if (shown > 0) y += ((shown + tagsPerRow - 1) / tagsPerRow) * 24 + 6;
        else y += 16;
        GuiButton version = new GuiButton(ID_VERSION, col(0), y, 150, 20, onOff(Ui.tr("packs.filters.my_version"), DiscoverState.myVersion));
        tooltip(version, Ui.tr("packs.filters.my_version.tooltip"));
        buttonList.add(version);
        buttonList.add(new GuiButton(ID_ENTHUSIASTS, col(1), y, 150, 20,
                Ui.tr("packs.filters.enthusiasts") + ": " + Ui.tr("packs.filters.enthusiasts." + DiscoverState.enthusiasts)));
        // Where vanilla options screens put Done, or lower when the tags need the room.
        int bottom = Math.min(height - 28, Math.max(y + 30, height / 6 + 168));
        buttonList.add(new GuiButton(ID_RESET, col(0), bottom, 150, 20, Ui.tr("packs.filters.reset")));
        buttonList.add(new GuiButton(ID_DONE, col(1), bottom, 150, 20, Ui.tr("gui.done")));
    }

    /** Cells of a row that spans the vanilla 310 px option grid exactly, 4 px apart. */
    private int cellX(int column, int perRow) {
        return width / 2 - 155 + column * (310 + 4) / perRow;
    }

    private int cellW(int column, int perRow) {
        return (column + 1) * (310 + 4) / perRow - column * (310 + 4) / perRow - 4;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        Ui.text(Ui.tr("packs.filters.resolution"), width / 2 - 155, resY, Ui.GREY);
        Ui.text(Ui.tr("packs.filters.tags"), width / 2 - 155, tagY, Ui.GREY);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == ID_DONE) {
            close();
            return;
        }
        if (b.id == ID_RESET) {
            DiscoverState.clearFilters();
        } else if (b.id == ID_VERSION) {
            DiscoverState.myVersion = !DiscoverState.myVersion;
        } else if (b.id == ID_ENTHUSIASTS) {
            String e = DiscoverState.enthusiasts;
            DiscoverState.enthusiasts = DiscoverState.ENTHUSIASTS_ALL.equals(e) ? DiscoverState.ENTHUSIASTS_ONLY
                    : DiscoverState.ENTHUSIASTS_ONLY.equals(e) ? DiscoverState.ENTHUSIASTS_HIDE : DiscoverState.ENTHUSIASTS_ALL;
        } else if (b.id >= ID_RES && b.id < ID_RES + resolutions.size()) {
            Integer r = resolutions.get(b.id - ID_RES);
            if (!DiscoverState.resolutions.remove(r)) DiscoverState.resolutions.add(r);
        } else if (b.id >= ID_TAG && b.id < ID_TAG + tags.size()) {
            String t = tags.get(b.id - ID_TAG).id;
            if (!DiscoverState.tags.remove(t)) DiscoverState.tags.add(t);
        }
        initGui();
    }

    @Override
    protected void close() {
        if (DiscoverState.activeFilters() > 0) DiscoverState.browsing = true;
        mc.displayGuiScreen(parent);
        if (onClose != null) onClose.run();
    }
}
