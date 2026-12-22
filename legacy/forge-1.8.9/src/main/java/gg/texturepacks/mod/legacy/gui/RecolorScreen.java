package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.ui.RecolorPalette;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.get.GetFlow;
import gg.texturepacks.mod.legacy.get.Prepare;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Recolor on 1.8.9, the same content as the modern popup, as a Packs popup over the pack page:
 * the site's colour swatches as vanilla buttons with the colour inside, a hex box, a live preview
 * of eight item textures in vanilla inventory slots (the server's recolor preview strip, no cost),
 * Cancel and Get recolored (counts one recolor; its
 * progress fills the button like Get). A colour shown for 300 ms, or a rest on Get recolored, asks
 * the server to prepare it ({@link Prepare}). When the recolored pack is live the screen goes back
 * to the pack page.
 */
public final class RecolorScreen extends OptionsGui {
    private static final int ID_CANCEL = 0;
    private static final int ID_GET = 1;
    private static final int ID_SWATCH = 100;
    private static final int COLUMNS = 7;
    private static final int SWATCH = 20;
    private static final int CONTENT_W = 204;
    private static final int SLOTS = 8;
    private static final long HEX_DEBOUNCE_MS = 300L;
    private static final long PREPARE_AFTER_MS = 300L;

    private final PackScreen page;
    private final ModCard card;
    private final List<String> items = new ArrayList<String>();
    private final List<String> colors = new ArrayList<String>();
    private final List<SwatchButton> swatches = new ArrayList<SwatchButton>();
    private GuiTextField hex;
    private ProgressButton get;
    /** The chosen colour: a site colour name or six lower-case hex digits; null until one is picked. */
    private String color;
    private String typedHex;
    private long typedAt;
    private String previewUrl;
    private String previousUrl;
    private long colorShownAt;
    private int getHoverTicks;
    /** The Get this screen started: only its success closes the screen. */
    private GetFlow started;
    private int startedVersion;
    private int flowVersion = -2;
    private String status = "";
    private int statusColor = Ui.GREY;
    private String statusKey = "";
    private int stripX;
    private int stripY;
    private int statusY;
    private int packTitleY;
    private String packTitle = "";

    public RecolorScreen(PackScreen page, ModCard card, Catalog.Detail detail) {
        super(page, Ui.tr("packs.recolor.title"));
        this.page = page;
        this.card = card;
        if (detail != null) {
            if (detail.items != null) {
                for (String url : detail.items) {
                    if (items.size() < SLOTS) items.add(url);
                }
            }
            if (detail.recolors != null && detail.recolors.site != null) {
                for (String name : detail.recolors.site) {
                    if (siteColor(name) != null) colors.add(name);
                }
            }
        }
    }

    /** Site colour names (packs-backend pack-colors.ts recolor targets) as swatch colours. */
    static Integer siteColor(String name) {
        return RecolorPalette.siteRgb(name);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        swatches.clear();
        packTitle = Ui.trim(card.title, CONTENT_W);
        int rows = Math.max(1, (colors.size() + COLUMNS - 1) / COLUMNS);
        int contentH = 14 + rows * (SWATCH + 4) - 4 + 8 + 20 + 8 + 18 + 6 + 10 + 8 + 20;
        panel(CONTENT_W + 2 * PAD, contentH);
        packTitleY = contentTop();
        int top = contentTop() + 14;
        int gridW = COLUMNS * (SWATCH + 4) - 4;
        int gx = width / 2 - gridW / 2;
        for (int i = 0; i < colors.size(); i++) {
            String name = colors.get(i);
            SwatchButton b = new SwatchButton(ID_SWATCH + i, gx + (i % COLUMNS) * (SWATCH + 4), top + (i / COLUMNS) * (SWATCH + 4), name, siteColor(name));
            tooltip(b, Ui.tr("packs.color." + name));
            buttonList.add(b);
            swatches.add(b);
        }
        int y = top + rows * (SWATCH + 4) - 4 + 8;
        String text = hex != null ? hex.getText() : RecolorPalette.isHex(color) ? "#" + color : "";
        boolean focused = hex != null && hex.isFocused();
        hex = new GuiTextField(2, fontRendererObj, width / 2 - CONTENT_W / 2 + 1, y + 1, CONTENT_W - 2, 18);
        hex.setMaxStringLength(7);
        hex.setText(text);
        hex.setFocused(focused);
        y += 20 + 8;
        stripX = width / 2 - SLOTS * 18 / 2;
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) core.auth().restoreOrRenew();
        stripY = y;
        y += 18 + 6;
        statusY = y;
        y += 10 + 8;
        buttonList.add(new GuiButton(ID_CANCEL, width / 2 - 102, y, 100, 20, Ui.tr("gui.cancel")));
        get = new ProgressButton(ID_GET, width / 2 + 2, y, 100, 20, Ui.tr("packs.recolor.get"));
        buttonList.add(get);
        selectSwatch();
        flowVersion = -2;
        statusKey = "";
        refresh();
    }

    private void pick(SwatchButton s) {
        color = s.name;
        typedHex = null;
        if (hex != null) hex.setText("");
        colorChosen();
        selectSwatch();
        updatePreview();
        refresh();
    }

    private void selectSwatch() {
        for (SwatchButton s : swatches) s.selected = s.name.equals(color);
    }

    /** A new colour: its flow may have finished earlier this session; its version is the baseline. */
    private void colorChosen() {
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        flowVersion = flow == null ? -1 : flow.version();
        colorShownAt = System.currentTimeMillis();
        statusKey = "";
    }

    private void updatePreview() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || color == null) return;
        String url = core.api().recolorPreviewUrl(card.slug, color, 32);
        if (url == null || url.equals(previewUrl)) return;
        if (previewUrl != null) {
            Tex.Image was = Tex.get().image(previewUrl, false);
            if (was != null && was.ready()) previousUrl = previewUrl;
        }
        previewUrl = url;
    }

    private void onHexTyped() {
        String parsed = RecolorPalette.parseHex(hex.getText());
        if (parsed != null) {
            typedHex = parsed;
            typedAt = System.currentTimeMillis();
        } else {
            typedHex = null;
        }
    }

    @Override
    public void updateScreen() {
        if (hex != null) hex.updateCursorCounter();
        // A typed hex colour previews after a short pause (no request per key press).
        if (typedHex != null && System.currentTimeMillis() - typedAt >= HEX_DEBOUNCE_MS && !typedHex.equals(color)) {
            color = typedHex;
            colorChosen();
            selectSwatch();
            updatePreview();
        }
        // The colour has been on screen a moment, or the pointer rests on Get recolored: have the
        // server prepare it (debounced in Prepare, never costs a recolor).
        boolean hover = get != null && get.isMouseOver() && get.enabled && !get.isRunning();
        getHoverTicks = hover ? getHoverTicks + 1 : 0;
        if (color != null && colorShownAt != 0 && System.currentTimeMillis() - colorShownAt >= PREPARE_AFTER_MS) {
            colorShownAt = 0;
            Prepare.ask(card.slug, color);
        } else if (color != null && getHoverTicks == (int) (PREPARE_AFTER_MS / 50)) {
            Prepare.ask(card.slug, color);
        }
        refresh();
    }

    /** The Get recolored button and the line above it, from the flow and today's limits. */
    private void refresh() {
        if (get == null) return;
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        int v = flow == null ? -1 : flow.version();
        boolean offline = offline();
        if (flow != null && flow.running()) {
            switch (flow.stage()) {
                case SIGNING_IN:
                    get.running(Ui.tr("packs.get.signing_in"), -1f);
                    break;
                case PREPARING:
                    Integer eta = flow.eta();
                    get.running(eta != null && eta > 0 ? Ui.tr("packs.get.preparing_eta", eta) : Ui.tr("packs.get.preparing"), -1f);
                    break;
                case DOWNLOADING:
                    get.running(Ui.tr("packs.get.downloading", Math.round(flow.progress() * 100)), flow.progress());
                    break;
                case APPLYING:
                    get.running(Ui.tr("packs.get.applying"), 1f);
                    break;
                default:
                    get.running(Ui.tr(flow.stageMillis() > 250 ? "packs.get.starting" : "packs.recolor.get"), 0f);
                    break;
            }
        } else {
            get.idle(Ui.tr("packs.recolor.get"));
            get.enabled = color != null && !offline;
        }
        if (v != flowVersion) {
            flowVersion = v;
            if (flow != null && flow == started && v > startedVersion && flow.stage() == GetFlow.Stage.DONE) {
                // Live now (the note says so): one recolor less today, back to the pack page.
                PacksCore c = LegacyClient.coreOrNull();
                if (c != null) c.auth().refreshMe();
                close();
                return;
            }
        }
        PacksCore core = LegacyClient.coreOrNull();
        Object me = core == null ? null : core.auth().state().me;
        String key = v + "|" + System.identityHashCode(me) + "|" + offline;
        if (key.equals(statusKey)) return;
        statusKey = key;
        if (flow != null && flow.stage() == GetFlow.Stage.ERROR) {
            Problems.Problem p = Problems.of(flow.errorCode(), flow.apiError());
            status = p.message;
            statusColor = p.color;
        } else if (offline) {
            status = Ui.tr("packs.get.offline_account");
            statusColor = Ui.GREY;
        } else {
            status = "";
            statusColor = Ui.GREY;
        }
        status = Ui.trim(status, CONTENT_W);
    }

    private static boolean offline() {
        PacksCore core = LegacyClient.coreOrNull();
        return core != null && core.auth().state().phase == AuthService.Phase.OFFLINE_ACCOUNT;
    }

    private void onGet() {
        if (typedHex != null) {
            if (!typedHex.equals(color)) {
                color = typedHex;
                colorChosen();
                selectSwatch();
                updatePreview();
            }
            typedHex = null;
        }
        if (color == null) return;
        GetFlow flow = GetFlow.of(card, color);
        flow.reset();
        started = flow;
        startedVersion = flow.version();
        flow.start();
        flowVersion = -2;
        statusKey = "";
        refresh();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        Ui.centered(packTitle, width / 2, packTitleY, card.enthusiast ? Ui.GOLD : Ui.GREY);
        hex.drawTextBox();
        if (hex.getText().isEmpty() && !hex.isFocused()) {
            fontRendererObj.drawStringWithShadow(Ui.tr("packs.recolor.hex"), hex.xPosition + 4, hex.yPosition + 5, Ui.DARK_GREY);
        }
        Tex.Image strip = null;
        if (previewUrl != null) {
            Tex.Image now = Tex.get().image(previewUrl, false);
            if (now != null && now.ready()) {
                strip = now;
            } else if (previousUrl != null) {
                // The previous colour stays until the new strip is ready (the slots never blink empty).
                Tex.Image old = Tex.get().image(previousUrl, false);
                if (old != null && old.ready()) strip = old;
            }
        }
        for (int i = 0; i < SLOTS; i++) {
            int x = stripX + i * 18;
            Ui.slot(x, stripY);
            if (strip != null) {
                Tex.get().drawTile(strip, i, SLOTS, x + 1, stripY + 1, 16, 16);
            } else if (i < items.size()) {
                Tex.get().draw(Tex.get().image(items.get(i), false), x + 1, stripY + 1, 16, 16);
            }
        }
        Ui.centered(status, width / 2, statusY, statusColor);
    }

    // ------------------------------------------------------------------ input

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == ID_CANCEL) {
            close();
        } else if (b.id == ID_GET) {
            onGet();
        } else if (b instanceof SwatchButton) {
            pick((SwatchButton) b);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        super.mouseClicked(mouseX, mouseY, button);
        hex.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (hex.isFocused() && keyCode != Keyboard.KEY_ESCAPE) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                // Enter previews a typed colour at once.
                onHexTyped();
                if (typedHex != null) typedAt = 0;
                return;
            }
            if (hex.textboxKeyTyped(typedChar, keyCode)) {
                onHexTyped();
                return;
            }
        }
        if (keyCode == Keyboard.KEY_TAB) {
            hex.setFocused(!hex.isFocused());
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    // ------------------------------------------------------------------ smoke

    /** The hex field's box (x, y, w, h) and focus (smoke clicks). */
    public int[] hexBox() {
        return new int[]{hex.xPosition, hex.yPosition, hex.width, hex.height};
    }

    public boolean hexFocused() {
        return hex.isFocused();
    }

    /** The chosen colour (smoke checks). */
    public String color() {
        return color;
    }

    /** Picks a site colour like a click (smoke walk). */
    public void pickForSmoke(String name) {
        for (SwatchButton s : swatches) {
            if (s.name.equals(name)) pick(s);
        }
    }

    /** True once the chosen colour's strip is on screen (smoke checks). */
    public boolean previewReady() {
        if (previewUrl == null) return false;
        Tex.Image img = Tex.get().image(previewUrl, false);
        return img != null && img.ready();
    }

    /** The line above the buttons (smoke checks). */
    public String status() {
        return status;
    }

    /**
     * One colour: a vanilla button face (an applied GUI pack restyles it) with the colour inside, the
     * colour's name as tooltip, the hover face and a white frame when chosen.
     */
    static final class SwatchButton extends GuiButton {
        final String name;
        private final int rgb;
        boolean selected;

        SwatchButton(int id, int x, int y, String name, int rgb) {
            super(id, x, y, SWATCH, SWATCH, "");
            this.name = name;
            this.rgb = rgb;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            // The chosen swatch keeps the hover face, like a focused button.
            super.drawButton(mc, selected ? xPosition + 1 : mouseX, selected ? yPosition + 1 : mouseY);
            Gui.drawRect(xPosition + 4, yPosition + 4, xPosition + SWATCH - 4, yPosition + SWATCH - 4, 0xFF000000 | rgb);
            if (selected) Ui.outline(xPosition + 2, yPosition + 2, SWATCH - 4, SWATCH - 4, 0xFFFFFFFF);
        }
    }
}
