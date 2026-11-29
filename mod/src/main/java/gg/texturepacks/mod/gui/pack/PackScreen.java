package gg.texturepacks.mod.gui.pack;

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
import gg.texturepacks.mod.core.util.Descriptions;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.Prepare;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Links;
import gg.texturepacks.mod.gui.Narration;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Snackbar;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A pack's page (SPEC section 4, rebuilt in P2 after the owner's "it looks sloppy"): on the left
 * one large screenshot with a strip of equal thumbnails right under it (no arrows); on the right
 * the pack's title in large type, the creator with their face, one short line of facts
 * ("16x · Made for 1.8.9 · Works on 26.3"), the counts only when they mean something, eight item
 * textures in inventory slots across the column, a full-width Get, then Recolor, Like and the site
 * as three equal buttons; under them the Get status (only when there is one: errors in red with
 * one action), the description, at most four lines with "... More" that opens it in the column,
 * and "More like this": related packs as compact rows right under it that fill the rest of the
 * column, so it ends where the strip ends (P2 round 2 and 3: the critic's "dead space in the right
 * column", "wall of text" and "band above More like this").
 * <p>
 * Everything sits on one grid: the columns share their top and bottom edges, and the block's top
 * is where a pack with screenshots puts it, so moving between packs never makes the page jump.
 * The gallery's size depends only on the window and on whether the pack has more than one
 * screenshot (assumed until the details arrive, which holds for nearly every pack), so the
 * picture never moves when the details land. Opening the page (and resting the pointer on Get)
 * asks the server to prepare the file, which never costs the cap.
 */
public final class PackScreen extends PacksBaseScreen {
    private static final int MARGIN = 10;
    private static final int TOP = 10;
    private static final int MAX_CONTENT_W = 940;
    /** The gutter between the columns, and between the columns and the related row. */
    private static final int GAP = 10;
    /** Space between the three secondary buttons. */
    private static final int BUTTON_GAP = 4;
    private static final int LINE = 12;
    private static final int RELATED_LABEL_H = 12;
    /** Space between the description and the "More like this" label. */
    private static final int RELATED_SPACE = 6;
    /** ... and between the status or the buttons and the label when there is no description. */
    private static final int RELATED_SPACE_ALONE = 4;
    private static final int STATUS_ROW = 20;
    private static final int RIGHT_MIN = 160;
    private static final int RIGHT_MAX = 300;
    /** The description keeps at least this much room (two lines and More). */
    private static final int DESCRIPTION_MIN = 30;
    /** A collapsed description shows at most this many lines (the last ends in "... More"). */
    private static final int DESCRIPTION_LINES = 4;
    /** ... and gives up lines down to this many only when that makes room for one more related row. */
    private static final int DESCRIPTION_LINES_MIN = 2;
    private static final int LINE_H = 10;
    private static final int HOVER_PREPARE_TICKS = 6; // 300 ms
    private static final Component RELATED = Component.translatable("packs.pack.more_like_this");
    private static final net.minecraft.resources.Identifier DEFAULT_FACE =
            net.minecraft.resources.Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png");

    private final PacksScreen root;
    private final Screen parent;
    private final ModCard card;

    private Catalog.Detail detail;
    private Cancellable load;
    private int getHoverTicks;

    private HeaderAndFooterLayout layout;
    private Gallery gallery;
    /** Whether the layout gave the gallery its strip. */
    private boolean laidStrip = true;
    private ProgressButton get;
    private Button recolor;
    private HeartButton like;
    private Button site;
    private Button statusAction;
    private Runnable statusActionRun;
    /** The action sits at the end of the first status row (Undo) instead of under the lines. */
    private boolean statusActionInline;
    private ScrollText description;
    private RelatedList related;
    private final Runnable onApplied = this::refreshGet;

    private int infoX;
    private int infoY;
    private int infoW;
    private int relatedLabelY = -1;
    private int relatedX;
    private int statusY;
    /** Where the first status line is drawn. */
    private int statusTextY;
    /** Where the creator, fact and count lines are drawn (set by the layout). */
    private int authorY;
    private int metaY;
    private int statsY = -1;
    /** The title as drawn: one or two lines at {@link #titleScale}. */
    private final List<FormattedCharSequence> titleLines = new ArrayList<FormattedCharSequence>(2);
    private int titleScale = 2;
    private String authorLine = "";
    private String metaLine = "";
    private String statsLine = "";
    /** The longer form of the facts line, shown as its tooltip (converted, size). */
    private final List<FormattedCharSequence> metaTooltip = new ArrayList<FormattedCharSequence>(3);
    /** Download counts below this are not shown (pack page; cards show none). */
    public static final int MIN_SHOWN_DOWNLOADS = 100;
    private Component worksLine;
    private String headUrl;
    /** Status lines under the buttons (Applied, errors, cap details), with their colours. */
    private final List<Component> statusLines = new ArrayList<Component>();
    private final List<Integer> statusColors = new ArrayList<Integer>();
    /** The status lines wrapped to the column (built at layout time, never per frame). */
    private final List<FormattedCharSequence> statusDraw = new ArrayList<FormattedCharSequence>();
    private final List<Integer> statusDrawColors = new ArrayList<Integer>();
    private String statusKey = "";
    /** What the status block was built from: rebuilt only when one of these changes. */
    private GetFlow sigFlow;
    private int sigVersion = -2;
    private String sigApplied;
    private String sigRecolor;
    private Library.Entry sigInstalled;
    private boolean sigUndo;
    private boolean sigOffline;
    private long sigMinute = -1;
    private boolean sigRunning;
    /** The problem of the flow's current error (built once per error, not every tick). */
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
        this.card = card;
    }

    public ModCard card() {
        return card;
    }

    @Override
    protected void init() {
        // No header bar: the title is the page's own large heading in the right column.
        layout = new HeaderAndFooterLayout(this, 0, HeaderAndFooterLayout.DEFAULT_HEADER_AND_FOOTER_HEIGHT);
        LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).width(150).build());
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, b -> root.closeAll()).width(150).build());

        gallery = new Gallery();
        gallery.setFallback(card.thumb);
        gallery.setIcon(card.icon);
        gallery.setOnChange(this::onGalleryChange);
        get = new ProgressButton(Component.translatable("packs.pack.get"), this::onGet);
        recolor = Button.builder(Component.translatable("packs.pack.recolor"), b -> onRecolor()).build();
        recolor.setTooltip(Tooltip.create(Component.translatable("packs.pack.recolor.tooltip")));
        like = new HeartButton(this::onLike);
        syncLike();
        site = Button.builder(Component.translatable("packs.pack.site"), b -> Links.confirm(this, Links.packPage(card.slug))).build();
        site.setTooltip(Tooltip.create(Component.translatable("packs.pack.site.tooltip")));
        statusAction = Button.builder(Component.empty(), b -> {
            if (statusActionRun != null) statusActionRun.run();
        }).build();
        statusAction.visible = false;
        description = new ScrollText(font, Component.translatable("packs.pack.description"));
        description.setExpandable(true);
        description.setOnToggle(this::repositionElements);
        related = new RelatedList(other -> Screens.set(minecraft, new PackScreen(root, this, other)));
        related.visible = false;

        addRenderableWidget(gallery);
        addRenderableWidget(get);
        addRenderableWidget(recolor);
        addRenderableWidget(like);
        addRenderableWidget(site);
        addRenderableWidget(statusAction);
        addRenderableWidget(description);
        addRenderableWidget(related);
        layout.visitWidgets(widget -> {
            widget.setTabOrderGroup(1);
            addRenderableWidget(widget);
        });

        computeTexts();
        updateRecolor();
        refreshGet();
        repositionElements();
        PacksClient.whenReady(this::startLoading);
    }

    @Override
    protected void setInitialFocus() {
        // Keyboard players land on Get, the page's one action.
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
                    // Offline: one quiet line here (the Get status says the rest when Get is pressed).
                    description.setText(Component.translatable(error.isOffline() ? "packs.pack.offline_details" : "packs.error.generic"),
                            error.isOffline() ? Colors.SECONDARY : Colors.ERROR);
                }
            }
        });
        Prepare.ask(card.slug, null);
        // Shows "browse only" at once for offline accounts, and restores a stored sign-in (no network).
        core.auth().restore().thenAccept(state -> minecraft.execute(() -> {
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
                // The page's own check also corrects the kept list (a like older than its 200 entries).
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
        // Import notes, a first line that repeats the title, generic headings, emoji, bare links,
        // a lone signature and a line that only names the creator go.
        List<String> creators = new ArrayList<String>(data.authors.size() + 1);
        for (Catalog.Person p : data.authors) {
            if (p.name != null) creators.add(p.name);
            if (p.username != null) creators.add(p.username);
        }
        if (creators.isEmpty() && !bestCard().authorName().isEmpty()) creators.add(bestCard().authorName());
        String text = Descriptions.clean(bestCard().title, data.description, creators);
        // No description: nothing at all (a "No description" line is only noise).
        description.setText(Component.literal(text), Colors.TEXT);
        related.setCards(data.related.isEmpty() ? Collections.<ModCard>emptyList() : data.related);
        if (!data.authors.isEmpty()) headUrl = data.authors.get(0).head;
        computeTexts();
        repositionElements();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && data.card != null && card.slug.equals(data.card.slug)) core.recents().remember(data.card);
        // The full card can change the button (a page opened from a player starts with a stub
        // without an update time or the exclusive mark): rebuild the Get status from it.
        sigFlow = null;
        sigVersion = -2;
        refreshGet();
    }

    /**
     * The fullest card known: the detail's own card once it arrived (a page opened from a player
     * or the look-at card starts with only the slug, title and icon).
     */
    private ModCard bestCard() {
        return detail != null && detail.card != null && card.slug.equals(detail.card.slug) ? detail.card : card;
    }

    private void computeTexts() {
        PacksCore core = PacksClient.coreOrNull();
        ModCard card = bestCard();
        String author = card.authorName();
        if (detail != null && !detail.authors.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (Catalog.Person p : detail.authors) {
                if (names.length() > 0) names.append(", ");
                names.append(p.name);
            }
            author = names.toString();
        }
        int textW = Math.max(20, infoW);
        authorLine = Ui.trim(font, author, textW - 12);
        String sep = Component.translatable("packs.separator").getString();
        String res = card.res > 0 ? card.res + "x" : "";
        String madeFor = card.ver.isEmpty() ? "" : Component.translatable("packs.pack.made_for", card.ver).getString();
        String forShort = card.ver.isEmpty() ? "" : Component.translatable("packs.pack.made_for.short", card.ver).getString();
        // "Works on" only when it says something: the pack was made for another version.
        worksLine = null;
        String works = "";
        if (core != null && detail != null && detail.install != null) {
            String mc = core.game().mcVersion();
            String mode = detail.install.mode == null ? "" : detail.install.mode;
            if (!("native".equals(mode) && card.ver.equals(mc))) works = Component.translatable("packs.pack.works_on", mc).getString();
            String key = "native".equals(mode) ? "packs.pack.works_on"
                    : "creator-build".equals(mode) ? "packs.pack.works_on.creator"
                    : "packs.pack.works_on.converted";
            worksLine = Component.translatable(key, mc);
        }
        // One short line; parts drop from the long form until it fits the column.
        // A bare "1.8.9" next to "Works on" is ambiguous: the short form says "For 1.8.9".
        String[][] forms = {
                {res, madeFor, works},
                {res, forShort, works},
                {res, works},
                {res, forShort},
        };
        metaLine = "";
        for (String[] form : forms) {
            String line = join(sep, form);
            if (font.width(line) <= textW) {
                metaLine = line;
                break;
            }
        }
        if (metaLine.isEmpty()) metaLine = Ui.trim(font, join(sep, forms[0]), textW);
        metaTooltip.clear();
        if (worksLine != null) metaTooltip.add(worksLine.getVisualOrderText());
        if (detail != null && detail.size > 0) metaTooltip.add(Component.literal(Ui.size(detail.size)).getVisualOrderText());
        // Small numbers are no social proof: downloads from 100 on, likes from 1 on. The line only
        // exists when there is something on it (decided from the card, known before the details).
        StringBuilder stats = new StringBuilder();
        if (card.downloads >= MIN_SHOWN_DOWNLOADS) {
            stats.append(Component.translatable("packs.pack.downloads", Ui.number(card.downloads)).getString());
        }
        if (card.likes > 0) {
            if (stats.length() > 0) stats.append(sep);
            stats.append(Component.translatable(card.likes == 1 ? "packs.pack.likes.one" : "packs.pack.likes",
                    Ui.number(card.likes)).getString());
        }
        statsLine = Ui.trim(font, stats.toString(), textW);
    }

    private static String join(String sep, String[] parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    /** The title in large type: one or two lines at 2x when it fits, else two lines at the plain size. */
    private void layoutTitle(int w) {
        titleLines.clear();
        String text = bestCard().title;
        Component title = Component.literal(text);
        if (font.width(title) * 2 <= w) {
            titleScale = 2;
            titleLines.add(title.getVisualOrderText());
            return;
        }
        List<FormattedCharSequence> two = font.split(title, Math.max(10, w / 2));
        if (two.size() <= 2) {
            titleScale = 2;
            titleLines.addAll(two);
            return;
        }
        titleScale = 1;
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
        return titleLines.size() * 9 * titleScale + (titleLines.size() - 1) * titleScale;
    }

    /** Recolor needs the server's colour list (and the feature on); until then it waits, greyed. */
    private void updateRecolor() {
        if (recolor == null) return;
        PacksCore core = PacksClient.coreOrNull();
        boolean on = core == null || core.config().features.recolor;
        recolor.active = on && !bestCard().exclusive && detail != null && detail.recolors != null && !detail.recolors.site.isEmpty();
    }

    /** A screenshot left the gallery (its picture never loaded): the strip may no longer be needed. */
    private void onGalleryChange() {
        if (gallery != null && laidStrip != wantsStrip()) repositionElements();
    }

    private boolean wantsStrip() {
        return detail == null || gallery.count() > 1;
    }

    // ------------------------------------------------------------------ Get

    /** The selected file of this pack as it is (not a recolor), or null when none is live. */
    private String appliedFile() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        PackApplier applier = PackApplier.get();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color == null && applier.isSelected(e.file)) return e.file;
        }
        return null;
    }

    /** The selected recolor of this pack, or null. */
    private Library.Entry appliedRecolor() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        PackApplier applier = PackApplier.get();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color != null && applier.isSelected(e.file)) return e;
        }
        return null;
    }

    /** The newest install of this pack for this game version (manifest only, no disk). */
    private Library.Entry installedEntry() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return null;
        int fmt = core.game().packFormat();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.fmt == fmt && e.color == null) return e;
        }
        return null;
    }

    /** The installed file is older than the server's (the Get button then says Update). */
    private boolean outdated(Library.Entry installed) {
        ModCard card = bestCard();
        return installed != null && card.updated > 0 && installed.updated > 0 && card.updated > installed.updated;
    }

    private void onGet() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        String applied = appliedFile();
        ModCard card = bestCard();
        GetFlow flow = GetFlow.of(card);
        // The pack you play with is the most common update: Update is the main action even when
        // it is applied (the new file swaps in for the old one in the same reload).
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
        // Resting on Get for 300 ms asks the server to prepare again if the first ask did not find it ready.
        if (get.isHovered() && !get.busy()) {
            if (++getHoverTicks == HOVER_PREPARE_TICKS && appliedFile() == null && installedEntry() == null) Prepare.ask(card.slug, null);
        } else {
            getHoverTicks = 0;
        }
    }

    /** The Get button and the status block from the flow, the install record and the game's stack. */
    private void refreshGet() {
        if (get == null) return;
        PacksCore core = PacksClient.coreOrNull();
        GetFlow flow = GetFlow.peek(card.slug);
        boolean running = flow != null && flow.running();
        if (running) {
            // The label follows progress every tick; the status block below only on a change.
            switch (flow.stage()) {
                case SIGNING_IN:
                    get.running(Component.translatable("packs.get.signing_in"), -1f);
                    break;
                case STARTING:
                    // A fast answer never flashes a word: the label stays "Get" for the first moment.
                    get.running(Component.translatable(flow.stageMillis() > 250 ? "packs.get.starting" : "packs.pack.get"), 0f);
                    break;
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
                get.idle(Component.translatable(outdated ? "packs.get.update" : "packs.get.remove"));
                lines.add(Component.translatable("packs.get.applied"));
                colors.add(Colors.SUCCESS);
                if (outdated) {
                    // Update took the button: Remove is the status row's action.
                    final String file = applied;
                    action = Component.translatable("packs.get.remove");
                    inline = true;
                    actionRun = () -> removeApplied(file);
                }
            } else if (recolorEntry != null) {
                // A recolor is on, not the pack as it is: the button keeps the plain pack's own
                // action, and the status row says which colour is on, with its own Remove (or the
                // Undo of the change that just put it on).
                get.idle(Component.translatable(installed == null ? "packs.pack.get" : outdated ? "packs.get.update" : "packs.get.apply"));
                if (installed == null && bestCard().exclusive) get.active = false;
                lines.add(Component.translatable("packs.get.recolor_applied", GetFlow.colorName(recolorEntry.color)));
                colors.add(Colors.SUCCESS);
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
                // Just removed: say so while Undo is offered.
                get.idle(Component.translatable(installed != null ? "packs.get.apply" : "packs.pack.get"));
                lines.add(Component.translatable("packs.get.removed"));
                colors.add(Colors.SECONDARY);
            } else if (installed != null) {
                get.idle(Component.translatable(outdated ? "packs.get.update" : "packs.get.apply"));
            } else {
                get.idle(Component.translatable("packs.pack.get"));
                if (bestCard().exclusive) {
                    // Exclusive packs are shown but never handed out: say so before a click.
                    get.active = false;
                    lines.add(Component.translatable("packs.get.exclusive"));
                    colors.add(Colors.SECONDARY);
                }
            }
            if (undo) {
                // The 8 second Undo after an apply or remove (SPEC: "Applied <Pack> · Undo").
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
                    colors.add(Colors.SECONDARY);
                }
                Component resets = p.resetsLine();
                if (resets != null) {
                    lines.add(1, resets);
                    colors.add(1, Colors.SECONDARY);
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
            statusAction.visible = action != null;
            statusActionRun = actionRun;
            statusActionInline = inline;
            repositionElements();
            // The narrator speaks a new status (Applied, an error, the cap) as it appears, not the clock.
            String first = lines.isEmpty() ? "" : lines.get(0).getString();
            if (!first.isEmpty() && !first.equals(narratedFirst)) Narration.say(statusNarration());
            narratedFirst = first;
        }
    }

    private String recolorTitle(Library.Entry entry) {
        return Component.translatable("packs.recolor.titled", card.title, GetFlow.colorName(entry.color)).getString();
    }

    /**
     * Wraps the status lines to the column ({@code firstW} for the first line, which may share its
     * row with an inline button): an essential word ("not download") is never cut off.
     */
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

    /** The status lines as one narration ("Applied", or the error with its details). */
    private Component statusNarration() {
        if (statusLines.isEmpty()) return Component.empty();
        return CommonComponents.joinForNarration(statusLines.toArray(new Component[0]));
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void repositionElements() {
        if (layout == null) return;
        layout.arrangeElements();
        int x0 = MARGIN;
        int x1 = width - MARGIN;
        if (x1 - x0 > MAX_CONTENT_W) {
            // Very wide GUI spaces (GUI scale 1 on a big window): the page keeps its proportions,
            // centred, instead of a giant picture next to a thin column of small text.
            x0 = (width - MAX_CONTENT_W) / 2;
            x1 = x0 + MAX_CONTENT_W;
        }
        int y0 = TOP;
        int y1 = height - layout.getFooterHeight() - 8;
        int contentW = x1 - x0;
        int availH = Math.max(60, y1 - y0);
        boolean strip = wantsStrip();
        laidStrip = strip;
        boolean twoColumns = contentW >= 400;

        int rx;
        int rw;
        int ry;
        int rightBottom;
        if (twoColumns) {
            // The gallery takes the full height; the right column takes the rest of the width.
            int rightPref = Math.max(RIGHT_MIN, Math.min(RIGHT_MAX, contentW * 34 / 100));
            int gw = Gallery.snap(Math.min(contentW - GAP - rightPref, Gallery.widthFor(availH, strip)), strip);
            rw = Math.min(RIGHT_MAX, contentW - GAP - gw);
            // The block's top: where a pack with a full gallery and strip puts it, for every pack,
            // so going from pack to pack never makes the title jump.
            int refGw = Gallery.snap(Math.min(contentW - GAP - rightPref, Gallery.widthFor(availH, true)), true);
            int refH = Math.min(availH, Math.max(Gallery.heightFor(refGw, true), rightNeed(Math.min(RIGHT_MAX, contentW - GAP - refGw))));
            int top = y0 + Math.max(0, (availH - refH) / 2);
            if (detail != null && gallery.count() == 0) {
                // No screenshots: a plain picture box as tall as the column (at least 40% of the
                // height) instead of a huge dark box beside a short column.
                description.setWidth(rw);
                int natural = rightNeed(rw) - DESCRIPTION_MIN + Math.min(description.lineCount(), DESCRIPTION_LINES) * LINE_H;
                gw = Math.min(gw, Gallery.widthFor(Math.max(natural, availH * 2 / 5), false));
                rw = Math.min(RIGHT_MAX, contentW - GAP - gw);
            }
            int need = rightNeed(rw);
            int gh = Gallery.heightFor(gw, strip);
            int colH = Math.min(availH - (top - y0), Math.max(gh, need));
            int total = gw + GAP + rw;
            int left = x0 + (contentW - total) / 2;
            gallery.layout(left, top, gw, strip);
            rx = left + gw + GAP;
            ry = top;
            rightBottom = top + colH;
        } else {
            // Narrow windows: the gallery on top, the column under it.
            int gw = Gallery.snap(Math.min(contentW, Gallery.widthFor(availH * 9 / 20, strip)), strip);
            gallery.layout(x0 + (contentW - gw) / 2, y0, gw, strip);
            rw = contentW;
            rx = x0 + (contentW - rw) / 2;
            ry = y0 + gallery.getHeight() + 6;
            rightBottom = y1;
        }

        infoX = rx;
        infoY = ry;
        infoW = rw;
        computeTexts();
        layoutTitle(rw);
        int y = ry + titleHeight() + 6;
        authorY = authorLine.isEmpty() ? -1 : y;
        if (!authorLine.isEmpty()) y += LINE;
        metaY = y;
        y += LINE;
        statsY = statsLine.isEmpty() ? -1 : y;
        if (!statsLine.isEmpty()) y += LINE;
        y += 6;
        get.setPosition(rx, y);
        get.setWidth(rw);
        y += 20 + BUTTON_GAP;
        // Recolor, Like and the site: three equal buttons on one row, edge to edge with Get.
        int bw = (rw - 2 * BUTTON_GAP) / 3;
        int last = rw - 2 * (bw + BUTTON_GAP);
        recolor.setPosition(rx, y);
        recolor.setWidth(bw);
        like.setPosition(rx + bw + BUTTON_GAP, y);
        like.setWidth(bw);
        site.setPosition(rx + 2 * (bw + BUTTON_GAP), y);
        site.setWidth(last);
        Component siteFull = Component.translatable("packs.pack.site");
        site.setMessage(font.width(siteFull) + 8 <= last ? siteFull : Component.translatable("packs.pack.site.short"));
        y += 20 + BUTTON_GAP;
        statusY = y;
        // An inline action (Undo, Remove) is exactly the button above it: same width, same height.
        int inlineW = Math.max(last, font.width(statusAction.getMessage()) + 16);
        boolean inline = statusAction.visible && statusActionInline;
        wrapStatus(inline ? rw - inlineW - 4 : rw, rw);
        // The status takes room only when there is one (no unexplained gap under the buttons).
        // With an inline action (Undo, Remove) the first row is button-high.
        if (inline) {
            statusTextY = statusY + (STATUS_ROW - 8) / 2;
            y += Math.max(STATUS_ROW, (STATUS_ROW - 8) / 2 + statusDraw.size() * 11) + 4;
            statusAction.setWidth(inlineW);
            statusAction.setHeight(20);
            statusAction.setPosition(rx + rw - inlineW, statusY);
        } else {
            statusTextY = statusY + 1;
            if (!statusDraw.isEmpty()) y += statusDraw.size() * 11 + 3;
            if (statusAction.visible) {
                statusAction.setPosition(rx, y);
                statusAction.setWidth(Math.min(rw, Math.max(100, font.width(statusAction.getMessage()) + 24)));
                y += 24;
            }
        }
        int bottom = twoColumns ? Math.min(y1, Math.max(rightBottom, y + DESCRIPTION_MIN)) : y1;
        layoutDescriptionAndRelated(rx, rw, y, bottom, twoColumns ? Math.min(bottom, gallery.getY() + gallery.getHeight()) : bottom);
    }

    /**
     * The column under the buttons: the description (at most {@link #DESCRIPTION_LINES} lines
     * while collapsed, its last line ending in "... More"), then "More like this" right under it,
     * as many whole rows as fit, the last one on {@code listBottom} (the strip's bottom edge).
     * The description may run lower than the strip ({@code bottom}) when the column is short. Height short of one more row makes
     * the rows (and their pictures) a little taller, never a band of empty space. Opened with More,
     * the description takes the whole column and the related rows step aside until Less.
     */
    private void layoutDescriptionAndRelated(int rx, int rw, int y, int bottom, int listBottom) {
        description.setWidth(rw);
        int lines = description.lineCount();
        int n = related.count();
        boolean open = description.expanded() && lines > 0;
        int descLines = Math.min(lines, DESCRIPTION_LINES);
        int rows = 0;
        int room = 0;
        if (!open && n > 0) {
            // Fewer description lines only when that buys another row (the largest cap wins a tie).
            int best = -1;
            for (int cap = DESCRIPTION_LINES; cap >= DESCRIPTION_LINES_MIN; cap--) {
                int shown = Math.min(lines, cap);
                int r = listBottom - y - (shown > 0 ? shown * LINE_H + RELATED_SPACE : RELATED_SPACE_ALONE) - RELATED_LABEL_H;
                int k = Math.min(n, RelatedList.rowsFor(r));
                // Not even one row at the usual height (small GUI spaces): one compact row.
                if (k == 0 && r >= RelatedList.ROW_H_MIN) k = 1;
                if (k > best) {
                    best = k;
                    descLines = shown;
                    room = r;
                }
            }
            rows = Math.max(0, best);
        }
        related.setRows(rows);
        related.setGap(RelatedList.ROW_GAP);
        related.setRowHeight(rows > 0 ? (room - (rows - 1) * RelatedList.ROW_GAP) / rows : RelatedList.ROW_H);
        if (rows > 0) {
            int listH = related.listHeight();
            int listY = listBottom - listH;
            // Every related pack shows at full height and much more room is left (a huge GUI
            // space): the rows stay under the description and the rest falls at the very bottom.
            int under = y + (descLines > 0 ? descLines * LINE_H + RELATED_SPACE : RELATED_SPACE_ALONE) + RELATED_LABEL_H;
            if (listY - under > 2 * LINE_H) listY = under;
            relatedX = rx;
            relatedLabelY = listY - RELATED_LABEL_H;
            related.setPosition(rx, listY);
            related.setWidth(rw);
            related.setHeight(listH);
            related.visible = true;
        } else {
            related.visible = false;
            relatedLabelY = -1;
        }
        description.setPosition(rx, y);
        if (open) {
            // The whole text, or the column's height in whole lines with "Less" on the last one.
            int fit = Math.max(2, (bottom - y) / LINE_H);
            description.setHeight(Math.min(lines + 1, fit) * LINE_H);
        } else {
            description.setHeight(Math.max(1, descLines) * LINE_H);
        }
        description.visible = lines > 0 && bottom - y >= LINE_H;
    }

    /** Height the right column's fixed parts need at a width, plus a short description. */
    private int rightNeed(int w) {
        int keep = infoW;
        infoW = w;
        computeTexts();
        layoutTitle(w);
        infoW = keep;
        int status = statusLines.isEmpty() && !statusAction.visible ? 0 : STATUS_ROW + 4;
        return titleHeight() + 6 + (authorLine.isEmpty() ? 1 : 2) * LINE + (statsLine.isEmpty() ? 0 : LINE) + 6
                + 2 * (20 + BUTTON_GAP) + status + DESCRIPTION_MIN;
    }

    // ------------------------------------------------------------------ other actions

    private void onRecolor() {
        if (detail == null || detail.recolors == null || detail.recolors.site.isEmpty()) return;
        Screens.set(minecraft, new RecolorScreen(this, card, detail));
    }

    /** The heart shows the kept likes of the signed-in account (empty when signed out). */
    private void syncLike() {
        if (like == null) return;
        PacksCore core = PacksClient.coreOrNull();
        boolean on = core != null && core.likes().contains(card.slug);
        if (on != like.liked()) like.setLiked(on);
    }

    /** The status lines under the buttons, joined (tests). */
    public String statusText() {
        StringBuilder sb = new StringBuilder();
        for (Component c : statusLines) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(c.getString());
        }
        if (statusAction.visible) sb.append(" [").append(statusAction.getMessage().getString()).append(']');
        return sb.toString();
    }

    /** True when a status line wraps to a second row at the column's width (tests). */
    public boolean statusWrapsForTest() {
        return statusDraw.size() > statusLines.size();
    }

    /** The inline status action (Undo, Remove) or null when none shows inline (tests). */
    public Button inlineActionForTest() {
        return statusAction.visible && statusActionInline ? statusAction : null;
    }

    /** The downloads and likes line (tests): empty while the numbers are too small to show. */
    public String statsLine() {
        return statsLine;
    }

    /** The gallery (tests). */
    public Gallery galleryForTest() {
        return gallery;
    }

    /** The "More like this" list (tests). */
    public RelatedList relatedForTest() {
        return related;
    }

    /** The description box (tests). */
    public ScrollText descriptionForTest() {
        return description;
    }

    /** The Get button (tests). */
    public ProgressButton getButtonForTest() {
        return get;
    }

    /** The Get button's label (tests). */
    public String getLabel() {
        return get.getMessage().getString();
    }

    /** True when the heart is on (tests). */
    public boolean isLiked() {
        return like != null && like.liked();
    }

    /** Presses the heart like a click (tests). */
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

    /** Optimistic; a refused like is put back by Likes and a toast says so (PacksClient). */
    private void toggleLike(final PacksCore core) {
        // The account is still loading (a renewal in progress): nothing to change yet.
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
        Component base = CommonComponents.joinForNarration(getTitle(), Component.literal(authorLine), Component.literal(metaLine));
        if (worksLine != null) base = CommonComponents.joinForNarration(base, worksLine);
        return statusLines.isEmpty() ? base : CommonComponents.joinForNarration(base, statusNarration());
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawMenuBackground(Gfx g) {
        menuBackground(0, 0, width, height);
        if (layout == null) return;
        int bottom = height - layout.getFooterHeight();
        g.tiled(minecraft.level == null ? Ui.MENU_LIST_BACKGROUND : Ui.INWORLD_MENU_LIST_BACKGROUND,
                0, 0, width, bottom, width, bottom, 32, 32);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        int bottom = height - layout.getFooterHeight();
        g.tiled(minecraft.level == null ? Screen.FOOTER_SEPARATOR : Screen.INWORLD_FOOTER_SEPARATOR, 0, bottom, 0f, 0f, width, 2, 32, 2);

        long now = System.currentTimeMillis();
        int y = infoY;
        for (FormattedCharSequence line : titleLines) {
            if (titleScale == 1) g.text(line, infoX, y, Colors.TEXT, true);
            else g.scaledText(line, infoX, y, titleScale, Colors.TEXT);
            y += 9 * titleScale + titleScale;
        }
        // The creator's flat face (8x8, like vanilla's player list) and name on one line.
        if (authorY >= 0) {
            gg.texturepacks.mod.gui.tex.Textures.Tex head = headUrl == null ? null
                    : gg.texturepacks.mod.gui.tex.Textures.get().get(headUrl, PacksExecutors.PRIORITY_VISIBLE, false);
            if (head != null && head.ready()) {
                Ui.cover(g, head, infoX, authorY, 8, 8, now);
            } else if (head == null ? detail != null : head.failed()) {
                // No face on record (or it failed): vanilla's default skin face, never an empty square.
                g.texture(DEFAULT_FACE, infoX, authorY, 8, 8, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, 64, 64, 1f);
            } else {
                g.fill(infoX, authorY, infoX + 8, authorY + 8, Ui.PLACEHOLDER);
            }
            g.text(authorLine, infoX + 12, authorY, Colors.SECONDARY, true);
        }
        g.text(metaLine, infoX, metaY, Colors.SECONDARY, true);
        if (statsY >= 0) g.text(statsLine, infoX, statsY, Colors.SECONDARY, true);
        int sy = statusTextY;
        for (int i = 0; i < statusDraw.size(); i++) {
            g.text(statusDraw.get(i), infoX, sy, statusDrawColors.get(i), true);
            sy += 11;
        }
        if (relatedLabelY >= 0 && related.visible) g.text(RELATED, relatedX, relatedLabelY, Colors.TEXT, true);
        if (!metaTooltip.isEmpty() && mouseX >= infoX && mouseX < infoX + font.width(metaLine) && mouseY >= metaY - 1 && mouseY < metaY + 9) {
            g.tooltip(metaTooltip, mouseX, mouseY);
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
        /** When the cap resets (0 when this is not a cap): the "Resets in" line follows the clock. */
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
                    // A Pack Enthusiast who has not unlocked this private pack: never offer the
                    // subscription they already pay for. The weekly pick unlocks it on the site.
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
                    // Offline mode: say so, and that what is installed keeps working (Retry below).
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
            // A quota answer has nothing to retry until the reset (its time is shown instead).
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

        /** The action's kind (tests): enthusiasts, browser, retry, pick, account, quota or empty. */
        public String kind() {
            return kind;
        }

        /** "Resets in 6 h", rebuilt when the minute changes; null when this is not a cap. */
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

        /** The action's work: the Pack Enthusiasts page, the pack's page, or a new try of the Get. */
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
