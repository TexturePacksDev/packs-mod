package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.get.GetFlow;
import gg.texturepacks.mod.legacy.get.Prepare;
import gg.texturepacks.mod.legacy.get.SignIn;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * A pack's page on 1.8.9: Back and Done in the footer; on the left one large screenshot (click
 * for the next, Left and Right keys) over a full-width strip of equal clickable thumbnails (the
 * shown one in a white frame, no arrow buttons); on the right the pack icon, the title (larger
 * when it fits) and the creator in gray, a row of stats without boxes in equal columns (a small
 * dark gray label over a white value: Resolution, Downloads, Likes, Size; never a game version),
 * the full-width green Get with its progress along its bottom edge and a status line (Applied with
 * Undo, the cap, errors with one action), one row of equal vanilla buttons (Recolor, the heart
 * with Like, Website), then "MORE LIKE THIS" as one row of compact entries (the full 16:9 picture,
 * the name and the creator). In one column (a narrow window) the right column's content follows
 * the gallery. Pack descriptions are hidden for now (the detail still carries them). Opening the
 * page calls prepare (no cap cost) so Get is fast. The whole page scrolls when the window is small.
 * <p>
 * Text is prepared when its inputs change (the card, the detail, the width, the Get flow, the
 * stack, the library, the sign-in), not on every frame.
 */
public final class PackScreen extends PacksGui {
    private static final int ID_BACK = 1;
    private static final int ID_DONE = 2;
    private static final int ID_GET = 10;
    private static final int ID_STATUS = 11;
    private static final int ID_LIKE = 12;
    private static final int ID_SITE = 13;
    private static final int ID_RECOLOR = 16;
    private static final int GAP = 12;
    /** Most thumbnails in the strip (the strip is never narrower than four of them). */
    private static final int MAX_THUMBS = 6;
    /** The pack icon beside the title, and the title's size when it fits. */
    private static final int ICON = 24;
    private static final float TITLE_SCALE = 1.5f;
    /** Stat columns: four equal columns across the right column, never closer than this. */
    private static final int MAX_STATS = 4;
    private static final int STAT_GAP = 6;
    /** Which stat a column is (the order they are shown in). */
    private static final int STAT_RES = 0;
    private static final int STAT_DOWNLOADS = 1;
    private static final int STAT_LIKES = 2;
    private static final int STAT_SIZE = 3;
    /** A related entry: its picture's width (16:9), and the gap between entries. */
    private static final int RELATED_PIC = 48;
    private static final int RELATED_GAP = 6;
    private static final int MAX_RELATED = 3;

    private ModCard card;
    private Catalog.Detail detail;
    private ApiException detailError;
    private Cancellable detailLoad;
    private final Scroll scroll = new Scroll();
    private int gallery;
    /**
     * The screenshots shown: the detail's, minus any whose picture will not come (404, not a
     * picture, failed twice), so the strip never keeps an empty box.
     */
    private final List<Catalog.Screenshot> shots = new ArrayList<Catalog.Screenshot>();
    /** When the detail arrived (gallery load times in the smoke log). */
    private long detailAt;
    /** True while the sign-in for a like is under way (one press at a time). */
    private boolean likeBusy;
    private int getHoverTicks;
    private boolean prepared;

    private ProgressButton get;
    private GuiButton statusAction;
    private SideButton like;
    private SideButton recolor;
    private Boolean likeShown;
    private SideButton site;
    private SideButton[] sideRow = new SideButton[0];
    private Runnable statusRun;
    private final List<String> statusLines = new ArrayList<String>();
    private final List<Integer> statusColors = new ArrayList<Integer>();
    private String statusKey = "";
    /** The status lines cut to the column, and whether the action sits on the first row. */
    private final List<String> statusDraw = new ArrayList<String>();
    private boolean statusInline;
    private Problems.Problem problem;
    private int problemVersion = -1;
    /** What the Get button and status were built from (rebuilt only when one of these changes). */
    private GetFlow sigFlow;
    private int sigVersion = Integer.MIN_VALUE;
    private int sigStage = -1;
    private int sigPercent = -1;
    private int sigEta = Integer.MIN_VALUE;
    private boolean sigStartLabel;
    private int sigApplier = Integer.MIN_VALUE;
    private int sigLibrary = Integer.MIN_VALUE;
    private AuthService.Phase sigPhase;
    private boolean sigUndo;
    private ModCard sigCard;
    private boolean sigReady;
    private long sigMinute;
    /** The info block (title, author, stats) for one card, detail and width. */
    private ModCard infoCard;
    private Catalog.Detail infoDetail;
    private int infoWidth = -1;
    private String infoAuthor = "";
    /** The stats as one line (smoke checks), and as the drawn columns. */
    private final List<String> infoLines = new ArrayList<String>();
    private final String[] statLabels = new String[MAX_STATS];
    private final String[] statValues = new String[MAX_STATS];
    /** Each stat as words for the one-line form ("12k downloads"), and which stat it is. */
    private final String[] statWords = new String[MAX_STATS];
    private final int[] statKinds = new int[MAX_STATS];
    private final int[] statX = new int[MAX_STATS];
    private int statCount;
    /** The title beside the icon: one line at 1.5x when it fits, else up to two plain lines. */
    private final List<String> titleLines = new ArrayList<String>();
    private float titleScale = 1f;

