package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.ui.RecolorPalette;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.Prepare;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Narration;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The Recolor popup over a pack page, drawn like vanilla's PopupScreen: the site's colour swatches
 * plus a hex box, a live preview of eight item textures in inventory slots, and Get recolored.
 */
public final class RecolorScreen extends PacksPopupScreen {
    private static final int SWATCH_COLUMNS = 7;
    private static final int CONTENT_W = SWATCH_COLUMNS * (Swatch.SIZE + 4) - 4;
    private static final int HEX_DEBOUNCE_MS = 300;
    /** A colour shown this long (or Get recolored hovered this long) asks the server to prepare it. */
    private static final int PREPARE_AFTER_MS = 300;

    private final PackScreen parent;
    private final ModCard card;
    private final Catalog.Detail detail;
    private LinearLayout layout = LinearLayout.vertical();
    private final List<Swatch> swatches = new ArrayList<Swatch>();
    private EditBox hex;
    private RecolorStrip strip;
    private ProgressButton get;
    private TextLine status;
    /** The chosen colour: a site colour name or six lower-case hex digits; null until one is picked. */
    private String color;
    private String typedHex;
    private long typedAt;
    private Component statusText = Component.empty();
    private int statusColor = Colors.SECONDARY;
    private int flowVersion = -2;
    /** The flow version the button label was last built from. */
    private int buttonVersion = -2;
    /** The Get this popup started: only its success closes the popup (not an older one of the session). */
    private GetFlow started;
    private int startedVersion;
    private long colorShownAt;
    private int getHoverTicks;
    /** What the status line was built from (rebuilt only when one of these changes). */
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
        return layout;
    }

    @Override
    protected void init() {
        initParent();
        swatches.clear();
        layout = LinearLayout.vertical();
        layout.spacing(6).defaultCellSetting().alignHorizontallyCenter();
        layout.addChild(new StringWidget(Component.translatable("packs.recolor.title").withStyle(ChatFormatting.BOLD), font));

        GridLayout grid = new GridLayout().spacing(4);
        GridLayout.RowHelper rows = grid.createRowHelper(SWATCH_COLUMNS);
        for (String name : detail.recolors.site) {
            Integer rgb = siteColor(name);
            if (rgb == null) continue; // a colour this version does not know: not offered
            final Swatch swatch = new Swatch(name, rgb, Component.translatable("packs.color." + name), this::pick);
            swatches.add(swatch);
            rows.addChild(swatch);
        }
        layout.addChild(grid);

        hex = new EditBox(font, 0, 0, CONTENT_W, 20, Component.translatable("packs.recolor.hex"));
        hex.setMaxLength(7);
        hex.setHint(Component.translatable("packs.recolor.hex").withStyle(ChatFormatting.DARK_GRAY));
        if (color != null && color.matches("[0-9a-f]{6}")) hex.setValue("#" + color);
        hex.setResponder(this::onHexTyped);
        layout.addChild(hex);

        strip = new RecolorStrip(detail.items);
        layout.addChild(strip);

        status = new TextLine(CONTENT_W);
        layout.addChild(status);

        LinearLayout buttons = LinearLayout.horizontal().spacing(6);
        int buttonW = (CONTENT_W - 6) / 2;
        buttons.addChild(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).width(buttonW).build());
        get = new ProgressButton(Component.translatable("packs.recolor.get"), this::onGet);
        get.setWidth(buttonW);
        buttons.addChild(get);
        layout.addChild(buttons);

        layout.visitWidgets(this::addRenderableWidget);
        selectSwatch();
        updatePreview();
        refresh();
        repositionElements();
    }

    /** Site colour names (packs-backend pack-colors.ts recolor targets) as swatch colours. */
    static Integer siteColor(String name) {
        return RecolorPalette.siteRgb(name);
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
        String parsed = RecolorPalette.parseHex(text);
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
        // A typed hex colour previews after a short pause (no request per key press).
        if (typedHex != null && System.currentTimeMillis() - typedAt >= HEX_DEBOUNCE_MS && !typedHex.equals(color)) {
            color = typedHex;
            colorChosen();
            selectSwatch();
            updatePreview();
        }
        // The colour has been on screen a moment, or the pointer rests on Get recolored: have the
        // server prepare it (debounced, never costs a recolor).
        boolean hover = get != null && get.isHovered() && get.active;
        getHoverTicks = hover ? getHoverTicks + 1 : 0;
        if (color != null && colorShownAt != 0 && System.currentTimeMillis() - colorShownAt >= PREPARE_AFTER_MS) {
            colorShownAt = 0;
            Prepare.ask(card.slug, color);
        } else if (color != null && getHoverTicks == PREPARE_AFTER_MS / 50) {
            // A rest on Get recolored asks again (Prepare keeps it to once a minute, none after ready).
            Prepare.ask(card.slug, color);
        }
        refresh();
    }

    /**
     * A new colour: the flow of that colour may have finished earlier this session, and that must
     * not read as this popup's Get being done, so its current version is the baseline.
     */
    private void colorChosen() {
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        flowVersion = flow == null ? -1 : flow.version();
        buttonVersion = -2;
        colorShownAt = System.currentTimeMillis();
    }

    /** The Get recolored button and the line above it, from the flow and today's limits. */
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
                default:
                    get.running(Component.translatable(flow.stageMillis() > 250 ? "packs.get.starting" : "packs.recolor.get"), 0f);
                    break;
            }
        } else if (v != buttonVersion || flow == null) {
            get.idle(Component.translatable("packs.recolor.get"));
            get.active = color != null && !offline();
        }
        buttonVersion = flow != null && flow.running() ? -2 : v;
        if (v != flowVersion) {
            flowVersion = v;
            if (flow != null && flow == started && v > startedVersion && flow.stage() == GetFlow.Stage.DONE) {
                // Live now (the toast says so): one recolor less today, back to the pack page.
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
        int textColor = Colors.SECONDARY;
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
        layout.arrangeElements();
        FrameLayout.centerInRectangle(layout, getRectangle());
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
    }

    /** The chosen colour (tests). */
    public String color() {
        return color;
    }

    /** The hex box's text (tests). */
    public String hexForTest() {
        return hex == null ? null : hex.getValue();
    }

    public ModCard cardForTest() {
        return card;
    }

    /** Picks a site colour like a click (tests). */
    public void pickForTest(String name) {
        for (Swatch s : swatches) {
            if (s.name.equals(name)) pick(s);
        }
    }

    /** Presses Get recolored (tests). */
    public void pressGetForTest() {
        if (get != null) get.onPressForTest();
    }

    /** True once the preview of the chosen colour is on screen (tests). */
    public boolean previewReady() {
        return strip != null && strip.ready();
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(getTitle(), Component.literal(card.title), statusText);
    }
}
