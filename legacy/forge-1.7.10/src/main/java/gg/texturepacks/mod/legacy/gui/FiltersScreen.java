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
 * Discover's filters as a popup: resolutions and tags as chips (gray when off, white with a white
 * frame when on) under upper-case group titles, Pack Enthusiasts (All, Only, Hide) as a row with
 * a vanilla button, Reset and Done. Never a game version filter (Packs works on every version).
 * Applied when it closes.
 */
public final class FiltersScreen extends OptionsGui {
    private static final int ID_DONE = 1;
    private static final int ID_RESET = 2;
    private static final int ID_ENTHUSIASTS = 4;
    private static final int ID_RES = 100;
    private static final int ID_TAG = 200;
    private static final List<Integer> DEFAULT_RES = Arrays.asList(8, 16, 32, 64, 128, 256, 512);
    private static final int WIDTH = 330;
    private static final int RES_PER_ROW = 4;
    private static final int TAGS_PER_ROW = 3;
    /** A group title's row above its chips. */
    private static final int GROUP_H = 13;

    private final Runnable onClose;
    private Catalog.Filters filters;
    private final List<Integer> resolutions = new ArrayList<Integer>();
    private final List<Catalog.Tag> tags = new ArrayList<Catalog.Tag>();
    private int resY;
    private int tagY;
    private int enthusiastsY;
    private String enthusiastsLabel = "";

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

        // The panel's height: the fixed rows, plus as many rows of tags as the window holds.
        int resRows = (resolutions.size() + RES_PER_ROW - 1) / RES_PER_ROW;
        int fixed = GROUP_H + resRows * 24 + 6 + GROUP_H + 6 + 24 + 8 + 20;
        int maxTagRows = Math.max(1, (maxPanelHeight() - TITLE_H - PAD - fixed) / 24);
        int shown = Math.min(tags.size(), maxTagRows * TAGS_PER_ROW);
        int tagRows = shown > 0 ? (shown + TAGS_PER_ROW - 1) / TAGS_PER_ROW : 0;
        panel(WIDTH, fixed + (tagRows > 0 ? tagRows * 24 : 10));

        int y = contentTop();
        resY = y;
        y += GROUP_H;
        for (int i = 0; i < resolutions.size(); i++) {
            int r = resolutions.get(i);
            int c = i % RES_PER_ROW;
            buttonList.add(new ChipButton(ID_RES + i, cellX(c, RES_PER_ROW), y + (i / RES_PER_ROW) * 24, cellW(c, RES_PER_ROW), 20,
                    r + "x", DiscoverState.resolutions.contains(r)));
        }
        y += resRows * 24 + 6;
        tagY = y;
        y += GROUP_H;
        for (int i = 0; i < shown; i++) {
            Catalog.Tag t = tags.get(i);
            int c = i % TAGS_PER_ROW;
            int w = cellW(c, TAGS_PER_ROW);
            buttonList.add(new ChipButton(ID_TAG + i, cellX(c, TAGS_PER_ROW), y + (i / TAGS_PER_ROW) * 24, w, 20,
                    Ui.trim(t.label, w - 8), DiscoverState.tags.contains(t.id)));
        }
        y += tagRows > 0 ? tagRows * 24 + 6 : 16;
        // Pack Enthusiasts: All or Only on a vanilla button that switches. Never hidden.
        enthusiastsY = y;
        int ew = 0;
        String[] modes = {DiscoverState.ENTHUSIASTS_ALL, DiscoverState.ENTHUSIASTS_ONLY};
        for (String m : modes) ew = Math.max(ew, Ui.width(Ui.tr("packs.filters.enthusiasts." + m)));
        ew = Math.max(TOGGLE_W, ew + 16);
        enthusiastsLabel = Ui.trim(Ui.tr("packs.filters.enthusiasts"), contentWidth() - ew - 8);
        buttonList.add(new GuiButton(ID_ENTHUSIASTS, contentLeft() + contentWidth() - ew, y, ew, 20,
                Ui.tr("packs.filters.enthusiasts." + DiscoverState.enthusiasts)));
        y += 24 + 8;
        int half = (contentWidth() - 8) / 2;
        buttonList.add(new GuiButton(ID_RESET, contentLeft(), y, half, 20, Ui.tr("packs.filters.reset")));
        buttonList.add(new GuiButton(ID_DONE, contentLeft() + contentWidth() - half, y, half, 20, Ui.tr("gui.done")));
    }

    /** Cells of a row that spans the content area exactly, 4 px apart. */
    private int cellX(int column, int perRow) {
        return contentLeft() + column * (contentWidth() + 4) / perRow;
    }

    private int cellW(int column, int perRow) {
        return (column + 1) * (contentWidth() + 4) / perRow - column * (contentWidth() + 4) / perRow - 4;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        Ui.sectionTitle(Ui.tr("packs.filters.resolution"), contentLeft(), resY + 1, Ui.WHITE);
        Ui.sectionTitle(Ui.tr("packs.filters.tags"), contentLeft(), tagY + 1, Ui.WHITE);
        rowLabel(enthusiastsLabel, enthusiastsY);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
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
        initGui();
    }

    @Override
    protected void close() {
        if (DiscoverState.activeFilters() > 0) DiscoverState.browsing = true;
        mc.displayGuiScreen(parent);
        if (onClose != null) onClose.run();
    }
}