    // layout
    private int left;
    private int contentW;
    private boolean twoCol;
    private int galleryW;
    private int rightX;
    private int rightW;

    /** The related entries drawn this frame: their packs and boxes (no allocation per frame). */
    private final List<ModCard> relatedShown = new ArrayList<ModCard>();
    private final int[] relatedX = new int[MAX_RELATED];
    private final int[] relatedY = new int[MAX_RELATED];
    private int relatedW;
    private int relatedH;
    /** The related entries' lines, cut when the detail or the width changes. */
    private Catalog.Detail relatedFor;
    private int relatedFitW = -1;
    private final String[] relatedTitle = new String[MAX_RELATED];
    private final String[] relatedAuthor = new String[MAX_RELATED];
    private final boolean[] relatedCut = new boolean[MAX_RELATED];
    private final int[] mainImage = new int[4];
    /** The strip's thumbnail boxes as x, y, w, h (no allocation per frame). */
    private final int[][] thumbBoxes = new int[MAX_THUMBS][4];
    private int thumbCount;

    public PackScreen(GuiScreen parent, ModCard card) {
        super(parent);
        this.card = card;
        ensureCore();
    }

    public ModCard card() {
        return card;
    }

    private ModCard bestCard() {
        return detail != null && detail.card != null ? detail.card : card;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        listButtons.clear();
        buttonList.add(new GuiButton(ID_BACK, width / 2 - 154, height - 26, 150, 20, Ui.tr("gui.back")));
        buttonList.add(new GuiButton(ID_DONE, width / 2 + 4, height - 26, 150, 20, Ui.tr("gui.done")));
        contentW = Math.min(width - 28, 760);
        left = (width - contentW) / 2 - 3;
        twoCol = contentW >= 380;
        // The gallery keeps a little over half: its strip fits a 270 px tall window, and the right
        // column (info, buttons and the related row) fits beside it.
        galleryW = twoCol ? contentW * 52 / 100 : contentW;
        rightX = twoCol ? left + galleryW + GAP : left;
        rightW = twoCol ? contentW - galleryW - GAP : contentW;
        get = new ProgressButton(ID_GET, rightX, 0, rightW, 20, Ui.tr("packs.pack.get"));
        statusAction = new GuiButton(ID_STATUS, rightX, 0, 80, 20, "");
        statusAction.visible = false;
        // One row of three equal buttons under Get: Recolor, the heart with Like, Website.
        int bw = (rightW - 2 * 4) / 3;
        recolor = new SideButton(ID_RECOLOR, SideButton.TEXT, Ui.tr("packs.pack.recolor"));
        tooltip(recolor, Ui.tr("packs.pack.recolor.tooltip"));
        recolor.enabled = false;
        like = new SideButton(ID_LIKE, SideButton.HEART, Ui.tr("packs.pack.like"));
        likeShown = null;
        site = new SideButton(ID_SITE, SideButton.TEXT, Ui.tr("packs.pack.website"));
        tooltip(site, Ui.tr("packs.pack.site.tooltip"));
        sideRow = new SideButton[]{recolor, like, site};
        for (SideButton sb : sideRow) sb.width = bw;
        listButtons.add(get);
        listButtons.add(statusAction);
        listButtons.add(recolor);
        listButtons.add(like);
        listButtons.add(site);
        statusKey = "";
        sigReady = false;
        sigCard = null;
        infoWidth = -1;
        LegacyClient.whenReady(new Runnable() {
            @Override
            public void run() {
                load();
            }
        });
    }

