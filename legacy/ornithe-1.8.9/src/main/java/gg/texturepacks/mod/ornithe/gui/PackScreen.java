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
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Pack detail page on Ornithe 1.8.9 (gallery, related packs, Get/Update/Remove, Recolor/Like/Website, description). */
public final class PackScreen extends PacksGui {
    private static final int ID_BACK = 1;
    private static final int ID_DONE = 2;
    private static final int ID_GET = 10;
    private static final int ID_STATUS = 11;
    private static final int ID_LIKE = 12;
    private static final int ID_SITE = 13;
    private static final int ID_MORE = 14;
    private static final int ID_RECOLOR = 16;
    private static final int GAP = 12;
    private static final int MAX_THUMBS = 6;
    private static final int DESCRIPTION_LINES = 4;
    static final int MIN_DOWNLOADS_SHOWN = 100;

    private ModCard card;
    private Catalog.Detail detail;
    private ApiException detailError;
    private Cancellable detailLoad;
    private final Scroll scroll = new Scroll();
    private int gallery;
    private final List<Catalog.Screenshot> shots = new ArrayList<Catalog.Screenshot>();
    private boolean likeBusy;
    private int getHoverTicks;
    private boolean prepared;

    private ProgressButton get;
    private ButtonWidget statusAction;
    private SideButton like;
    private SideButton recolor;
    private Boolean likeShown;
    private SideButton site;
    private ButtonWidget more;
    private boolean expanded;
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
    private final List<String> infoLines = new ArrayList<String>();
    private final List<String> titleLines = new ArrayList<String>();
    private int titleScale = 1;

    private int left;
    private int contentW;
    private boolean twoCol;
    private int galleryW;
    private int rightX;
    private int rightW;

