package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.Prepare;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Links;
import gg.texturepacks.mod.gui.Narration;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.SleekButton;
import gg.texturepacks.mod.gui.Snackbar;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The pack page: a modal popup (the Packs panel, flat dark gray with a 1 px gray border, square)
 * over the dimmed Discover screen, between its header and footer, or over the world when opened
 * from Look-At. Left: the screenshot gallery and its thumbnail strip, with the pack's item
 * textures in vanilla slots under it (a pack without screenshots gets a small icon box instead,
 * and the right column takes the width). Right: icon, title and creator; a row of stats without
 * boxes (gray label above, white value); the main button (green Get, Apply or Update; a vanilla
 * Remove once applied); Recolor, Like and Website as vanilla buttons; a plain coloured status
 * line with its small inline action; and "MORE LIKE THIS", which takes the rest of the column.
 * Pack descriptions are hidden for now (the data still loads; only a failed load shows one plain
 * line there). The square close button sits in the top right corner. The page never says which
 * game versions a pack works on: every pack works on every version.
 */
public final class PackScreen extends PacksPopupScreen {
    /** Space kept between a popup and the Packs screen's header and footer separators. */
    private static final int BAND_MARGIN = 6;
    /** A popup's distance from the window edges when nothing frames it. */
    private static final int EDGE_MARGIN = 10;
    private static final int MODAL_PAD = 12;
    private static final int GAP = 12;
    private static final int BUTTON_GAP = 4;
    private static final int BUTTON_H = 20;
    /** The close button's distance from the panel's top and right edges. */
    private static final int CLOSE_INSET = 5;
    private static final int RELATED_LABEL_H = 12;
    private static final int RELATED_SPACE = 6;
    private static final int RELATED_SPACE_ALONE = 4;
    private static final int STATUS_ROW = BUTTON_H;
    private static final int RIGHT_MIN = 184;
    private static final int RIGHT_MAX = 304;
    /** The left column of a pack without screenshots: a square box with the 64 px icon. */
    private static final int COMPACT_W = 104;
    /** The right column's widest when the left one is the compact icon box. */
    private static final int RIGHT_MAX_COMPACT = 400;
    /** Space between the gallery (or icon box) and the item slots. */
    private static final int ITEM_GAP = 8;
    private static final int LINE_H = 10;
    /** The stats row: a gray label line, 1 px, then a white value line. */
    private static final int STAT_H = 19;
    /** Least space between a stat's text and the next column. */
    private static final int STAT_GAP = 4;
    private static final int ICON = 24;
    private static final int HOVER_PREPARE_TICKS = 6;
    private static final Component RELATED = Component.translatable("packs.pack.more_like_this");
    private static final Component STAT_RESOLUTION = Component.translatableWithFallback("packs.pack.stat.resolution", "Resolution");
    private static final Component STAT_DOWNLOADS = Component.translatableWithFallback("packs.pack.stat.downloads", "Downloads");
    private static final Component STAT_LIKES = Component.translatableWithFallback("packs.pack.stat.likes", "Likes");
    private static final Component STAT_SIZE = Component.translatableWithFallback("packs.pack.stat.size", "Size");
    private static final Identifier DEFAULT_FACE =
            Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png");

    private final PacksScreen root;
    private final Screen parent;
    private final boolean standalone;
    private final ModCard card;

    private Catalog.Detail detail;
    private Cancellable load;
    private int getHoverTicks;

    private Gallery gallery;
    private ItemSlots slots;
    private boolean laidStrip = true;
    private boolean laidCompact;
    private ProgressButton get;
    private SleekButton recolor;
    private HeartButton like;
    private SleekButton site;
    /** The square close button, or a "Back" link on a page opened from another pack's page. */
    private PacksWidget closeBtn;
    private SleekButton statusAction;
    private Runnable statusActionRun;
    private boolean statusActionInline;
    /** Shown where the description was when the details could not load (descriptions are hidden for now). */
    private Component loadError;
    private int loadErrorColor = Theme.TEXT_SECONDARY;
    private int loadErrorY = -1;
    private String loadErrorText = "";
    private RelatedList related;
    private final Runnable onApplied = this::refreshGet;

    // Modal card bounds
    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;

    // Right-column layout coordinates
    private int infoX;
    private int infoY;
    private int infoW;
    private int iconSize = ICON;
    private int titleX;
    private int authorY = -1;
    private int statsTileY = -1;
    private int statusY;
    private int statusTextY;
    private int relatedLabelY = -1;
    private int relatedX;
    private String relatedTitle = "";

    private final List<FormattedCharSequence> titleLines = new ArrayList<FormattedCharSequence>(2);
    private float titleScale = 1.5f;
    private String authorLine = "";
    private String statsLine = "";
    private String headUrl;

    // The stats row: up to four columns, texts cut to their column in layout
    private final String[] statLabels = new String[4];
    private final String[] statValues = new String[4];
    private final int[] statX = new int[4];
    private int statCount;

    private final List<Component> statusLines = new ArrayList<Component>();
    private final List<Integer> statusColors = new ArrayList<Integer>();
    private final List<FormattedCharSequence> statusDraw = new ArrayList<FormattedCharSequence>();
    private final List<Integer> statusDrawColors = new ArrayList<Integer>();
    private String statusKey = "";

    private GetFlow sigFlow;
    private int sigVersion = -2;
    private String sigApplied;
    private String sigRecolor;
    private Library.Entry sigInstalled;
    private boolean sigUndo;
    private boolean sigOffline;
    private long sigMinute = -1;
    private boolean sigRunning;
    private Problem problem;
    private int problemVersion = -1;
    private String narratedFirst = "";

    public PackScreen(PacksScreen root, ModCard card) {
        this(root, root, card);
    }

    public PackScreen(PacksScreen root, Screen parent, ModCard card) {
        super(Component.literal(card.title));
        this.root = root;
        this.parent = parent;
        this.standalone = parent == null || root == null;
        this.card = card;
    }

    public ModCard card() {
        return card;
    }

    @Override
    protected Screen popupParent() {
        // Keep Discover visibly dimmed behind this modal (even when stacked via "More like this")
        return standalone ? null : root;
    }

    @Override
    protected Layout popupLayout() {
        return null;
    }