    private void load() {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null || detailLoad != null) return;
        final int fmt = core.game().packFormat();
        String path = ApiClient.packPath(card.slug, fmt);
        Catalog.Detail cached = core.json().peek(path, Catalog.Detail.class);
        if (cached != null) acceptDetail(cached);
        detailLoad = core.json().load(path, Catalog.Detail.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Detail>() {
            @Override
            public void onData(Catalog.Detail data, boolean fresh) {
                acceptDetail(data);
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                if (!hasData) detailError = error;
            }
        });
        // Recently viewed (Discover's first row) keeps the card it was opened with.
        core.recents().push(card);
        core.auth().restoreOrRenew();
        if (!prepared) {
            prepared = true;
            if (!card.exclusive) Prepare.ask(card.slug, null);
        }
        loadLiked(core);
    }

    private void acceptDetail(Catalog.Detail d) {
        detail = d;
        detailError = null;
        if (d.install != null && d.install.ready) Prepare.markReady(card.slug, null);
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && d.card != null && card.slug.equals(d.card.slug)) core.recents().remember(d.card);
        if (d.card != null) card = GetFlow.of(d.card).card == d.card ? d.card : card;
        boolean first = shots.isEmpty();
        shots.clear();
        shots.addAll(d.screenshots);
        if (gallery >= shots.size()) gallery = 0;
        if (first) detailAt = System.currentTimeMillis();
        // Every strip thumbnail and the shown large image are asked for at once, at on-screen
        // priority, not one by one as they are drawn.
        for (int i = 0; i < Math.min(shots.size(), MAX_THUMBS); i++) Tex.get().image(shots.get(i).small(), true);
        if (!shots.isEmpty()) Tex.get().image(shots.get(gallery).best(), true);
    }

    private void loadLiked(final PacksCore core) {
        if (!(core.auth().state().phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken())) return;
        final String slug = card.slug;
        if (core.likes().isPending(slug)) return;
        final int expected = core.likes().version();
        core.executors().api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    final AuthDtos.PackState s = core.api().mePack(slug);
                    final ModCard c = card;
                    Minecraft.getMinecraft().addScheduledTask(new Runnable() {
                        @Override
                        public void run() {
                            // The server's answer for this pack updates the shared like list.
                            core.likes().learn(slug, s.liked, c, expected);
                        }
                    });
                } catch (ApiException ignored) {
                }
                return null;
            }
        });
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawList(int mouseX, int mouseY, float partialTicks) {
        int top = listTop();
        int bottom = listBottom();
        boolean inList = mouseY >= top && mouseY < bottom;
        int mx = inList ? mouseX : -1;
        int my = inList ? mouseY : -1;
        int y0 = top + 8 - (int) scroll.value;
        int leftBottom = drawGallery(y0, mx, my);
        int rightTop = twoCol ? y0 : leftBottom + 10;
        int rightBottom = drawInfo(rightTop, mx, my);
        // "MORE LIKE THIS" follows the buttons in the right column (where the description was),
        // or the whole info block in one column.
        int end = Math.max(leftBottom, drawRelated(rightBottom + 10, mx, my, rightW, rightX));
        scroll.set(end - y0 + 10, bottom - top);
    }

    /** Drops screenshots whose thumbnail or large picture will not come; keeps the shown one shown. */
    private void dropGone() {
        for (int i = shots.size() - 1; i >= 0; i--) {
            Catalog.Screenshot sh = shots.get(i);
            Tex.Image small = Tex.get().peek(sh.small());
            Tex.Image large = Tex.get().peek(sh.best());
            if ((small != null && small.gone()) || (large != null && large.gone())) {
                shots.remove(i);
                if (i < gallery) gallery--;
            }
        }
        if (gallery >= Math.min(shots.size(), MAX_THUMBS)) gallery = 0;
    }

    private int drawGallery(int y, int mx, int my) {
        int h = galleryW * 9 / 16;
        Gui.drawRect(left, y, left + galleryW, y + h, Cards.PLACEHOLDER);
        mainImage[0] = left;
        mainImage[1] = y;
        mainImage[2] = galleryW;
        mainImage[3] = h;
        dropGone();
        int n = Math.min(shots.size(), MAX_THUMBS);
        boolean drawn = false;
        if (n > 0) {
            Catalog.Screenshot s = shots.get(gallery);
            drawn = Tex.get().draw(Tex.get().image(s.best(), true), left, y, galleryW, h);
            // While the large picture is on its way, its thumbnail stands in.
            if (!drawn) drawn = Tex.get().draw(Tex.get().peek(s.small()), left, y, galleryW, h);
            // The next screenshot is fetched while this one is looked at.
            if (n > 1) Tex.get().prefetch(shots.get((gallery + 1) % n).best());
        }
        if (!drawn && (detail == null || n == 0)) Tex.get().draw(Tex.get().image(card.thumb, true), left, y, galleryW, h);
        y += h;
        // The strip: equal thumbnails across the gallery's width (at least four columns, so two
        // screenshots do not make two huge tiles), the shown one in a white frame, a hovered one in
        // a gray frame. A thumbnail on its way shows the flat placeholder.
        thumbCount = 0;
        if (n < 2) return y;
        int gap = 4;
        int cols = Math.max(4, n);
        int tw = (galleryW - (cols - 1) * gap) / cols;
        int th = tw * 9 / 16;
        int ty = y + 5;
        for (int i = 0; i < n; i++) {
            // Spread so the last column ends exactly at the gallery's right edge.
            int x = left + i * (galleryW - tw) / (cols - 1);
            boolean sel = i == gallery;
            boolean hover = mx >= x && mx < x + tw && my >= ty && my < ty + th;
            if (sel) Ui.hoverFrame(x, ty, tw, th);
            else if (hover) Ui.outline(x - 1, ty - 1, tw + 2, th + 2, 0xFF000000 | Ui.GREY);
            Gui.drawRect(x, ty, x + tw, ty + th, Cards.PLACEHOLDER);
            Tex.get().draw(Tex.get().image(shots.get(i).small(), true), x, ty, tw, th);
            int[] box = thumbBoxes[thumbCount++];
            box[0] = x;
            box[1] = ty;
            box[2] = tw;
            box[3] = th;
        }
        return ty + th + 1;
    }

    /**
     * "MORE LIKE THIS": one row of compact entries across {@code w} (three when there is room, else
     * two), each the full 16:9 picture with the name and the creator beside it on a dark strip,
     * a white frame on hover. Returns the y under the row.
     */
    private int drawRelated(int y, int mx, int my, int w, int x0) {
        relatedShown.clear();
        if (detail == null || detail.related.isEmpty()) return y;
        int per = w >= 330 ? 3 : 2;
        relatedW = (w - (per - 1) * RELATED_GAP) / per;
        int picH = RELATED_PIC * 9 / 16;
        relatedH = picH + 4;
        int n = Math.min(per, detail.related.size());
        fitRelated(n);
        Ui.sectionTitle(Ui.tr("packs.pack.more_like_this"), x0, y, Ui.WHITE);
        y += 11;
        for (int i = 0; i < n; i++) {
            ModCard c = detail.related.get(i);
            // Spread so the last entry ends exactly at the column's right edge.
            int x = per == 1 ? x0 : x0 + i * (w - relatedW) / (per - 1);
            boolean hover = mx >= x && mx < x + relatedW && my >= y && my < y + relatedH;
            if (hover) Ui.hoverFrame(x, y, relatedW, relatedH);
            Gui.drawRect(x, y, x + relatedW, y + relatedH, Ui.STRIP);
            Gui.drawRect(x + 2, y + 2, x + 2 + RELATED_PIC, y + 2 + picH, Cards.PLACEHOLDER);
            CardArt.draw(c, x + 2, y + 2, RELATED_PIC, picH);
            int tx = x + 2 + RELATED_PIC + 4;
            int ty = y + (relatedH - 18) / 2;
            Ui.text(relatedTitle[i], tx, ty, Ui.WHITE);
            Ui.text(relatedAuthor[i], tx, ty + 10, Ui.GREY);
            if (hover && relatedCut[i]) showTooltip(c.title, mx, my);
            relatedShown.add(c);
            relatedX[i] = x;
            relatedY[i] = y;
        }
        return y + relatedH;
    }

    /** The related entries' names and creators cut to their width (when the detail or width change). */
    private void fitRelated(int n) {
        if (relatedFor == detail && relatedFitW == relatedW) return;
        relatedFor = detail;
        relatedFitW = relatedW;
        int room = Math.max(8, relatedW - 2 - RELATED_PIC - 4 - 4);
        for (int i = 0; i < MAX_RELATED; i++) {
            ModCard c = i < detail.related.size() ? detail.related.get(i) : null;
            relatedTitle[i] = c == null ? "" : Ui.trim(c.title, room);
            relatedAuthor[i] = c == null ? "" : Ui.trim(c.authorName(), room);
            relatedCut[i] = c != null && Ui.width(c.title) > room;
        }
    }

    /** The title, author and stats, fitted to the column (when card, detail or width change). */
    private void computeInfo(ModCard c) {
        if (c == infoCard && detail == infoDetail && rightW == infoWidth) return;
        infoCard = c;
        infoDetail = detail;
        infoWidth = rightW;
        titleLines.clear();
        String title = c.title == null ? c.slug : c.title;
        int room = Math.max(8, rightW - ICON - 4);
        if (Math.ceil(Ui.width(title) * TITLE_SCALE) <= room) {
            titleScale = TITLE_SCALE;
            titleLines.add(title);
        } else {
            titleScale = 1f;
            List<String> wrapped = Ui.font().listFormattedStringToWidth(title, room);
            for (int i = 0; i < Math.min(2, wrapped.size()); i++) {
                String line = wrapped.get(i);
                if (i == 1 && wrapped.size() > 2) line = Ui.trim(line + " " + wrapped.get(2), room);
                titleLines.add(line);
            }
        }
        infoAuthor = Ui.trim(c.authorName(), room);
        // The stats, never a game version (Packs works on every version). Social proof only when
        // it says something: no "0 likes", no "0 downloads".
        statCount = 0;
        if (c.res > 0) addStat(STAT_RES, Ui.trOr("packs.pack.stat.resolution", Ui.tr("packs.filters.resolution")), c.res + "x", c.res + "x");
        if (c.downloads > 0) {
            String n = Ui.count(c.downloads);
            addStat(STAT_DOWNLOADS, Ui.trOr("packs.pack.stat.downloads", "Downloads"), n, Ui.tr("packs.pack.downloads", n));
        }
        if (c.likes > 0) {
            String n = Ui.count(c.likes);
            addStat(STAT_LIKES, Ui.trOr("packs.pack.stat.likes", "Likes"), n, c.likes == 1 ? Ui.tr("packs.pack.likes.one") : Ui.tr("packs.pack.likes", n));
        }
        if (detail != null && detail.size > 0) {
            String n = Ui.size(detail.size);
            addStat(STAT_SIZE, Ui.trOr("packs.pack.stat.size", "Size"), n, n);
        }
        // Equal columns, a quarter of the right column each (wider when a label needs it), packed
        // to the left. When they do not all fit, Likes go first, then Resolution (the pictures'
        // tags show it), so Downloads stay next to Size.
        int widest = 0;
        for (int i = 0; i < statCount; i++) widest = Math.max(widest, Math.max(Ui.width(statLabels[i]), Ui.width(statValues[i])));
        int colW = Math.max(rightW / MAX_STATS, widest + STAT_GAP);
        int fit = Math.max(1, (rightW + STAT_GAP) / colW);
        if (statCount > fit) dropStat(STAT_LIKES);
        if (statCount > fit) dropStat(STAT_RES);
        if (statCount > fit) dropStat(STAT_DOWNLOADS);
        statCount = Math.min(statCount, fit);
        for (int i = 0; i < statCount; i++) statX[i] = i * colW;
        infoLines.clear();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < statCount; i++) {
            if (i > 0) line.append(Ui.tr("packs.separator"));
            line.append(statWords[i]);
        }
        if (line.length() > 0) infoLines.add(line.toString());
    }

    private void addStat(int kind, String label, String value, String words) {
        if (statCount >= MAX_STATS) return;
        statKinds[statCount] = kind;
        statLabels[statCount] = label;
        statValues[statCount] = value;
        statWords[statCount] = words;
        statCount++;
    }

    /** Takes one stat out of the row, keeping the others in order. */
    private void dropStat(int kind) {
        for (int i = 0; i < statCount; i++) {
            if (statKinds[i] != kind) continue;
            for (int j = i; j < statCount - 1; j++) {
                statKinds[j] = statKinds[j + 1];
                statLabels[j] = statLabels[j + 1];
                statValues[j] = statValues[j + 1];
                statWords[j] = statWords[j + 1];
            }
            statCount--;
            return;
        }
    }

    private int drawInfo(int y, int mx, int my) {
        ModCard c = bestCard();
        int x = rightX;
        computeInfo(c);
        // The pack icon, the title (gold for Pack Enthusiasts packs) and the creator in gray.
        Tex.Image icon = Tex.get().image(c.icon, false);
        if (!Tex.get().draw(icon, x, y, ICON, ICON)) {
            if (c.icon == null || (icon != null && icon.failed())) Ui.image(Ui.UNKNOWN_PACK, x, y, ICON, ICON, 64, 64, 1f);
            else Gui.drawRect(x, y, x + ICON, y + ICON, Cards.PLACEHOLDER);
        }
        int tx = x + ICON + 4;
        int ty = y;
        int titleColor = c.enthusiast ? Ui.GOLD : Ui.WHITE;
        if (titleScale > 1f) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(tx, ty + 1, 0);
            GlStateManager.scale(titleScale, titleScale, 1f);
            Ui.text(titleLines.get(0), 0, 0, titleColor);
            GlStateManager.popMatrix();
            ty += 15;
        } else {
            for (int i = 0; i < titleLines.size(); i++) {
                Ui.text(titleLines.get(i), tx, ty, titleColor);
                ty += 10;
            }
            ty += 1;
        }
        Ui.text(infoAuthor, tx, ty, Ui.GREY);
        y = Math.max(y + ICON, ty + 9) + 8;
        // Stats without boxes: a small dark gray label over a white value.
        if (statCount > 0) {
            for (int i = 0; i < statCount; i++) {
                Ui.text(statLabels[i], x + statX[i], y, Ui.DARK_GREY);
                Ui.text(statValues[i], x + statX[i], y + 11, Ui.WHITE);
            }
            y += 28;
        }
        // Get and its status row.
        refreshGet();
        get.xPosition = x;
        get.yPosition = y;
        y += 24;
        boolean inlineAction = statusInline;
        for (int i = 0; i < statusDraw.size(); i++) {
            Ui.text(statusDraw.get(i), x, y + (inlineAction ? 6 : 0), statusColors.get(i));
            if (!inlineAction) y += 10;
        }
        if (statusAction.visible) {
            if (inlineAction) {
                statusAction.xPosition = x + rightW - statusAction.width;
                statusAction.yPosition = y;
                y += 24;
            } else {
                statusAction.xPosition = x;
                statusAction.yPosition = y + 2;
                y += 26;
            }
        } else if (!statusLines.isEmpty()) {
            y += 4;
        }
        // One row of equal secondary buttons, spread so the row ends where Get ends.
        int n = sideRow.length;
        for (int i = 0; i < n; i++) {
            SideButton b = sideRow[i];
            b.xPosition = x + (n == 1 ? 0 : i * (rightW - b.width) / (n - 1));
            b.yPosition = y;
        }
        y += 20;
        // Pack descriptions are hidden for now (restore: draw detail.description here, with More).
        if (detail == null && detailError != null) {
            y += 8;
            Ui.text(Ui.trim(Problems.list(detailError), rightW), x, y, Ui.RED);
            y += 10;
        }
        return y;
    }

    private boolean inlineFits() {
        return statusLines.isEmpty() || Ui.width(statusLines.get(0)) + statusAction.width + 8 <= rightW;
    }

    @Override
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
        scroll.draw(left + contentW + 6, listTop(), listBottom());
    }

    /** A thin top band: the title lives in the right column, not in a header. */
    @Override
    protected int listTop() {
        return 8;
    }

    @Override
    protected void drawAfter(int mouseX, int mouseY, float partialTicks) {
    }

    // ------------------------------------------------------------------ Get state

    private Library.Entry installedEntry(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.fmt == core.game().packFormat() && e.color == null) return e;
        }
        return null;
    }

    private String appliedFile(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color == null && LegacyApplier.get().isSelected(e.file)) return e.file;
        }
        return null;
    }

    /** The selected recolor of this pack, or null. */
    private Library.Entry appliedRecolor(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color != null && LegacyApplier.get().isSelected(e.file)) return e;
        }
        return null;
    }

    /** Recolor needs the server's colour list (and the feature on); the heart shows the like. */
    private void sideButtons(PacksCore core) {
        boolean on = core != null && core.likes().contains(card.slug);
        if (likeShown == null || likeShown != on) {
            likeShown = on;
            like.on = on;
            like.displayString = Ui.tr(on ? "packs.pack.liked" : "packs.pack.like");
            tooltip(like, on ? Ui.tr("packs.pack.unlike") : null);
        }
        recolor.enabled = core != null && core.config().features.recolor && !bestCard().exclusive && detail != null
                && detail.recolors != null && detail.recolors.site != null && !detail.recolors.site.isEmpty();
    }

    private boolean outdated(Library.Entry installed) {
        ModCard c = bestCard();
        return installed != null && c.updated > 0 && installed.updated > 0 && installed.updated < c.updated;
    }

    /** The Get button and the status lines from the flow, the install record and the game's stack. */
    private void refreshGet() {
        like.enabled = !likeBusy;
        PacksCore core = LegacyClient.coreOrNull();
        sideButtons(core);
        if (core == null) {
            if (sigReady || sigCard == null) {
                get.idle(Ui.tr("packs.pack.get"));
                get.enabled = false;
                sigReady = false;
                sigCard = card;
            }
            return;
        }
        GetFlow flow = GetFlow.peek(card.slug);
        if (!getChanged(core, flow)) return;
        boolean running = flow != null && flow.running();
        List<String> lines = new ArrayList<String>(3);
        List<Integer> colors = new ArrayList<Integer>(3);
        String action = null;
        Runnable run = null;
        if (running) {
            switch (flow.stage()) {
                case SIGNING_IN:
                    get.running(Ui.tr("packs.get.signing_in"), -1f);
                    break;
                case STARTING:
                    get.running(Ui.tr(flow.stageMillis() > 250 ? "packs.get.starting" : "packs.pack.get"), 0f);
                    break;
                case PREPARING:
                    Integer eta = flow.eta();
                    get.running(eta != null && eta > 0 ? Ui.tr("packs.get.preparing_eta", eta) : Ui.tr("packs.get.preparing"), -1f);
                    break;
                case DOWNLOADING:
                    get.running(Ui.tr("packs.get.downloading", Math.round(flow.progress() * 100)), flow.progress());
                    break;
                default:
                    get.running(Ui.tr("packs.get.applying"), 1f);
                    break;
            }
        } else {
            String applied = appliedFile(core);
            final Library.Entry recolorEntry = applied == null ? appliedRecolor(core) : null;
            Library.Entry installed = installedEntry(core);
            boolean undo = Snackbar.undoFor(card.slug);
            boolean outdated = outdated(installed);
            if (applied != null) {
                get.idle(Ui.tr(outdated ? "packs.get.update" : "packs.get.remove"));
                lines.add(Ui.tr("packs.get.applied"));
                colors.add(Ui.GREEN);
                if (outdated) {
                    final String file = applied;
                    action = Ui.tr("packs.get.remove");
                    run = new Runnable() {
                        @Override
                        public void run() {
                            removeApplied(file);
                        }
                    };
                }
            } else if (recolorEntry != null) {
                // A recolor is on, not the pack as it is: the button keeps the plain pack's own
                // action; the status row says which colour is on, with its own Remove.
                get.idle(Ui.tr(installed == null ? "packs.pack.get" : outdated ? "packs.get.update" : "packs.get.apply"));
                if (installed == null && bestCard().exclusive) get.enabled = false;
                lines.add(Ui.tr("packs.get.recolor_applied", GetFlow.colorName(recolorEntry.color)));
                colors.add(Ui.GREEN);
                if (!undo) {
                    action = Ui.tr("packs.get.remove");
                    run = new Runnable() {
                        @Override
                        public void run() {
                            final String title = Ui.tr("packs.recolor.titled", bestCard().title, GetFlow.colorName(recolorEntry.color));
                            LegacyApplier.get().remove(recolorEntry.file, title, new LegacyApplier.Done() {
                                @Override
                                public void onDone(boolean changed, long reloadMs) {
                                    Snackbar.show(card.slug, Ui.tr("packs.snackbar.removed", title), true);
                                }
                            });
                        }
                    };
                }
            } else if (undo) {
                get.idle(Ui.tr(installed != null ? "packs.get.apply" : "packs.pack.get"));
                lines.add(Ui.tr("packs.get.removed"));
                colors.add(Ui.GREY);
            } else if (installed != null) {
                get.idle(Ui.tr(outdated ? "packs.get.update" : "packs.get.apply"));
            } else {
                get.idle(Ui.tr("packs.pack.get"));
                if (bestCard().exclusive) {
                    get.enabled = false;
                    lines.add(Ui.tr("packs.get.exclusive"));
                    colors.add(Ui.GREY);
                }
            }
            if (undo) {
                action = Ui.tr("packs.snackbar.undo");
                run = new Runnable() {
                    @Override
                    public void run() {
                        Snackbar.undo();
                    }
                };
            }
            if (flow != null && flow.stage() == GetFlow.Stage.ERROR && applied == null) {
                if (problem == null || problemVersion != flow.version()) {
                    problem = Problems.of(flow.errorCode(), flow.apiError());
                    problemVersion = flow.version();
                }
                lines.clear();
                colors.clear();
                lines.add(problem.message);
                colors.add(problem.color);
                String resets = problem.resetsLine();
                if (resets != null) {
                    lines.add(resets);
                    colors.add(Ui.GREY);
                }
                for (String d : problem.details) {
                    lines.add(d);
                    colors.add(Ui.GREY);
                }
                action = problem.action;
                run = problem.run(this, flow);
                if (GetFlow.OFFLINE_ACCOUNT.equals(flow.errorCode())) get.enabled = false;
            } else {
                problem = null;
            }
        }
        String key = lines.toString() + "|" + action;
        if (!key.equals(statusKey)) {
            statusKey = key;
            statusLines.clear();
            statusLines.addAll(lines);
            statusColors.clear();
            statusColors.addAll(colors);
            statusAction.displayString = action == null ? "" : action;
            statusAction.width = action == null ? 80 : Math.max(60, Ui.width(action) + 16);
            statusAction.visible = action != null;
        }
        statusRun = run;
        statusInline = statusAction.visible && statusLines.size() == 1 && statusRun != null && inlineFits();
        statusDraw.clear();
        for (String line : statusLines) statusDraw.add(Ui.trim(line, rightW - (statusInline ? statusAction.width + 4 : 0)));
    }

    /** True when an input of the Get button or the status lines changed since they were built. */
    private boolean getChanged(PacksCore core, GetFlow flow) {
        boolean running = flow != null && flow.running();
        int stage = flow == null ? -1 : flow.stage().ordinal();
        int percent = running ? Math.round(flow.progress() * 100) : -1;
        Integer etaValue = running ? flow.eta() : null;
        int eta = etaValue == null ? -1 : etaValue;
        boolean startLabel = running && flow.stageMillis() > 250;
        int version = flow == null ? -1 : flow.version();
        int applier = LegacyApplier.get().generation();
        int library = core.library().version();
        AuthService.Phase phase = core.auth().state().phase;
        boolean undo = Snackbar.undoFor(card.slug);
        ModCard best = bestCard();
        // An error may carry "Resets in 6 h": rebuilt once a minute while it shows.
        long minute = flow != null && flow.stage() == GetFlow.Stage.ERROR ? System.currentTimeMillis() / 60000L : 0;
        if (sigReady && minute == sigMinute && flow == sigFlow && version == sigVersion && stage == sigStage && percent == sigPercent
                && eta == sigEta && startLabel == sigStartLabel && applier == sigApplier && library == sigLibrary
                && phase == sigPhase && undo == sigUndo && best == sigCard) {
            return false;
        }
        sigReady = true;
        sigFlow = flow;
        sigVersion = version;
        sigStage = stage;
        sigPercent = percent;
        sigEta = eta;
        sigStartLabel = startLabel;
        sigApplier = applier;
        sigLibrary = library;
        sigPhase = phase;
        sigUndo = undo;
        sigCard = best;
        sigMinute = minute;
        return true;
    }

    private void removeApplied(final String file) {
        LegacyApplier.get().remove(file, bestCard().title, new LegacyApplier.Done() {
            @Override
            public void onDone(boolean changed, long reloadMs) {
                Snackbar.show(card.slug, Ui.tr("packs.snackbar.removed", bestCard().title), true);
            }
        });
    }

    // ------------------------------------------------------------------ input

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        switch (b.id) {
            case ID_BACK:
                back();
                break;
            case ID_DONE:
                GuiScreen root = parent;
                while (root instanceof PacksGui && !(root instanceof PacksScreen)) root = ((PacksGui) root).parent;
                if (root instanceof PacksScreen) root = ((PacksScreen) root).parent;
                mc.displayGuiScreen(root);
                break;
            case ID_GET:
                onGet();
                break;
            case ID_STATUS:
                if (statusRun != null) statusRun.run();
                break;
            case ID_LIKE:
                toggleLike();
                break;
            case ID_SITE:
                Links.confirm(this, Ui.packPage(card.slug));
                break;
            case ID_RECOLOR:
                if (recolor.enabled) mc.displayGuiScreen(new RecolorScreen(this, bestCard(), detail));
                break;
            default:
                break;
        }
    }

    /** The Get press: Remove when applied (Update when the server has a newer file), else Get or Apply. */
    void onGet() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        String applied = appliedFile(core);
        if (applied != null && !outdated(installedEntry(core))) {
            removeApplied(applied);
            return;
        }
        GetFlow flow = GetFlow.of(bestCard());
        flow.reset();
        flow.start();
    }

    /**
     * The heart: core Likes changes at once and tells the server (a refusal puts it back with a
     * toast). Signed out it signs in first (the link screen when needed), then likes.
     */
    private void toggleLike() {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        if (likeBusy) {
            Log.info("Packs like: still signing in");
            return;
        }
        AuthService.State auth = core.auth().state();
        if (auth.phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken() && core.likes().signedIn()) {
            core.likes().toggle(card.slug, bestCard());
            return;
        }
        Log.info("Packs like: signing in first (" + auth.phase + ")");
        likeBusy = true;
        SignIn.ensure(new SignIn.Result() {
            @Override
            public void signedIn() {
                likeBusy = false;
                boolean now = core.likes().contains(card.slug) || core.likes().toggle(card.slug, bestCard());
                Log.info("Packs like: signed in, liked " + now);
            }

            @Override
            public void resumedAfterLink() {
            }

            @Override
            public void failed(AuthService.State state) {
                likeBusy = false;
                Log.info("Packs like: sign-in did not finish (" + (state == null ? "unknown" : state.phase) + ")");
            }
        });
    }

    private void step(int d) {
        int n = Math.min(shots.size(), MAX_THUMBS);
        if (n < 2) return;
        gallery = ((gallery + d) % n + n) % n;
    }

    @Override
    protected void listClicked(int mouseX, int mouseY, int button) {
        if (button != 0) return;
        if (scroll.press(mouseX, mouseY, left + contentW + 6, listTop(), listBottom())) return;
        if (mouseX >= mainImage[0] && mouseX < mainImage[0] + mainImage[2] && mouseY >= mainImage[1] && mouseY < mainImage[1] + mainImage[3]) {
            step(1);
            return;
        }
        for (int i = 0; i < thumbCount; i++) {
            int[] t = thumbBoxes[i];
            if (mouseX >= t[0] && mouseX < t[0] + t[2] && mouseY >= t[1] && mouseY < t[1] + t[3]) {
                Ui.click();
                gallery = i;
                return;
            }
        }
        for (int i = 0; i < relatedShown.size(); i++) {
            if (mouseX >= relatedX[i] && mouseX < relatedX[i] + relatedW && mouseY >= relatedY[i] && mouseY < relatedY[i] + relatedH) {
                Ui.click();
                mc.displayGuiScreen(new PackScreen(this, relatedShown.get(i)));
                return;
            }
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        scroll.drag(mouseY, listTop(), listBottom());
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        scroll.release();
    }

    @Override
    protected void mouseWheel(int direction, int mouseX, int mouseY) {
        scroll.wheel(direction);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_LEFT) {
            step(-1);
            return;
        }
        if (keyCode == Keyboard.KEY_RIGHT) {
            step(1);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void updateScreen() {
        // A 300 ms hover on Get asks the server to prepare again (the file may have been evicted).
        if (get != null && get.isMouseOver() && !get.isRunning()) {
            if (++getHoverTicks == 6) Prepare.ask(card.slug, null);
        } else {
            getHoverTicks = 0;
        }
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        if (detailLoad != null) detailLoad.cancel();
        detailLoad = null;
    }

    // ------------------------------------------------------------------ smoke

    /** The detail is known (smoke walk waits for it). */
    public boolean loaded() {
        return detail != null;
    }

    /** Smoke: the screenshots the gallery shows (after any dropped ones). */
    public List<Catalog.Screenshot> shotsForSmoke() {
        return new ArrayList<Catalog.Screenshot>(shots);
    }

    /** Smoke: when the detail arrived (ms since the epoch), 0 before. */
    public long detailAtForSmoke() {
        return detailAt;
    }

    /** Smoke: the number of strip thumbnails (at most six). */
    public int stripCountForSmoke() {
        return thumbCount;
    }

    public GetFlow flow() {
        return GetFlow.peek(card.slug);
    }

    /** The stats as one line (smoke checks: no "0 likes", no small download count). */
    public List<String> infoLines() {
        return new ArrayList<String>(infoLines);
    }

    /** The status lines under Get (smoke checks). */
    public List<String> statusLines() {
        return new ArrayList<String>(statusLines);
    }

    /** The status row's action label, or null (smoke checks). */
    public String statusAction() {
        return statusAction.visible ? statusAction.displayString : null;
    }

    /** The shown screenshot (smoke checks). */
    public int galleryIndex() {
        return gallery;
    }

    /** The thumbnail boxes as x, y, w, h (smoke clicks). */
    public List<int[]> thumbBoxes() {
        List<int[]> boxes = new ArrayList<int[]>(thumbCount);
        for (int i = 0; i < thumbCount; i++) boxes.add(thumbBoxes[i].clone());
        return boxes;
    }

    /** The large screenshot's box (smoke clicks). */
    public int[] mainImageBox() {
        return mainImage.clone();
    }

    /** The first related card's box as x, y, w, h, or null (smoke clicks). */
    public int[] relatedBox(int i) {
        if (i >= relatedShown.size()) return null;
        return new int[]{relatedX[i], relatedY[i], relatedW, relatedH};
    }

    public ModCard related(int i) {
        return i < relatedShown.size() ? relatedShown.get(i) : null;
    }

    public boolean liked() {
        PacksCore core = LegacyClient.coreOrNull();
        return core != null && core.likes().contains(card.slug);
    }

    /** The page's list-area buttons by name (smoke clicks). */
    public GuiButton buttonForSmoke(String which) {
        if ("get".equals(which)) return get;
        if ("status".equals(which)) return statusAction;
        if ("recolor".equals(which)) return recolor;
        if ("like".equals(which)) return like;
        if ("site".equals(which)) return site;
        return null;
    }

    /** The secondary row (smoke checks: three equal buttons in one row, aligned with Get). */
    public SideButton[] sideRowForSmoke() {
        return sideRow.clone();
    }

    /** Scrolls the page so y (in screen pixels) is inside the list (smoke clicks). */
    public void scrollIntoViewForSmoke(int y, int h) {
        int top = listTop();
        int bottom = listBottom();
        if (y >= top && y + h <= bottom) return;
        scroll.value += y + h / 2 - (top + bottom) / 2;
        scroll.clamp();
    }

    public Catalog.Detail detail() {
        return detail;
    }
}
