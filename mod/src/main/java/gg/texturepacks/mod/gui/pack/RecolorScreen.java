package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.ui.RecolorPalette;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.Prepare;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Narration;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The recolor popup over a pack page, in the Packs modal panel (between the Packs header and
 * footer when the page is over the Packs screen): the "Recolor" title and the pack's name, square
 * colour swatches, a vanilla text field for a hex colour with the chosen colour beside it, the
 * eight item preview in vanilla slots, a quiet status line and the green Get recolored button.
 */
public final class RecolorScreen extends PacksPopupScreen {
    private static final int SWATCH_GAP = 6;
    private static final int MODAL_MAX_W = 336;
    private static final int PAD = 12;
    /** The title (1.5x, 10 px from the panel's top) and the pack's name under it, from the inner top edge. */
    private static final int HEADER_H = 23;
    /** The title's distance from the panel's top and left edges. */
    private static final int TITLE_INSET = 10;
    private static final int FIELD_H = 20;
    private static final int BUTTON_H = 20;
    private static final int SECTION_GAP = 10;
    private static final int HEX_DEBOUNCE_MS = 250;
    private static final int PREPARE_AFTER_MS = 300;

    private final PackScreen parent;
    private final ModCard card;
    private final Catalog.Detail detail;
    private final List<Swatch> swatches = new ArrayList<Swatch>();
    private EditBox hex;
    private RecolorStrip strip;
    private ProgressButton get;
    private TextLine status;
    private CloseButton closeBtn;

    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;
    private int contentW;
    private int hexRowY;
    private int previewLabelY;
    private boolean hexInvalid;
    /** Texts drawn every frame, made in layout (or when the colour changes), never per frame. */
    private String subtitle = "";
    private String previewTitle = "";
    private String colorLabel = "";
    private int colorLabelW;
    private String colorLabelFor;
    private boolean colorLabelLoading;

    private String color;
    private String typedHex;
    private long typedAt;
    private Component statusText = Component.empty();
    private int statusColor = Colors.SECONDARY;
    private int flowVersion = -2;
    private int buttonVersion = -2;
    private GetFlow started;
    private int startedVersion;
    private long colorShownAt;
    private int getHoverTicks;
    private int textVersion = -3;
    private Object textMe;
    private boolean textOffline;