    @Override
    protected int[] modalBounds() {
        return modalW > 0 && modalH > 0 ? new int[]{modalX, modalY, modalW, modalH} : null;
    }

    @Override
    protected void drawPopupChrome(Gfx g) {
        if (modalW > 0 && modalH > 0) {
            Theme.modalSurface(g, modalX, modalY, modalW, modalH, 7);
        }
    }

    @Override
    protected void init() {
        initParent();
        gallery = new Gallery();
        gallery.setFallback(card.thumb);
        gallery.setIcon(card.icon);
        gallery.setOnChange(this::onGalleryChange);

        slots = new ItemSlots();
        Widgets.setShown(slots, false);

        get = new ProgressButton(Component.translatable("packs.pack.get"), this::onGet);
        get.setHeight(BUTTON_H);
        recolor = new SleekButton(60, BUTTON_H, Component.translatable("packs.pack.recolor"), Theme.Style.SECONDARY, this::onRecolor);
        recolor.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("packs.pack.recolor.tooltip")));
        like = new HeartButton(this::onLike);
        syncLike();
        site = new SleekButton(60, BUTTON_H, Component.translatable("packs.pack.site"), Theme.Style.SECONDARY,
                () -> Links.confirm(this, Links.packPage(card.slug)));
        site.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("packs.pack.site.tooltip")));

        if (parent instanceof PackScreen) {
            // Opened from "More like this": a text link back to the page before.
            SleekButton back = new SleekButton(46, CloseButton.SIZE, Component.literal("\u2039 Back"), Theme.Style.GHOST, this::onClose);
            back.setTooltip(net.minecraft.client.gui.components.Tooltip.create(CommonComponents.GUI_BACK));
            closeBtn = back;
        } else {
            closeBtn = new CloseButton(CommonComponents.GUI_BACK, this::onClose);
        }

        statusAction = new SleekButton(60, BUTTON_H, Component.empty(), Theme.Style.SECONDARY, () -> {
            if (statusActionRun != null) statusActionRun.run();
        });
        Widgets.setShown(statusAction, false);

        related = new RelatedList(other -> Screens.set(minecraft, new PackScreen(root, this, other)));
        Widgets.setShown(related, false);

        addRenderableWidget(gallery);
        addRenderableWidget(slots);
        addRenderableWidget(get);
        addRenderableWidget(recolor);
        addRenderableWidget(like);
        addRenderableWidget(site);
        addRenderableWidget(statusAction);
        addRenderableWidget(related);
        addRenderableWidget(closeBtn);

        computeTexts();
        updateRecolor();
        refreshGet();
        repositionElements();
        PacksClient.whenReady(this::startLoading);
    }

    @Override
    protected void setInitialFocus() {
        if (minecraft.getLastInputType().isKeyboard()) setInitialFocus(get);
        else super.setInitialFocus();
    }

    // ------------------------------------------------------------------ data

    private void startLoading() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || load != null || !ModCard.isValidSlug(card.slug)) return;
        core.recents().push(card);
        syncLike();
        String path = ApiClient.packPath(card.slug, core.game().packFormat());
        Catalog.Detail cached = core.json().peek(path, Catalog.Detail.class);
        if (cached != null) onDetail(cached);
        load = core.json().load(path, Catalog.Detail.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Detail>() {
            @Override
            public void onData(Catalog.Detail data, boolean fresh) {
                onDetail(data);
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                if (!hasData && detail == null) {
                    loadError = Component.translatable(error.isOffline() ? "packs.pack.offline_details" : "packs.error.generic");
                    loadErrorColor = error.isOffline() ? Theme.TEXT_SECONDARY : Colors.ERROR;
                    repositionElements();
                }
            }
        });
        if (!card.exclusive) {
            Library.Entry installed = installedEntry();
            if (installed == null || outdated(installed)) Prepare.ask(card.slug, null);
        }
        core.auth().restoreOrRenew().thenAccept(state -> minecraft.execute(() -> {
            refreshGet();
            if (state.phase == AuthService.Phase.SIGNED_IN) loadLiked(core);
        }));
        refreshGet();
    }

    private void loadLiked(final PacksCore core) {
        if (core.likes().isPending(card.slug)) return;
        final int expected = core.likes().version();
        core.executors().api(() -> {
            try {
                AuthDtos.PackState state = core.api().mePack(card.slug);
                minecraft.execute(() -> {
                    core.likes().learn(card.slug, state.liked, card, expected);
                    syncLike();
                });
            } catch (ApiException e) {
                Log.debug("liked state failed: " + e.code);
            }
            return null;
        });
    }

    private void onDetail(Catalog.Detail data) {
        detail = data;
        if (card.thumb == null && data.card != null && data.card.thumb != null) gallery.setFallback(data.card.thumb);
        if (card.icon == null && data.card != null && data.card.icon != null) gallery.setIcon(data.card.icon);
        updateRecolor();
        gallery.setShots(data.screenshots);
        slots.setItems(data.items);
        // Pack descriptions are hidden for now: data.description is kept but not shown.
        loadError = null;
        related.setCards(data.related.isEmpty() ? Collections.<ModCard>emptyList() : data.related);
        if (!data.authors.isEmpty()) headUrl = data.authors.get(0).head;
        if (data.install != null && data.install.ready) Prepare.markReady(card.slug, null);
        computeTexts();
        repositionElements();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && data.card != null && card.slug.equals(data.card.slug)) core.recents().remember(data.card);
        sigFlow = null;
        sigVersion = -2;
        refreshGet();
    }

    private ModCard bestCard() {
        return detail != null && detail.card != null && card.slug.equals(detail.card.slug) ? detail.card : card;
    }

    private void computeTexts() {
        ModCard c = bestCard();
        String author = c.authorName();
        if (detail != null && !detail.authors.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (Catalog.Person p : detail.authors) {
                if (names.length() > 0) names.append(", ");
                names.append(p.name);
            }
            author = names.toString();
        }
        int closeReserve = closeBtn != null ? closeBtn.getWidth() + 4 : 16;
        int headerRoom = Math.max(20, infoW - iconSize - 8 - closeReserve);
        authorLine = Ui.trim(font, author, headerRoom - 12);
        relatedTitle = RELATED.getString().toUpperCase(Locale.ROOT);

        // The stats row: only what the pack has, never which game versions it works on.
        statCount = 0;
        if (c.res > 0) addStat(STAT_RESOLUTION, c.res + "x");
        if (c.downloads > 0) addStat(STAT_DOWNLOADS, Theme.compactNumber(c.downloads));
        if (c.likes > 0) addStat(STAT_LIKES, Theme.compactNumber(c.likes));
        if (detail != null && detail.size > 0) addStat(STAT_SIZE, Ui.size(detail.size));
        layoutStats();

        // The same counts as one line (tests).
        String sep = Component.translatable("packs.separator").getString();
        StringBuilder stats = new StringBuilder();
        if (c.downloads > 0) {
            stats.append(Component.translatable("packs.pack.downloads", Ui.number(c.downloads)).getString());
        }
        if (c.likes > 0) {
            if (stats.length() > 0) stats.append(sep);
            stats.append(Component.translatable(c.likes == 1 ? "packs.pack.likes.one" : "packs.pack.likes",
                    Ui.number(c.likes)).getString());
        }
        statsLine = stats.toString();
    }

    private void addStat(Component label, String value) {
        if (statCount >= 4) return;
        statLabels[statCount] = label.getString();
        statValues[statCount] = value;
        statCount++;
    }

    /**
     * Places the stat columns from the right column's left edge, one after the other: each a
     * quarter of the column wide however many there are, texts cut to their column.
     */
    private void layoutStats() {
        if (statCount == 0 || infoW <= 0) return;
        int colW = infoW / 4;
        int room = Math.max(8, colW - STAT_GAP);
        for (int i = 0; i < statCount; i++) {
            statX[i] = infoX + i * colW;
            statLabels[i] = Ui.trim(font, statLabels[i], room);
            statValues[i] = Ui.trim(font, statValues[i], room);
        }
    }

    private void layoutTitle(int w) {
        titleLines.clear();
        String text = bestCard().title;
        Component title = Component.literal(text);
        if (font.width(title) * 1.5f <= w) {
            titleScale = 1.5f;
            titleLines.add(title.getVisualOrderText());
            return;
        }
        titleScale = 1.0f;
        List<FormattedCharSequence> one = font.split(title, Math.max(10, w));
        titleLines.add(one.get(0));
        if (one.size() == 2) {
            titleLines.add(one.get(1));
        } else if (one.size() > 2) {
            String rest = text.substring(Math.min(text.length(), font.plainSubstrByWidth(text, w).length())).trim();
            titleLines.add(Component.literal(Ui.trim(font, rest, w)).getVisualOrderText());
        }
    }

    private int titleHeight() {
        return Math.round(titleLines.size() * 9 * titleScale + Math.max(0, titleLines.size() - 1) * 2);
    }

    private void updateRecolor() {
        if (recolor == null) return;
        PacksCore core = PacksClient.coreOrNull();
        boolean on = core == null || core.config().features.recolor;
        boolean avail = on && !bestCard().exclusive && detail != null && detail.recolors != null && !detail.recolors.site.isEmpty();
        recolor.active = avail;
        if (avail) {
            recolor.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("packs.pack.recolor.tooltip")));
        } else {
            Component reason = detail == null
                    ? Component.translatable("packs.discover.loading")
                    : Component.literal("Recolors are not available for this pack");
            recolor.setTooltip(net.minecraft.client.gui.components.Tooltip.create(reason));
        }
    }

    private void onGalleryChange() {
        if (gallery != null && (laidStrip != wantsStrip() || laidCompact != noShots())) repositionElements();
    }

    private boolean wantsStrip() {
        return detail == null || gallery.count() > 1;
    }

    /** The details are in and the pack has no screenshot: the left column is a small icon box. */
    private boolean noShots() {
        return detail != null && gallery.count() == 0;
    }

    // ------------------------------------------------------------------ Get

    private String appliedFile() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        PackApplier applier = PackApplier.get();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color == null && applier.isSelected(e.file)) return e.file;
        }
        return null;
    }

    private Library.Entry appliedRecolor() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        PackApplier applier = PackApplier.get();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color != null && applier.isSelected(e.file)) return e;
        }
        return null;
    }

    private Library.Entry installedEntry() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        int fmt = core.game().packFormat();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.fmt == fmt && e.color == null) return e;
        }
        return null;
    }

    private boolean outdated(Library.Entry installed) {
        ModCard c = bestCard();
        return installed != null && c.updated > 0 && installed.updated > 0 && c.updated > installed.updated;
    }

    private void onGet() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        String applied = appliedFile();
        ModCard c = bestCard();
        GetFlow flow = GetFlow.of(c);
        if (applied != null && !flow.running() && !outdated(installedEntry())) {
            removeApplied(applied);
            return;
        }
        flow.reset();
        flow.start();
        refreshGet();
    }

    private void removeApplied(String applied) {
        PackApplier.get().remove(applied, card.title, (changed, ms) -> refreshGet());
        Snackbar.show(card.slug, Component.translatable("packs.snackbar.removed", card.title), true);
        refreshGet();
    }

    @Override
    public void tick() {
        refreshGet();
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        syncLike();
        if (get.isHovered() && !get.busy()) {
            if (++getHoverTicks == HOVER_PREPARE_TICKS && appliedFile() == null && installedEntry() == null) Prepare.ask(card.slug, null);
        } else {
            getHoverTicks = 0;
        }
    }

    private void refreshGet() {
        if (get == null) return;
        PacksCore core = PacksClient.coreOrNull();
        GetFlow flow = GetFlow.peek(card.slug);
        boolean running = flow != null && flow.running();
        if (running) {
            switch (flow.stage()) {
                case SIGNING_IN:
                    get.running(Component.translatable("packs.get.signing_in"), -1f);
                    break;
                case STARTING: {
                    long ms = flow.stageMillis();
                    if (ms > 900) get.running(Component.translatable("packs.get.preparing"), -1f);
                    else get.running(Component.translatable(ms > 250 ? "packs.get.starting" : "packs.pack.get"), 0f);
                    break;
                }
                case PREPARING:
                    Integer eta = flow.eta();
                    get.running(eta != null && eta > 0 ? Component.translatable("packs.get.preparing_eta", eta)
                            : Component.translatable("packs.get.preparing"), -1f);
                    break;
                case DOWNLOADING:
                    get.running(Component.translatable("packs.get.downloading", Math.round(flow.progress() * 100)), flow.progress());
                    break;
                default:
                    get.running(Component.translatable("packs.get.applying"), 1f);
                    break;
            }
        }
        String applied = running ? null : appliedFile();
        Library.Entry recolorEntry = running || applied != null ? null : appliedRecolor();
        String recolorFile = recolorEntry == null ? null : recolorEntry.file;
        Library.Entry installed = running ? null : installedEntry();
        boolean offline = core != null && core.auth().state().phase == AuthService.Phase.OFFLINE_ACCOUNT;
        boolean undo = Snackbar.undoFor(card.slug);
        long minute = System.currentTimeMillis() / 60_000L;
        int version = flow == null ? -1 : flow.version();
        boolean same = flow == sigFlow && version == sigVersion && running == sigRunning && undo == sigUndo && offline == sigOffline
                && installed == sigInstalled && (applied == null ? sigApplied == null : applied.equals(sigApplied))
                && (recolorFile == null ? sigRecolor == null : recolorFile.equals(sigRecolor))
                && (minute == sigMinute || problem == null || problem.resetsAt <= 0);
        if (same) return;
        sigFlow = flow;
        sigVersion = version;
        sigRunning = running;
        sigUndo = undo;
        sigOffline = offline;
        sigInstalled = installed;
        sigApplied = applied;
        sigRecolor = recolorFile;
        sigMinute = minute;

        List<Component> lines = new ArrayList<Component>(3);
        List<Integer> colors = new ArrayList<Integer>(3);
        Component action = null;
        Runnable actionRun = null;
        boolean inline = false;
        if (!running) {
            boolean outdated = outdated(installed);
            if (applied != null) {
                // The status says "Applied" unless the main button already does (while Undo is offered).
                if (outdated || !undo) {
                    lines.add(Component.translatable("packs.get.applied"));
                    colors.add(Theme.SUCCESS_TEXT);
                }
                if (outdated) {
                    // Green Update, and Remove as the small inline action.
                    get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
                    get.idle(Component.translatable("packs.get.update"));
                    final String file = applied;
                    action = Component.translatable("packs.get.remove");
                    inline = true;
                    actionRun = () -> removeApplied(file);
                } else {
                    // A plain vanilla Remove. While the Get's Undo is offered, Undo is the one way
                    // to take it off: the main button rests as an inactive "Applied".
                    get.setIdleStyle(Theme.Style.SECONDARY);
                    get.idle(Component.translatable(undo ? "packs.get.applied" : "packs.get.remove"));
                    if (undo) get.active = false;
                }
            } else if (recolorEntry != null) {
                get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
                get.idle(Component.translatable(installed == null ? "packs.pack.get" : outdated ? "packs.get.update" : "packs.get.apply"));
                if (installed == null && bestCard().exclusive) get.active = false;
                lines.add(Component.translatable("packs.get.recolor_applied", GetFlow.colorName(recolorEntry.color)));
                colors.add(Theme.SUCCESS_TEXT);
                if (!undo) {
                    final String file = recolorEntry.file;
                    final String title = recolorTitle(recolorEntry);
                    action = Component.translatable("packs.get.remove");
                    inline = true;
                    actionRun = () -> {
                        PackApplier.get().remove(file, title, (changed, ms) -> refreshGet());
                        Snackbar.show(card.slug, Component.translatable("packs.snackbar.removed", title), true);
                        refreshGet();
                    };
                }
            } else if (undo) {
                get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
                get.idle(Component.translatable(installed != null ? "packs.get.apply" : "packs.pack.get"));
                lines.add(Component.translatable("packs.get.removed"));
                colors.add(Theme.TEXT_SECONDARY);
            } else if (installed != null) {
                get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
                get.idle(Component.translatable(outdated ? "packs.get.update" : "packs.get.apply"));
            } else {
                get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
                get.idle(Component.translatable("packs.pack.get"));
                if (bestCard().exclusive) {
                    get.active = false;
                    lines.add(Component.translatable("packs.get.exclusive"));
                    colors.add(Theme.TEXT_SECONDARY);
                }
            }
            if (undo) {
                action = Component.translatable("packs.snackbar.undo");
                inline = true;
                actionRun = () -> {
                    Snackbar.undo();
                    refreshGet();
                };
            }
            if (flow != null && flow.stage() == GetFlow.Stage.ERROR && applied == null) {
                if (problem == null || problemVersion != version) {
                    problem = Problem.of(flow.errorCode(), flow.apiError(), card);
                    problemVersion = version;
                }
                Problem p = problem;
                lines.clear();
                colors.clear();
                lines.add(p.message);
                colors.add(p.color);
                for (Component extra : p.details) {
                    lines.add(extra);
                    colors.add(Theme.TEXT_SECONDARY);
                }
                Component resets = p.resetsLine();
                if (resets != null) {
                    lines.add(1, resets);
                    colors.add(1, Theme.TEXT_SECONDARY);
                }
                action = p.action;
                inline = false;
                actionRun = p.actionRun(this, flow);
                if (GetFlow.OFFLINE_ACCOUNT.equals(flow.errorCode())) get.active = false;
            } else {
                problem = null;
            }
        }
        String key = lines.toString() + "|" + (action == null ? "" : action.getString());
        if (!key.equals(statusKey)) {
            statusKey = key;
            statusLines.clear();
            statusLines.addAll(lines);
            statusColors.clear();
            statusColors.addAll(colors);
            statusAction.setMessage(action == null ? Component.empty() : action);
            Widgets.setShown(statusAction, action != null);
            statusActionRun = actionRun;
            statusActionInline = inline;
            repositionElements();
            String first = lines.isEmpty() ? "" : lines.get(0).getString();
            if (!first.isEmpty() && !first.equals(narratedFirst)) Narration.say(statusNarration());
            narratedFirst = first;
        }
    }

    private String recolorTitle(Library.Entry entry) {
        return Component.translatable("packs.recolor.titled", card.title, GetFlow.colorName(entry.color)).getString();
    }

    private void wrapStatus(int firstW, int restW) {
        statusDraw.clear();
        statusDrawColors.clear();
        for (int i = 0; i < statusLines.size(); i++) {
            for (FormattedCharSequence part : font.split(statusLines.get(i), Math.max(20, i == 0 ? firstW : restW))) {
                statusDraw.add(part);
                statusDrawColors.add(statusColors.get(i));
            }
        }
    }

    private Component statusNarration() {
        if (statusLines.isEmpty()) return Component.empty();
        return CommonComponents.joinForNarration(statusLines.toArray(new Component[0]));
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void repositionElements() {
        if (gallery == null) return;
        resizeParent();

        boolean overPacks = !standalone;
        int top = modalTop(overPacks);
        int maxModalW = modalMaxW(width);
        int maxModalH = modalBottom(overPacks, height) - top;
        int innerMaxW = Math.max(200, maxModalW - 2 * MODAL_PAD);
        int innerMaxH = Math.max(140, maxModalH - 2 * MODAL_PAD);

        boolean strip = wantsStrip();
        laidStrip = strip;
        boolean compact = noShots();
        laidCompact = compact;
        boolean hasItems = detail != null && detail.items != null && !detail.items.isEmpty();
        boolean twoColumns = innerMaxW >= 420;

        int leftW;
        int rightW;
        int innerH;
        int leftTotalH;
        boolean showItems = false;

        if (twoColumns && compact) {
            // No screenshot: a small icon box on the left, the right column gets the width.
            leftW = COMPACT_W;
            rightW = Math.min(RIGHT_MAX_COMPACT, innerMaxW - GAP - leftW);
            int slotH = ItemSlots.heightFor(leftW);
            showItems = hasItems && COMPACT_W + ITEM_GAP + slotH <= innerMaxH;
            leftTotalH = COMPACT_W + (showItems ? ITEM_GAP + slotH : 0);
            innerH = Math.min(innerMaxH, Math.max(leftTotalH, rightNeed(rightW)));
            modalW = leftW + GAP + rightW + 2 * MODAL_PAD;
            modalH = innerH + 2 * MODAL_PAD;
        } else if (twoColumns) {
            int rightPref = Math.max(RIGHT_MIN, Math.min(RIGHT_MAX, innerMaxW * 41 / 100));
            int room = innerMaxW - GAP - rightPref;
            // Room under the gallery for the item row: plain slots first; double ones only when
            // the gallery stays wide enough for them with their taller row reserved.
            boolean reserve = hasItems && innerMaxH >= 200;
            int gw = fitGallery(room, innerMaxH - (reserve ? ItemSlots.SLOT + ITEM_GAP : 0), strip);
            if (reserve && gw >= ItemSlots.DOUBLE_W) {
                int big = fitGallery(room, innerMaxH - 2 * ItemSlots.SLOT - ITEM_GAP, strip);
                gw = big >= ItemSlots.DOUBLE_W ? big : Gallery.snap(Math.min(gw, ItemSlots.DOUBLE_W - 1), strip);
            }
            rightW = Math.min(RIGHT_MAX, innerMaxW - GAP - gw);
            leftW = gw;
            int gh = Gallery.heightFor(gw, strip);
            int slotH = ItemSlots.heightFor(gw);
            showItems = hasItems && gh + ITEM_GAP + slotH <= innerMaxH;
            leftTotalH = gh + (showItems ? ITEM_GAP + slotH : 0);
            innerH = Math.min(innerMaxH, Math.max(leftTotalH, rightNeed(rightW)));
            modalW = leftW + GAP + rightW + 2 * MODAL_PAD;
            modalH = innerH + 2 * MODAL_PAD;
        } else {
            // One column: the gallery on top (none without screenshots), the rest under it.
            rightW = innerMaxW;
            leftW = compact ? 0 : Gallery.snap(Math.min(innerMaxW, Gallery.widthFor(innerMaxH * 36 / 100, strip)), strip);
            leftTotalH = compact ? 0 : Gallery.heightFor(leftW, strip);
            innerH = innerMaxH;
            modalW = innerMaxW + 2 * MODAL_PAD;
            modalH = innerH + 2 * MODAL_PAD;
        }

        modalX = (width - modalW) / 2;
        modalY = top + Math.max(0, (maxModalH - modalH) / 2);

        int innerLeft = modalX + MODAL_PAD;
        int innerTop = modalY + MODAL_PAD;
        int innerBottom = modalY + modalH - MODAL_PAD;

        int rx;
        int ry;
        if (twoColumns) {
            if (compact) gallery.layoutIconBox(innerLeft, innerTop, leftW);
            else gallery.layout(innerLeft, innerTop, leftW, strip);
            Widgets.setShown(gallery, true);
            if (showItems) {
                slots.layout(innerLeft, gallery.getY() + gallery.getHeight() + ITEM_GAP, leftW);
                Widgets.setShown(slots, true);
            } else {
                Widgets.setShown(slots, false);
            }
            rx = innerLeft + leftW + GAP;
            ry = innerTop;
        } else {
            Widgets.setShown(slots, false);
            rx = innerLeft;
            if (compact) {
                Widgets.setShown(gallery, false);
                ry = innerTop;
            } else {
                gallery.layout(innerLeft + (innerMaxW - leftW) / 2, innerTop, leftW, strip);
                Widgets.setShown(gallery, true);
                ry = gallery.getY() + gallery.getHeight() + 8;
            }
        }

        // The close button (or Back link) in the panel's top right corner
        closeBtn.setPosition(modalX + modalW - CLOSE_INSET - closeBtn.getWidth(), modalY + CLOSE_INSET);

        infoX = rx;
        infoY = ry;
        infoW = rightW;
        iconSize = rightW >= 200 ? ICON : 20;
        titleX = rx + iconSize + 8;
        computeTexts();
        layoutTitle(Math.max(40, rightW - iconSize - 8 - closeBtn.getWidth() - 4));

        int headerTextH = titleHeight() + (authorLine.isEmpty() ? 0 : 12);
        authorY = authorLine.isEmpty() ? -1 : ry + titleHeight() + 2;
        int y = ry + Math.max(iconSize, headerTextH) + 8;

        // The stats row
        if (statCount > 0 && innerBottom - y > 100) {
            statsTileY = y;
            y += STAT_H + 8;
        } else {
            statsTileY = -1;
        }

        // Get, full width
        get.setPosition(rx, y);
        get.setWidth(rightW);
        y += get.getHeight() + BUTTON_GAP;

        // Recolor, Like and Website: three equal vanilla buttons
        int bw = (rightW - 2 * BUTTON_GAP) / 3;
        int last = rightW - 2 * (bw + BUTTON_GAP);
        recolor.setPosition(rx, y);
        recolor.setWidth(bw);
        like.setPosition(rx + bw + BUTTON_GAP, y);
        like.setWidth(bw);
        site.setPosition(rx + 2 * (bw + BUTTON_GAP), y);
        site.setWidth(last);
        Component siteFull = Component.translatable("packs.pack.site");
        site.setMessage(font.width(siteFull) + 10 <= last ? siteFull : Component.translatable("packs.pack.site.short"));
        y += BUTTON_H + BUTTON_GAP;

        // Status: plain coloured text, its Undo or Remove inline on the right (as wide as Website),
        // or an error's action as a button under it
        statusY = y;
        boolean inline = Widgets.isShown(statusAction) && statusActionInline;
        wrapStatus(inline ? rightW - last - 6 : rightW, rightW);
        if (inline) {
            statusTextY = statusY + (STATUS_ROW - 8) / 2;
            y += Math.max(STATUS_ROW, (STATUS_ROW - 8) / 2 + statusDraw.size() * 11) + BUTTON_GAP;
            statusAction.setWidth(last);
            statusAction.setHeight(BUTTON_H);
            statusAction.setPosition(rx + rightW - last, statusY);
        } else {
            statusTextY = statusY;
            if (!statusDraw.isEmpty()) y += statusDraw.size() * 11 + BUTTON_GAP;
            if (Widgets.isShown(statusAction)) {
                statusAction.setPosition(rx, y);
                statusAction.setWidth(Math.min(rightW, Math.max(96, font.width(statusAction.getMessage()) + 22)));
                statusAction.setHeight(BUTTON_H);
                y += BUTTON_H + BUTTON_GAP;
            }
        }

        // A failed load: one plain line where the description was (descriptions are hidden for now).
        if (loadError != null && innerBottom - y >= LINE_H) {
            loadErrorY = y;
            loadErrorText = Ui.trim(font, loadError.getString(), rightW);
            y += LINE_H + RELATED_SPACE;
        } else {
            loadErrorY = -1;
        }
        layoutRelated(rx, rightW, y, innerBottom);
    }

    /** "MORE LIKE THIS" right under the status, its rows filling the rest of the column. */
    private void layoutRelated(int rx, int rw, int y, int listBottom) {
        int n = related.count();
        int rows = 0;
        int room = 0;
        if (n > 0) {
            room = listBottom - y - RELATED_SPACE_ALONE - RELATED_LABEL_H;
            rows = Math.min(n, RelatedList.rowsFor(room));
            if (rows == 0 && room >= RelatedList.ROW_H_MIN) rows = 1;
        }
        related.setRows(rows);
        related.setGap(RelatedList.ROW_GAP);
        related.setRowHeight(rows > 0 ? Math.min(44, (room - (rows - 1) * RelatedList.ROW_GAP) / rows) : RelatedList.ROW_H);
        if (rows > 0) {
            int listH = related.listHeight();
            int listY = listBottom - listH;
            int under = y + RELATED_SPACE_ALONE + RELATED_LABEL_H;
            if (listY < under) listY = under;
            if (listY - under > 18) listY = under;
            relatedX = rx;
            relatedLabelY = listY - RELATED_LABEL_H;
            related.setPosition(rx, listY);
            related.setWidth(rw);
            related.setHeight(listH);
            Widgets.setShown(related, true);
        } else {
            Widgets.setShown(related, false);
            relatedLabelY = -1;
        }
    }

    private int rightNeed(int w) {
        int h = ICON + 8 + STAT_H + 8 + BUTTON_H + BUTTON_GAP + BUTTON_H + BUTTON_GAP;
        if (!statusLines.isEmpty() || Widgets.isShown(statusAction)) {
            h += (Widgets.isShown(statusAction) && statusActionInline ? STATUS_ROW : statusLines.size() * 11) + BUTTON_GAP;
            if (Widgets.isShown(statusAction) && !statusActionInline) h += BUTTON_H + BUTTON_GAP;
        }
        if (loadError != null) h += LINE_H + RELATED_SPACE;
        if (related != null && related.count() > 0) {
            h += RELATED_SPACE_ALONE + RELATED_LABEL_H + RelatedList.ROW_H_MIN;
        }
        return h;
    }

    /** The widest gallery up to {@code room} whose height fits {@code h}. */
    private static int fitGallery(int room, int h, boolean strip) {
        return Gallery.snap(Math.min(room, Gallery.widthFor(h, strip)), strip);
    }

    /**
     * The widest a popup over the Packs screen may be: the Discover content column plus 20 px on
     * each side, and never closer than 10 px to the window's edges.
     */
    static int modalMaxW(int width) {
        int contentW = Math.min(820, width - 2 * Math.max(26, width / 14));
        return Math.max(100, Math.min(contentW + 40, width - 2 * EDGE_MARGIN));
    }

    /** A popup's highest top edge: under the Packs header with room to spare, else 10 px down. */
    static int modalTop(boolean overPacks) {
        return overPacks ? PacksScreen.HEADER_H + BAND_MARGIN : EDGE_MARGIN;
    }

    /** A popup's lowest bottom edge: above the Packs footer with room to spare, else 10 px up. */
    static int modalBottom(boolean overPacks, int height) {
        return overPacks ? height - PacksScreen.FOOTER_H - BAND_MARGIN : height - EDGE_MARGIN;
    }

    /** True when this page sits over the Packs screen (its header and footer stay clear). */
    boolean overPacksScreen() {
        return !standalone;
    }

    // ------------------------------------------------------------------ other actions

    private void onRecolor() {
        if (detail == null || detail.recolors == null || detail.recolors.site.isEmpty()) return;
        Screens.set(minecraft, new RecolorScreen(this, card, detail));
    }

    private void syncLike() {
        if (like == null) return;
        PacksCore core = PacksClient.coreOrNull();
        boolean on = core != null && core.likes().contains(card.slug);
        if (on != like.liked()) like.setLiked(on);
    }

    public String statusText() {
        StringBuilder sb = new StringBuilder();
        for (Component c : statusLines) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(c.getString());
        }
        if (Widgets.isShown(statusAction)) sb.append(" [").append(statusAction.getMessage().getString()).append(']');
        return sb.toString();
    }

    public boolean statusWrapsForTest() {
        return statusDraw.size() > statusLines.size();
    }

    public SleekButton inlineActionForTest() {
        return Widgets.isShown(statusAction) && statusActionInline ? statusAction : null;
    }

    public String statsLine() {
        return statsLine;
    }

    public Gallery galleryForTest() {
        return gallery;
    }

    public ItemSlots slotsForTest() {
        return slots;
    }

    public RelatedList relatedForTest() {
        return related;
    }

    public ProgressButton getButtonForTest() {
        return get;
    }

    public String getLabel() {
        return get.getMessage().getString();
    }

    public boolean isLiked() {
        return like != null && like.liked();
    }

    public void toggleLikeForTest() {
        onLike();
    }

    private void onLike() {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        if (!core.auth().hasToken()) {
            SignIn.ensure(new SignIn.Result() {
                @Override
                public void signedIn() {
                    toggleLike(core);
                }

                @Override
                public void failed(AuthService.State state) {
                    refreshGet();
                }
            });
            return;
        }
        toggleLike(core);
    }

    private void toggleLike(final PacksCore core) {
        if (!core.likes().signedIn()) return;
        boolean now = core.likes().toggle(card.slug, card);
        syncLike();
        Narration.say(Component.translatable(now ? "packs.like.added" : "packs.like.removed", card.title));
    }

    // ------------------------------------------------------------------ keys, closing

    @Override
    protected boolean handleKey(Object rawEvent, int key, int modifiers) {
        if ((key == Keys.LEFT || key == Keys.RIGHT) && gallery.count() > 1) {
            boolean galleryKeys = getFocused() == null || getFocused() == gallery;
            if (galleryKeys) {
                gallery.step(key == Keys.LEFT ? -1 : 1);
                return true;
            }
        }
        return false;
    }

    @Override
    public void onClose() {
        if (load != null) load.cancel();
        Screens.set(minecraft, parent);
    }

    @Override
    public void added() {
        super.added();
        PackApplier.get().addListener(onApplied);
    }

    @Override
    public void removed() {
        super.removed();
        PackApplier.get().removeListener(onApplied);
    }

    @Override
    public Component getNarrationMessage() {
        Component base = CommonComponents.joinForNarration(getTitle(), Component.literal(authorLine));
        if (loadError != null) base = CommonComponents.joinForNarration(base, loadError);
        return statusLines.isEmpty() ? base : CommonComponents.joinForNarration(base, statusNarration());
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (gallery == null) return;
        long now = System.currentTimeMillis();

        // Pack icon and title (1.5x when it fits)
        Ui.packIcon(g, bestCard().icon, PacksExecutors.PRIORITY_VISIBLE, infoX, infoY, iconSize, now);
        int y = infoY;
        for (FormattedCharSequence line : titleLines) {
            if (titleScale <= 1.01f) g.text(line, titleX, y, Theme.TEXT_PRIMARY, true);
            else g.scaledText(line, titleX, y, titleScale, Theme.TEXT_PRIMARY);
            y += Math.round(9 * titleScale) + 2;
        }

        // Creator face and name in gray (and the gold Enthusiast icon)
        if (authorY >= 0) {
            Textures.Tex head = headUrl == null ? null
                    : Textures.get().get(headUrl, PacksExecutors.PRIORITY_VISIBLE, false);
            if (head != null && head.ready()) {
                Ui.cover(g, head, titleX, authorY, 8, 8, now);
            } else if (head == null ? detail != null : head.failed()) {
                g.texture(DEFAULT_FACE, titleX, authorY, 8, 8, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, 64, 64, 1f);
            } else {
                g.fill(titleX, authorY, titleX + 8, authorY + 8, Theme.PLACEHOLDER);
            }
            g.text(authorLine, titleX + 11, authorY, Theme.TEXT_SECONDARY, true);
            if (bestCard().enthusiast) {
                int bx = titleX + 11 + font.width(authorLine) + 5;
                if (bx + 12 < closeBtn.getX() - 4) {
                    g.text(Badges.ENTHUSIAST_ICON, bx, authorY, Colors.GOLD, false);
                }
            }
        }

        // Stats: gray label above, 1 px, white value below, no boxes
        if (statsTileY >= 0) {
            for (int i = 0; i < statCount; i++) {
                g.text(statLabels[i], statX[i], statsTileY, Theme.TEXT_MUTED, true);
                g.text(statValues[i], statX[i], statsTileY + 10, Theme.TEXT_PRIMARY, true);
            }
        }

        // Status: plain coloured lines
        int sy = statusTextY;
        for (int i = 0; i < statusDraw.size(); i++) {
            g.text(statusDraw.get(i), infoX, sy, statusDrawColors.get(i), true);
            sy += 11;
        }

        // A failed load (descriptions are hidden for now)
        if (loadErrorY >= 0 && loadError != null) {
            g.text(loadErrorText, infoX, loadErrorY, loadErrorColor, true);
        }

        // "MORE LIKE THIS"
        if (relatedLabelY >= 0 && Widgets.isShown(related)) {
            Theme.sectionTitle(g, relatedX, relatedLabelY + 1, relatedTitle);
        }
    }

    // ------------------------------------------------------------------ problems

    /** What a Get error means for the player: a red line, quiet details, at most one action. */
    public static final class Problem {
        public final Component message;
        public final int color;
        public final List<Component> details = new ArrayList<Component>(2);
        public Component action;
        private String kind = "";
        long resetsAt;
        private long resetsMinute = -1;
        private Component resetsLine;

        private Problem(Component message, int color) {
            this.message = message;
            this.color = color;
        }

        private static Problem error(String key, Object... args) {
            return new Problem(Component.translatable(key, args), Colors.ERROR);
        }

        public static Problem of(String code, ApiException api, ModCard card) {
            String c = code == null ? "" : code;
            Problem p;
            switch (c) {
                case GetFlow.OFFLINE_ACCOUNT:
                    p = new Problem(Component.translatable("packs.get.offline_account"), Colors.SECONDARY);
                    break;
                case "daily-packs":
                case "daily-recolors":
                case "custom-colors": {
                    int limit = api == null ? 0 : api.intField("limit", 0);
                    p = error(c.equals("daily-packs") ? "packs.get.cap.packs" : "packs.get.cap.recolors", limit);
                    p.resetsAt = api == null ? 0 : Iso.parseMillis(api.stringField("resetsAt"), 0);
                    p.kind = "quota";
                    boolean member = api != null && api.body != null && api.body.has("member")
                            && api.body.get("member").isJsonPrimitive() && api.body.get("member").getAsBoolean();
                    int memberLimit = api == null ? 0 : api.intField("memberLimit", 0);
                    if (!member && memberLimit > 0) {
                        p.details.add(Component.translatable(c.equals("daily-packs") ? "packs.get.cap.members" : "packs.get.cap.members_recolors", memberLimit));
                        p.action = Component.translatable("packs.enthusiasts.get");
                        p.kind = "enthusiasts";
                    }
                    break;
                }
                case "enthusiasts-only": {
                    boolean member = api != null && bool(api, "member");
                    if (!member) {
                        p = error("packs.get.enthusiasts_only");
                        p.action = Component.translatable("packs.enthusiasts.get");
                        p.kind = "enthusiasts";
                        break;
                    }
                    p = new Problem(Component.translatable("packs.get.pick_needed"), Colors.GOLD);
                    long next = Iso.parseMillis(api.stringField("nextPickAt"), 0);
                    if (bool(api, "unlockable") || next <= 0) {
                        p.action = Component.translatable("packs.get.pick_unlock");
                        p.kind = "browser";
                    } else {
                        p.details.add(Component.translatable("packs.get.pick_next",
                                java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale.getDefault()).format(new java.util.Date(next))));
                        p.kind = "pick";
                    }
                    break;
                }
                case AuthService.ERR_MULTIPLAYER_OFF:
                    p = error("packs.get.multiplayer_off");
                    p.details.add(Component.translatable("packs.get.multiplayer_off.detail"));
                    p.kind = "account";
                    break;
                case AuthService.ERR_BANNED:
                    p = error("packs.get.banned");
                    p.kind = "account";
                    break;
                case "exclusive":
                    p = error("packs.get.exclusive");
                    break;
                case "not-found":
                    p = error("packs.get.not_found");
                    break;
                case "being-checked":
                    p = error("packs.get.being_checked");
                    break;
                case GetFlow.DISABLED:
                case "disabled":
                    p = error("packs.get.disabled");
                    break;
                case "sign-in-required":
                    p = error("packs.get.sign_in_needed");
                    break;
                case "convert-failed":
                    p = error("packs.get.convert_failed");
                    p.action = Component.translatable("packs.action.open_browser");
                    p.kind = "browser";
                    break;
                case GetFlow.NOT_A_PACK:
                    p = error("packs.get.not_a_pack");
                    p.action = Component.translatable("packs.action.open_browser");
                    p.kind = "browser";
                    break;
                case "cloudflare-challenge":
                    p = error("packs.error.cloudflare");
                    p.action = Component.translatable("packs.action.open_browser");
                    p.kind = "browser";
                    break;
                case "offline":
                    p = error("packs.error.offline");
                    p.details.add(Component.translatable("packs.get.offline_detail"));
                    break;
                case "rate-limited":
                case "busy":
                case "unavailable":
                    p = error("packs.error.rate_limited");
                    break;
                case "not-verified":
                case "mojang-join-failed":
                    p = error("packs.get.not_verified");
                    break;
                case "mojang-unavailable":
                    p = error("packs.get.mojang_down");
                    break;
                case "link-expired":
                    p = error("packs.link.expired");
                    break;
                case "link-denied":
                    p = error("packs.link.denied");
                    break;
                case "verify-failed":
                    p = error("packs.get.damaged");
                    break;
                case "disk":
                    p = error("packs.get.disk");
                    break;
                case "timeout":
                    p = error("packs.get.timeout");
                    break;
                default:
                    p = error("packs.error.generic");
                    break;
            }
            if (p.action == null && !"quota".equals(p.kind) && !"pick".equals(p.kind) && !"account".equals(p.kind)
                    && !GetFlow.OFFLINE_ACCOUNT.equals(c) && !"exclusive".equals(c)
                    && !"not-found".equals(c) && !"being-checked".equals(c) && !GetFlow.DISABLED.equals(c) && !"disabled".equals(c)) {
                p.action = Component.translatable("packs.action.retry");
                p.kind = "retry";
            }
            return p;
        }

        private static boolean bool(ApiException api, String key) {
            return api.body != null && api.body.has(key) && api.body.get(key).isJsonPrimitive() && api.body.get(key).getAsBoolean();
        }

        public String kind() {
            return kind;
        }

        Component resetsLine() {
            if (resetsAt <= 0) return null;
            long now = System.currentTimeMillis();
            long minute = now / 60_000L;
            if (minute != resetsMinute || resetsLine == null) {
                resetsMinute = minute;
                resetsLine = Component.translatable("packs.limits.resets", Ui.duration(resetsAt - now));
            }
            return resetsLine;
        }

        Runnable actionRun(final PackScreen screen, final GetFlow flow) {
            return actionRun(screen, flow, screen::refreshGet);
        }

        public Runnable actionRun(final Screen screen, final GetFlow flow, final Runnable refresh) {
            switch (kind) {
                case "enthusiasts":
                    return () -> Links.confirm(screen, Links.enthusiasts());
                case "browser":
                    return () -> Links.confirm(screen, Links.packPage(flow.card.slug));
                case "retry":
                    return () -> {
                        flow.reset();
                        flow.start();
                        if (refresh != null) refresh.run();
                    };
                default:
                    return null;
            }
        }
    }
}
