package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.ui.RecolorPalette;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.get.GetFlow;
import gg.texturepacks.mod.ornithe.get.Prepare;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

/** Recolor screen on Ornithe 1.8.9 (site swatches, custom hex, live 8-item preview, Get recolored). */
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

    private final ModCard card;
    private final List<String> items = new ArrayList<String>();
    private final List<String> colors = new ArrayList<String>();
    private final List<SwatchButton> swatches = new ArrayList<SwatchButton>();
    private TextFieldWidget hex;
    private ProgressButton get;
    private String color;
    private String typedHex;
    private long typedAt;
    private String previewUrl;
    private String previousUrl;
    private long colorShownAt;
    private int getHoverTicks;
    private GetFlow started;
    private int startedVersion;
    private int flowVersion = -2;
    private String status = "";
    private int statusColor = Ui.GREY;
    private String statusKey = "";
    private int stripX;
    private int stripY;
    private int statusY;
    private String packTitle = "";

    public RecolorScreen(PackScreen page, ModCard card, Catalog.Detail detail) {
        super(page, Ui.tr("packs.recolor.title"));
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

    static Integer siteColor(String name) {
        return RecolorPalette.siteRgb(name);
    }

    @Override
    public void init() {
        Keyboard.enableRepeatEvents(true);
        buttons.clear();
        swatches.clear();
        packTitle = Ui.trim(card.title, width - 40);
        int rows = Math.max(1, (colors.size() + COLUMNS - 1) / COLUMNS);
        int contentH = rows * (SWATCH + 4) - 4 + 8 + 20 + 8 + 18 + 6 + 10 + 8 + 20;
        int top = Math.max(40, (height - contentH) / 2 + 6);
        int gridW = COLUMNS * (SWATCH + 4) - 4;
        int gx = width / 2 - gridW / 2;
        for (int i = 0; i < colors.size(); i++) {
            String name = colors.get(i);
            SwatchButton b = new SwatchButton(ID_SWATCH + i, gx + (i % COLUMNS) * (SWATCH + 4), top + (i / COLUMNS) * (SWATCH + 4), name, siteColor(name));
            tooltip(b, Ui.tr("packs.color." + name));
            buttons.add(b);
            swatches.add(b);
        }
        int y = top + rows * (SWATCH + 4) - 4 + 8;
        String text = hex != null ? hex.getText() : RecolorPalette.isHex(color) ? "#" + color : "";
        boolean focused = hex != null && hex.isFocused();
        hex = new TextFieldWidget(2, textRenderer, width / 2 - CONTENT_W / 2 + 1, y + 1, CONTENT_W - 2, 18);
        hex.setMaxLength(7);
        hex.setText(text);
        hex.setFocused(focused);
        y += 20 + 8;
        stripX = width / 2 - SLOTS * 18 / 2;
        stripY = y;
        y += 18 + 6;
        statusY = y;
        y += 10 + 8;
        buttons.add(new ButtonWidget(ID_CANCEL, width / 2 - 102, y, 100, 20, Ui.tr("gui.cancel")));
        get = new ProgressButton(ID_GET, width / 2 + 2, y, 100, 20, Ui.tr("packs.recolor.get"));
        buttons.add(get);
        selectSwatch();
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null) core.auth().restoreOrRenew();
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

    private void colorChosen() {
        GetFlow flow = color == null ? null : GetFlow.peek(card.slug, color);
        flowVersion = flow == null ? -1 : flow.version();
        colorShownAt = System.currentTimeMillis();
        statusKey = "";
    }

    private void updatePreview() {
        PacksCore core = OrnitheClient.coreOrNull();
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
    public void tick() {
        if (hex != null) hex.tick();
        if (typedHex != null && System.currentTimeMillis() - typedAt >= HEX_DEBOUNCE_MS && !typedHex.equals(color)) {
            color = typedHex;
            colorChosen();
            selectSwatch();
            updatePreview();
        }
        boolean hover = get != null && get.isHovered() && get.active && !get.isRunning();
        getHoverTicks = hover ? getHoverTicks + 1 : 0;
        if (color != null && colorShownAt != 0 && System.currentTimeMillis() - colorShownAt >= PREPARE_AFTER_MS) {
            colorShownAt = 0;
            Prepare.ask(card.slug, color);
        } else if (color != null && getHoverTicks == (int) (PREPARE_AFTER_MS / 50)) {
            Prepare.ask(card.slug, color);
        }
        refresh();
    }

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
            get.active = color != null && !offline;
        }
        if (v != flowVersion) {
            flowVersion = v;
            if (flow != null && flow == started && v > startedVersion && flow.stage() == GetFlow.Stage.DONE) {
                PacksCore c = OrnitheClient.coreOrNull();
                if (c != null) c.auth().refreshMe();
                close();
                return;
            }
        }
        PacksCore core = OrnitheClient.coreOrNull();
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
        status = Ui.trim(status, Math.max(CONTENT_W, width - 40));
    }

    private static boolean offline() {
        PacksCore core = OrnitheClient.coreOrNull();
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
        statusKey = "";
        refresh();
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        Ui.centered(packTitle, width / 2, 31, card.enthusiast ? Ui.GOLD : Ui.GREY);
        hex.render();
        if (hex.getText().isEmpty() && !hex.isFocused()) {
            textRenderer.drawWithShadow(Ui.tr("packs.recolor.hex"), hex.x + 4, hex.y + 5, 0x808080);
        }
        Tex.Image strip = null;
        if (previewUrl != null) {
            Tex.Image now = Tex.get().image(previewUrl, false);
            if (now != null && now.ready()) {
                strip = now;
            } else if (previousUrl != null) {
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

    @Override
    protected void buttonClicked(ButtonWidget b) {
        if (b.id == ID_CANCEL) {
            close();
        } else if (b.id == ID_GET) {
            onGet();
        } else if (b instanceof SwatchButton) {
            pick((SwatchButton) b);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        super.mouseClicked(mouseX, mouseY, button);
        hex.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void keyPressed(char typedChar, int keyCode) {
        if (hex.isFocused() && keyCode != Keyboard.KEY_ESCAPE) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                onHexTyped();
                if (typedHex != null) typedAt = 0;
                return;
            }
            if (hex.keyPressed(typedChar, keyCode)) {
                onHexTyped();
                return;
            }
        }
        if (keyCode == Keyboard.KEY_TAB) {
            hex.setFocused(!hex.isFocused());
            return;
        }
        super.keyPressed(typedChar, keyCode);
    }

    @Override
    public void removed() {
        Keyboard.enableRepeatEvents(false);
    }

    static final class SwatchButton extends ButtonWidget {
        final String name;
        private final int rgb;
        boolean selected;

        SwatchButton(int id, int x, int y, String name, int rgb) {
            super(id, x, y, SWATCH, SWATCH, "");
            this.name = name;
            this.rgb = rgb;
        }

        @Override
        public void render(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            super.render(mc, selected ? x + 1 : mouseX, selected ? y + 1 : mouseY);
            GuiElement.fill(x + 4, y + 4, x + SWATCH - 4, y + SWATCH - 4, 0xFF000000 | rgb);
            if (selected) Ui.outline(x + 2, y + 2, SWATCH - 4, SWATCH - 4, 0xFFFFFFFF);
        }
    }
}