    public RecolorScreen(PackScreen parent, ModCard card, Catalog.Detail detail) {
        super(Component.translatable("packs.recolor.title"));
        this.parent = parent;
        this.card = card;
        this.detail = detail;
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
            Theme.modalSurface(g, modalX, modalY, modalW, modalH, 7);
        }
    }

    @Override
    protected int[] modalBounds() {
        return modalW > 0 && modalH > 0 ? new int[]{modalX, modalY, modalW, modalH} : null;
    }

    @Override
    protected void init() {
        initParent();
        swatches.clear();
        for (String name : detail.recolors.site) {
            Integer rgb = siteColor(name);
            if (rgb == null) continue;
            swatches.add(new Swatch(name, rgb, Component.translatable("packs.color." + name), this::pick));
        }

        hex = new EditBox(font, 0, 0, 200, FIELD_H, Component.translatable("packs.recolor.hex"));
        hex.setBordered(true);
        hex.setMaxLength(7);
        hex.setTextColor(Theme.TEXT_PRIMARY);
        hex.setHint(Component.translatable("packs.recolor.hex").withStyle(ChatFormatting.GRAY));
        if (color != null && color.matches("[0-9a-f]{6}")) hex.setValue("#" + color);
        hex.setResponder(this::onHexTyped);

        strip = new RecolorStrip(detail.items);
        status = new TextLine(200);

        get = new ProgressButton(Component.translatable("packs.recolor.get"), this::onGet);
        get.setHeight(BUTTON_H);
        get.setIdleStyle(Theme.Style.PRIMARY_GREEN);
        closeBtn = new CloseButton(CommonComponents.GUI_CANCEL, this::onClose);

        for (Swatch s : swatches) addRenderableWidget(s);
        addRenderableWidget(hex);
        addRenderableWidget(strip);
        addRenderableWidget(status);
        addRenderableWidget(get);
        addRenderableWidget(closeBtn);

        selectSwatch();
        updatePreview();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().restoreOrRenew();
        refresh();
        repositionElements();
    }

    static Integer siteColor(String name) {
        return RecolorPalette.siteRgb(name);
    }

    private Integer activeRgb() {
        if (color == null) return null;
        Integer site = RecolorPalette.siteRgb(color);
        if (site != null) return site;
        if (color.matches("[0-9a-f]{6}")) {
            try {
                return Integer.parseInt(color, 16);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void pick(Swatch swatch) {
        color = swatch.name;
        colorChosen();
        typedHex = null;
        if (hex != null && !hex.getValue().isEmpty()) {
            hex.setResponder(s -> {
            });
            hex.setValue("");
            hex.setResponder(this::onHexTyped);
        }
        selectSwatch();
        updatePreview();
        refresh();
    }

    private void onHexTyped(String text) {
        String trimmed = text == null ? "" : text.trim();
        String parsed = RecolorPalette.parseHex(trimmed);
        hexInvalid = !trimmed.isEmpty() && !"#".equals(trimmed) && parsed == null;
        // A hex code that cannot be one reads red, as the old well's red outline said.
        if (hex != null) hex.setTextColor(hexInvalid ? Theme.RED : Theme.TEXT_PRIMARY);
        if (parsed != null) {
            typedHex = parsed;
            typedAt = System.currentTimeMillis();
        } else {
            typedHex = null;
        }
    }

    private void selectSwatch() {
        for (Swatch s : swatches) s.selected = s.name.equals(color);
    }

    private void updatePreview() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || color == null || strip == null) return;
        strip.show(core.api().recolorPreviewUrl(card.slug, color, 32));
    }

    @Override
    public void tick() {
        if (typedHex != null && System.currentTimeMillis() - typedAt >= HEX_DEBOUNCE_MS && !typedHex.equals(color)) {
            color = typedHex;
            colorChosen();
            selectSwatch();
            updatePreview();
        }
        boolean hover = get != null && get.isHovered() && get.active;
        getHoverTicks = hover ? getHoverTicks + 1 : 0;
        if (color != null && colorShownAt != 0 && System.currentTimeMillis() - colorShownAt >= PREPARE_AFTER_MS) {
            colorShownAt = 0;
            Prepare.ask(card.slug, color);
        } else if (color != null && getHoverTicks == PREPARE_AFTER_MS / 50) {
            Prepare.ask(card.slug, color);
        }
        refresh();
    }

    private void colorChosen() {
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        flowVersion = flow == null ? -1 : flow.version();
        buttonVersion = -2;
        colorShownAt = System.currentTimeMillis();
    }

    private void refresh() {
        if (get == null) return;
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        int v = flow == null ? -1 : flow.version();
        if (flow != null && flow.running()) {
            switch (flow.stage()) {
                case SIGNING_IN:
                    get.running(Component.translatable("packs.get.signing_in"), -1f);
                    break;
                case PREPARING:
                    Integer eta = flow.eta();
                    get.running(eta != null && eta > 0 ? Component.translatable("packs.get.preparing_eta", eta)
                            : Component.translatable("packs.get.preparing"), -1f);
                    break;
                case DOWNLOADING:
                    get.running(Component.translatable("packs.get.downloading", Math.round(flow.progress() * 100)), flow.progress());
                    break;
                case APPLYING:
                    get.running(Component.translatable("packs.get.applying"), 1f);
                    break;
                default: {
                    long ms = flow.stageMillis();
                    if (ms > 900) get.running(Component.translatable("packs.get.preparing"), -1f);
                    else get.running(Component.translatable(ms > 250 ? "packs.get.starting" : "packs.recolor.get"), 0f);
                    break;
                }
            }
        } else if (v != buttonVersion || flow == null) {
            get.idle(Component.translatable("packs.recolor.get"));
            get.active = color != null && !offline();
        }
        buttonVersion = flow != null && flow.running() ? -2 : v;
        if (v != flowVersion) {
            flowVersion = v;
            if (flow != null && flow == started && v > startedVersion && flow.stage() == GetFlow.Stage.DONE) {
                PacksCore c = PacksClient.coreOrNull();
                if (c != null) c.auth().refreshMe();
                onClose();
                return;
            }
        }
        PacksCore core = PacksClient.coreOrNull();
        Object me = core == null ? null : core.auth().state().me;
        boolean off = offline();
        if (v == textVersion && me == textMe && off == textOffline) return;
        textVersion = v;
        textMe = me;
        textOffline = off;
        Component text;
        int textColor = Theme.TEXT_SECONDARY;
        if (flow != null && flow.stage() == GetFlow.Stage.ERROR) {
            PackScreen.Problem p = PackScreen.Problem.of(flow.errorCode(), flow.apiError(), card);
            text = p.message;
            textColor = p.color;
        } else if (offline()) {
            text = Component.translatable("packs.get.offline_account");
        } else {
            text = Component.empty();
        }
        if (!text.getString().equals(statusText.getString()) || textColor != statusColor) {
            statusText = text;
            statusColor = textColor;
            status.set(text, textColor);
            if (textColor == Colors.ERROR) Narration.say(text);
        }
    }

    private static boolean offline() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.auth().state().phase == AuthService.Phase.OFFLINE_ACCOUNT;
    }

    private void onGet() {
        if (color == null) return;
        GetFlow flow = GetFlow.of(card, color);
        flow.reset();
        started = flow;
        startedVersion = flow.version();
        flow.start();
        flowVersion = -2;
        refresh();
    }

    @Override
    protected void repositionElements() {
        resizeParent();
        if (hex == null) return;
        boolean overPacks = parent.overPacksScreen();
        int top = PackScreen.modalTop(overPacks);
        int band = PackScreen.modalBottom(overPacks, height) - top;
        modalW = Math.min(Math.min(MODAL_MAX_W, PackScreen.modalMaxW(width)), Math.max(224, width - 24));
        contentW = modalW - 2 * PAD;
        int cols = Math.max(5, (contentW + SWATCH_GAP) / (Swatch.SIZE + SWATCH_GAP));
        int rows = Math.max(1, (swatches.size() + cols - 1) / cols);
        int swatchBlockH = rows * Swatch.SIZE + (rows - 1) * SWATCH_GAP;
        int slotH = contentW >= ItemSlots.DOUBLE_W ? ItemSlots.SLOT * 2 : ItemSlots.SLOT;
        modalH = PAD + HEADER_H + SECTION_GAP + swatchBlockH + SECTION_GAP + FIELD_H + SECTION_GAP
                + 12 + slotH + 8 + 12 + 6 + BUTTON_H + PAD;
        modalX = (width - modalW) / 2;
        modalY = top + Math.max(0, (band - modalH) / 2);

        int x0 = modalX + PAD;
        int y = modalY + PAD;
        closeBtn.setPosition(modalX + modalW - CloseButton.SIZE - 5, modalY + 5);
        subtitle = Ui.trim(font, card.title, Math.max(40, modalW - TITLE_INSET - PAD - CloseButton.SIZE - 4));
        previewTitle = Component.translatable("packs.recolor.preview").getString().toUpperCase(Locale.ROOT);
        y += HEADER_H + SECTION_GAP;

        int gridW = Math.min(swatches.size(), cols) * Swatch.SIZE + Math.max(0, Math.min(swatches.size(), cols) - 1) * SWATCH_GAP;
        int sx0 = x0 + Math.max(0, (contentW - gridW) / 2);
        for (int i = 0; i < swatches.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            swatches.get(i).setPosition(sx0 + col * (Swatch.SIZE + SWATCH_GAP), y + row * (Swatch.SIZE + SWATCH_GAP));
        }
        y += swatchBlockH + SECTION_GAP;

        // The chosen colour as a square, then the vanilla text field for a hex code.
        hexRowY = y;
        hex.setX(x0 + FIELD_H + 6);
        hex.setY(y);
        hex.setWidth(contentW - FIELD_H - 6);
        y += FIELD_H + SECTION_GAP;

        previewLabelY = y;
        y += 12;
        strip.layout(x0, y, contentW);
        y += strip.getHeight() + 8;

        status.setPosition(x0, y);
        status.setWidth(contentW);
        y += 12 + 6;

        get.setPosition(x0, y);
        get.setWidth(contentW);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (hex == null) return;
        int x0 = modalX + PAD;

        // "Recolor" as the popup title, the pack's name in gray under it.
        Theme.modalTitle(g, modalX + TITLE_INSET, modalY + TITLE_INSET, getTitle());
        g.text(subtitle, modalX + TITLE_INSET, modalY + TITLE_INSET + 16, Theme.TEXT_SECONDARY, true);

        // The chosen colour (or an empty square) beside the hex field.
        Integer rgb = activeRgb();
        g.fill(x0, hexRowY, x0 + FIELD_H, hexRowY + FIELD_H, 0xFF000000);
        g.outline(x0, hexRowY, FIELD_H, FIELD_H, Theme.MODAL_BORDER);
        if (rgb != null) g.fill(x0 + 1, hexRowY + 1, x0 + FIELD_H - 1, hexRowY + FIELD_H - 1, 0xFF000000 | rgb);

        // Preview heading, with the chosen colour's name (or that it is loading) on the right.
        Theme.sectionTitle(g, x0, previewLabelY, previewTitle);
        if (color != null) {
            boolean loading = strip.loading();
            if (!color.equals(colorLabelFor) || loading != colorLabelLoading) {
                colorLabelFor = color;
                colorLabelLoading = loading;
                colorLabel = loading ? "Updating..." : GetFlow.colorName(color);
                colorLabelW = font.width(colorLabel);
            }
            g.text(colorLabel, x0 + contentW - colorLabelW, previewLabelY, loading ? Theme.TEXT_MUTED : Theme.TEXT_SECONDARY, true);
        }
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
    }

    public String color() {
        return color;
    }

    public String hexForTest() {
        return hex == null ? null : hex.getValue();
    }

    public ModCard cardForTest() {
        return card;
    }

    public void pickForTest(String name) {
        for (Swatch s : swatches) {
            if (s.name.equals(name)) pick(s);
        }
    }

    public void pressGetForTest() {
        if (get != null) get.onPressForTest();
    }

    public boolean previewReady() {
        return strip != null && strip.ready();
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(getTitle(), Component.literal(card.title), statusText);
    }
}
