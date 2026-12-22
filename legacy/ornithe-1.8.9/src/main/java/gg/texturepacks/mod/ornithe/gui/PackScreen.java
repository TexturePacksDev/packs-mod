package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.get.GetFlow;
import gg.texturepacks.mod.ornithe.get.Prepare;
import gg.texturepacks.mod.ornithe.get.SignIn;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Pack detail page on Ornithe 1.8.9: gallery on the left; icon, title, author, a stats row (resolution, downloads,
 * likes, size), the green Get button, status and Recolor/Like/Website on the right. "More like this" rows go under
 * the shorter column. Pack descriptions are hidden for now (the Catalog data is kept). Back and Done sit in the footer.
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
    private static final int MAX_THUMBS = 6;
    private static final int ICON = 24;
    private static final int MAX_STATS = 4;
    private static final int MAX_RELATED = 4;
    private static final int RELATED_ROW = 28;
    private static final int RELATED_THUMB_W = 44;

    private ModCard card;
    private Catalog.Detail detail;
    private ApiException detailError;
    private Cancellable detailLoad;
    private final Scroll scroll = new Scroll();
    private int gallery;
    private final List<Catalog.Screenshot> shots = new ArrayList<Catalog.Screenshot>();
    private boolean active = true;
    private boolean likeBusy;
    private int getHoverTicks;
    private boolean prepared;

    private ProgressButton get;
    private ButtonWidget statusAction;
    private SideButton like;
    private SideButton recolor;
    private Boolean likeShown;
    private SideButton site;
    private SideButton[] sideRow = new SideButton[0];
    private Runnable statusRun;
    private final List<String> statusLines = new ArrayList<String>();
    private final List<Integer> statusColors = new ArrayList<Integer>();
    private String statusKey = "";
    private final List<String> statusDraw = new ArrayList<String>();
    private boolean statusInline;
    private Problems.Problem problem;
    private int problemVersion = -1;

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

    private ModCard infoCard;
    private Catalog.Detail infoDetail;
    private int infoWidth = -1;
    private String infoAuthor = "";
    private final List<String> titleLines = new ArrayList<String>();
    private boolean titleLarge;
    private final String[] statLabels = new String[MAX_STATS];
    private final String[] statValues = new String[MAX_STATS];
    private int statCount;
    private int statColW;
    private String relatedTitle = "";

    private int left;
    private int contentW;
    private boolean twoCol;
    private int galleryW;
    private int rightX;
    private int rightW;

    private final List<ModCard> relatedShown = new ArrayList<ModCard>();
    private final int[] relatedY = new int[MAX_RELATED];
    private final String[] relatedNames = new String[MAX_RELATED];
    private final String[] relatedAuthors = new String[MAX_RELATED];
    private Catalog.Detail relatedFor;
    private int relatedForW = -1;
    private int relatedX;
    private int relatedW;
    private final int[] mainImage = new int[4];
    private final int[][] thumbBoxes = new int[MAX_THUMBS][4];
    private int thumbCount;

    public PackScreen(Screen parent, ModCard card) {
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
    public void init() {
        active = true;
        Keyboard.enableRepeatEvents(true);
        buttons.clear();
        listButtons.clear();
        int fy = height - Ui.FOOTER_H + (Ui.FOOTER_H - 20) / 2 + 1;
        buttons.add(new ButtonWidget(ID_BACK, width / 2 - 154, fy, 150, 20, Ui.tr("gui.back")));
        buttons.add(new ButtonWidget(ID_DONE, width / 2 + 4, fy, 150, 20, Ui.tr("gui.done")));
        contentW = Math.min(width - 28, 760);
        left = (width - contentW) / 2;
        relatedTitle = Ui.upper(Ui.tr("packs.pack.more_like_this"));
        relatedFor = null;
        twoCol = contentW >= 380;
        galleryW = twoCol ? contentW * 56 / 100 : contentW;
        rightX = twoCol ? left + galleryW + GAP : left;
        rightW = twoCol ? contentW - galleryW - GAP : contentW;
        get = new ProgressButton(ID_GET, rightX, 0, rightW, 20, Ui.tr("packs.pack.get"));
        statusAction = new ButtonWidget(ID_STATUS, rightX, 0, 80, 20, "");
        statusAction.visible = false;
        int bw = (rightW - 2 * 4) / 3;
        recolor = new SideButton(ID_RECOLOR, SideButton.DROP, Ui.tr("packs.pack.recolor"));
        tooltip(recolor, Ui.tr("packs.pack.recolor.tooltip"));
        recolor.active = false;
        like = new SideButton(ID_LIKE, SideButton.HEART, Ui.tr("packs.pack.like"));
        likeShown = null;
        site = new SideButton(ID_SITE, SideButton.GLOBE, Ui.tr("packs.pack.website"));
        tooltip(site, Ui.tr("packs.pack.site.tooltip"));
        sideRow = new SideButton[]{recolor, like, site};
        for (SideButton sb : sideRow) sb.setWidth(bw);
        listButtons.add(get);
        listButtons.add(statusAction);
        listButtons.add(recolor);
        listButtons.add(like);
        listButtons.add(site);
        statusKey = "";
        sigReady = false;
        sigCard = null;
        infoWidth = -1;
        OrnitheClient.whenReady(new Runnable() {
            @Override
            public void run() {
                if (active && (minecraft == null || minecraft.screen == PackScreen.this)) load();
            }
        });
    }

    private void load() {
        final PacksCore core = OrnitheClient.coreOrNull();
        if (!active || core == null || detailLoad != null) return;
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
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && d.card != null && card.slug.equals(d.card.slug)) core.recents().remember(d.card);
        if (d.card != null) card = GetFlow.of(d.card).card == d.card ? d.card : card;
        shots.clear();
        shots.addAll(d.screenshots);
        if (gallery >= shots.size()) gallery = 0;
        for (int i = 0; i < Math.min(shots.size(), MAX_THUMBS); i++) Tex.get().image(shots.get(i).small(), true);
        if (!shots.isEmpty()) Tex.get().image(large(shots.get(gallery)), true);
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
                    Minecraft.getInstance().executeTask(new Runnable() {
                        @Override
                        public void run() {
                            core.likes().learn(slug, s.liked, c, expected);
                        }
                    });
                } catch (ApiException ignored) {
                }
                return null;
            }
        });
    }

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
        int end = Math.max(leftBottom, rightBottom);
        if (twoCol) {
            // "More like this" goes under the shorter column, so it starts as high as it can.
            boolean underInfo = rightBottom < leftBottom;
            int relEnd = underInfo ? drawRelated(rightBottom + 10, mx, my, rightW, rightX)
                    : drawRelated(leftBottom + 10, mx, my, galleryW, left);
            end = Math.max(end, relEnd);
        } else {
            end = drawRelated(end + 10, mx, my, contentW, left);
        }
        scroll.set(end - y0 + 10, bottom - top);
    }

    private void dropGone() {
        for (int i = shots.size() - 1; i >= 0; i--) {
            Catalog.Screenshot sh = shots.get(i);
            Tex.Image small = Tex.get().peek(sh.small());
            Tex.Image big = Tex.get().peek(large(sh));
            if ((small != null && small.gone()) || (big != null && big.gone())) {
                shots.remove(i);
                if (i < gallery) gallery--;
            }
        }
        if (gallery >= Math.min(shots.size(), MAX_THUMBS)) gallery = 0;
    }

    private int drawGallery(int y, int mx, int my) {
        int h = galleryW * 9 / 16;
        GuiElement.fill(left, y, left + galleryW, y + h, Ui.PLACEHOLDER);
        mainImage[0] = left;
        mainImage[1] = y;
        mainImage[2] = galleryW;
        mainImage[3] = h;
        dropGone();
        int n = Math.min(shots.size(), MAX_THUMBS);
        boolean drawn = false;
        if (n > 0) {
            Catalog.Screenshot s = shots.get(gallery);
            drawn = Tex.get().draw(Tex.get().image(large(s), true), left, y, galleryW, h);
            if (!drawn) drawn = Tex.get().draw(Tex.get().peek(s.small()), left, y, galleryW, h);
            if (n > 1) Tex.get().prefetch(large(shots.get((gallery + 1) % n)));
        }
        if (!drawn && (detail == null || n == 0)) Tex.get().draw(Tex.get().image(card.thumb, true), left, y, galleryW, h);
        y += h;
        thumbCount = 0;
        if (n < 2) return y;
        int gap = 4;
        int cols = Math.max(4, n);
        int tw = (galleryW - (cols - 1) * gap) / cols;
        int th = tw * 9 / 16;
        int ty = y + 5;
        for (int i = 0; i < n; i++) {
            int x = left + i * (galleryW - tw) / (cols - 1);
            boolean sel = i == gallery;
            boolean hover = mx >= x && mx < x + tw && my >= ty && my < ty + th;
            GuiElement.fill(x, ty, x + tw, ty + th, Ui.PLACEHOLDER);
            Tex.get().draw(Tex.get().image(shots.get(i).small(), true), x, ty, tw, th);
            if (!sel && !hover) GuiElement.fill(x, ty, x + tw, ty + th, 0x50000000);
            if (sel) Ui.hoverFrame(x, ty, tw, th);
            int[] box = thumbBoxes[thumbCount++];
            box[0] = x;
            box[1] = ty;
            box[2] = tw;
            box[3] = th;
        }
        return ty + th + 1;
    }

    /** The main gallery picture sized for the real pixels it covers: 1280 px when 960 would be stretched. */
    private String large(Catalog.Screenshot s) {
        if (s.w1280 != null && galleryW * CardArt.guiScale() > 960) return s.w1280;
        return s.best();
    }

    private int drawRelated(int y, int mx, int my, int w, int x0) {
        relatedShown.clear();
        if (detail == null || detail.related.isEmpty()) return y;
        int n = Math.min(MAX_RELATED, detail.related.size());
        relatedX = x0;
        relatedW = w;
        if (relatedFor != detail || relatedForW != w) {
            relatedFor = detail;
            relatedForW = w;
            int tw = Math.max(8, w - RELATED_THUMB_W - 12);
            for (int i = 0; i < n; i++) {
                ModCard c = detail.related.get(i);
                relatedNames[i] = Ui.trim(c.title == null ? c.slug : c.title, tw);
                relatedAuthors[i] = Ui.trim(c.authorName(), tw);
            }
        }
        Ui.sectionTitle(relatedTitle, x0, y, Ui.WHITE);
        y += 14;
        int th = RELATED_ROW - 6;
        for (int i = 0; i < n; i++) {
            ModCard c = detail.related.get(i);
            boolean hover = mx >= x0 && mx < x0 + w && my >= y && my < y + RELATED_ROW - 2;
            GuiElement.fill(x0 + 2, y + 2, x0 + 2 + RELATED_THUMB_W, y + 2 + th, Ui.PLACEHOLDER);
            Tex.get().draw(Tex.get().image(c.thumb, true), x0 + 2, y + 2, RELATED_THUMB_W, th);
            int tx = x0 + RELATED_THUMB_W + 8;
            Ui.text(relatedNames[i], tx, y + 4, c.enthusiast ? Ui.GOLD : Ui.WHITE);
            Ui.text(relatedAuthors[i], tx, y + 14, Ui.GREY);
            if (hover) Ui.hoverFrame(x0, y, w, RELATED_ROW - 2);
            relatedY[relatedShown.size()] = y;
            relatedShown.add(c);
            y += RELATED_ROW;
        }
        return y;
    }

    private void computeInfo(ModCard c) {
        if (c == infoCard && detail == infoDetail && rightW == infoWidth) return;
        infoCard = c;
        infoDetail = detail;
        infoWidth = rightW;
        titleLines.clear();
        String title = c.title == null ? c.slug : c.title;
        int titleW = rightW - ICON - 6;
        titleLarge = Ui.width(title) * 3 / 2 <= titleW;
        if (titleLarge) {
            titleLines.add(title);
        } else {
            List<String> wrapped = Ui.font().split(title, titleW);
            for (int i = 0; i < Math.min(2, wrapped.size()); i++) {
                String line = wrapped.get(i);
                if (i == 1 && wrapped.size() > 2) line = Ui.trim(line + " " + wrapped.get(2), titleW);
                titleLines.add(line);
            }
        }
        infoAuthor = Ui.trim(c.authorName(), titleW);
        statCount = 0;
        if (c.res > 0) stat(Ui.trOr("packs.pack.stat.resolution", Ui.tr("packs.filters.resolution")), c.res + "x");
        if (c.downloads > 0) stat(Ui.trOr("packs.pack.stat.downloads", "Downloads"), Ui.count(c.downloads));
        if (c.likes > 0) stat(Ui.trOr("packs.pack.stat.likes", "Likes"), Ui.count(c.likes));
        if (detail != null && detail.size > 0) stat(Ui.trOr("packs.pack.stat.size", "Size"), Ui.size(detail.size));
        // Fixed columns (a quarter of the right column), left-packed; wider only when a label would not fit.
        int need = 0;
        for (int i = 0; i < statCount; i++) need = Math.max(need, Math.max(Ui.width(statLabels[i]), Ui.width(statValues[i])) + 6);
        int colW = rightW / MAX_STATS;
        if (need > colW && statCount > 0) colW = Math.max(colW, Math.min(need, rightW / statCount));
        statColW = colW;
        for (int i = 0; i < statCount; i++) {
            statLabels[i] = Ui.trim(statLabels[i], colW - 4);
            statValues[i] = Ui.trim(statValues[i], colW - 4);
        }
    }

    private void stat(String label, String value) {
        if (statCount >= MAX_STATS) return;
        statLabels[statCount] = label;
        statValues[statCount] = value;
        statCount++;
    }

    private int drawInfo(int y, int mx, int my) {
        ModCard c = bestCard();
        int x = rightX;
        computeInfo(c);
        Tex.Image icon = Tex.get().image(c.icon, false);
        if (!Tex.get().draw(icon, x, y, ICON, ICON)) {
            if (c.icon == null || (icon != null && icon.failed())) Ui.image(Ui.UNKNOWN_PACK, x, y, ICON, ICON, 64, 64, 1f);
            else GuiElement.fill(x, y, x + ICON, y + ICON, Ui.PLACEHOLDER);
        }
        int tx = x + ICON + 6;
        int titleColor = c.enthusiast ? Ui.GOLD : Ui.WHITE;
        int ty = y;
        if (titleLarge) {
            Ui.textScaled(titleLines.get(0), tx, ty, 1.5f, titleColor);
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
        if (statCount > 0) {
            int colW = statColW;
            for (int i = 0; i < statCount; i++) {
                Ui.text(statLabels[i], x + i * colW, y, Ui.DARK_GREY);
                Ui.text(statValues[i], x + i * colW, y + 11, Ui.WHITE);
            }
            y += 24;
        }
        y += 6;
        refreshGet();
        get.x = x;
        get.y = y;
        y += 24;
        boolean inlineAction = statusInline;
        for (int i = 0; i < statusDraw.size(); i++) {
            Ui.text(statusDraw.get(i), x, y + (inlineAction ? 6 : 0), statusColors.get(i));
            if (!inlineAction) y += 10;
        }
        if (statusAction.visible) {
            if (inlineAction) {
                statusAction.x = x + rightW - statusAction.getWidth();
                statusAction.y = y;
                y += 24;
            } else {
                statusAction.x = x;
                statusAction.y = y + 2;
                y += 26;
            }
        } else if (!statusLines.isEmpty()) {
            y += 4;
        }
        int n = sideRow.length;
        for (int i = 0; i < n; i++) {
            SideButton b = sideRow[i];
            b.x = x + (n == 1 ? 0 : i * (rightW - b.getWidth()) / (n - 1));
            b.y = y;
        }
        y += 20;
        // Pack descriptions are hidden for now; the space goes to "More like this".
        if (detail == null && detailError != null) {
            y += 8;
            Ui.text(Ui.trim(Problems.list(detailError), rightW), x, y, Ui.RED);
            y += 10;
        }
        return y;
    }

    private boolean inlineFits() {
        return statusLines.isEmpty() || Ui.width(statusLines.get(0)) + statusAction.getWidth() + 8 <= rightW;
    }

    @Override
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
        scroll.draw(width - 10, listTop() + 4, listBottom() - 4);
    }

    @Override
    protected int listTop() {
        return 8;
    }

    private Library.Entry installedEntry(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.fmt == core.game().packFormat() && e.color == null) return e;
        }
        return null;
    }

    private String appliedFile(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color == null && OrnitheApplier.get().isSelected(e.file)) return e.file;
        }
        return null;
    }

    private Library.Entry appliedRecolor(PacksCore core) {
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.color != null && OrnitheApplier.get().isSelected(e.file)) return e;
        }
        return null;
    }

    private void sideButtons(PacksCore core) {
        boolean on = core != null && core.likes().contains(card.slug);
        if (likeShown == null || likeShown != on) {
            likeShown = on;
            like.on = on;
            like.message = Ui.tr(on ? "packs.pack.liked" : "packs.pack.like");
            tooltip(like, Ui.tr(on ? "packs.pack.unlike" : "packs.pack.like"));
        }
        recolor.active = core != null && core.config().features.recolor && !bestCard().exclusive && detail != null
                && detail.recolors != null && detail.recolors.site != null && !detail.recolors.site.isEmpty();
    }

    private boolean outdated(Library.Entry installed) {
        ModCard c = bestCard();
        return installed != null && c.updated > 0 && installed.updated > 0 && installed.updated < c.updated;
    }

    private void refreshGet() {
        like.active = !likeBusy;
        PacksCore core = OrnitheClient.coreOrNull();
        sideButtons(core);
        if (core == null) {
            if (sigReady || sigCard == null) {
                get.idle(Ui.tr("packs.pack.get"));
                get.active = false;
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
                get.idle(Ui.tr(installed == null ? "packs.pack.get" : outdated ? "packs.get.update" : "packs.get.apply"));
                if (installed == null && bestCard().exclusive) get.active = false;
                lines.add(Ui.tr("packs.get.recolor_applied", GetFlow.colorName(recolorEntry.color)));
                colors.add(Ui.GREEN);
                if (!undo) {
                    action = Ui.tr("packs.get.remove");
                    run = new Runnable() {
                        @Override
                        public void run() {
                            final String title = Ui.tr("packs.recolor.titled", bestCard().title, GetFlow.colorName(recolorEntry.color));
                            OrnitheApplier.get().remove(recolorEntry.file, title, new OrnitheApplier.Done() {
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
                    get.active = false;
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
                if (GetFlow.OFFLINE_ACCOUNT.equals(flow.errorCode())) get.active = false;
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
            statusAction.message = action == null ? "" : action;
            statusAction.setWidth(action == null ? 80 : Math.max(60, Ui.width(action) + 16));
            statusAction.visible = action != null;
        }
        statusRun = run;
        statusInline = statusAction.visible && statusLines.size() == 1 && statusRun != null && inlineFits();
        statusDraw.clear();
        for (String line : statusLines) statusDraw.add(Ui.trim(line, rightW - (statusInline ? statusAction.getWidth() + 4 : 0)));
    }

    private boolean getChanged(PacksCore core, GetFlow flow) {
        boolean running = flow != null && flow.running();
        int stage = flow == null ? -1 : flow.stage().ordinal();
        int percent = running ? Math.round(flow.progress() * 100) : -1;
        Integer etaValue = running ? flow.eta() : null;
        int eta = etaValue == null ? -1 : etaValue;
        boolean startLabel = running && flow.stageMillis() > 250;
        int version = flow == null ? -1 : flow.version();
        int applier = OrnitheApplier.get().generation();
        int library = core.library().version();
        AuthService.Phase phase = core.auth().state().phase;
        boolean undo = Snackbar.undoFor(card.slug);
        ModCard best = bestCard();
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
        OrnitheApplier.get().remove(file, bestCard().title, new OrnitheApplier.Done() {
            @Override
            public void onDone(boolean changed, long reloadMs) {
                Snackbar.show(card.slug, Ui.tr("packs.snackbar.removed", bestCard().title), true);
            }
        });
    }

    @Override
    protected void buttonClicked(ButtonWidget b) {
        switch (b.id) {
            case ID_BACK:
                back();
                break;
            case ID_DONE:
                Screen root = parent;
                while (root instanceof PacksGui && !(root instanceof PacksScreen)) root = ((PacksGui) root).parent;
                if (root instanceof PacksScreen) root = ((PacksScreen) root).parent;
                minecraft.openScreen(root);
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
                if (recolor.active) minecraft.openScreen(new RecolorScreen(this, bestCard(), detail));
                break;
            default:
                break;
        }
    }

    void onGet() {
        PacksCore core = OrnitheClient.coreOrNull();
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

    private void toggleLike() {
        final PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return;
        if (likeBusy) return;
        AuthService.State auth = core.auth().state();
        if (auth.phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken() && core.likes().signedIn()) {
            core.likes().toggle(card.slug, bestCard());
            return;
        }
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
        if (scroll.press(mouseX, mouseY, width - 10, listTop() + 4, listBottom() - 4)) return;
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
            if (mouseX >= relatedX && mouseX < relatedX + relatedW && mouseY >= relatedY[i] && mouseY < relatedY[i] + RELATED_ROW - 2) {
                Ui.click();
                minecraft.openScreen(new PackScreen(this, relatedShown.get(i)));
                return;
            }
        }
    }

    @Override
    protected void mouseDragged(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseDragged(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        scroll.drag(mouseY, listTop() + 4, listBottom() - 4);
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
    protected void keyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_LEFT) {
            step(-1);
            return;
        }
        if (keyCode == Keyboard.KEY_RIGHT) {
            step(1);
            return;
        }
        super.keyPressed(typedChar, keyCode);
    }

    @Override
    public void tick() {
        if (get != null && get.isHovered() && !get.isRunning()) {
            if (++getHoverTicks == 6) Prepare.ask(card.slug, null);
        } else {
            getHoverTicks = 0;
        }
    }

    public boolean loaded() {
        return detail != null;
    }

    public void triggerGet() {
        onGet();
    }

    @Override
    public void removed() {
        active = false;
        super.removed();
        if (detailLoad != null) detailLoad.cancel();
        detailLoad = null;
    }
}