    private final List<ModCard> relatedShown = new ArrayList<ModCard>();
    private final List<int[]> relatedBoxes = new ArrayList<int[]>();
    private int relatedW;
    private final int[] mainImage = new int[4];
    private final List<int[]> thumbBoxes = new ArrayList<int[]>();
    private final List<String> description = new ArrayList<String>();
    private String descriptionSource;
    private int descriptionWidth;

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
        Keyboard.enableRepeatEvents(true);
        buttons.clear();
        listButtons.clear();
        buttons.add(new ButtonWidget(ID_BACK, width / 2 - 154, height - 26, 150, 20, Ui.tr("gui.back")));
        buttons.add(new ButtonWidget(ID_DONE, width / 2 + 4, height - 26, 150, 20, Ui.tr("gui.done")));
        contentW = Math.min(width - 28, 760);
        left = (width - contentW) / 2 - 3;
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
        int need = Math.max(SideButton.need(Ui.tr("packs.pack.liked")), SideButton.need(Ui.tr("packs.pack.like")));
        for (SideButton sb : sideRow) need = Math.max(need, SideButton.need(sb.message));
        for (SideButton sb : sideRow) {
            sb.setWidth(bw);
            sb.labels = need <= bw;
        }
        more = new ButtonWidget(ID_MORE, rightX, 0, 50, 20, Ui.tr("packs.pack.more"));
        more.visible = false;
        listButtons.add(get);
        listButtons.add(statusAction);
        listButtons.add(recolor);
        listButtons.add(like);
        listButtons.add(site);
        listButtons.add(more);
        statusKey = "";
        sigReady = false;
        sigCard = null;
        infoWidth = -1;
        OrnitheClient.whenReady(new Runnable() {
            @Override
            public void run() {
                load();
            }
        });
    }

    private void load() {
        final PacksCore core = OrnitheClient.coreOrNull();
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
        core.recents().push(card);
        if (!prepared) {
            prepared = true;
            Prepare.ask(card.slug, null);
        }
        loadLiked(core);
    }

    private void acceptDetail(Catalog.Detail d) {
        detail = d;
        detailError = null;
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && d.card != null && card.slug.equals(d.card.slug)) core.recents().remember(d.card);
        if (d.card != null) card = GetFlow.of(d.card).card == d.card ? d.card : card;
        shots.clear();
        shots.addAll(d.screenshots);
        if (gallery >= shots.size()) gallery = 0;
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
    protected float listScroll() {
        return scroll.value;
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
            int relEnd = drawRelated(leftBottom + 10, mx, my, galleryW, left);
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
        GuiElement.fill(left - 1, y - 1, left + galleryW + 1, y + h + 1, Cards.FRAME);
        GuiElement.fill(left, y, left + galleryW, y + h, Cards.PLACEHOLDER);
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
            if (!drawn) drawn = Tex.get().draw(Tex.get().peek(s.small()), left, y, galleryW, h);
            if (n > 1) Tex.get().prefetch(shots.get((gallery + 1) % n).best());
        }
        if (!drawn && (detail == null || n == 0)) Tex.get().draw(Tex.get().image(card.thumb, true), left, y, galleryW, h);
        y += h;
        thumbBoxes.clear();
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
            GuiElement.fill(x - 1, ty - 1, x + tw + 1, ty + th + 1, sel ? 0xFFFFFFFF : hover ? 0xFFA0A0A0 : Cards.FRAME);
            GuiElement.fill(x, ty, x + tw, ty + th, Cards.PLACEHOLDER);
            Tex.get().draw(Tex.get().image(shots.get(i).small(), true), x, ty, tw, th);
            if (!sel && !hover) GuiElement.fill(x, ty, x + tw, ty + th, 0x50000000);
            thumbBoxes.add(new int[]{x, ty, tw, th});
        }
        return ty + th + 1;
    }

    private int drawRelated(int y, int mx, int my, int w, int x0) {
        relatedShown.clear();
        relatedBoxes.clear();
        if (detail == null || detail.related.isEmpty()) return y;
        int per = w >= 330 ? 3 : 2;
        relatedW = (w - (per - 1) * 8) / per;
        Ui.text(Ui.tr("packs.pack.related"), x0, y, Ui.GREY);
        y += 12;
        int n = Math.min(per, detail.related.size());
        for (int i = 0; i < n; i++) {
            ModCard c = detail.related.get(i);
            int x = x0 + i * (relatedW + 8);
            boolean hover = mx >= x && mx < x + relatedW && my >= y && my < y + Cards.height(relatedW);
            Cards.draw(c, x, y, relatedW, hover);
            if (hover && Cards.titleCut(c, relatedW)) showTooltip(c.title, mx, my);
            relatedShown.add(c);
            relatedBoxes.add(new int[]{x, y});
        }
        return y + Cards.height(relatedW);
    }

    private void computeInfo(ModCard c) {
        if (c == infoCard && detail == infoDetail && rightW == infoWidth) return;
        infoCard = c;
        infoDetail = detail;
        infoWidth = rightW;
        titleLines.clear();
        String title = c.title == null ? c.slug : c.title;
        if (Ui.width(title) * 2 <= rightW) {
            titleScale = 2;
            titleLines.add(title);
        } else {
            titleScale = 1;
            List<String> wrapped = Ui.font().split(title, rightW);
            for (int i = 0; i < Math.min(2, wrapped.size()); i++) {
                String line = wrapped.get(i);
                if (i == 1 && wrapped.size() > 2) line = Ui.trim(line + " " + wrapped.get(2), rightW);
                titleLines.add(line);
            }
        }
        infoAuthor = Ui.trim(c.authorName(), rightW - 16);
        infoLines.clear();
        String sep = Ui.tr("packs.separator");
        List<String> parts = new ArrayList<String>(6);
        if (c.res > 0) parts.add(c.res + "x");
        String works = worksOn(c);
        if (c.ver != null && !c.ver.isEmpty()) parts.add(Ui.tr("packs.pack.made_for", c.ver));
        if (works != null) parts.add(works);
        int keep = parts.size();
        if (c.downloads >= MIN_DOWNLOADS_SHOWN) parts.add(Ui.tr("packs.pack.downloads", Ui.count(c.downloads)));
        if (detail != null && detail.size > 0) parts.add(Ui.size(detail.size));
        if (c.likes > 0) parts.add(c.likes == 1 ? Ui.tr("packs.pack.likes.one") : Ui.tr("packs.pack.likes", Ui.count(c.likes)));
        String line = join(parts, sep);
        while (parts.size() > keep && Ui.width(line) > rightW) {
            parts.remove(parts.size() - 1);
            line = join(parts, sep);
        }
        if (works != null && Ui.width(line) > rightW && c.ver != null && !c.ver.isEmpty()) {
            parts.remove(Ui.tr("packs.pack.made_for", c.ver));
            line = join(parts, sep);
        }
        if (works != null && Ui.width(line) > rightW && "convert".equals(detail.install.mode)) {
            parts.set(parts.indexOf(works), Ui.tr("packs.pack.converted_short", "1.8.9"));
            line = join(parts, sep);
        }
        if (Ui.width(line) > rightW) line = Ui.trim(line, rightW);
        if (!line.isEmpty()) infoLines.add(line);
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    private int drawInfo(int y, int mx, int my) {
        ModCard c = bestCard();
        int x = rightX;
        computeInfo(c);
        int titleColor = c.enthusiast ? Ui.GOLD : Ui.WHITE;
        if (titleScale == 2) {
            GlStateManager.pushMatrix();
            GlStateManager.translatef(x, y, 0);
            GlStateManager.scalef(2f, 2f, 1f);
            Ui.text(titleLines.get(0), 0, 0, titleColor);
            GlStateManager.popMatrix();
            y += 22;
        } else {
            for (String t : titleLines) {
                Ui.text(t, x, y, titleColor);
                y += 10;
            }
            y += 3;
        }
        String head = detail != null && !detail.authors.isEmpty() ? detail.authors.get(0).head : null;
        Tex.Image face = Tex.get().image(head, false);
        if (!Tex.get().draw(face, x, y, 12, 12)) GuiElement.fill(x, y, x + 12, y + 12, Cards.PLACEHOLDER);
        Ui.text(infoAuthor, x + 16, y + 2, Ui.WHITE);
        y += 16;
        for (int i = 0; i < infoLines.size(); i++) {
            Ui.text(infoLines.get(i), x, y, Ui.GREY);
            y += 10;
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
        y += 28;
        more.visible = false;
        String text = detail == null ? null : detail.description;
        if (detail != null) {
            if (text == null || text.trim().isEmpty()) {
                Ui.text(Ui.tr("packs.pack.no_description"), x, y, Ui.DARK_GREY);
                y += 10;
            } else {
                if (!text.equals(descriptionSource) || descriptionWidth != rightW) {
                    descriptionSource = text;
                    descriptionWidth = rightW;
                    description.clear();
                    for (String para : text.split("\n")) {
                        if (para.trim().isEmpty()) {
                            if (!description.isEmpty() && !description.get(description.size() - 1).isEmpty()) description.add("");
                            continue;
                        }
                        description.addAll(Ui.font().split(strip(para), rightW));
                    }
                    while (!description.isEmpty() && description.get(description.size() - 1).isEmpty()) {
                        description.remove(description.size() - 1);
                    }
                }
                boolean cut = description.size() > DESCRIPTION_LINES + 1;
                int shown = cut && !expanded ? DESCRIPTION_LINES : description.size();
                for (int i = 0; i < shown; i++) {
                    Ui.text(description.get(i), x, y, Ui.WHITE);
                    y += 10;
                }
                if (cut) {
                    more.message = Ui.tr(expanded ? "packs.pack.less" : "packs.pack.more");
                    more.setWidth(Math.max(50, Ui.width(more.message) + 16));
                    more.x = x;
                    more.y = y + 4;
                    more.visible = true;
                    y += 28;
                }
            }
        } else if (detailError != null) {
            Ui.text(Ui.trim(Problems.list(detailError), rightW), x, y, Ui.RED);
            y += 10;
        }
        return y;
    }

    private boolean inlineFits() {
        return statusLines.isEmpty() || Ui.width(statusLines.get(0)) + statusAction.getWidth() + 8 <= rightW;
    }

    private static String strip(String s) {
        return s.replace('\u00a7', ' ');
    }

    private String worksOn(ModCard c) {
        if (detail == null || detail.install == null) return null;
        String mode = detail.install.mode;
        if ("convert".equals(mode)) return Ui.tr("packs.pack.works_on.converted", "1.8.9");
        if ("creator-build".equals(mode)) return Ui.tr("packs.pack.works_on.creator", "1.8.9");
        if ("1.8.9".equals(c.ver)) return null;
        return Ui.tr("packs.pack.works_on", "1.8.9");
    }

    @Override
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
        scroll.draw(left + contentW + 6, listTop(), listBottom());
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
            case ID_MORE:
                expanded = !expanded;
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
        if (scroll.press(mouseX, mouseY, left + contentW + 6, listTop(), listBottom())) return;
        if (mouseX >= mainImage[0] && mouseX < mainImage[0] + mainImage[2] && mouseY >= mainImage[1] && mouseY < mainImage[1] + mainImage[3]) {
            step(1);
            return;
        }
        for (int i = 0; i < thumbBoxes.size(); i++) {
            int[] t = thumbBoxes.get(i);
            if (mouseX >= t[0] && mouseX < t[0] + t[2] && mouseY >= t[1] && mouseY < t[1] + t[3]) {
                Ui.click();
                gallery = i;
                return;
            }
        }
        for (int i = 0; i < relatedBoxes.size(); i++) {
            int[] r = relatedBoxes.get(i);
            if (mouseX >= r[0] && mouseX < r[0] + relatedW && mouseY >= r[1] && mouseY < r[1] + Cards.height(relatedW)) {
                Ui.click();
                minecraft.openScreen(new PackScreen(this, relatedShown.get(i)));
                return;
            }
        }
    }

    @Override
    protected void mouseDragged(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseDragged(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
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
        super.removed();
        if (detailLoad != null) detailLoad.cancel();
        detailLoad = null;
    }
}
