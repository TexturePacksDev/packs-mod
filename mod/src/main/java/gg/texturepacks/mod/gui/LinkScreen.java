package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.qr.QrCode;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Linking a Minecraft account that is not linked yet (SPEC section 4): the player's head and
 * name, the link code in large text, Open browser, a QR code of the link (for a phone), and a
 * waiting line. The core long-polls the server; when the browser approves, the screen closes by
 * itself with a "Linked to" toast and the action that needed the account continues. Streamer
 * mode hides the code and the QR code behind a Show button. Drawn as a popup panel on vanilla's
 * menu background: white code, a green Open browser (the one main action), vanilla buttons.
 */
public final class LinkScreen extends PacksBaseScreen implements AuthService.Listener {
    private static final int COLUMN_W = 200;
    /** Between the QR code and the column. */
    private static final int GAP = 16;
    /** Panel padding, as every popup. */
    private static final int PAD = 10;
    /** The 1.5x popup title. */
    private static final int TITLE_H = 12;
    /** Space between rows. */
    private static final int ROW_GAP = 8;
    private static final int BUTTON_H = 20;

    private final Screen parent;
    private final SignIn.Result result;
    private final QrView qr = new QrView();
    private SleekButton openBrowser;
    private SleekButton copyCode;
    private SleekButton show;
    private SleekButton tryAgain;
    private SleekButton cancelBtn;
    private int cardX;
    private int cardY;
    private int cardW;
    private int cardH;
    private AuthDtos.Link link;
    private boolean revealed;
    private String qrUrl;
    private boolean finished;
    private Component error;

    private int colX;
    private int colY;
    private int codeY;
    private int codeScale = 2;
    private int waitY;

    // Fixed texts, built once (drawing allocates nothing)
    private final Component accountLabel = Component.translatable("packs.link.minecraft_account");
    private final Component codeLabel = Component.translatable("packs.link.code");
    private final Component loadingText = Component.translatable("packs.discover.loading");
    private final Component waitingText = Component.translatable("packs.link.waiting");

    public LinkScreen(Screen parent, SignIn.Result result) {
        super(Component.translatable("packs.link.title"));
        this.parent = parent;
        this.result = result;
    }

    @Override
    protected void init() {
        openBrowser = new SleekButton(COLUMN_W, 20, Component.translatable("packs.link.open_browser"), Theme.Style.PRIMARY_GREEN, () -> {
            if (link != null) Links.openNow(link.url);
        });
        copyCode = new SleekButton(COLUMN_W, 20, Component.translatable("packs.link.copy"), Theme.Style.SECONDARY, () -> {
            if (link != null && link.code != null) minecraft.keyboardHandler.setClipboard(link.code);
        });
        copyCode.setTooltip(Tooltip.create(Component.translatable("packs.link.copy.tooltip")));
        show = new SleekButton(COLUMN_W, 20, Component.translatable("packs.link.show"), Theme.Style.SECONDARY, () -> {
            revealed = true;
            refresh();
        });
        tryAgain = new SleekButton(COLUMN_W, 20, Component.translatable("packs.link.try_again"), Theme.Style.PRIMARY_GREEN, this::restart);
        cancelBtn = new SleekButton(120, 20, CommonComponents.GUI_CANCEL, Theme.Style.SECONDARY, this::onClose);
        addRenderableWidget(qr);
        addRenderableWidget(openBrowser);
        addRenderableWidget(copyCode);
        addRenderableWidget(show);
        addRenderableWidget(tryAgain);
        addRenderableWidget(cancelBtn);

        PacksCore core = PacksClient.coreOrNull();
        if (core != null) {
            core.auth().addListener(this);
            onAuthState(core.auth().state());
        }
        refresh();
    }

    private boolean streamer() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.settings().streamerMode && !revealed;
    }

    /** A new code after an expired or declined one. */
    private void restart() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        error = null;
        link = null;
        refresh();
        core.auth().signIn();
    }

    @Override
    public void onAuthState(AuthService.State state) {
        if (finished) return;
        switch (state.phase) {
            case LINK_REQUIRED:
                link = state.link;
                error = null;
                break;
            case SIGNED_IN:
                finished = true;
                String user = state.me != null && state.me.user != null ? state.me.user.username : null;
                PacksCore core = PacksClient.coreOrNull();
                boolean hide = core != null && core.settings().streamerMode;
                Mc.toast(user == null || hide ? Component.translatable("packs.link.linked")
                        : Component.translatable("packs.link.linked_to", user), null);
                close();
                result.resumedAfterLink();
                result.signedIn();
                return;
            case ERROR:
                link = null;
                error = Component.translatable(AuthService.ERR_LINK_DENIED.equals(state.errorCode)
                        ? "packs.link.denied" : "packs.link.expired");
                Narration.say(error);
                break;
            case WORKING:
                break;
            default:
                break;
        }
        refresh();
    }

    /** Shows the parts that fit the state; the geometry stays the same. */
    private void refresh() {
        if (openBrowser == null) return;
        boolean trusted = link != null && ModConfig.isTrustedLink(link.url);
        String url = trusted ? link.url : null;
        if (url == null ? qrUrl != null : !url.equals(qrUrl)) {
            qrUrl = url;
            qr.setCode(url == null ? null : QrCode.encode(url, QrCode.Level.M));
        }
        updateVisibility();
        repositionElements();
    }

    /** Streamer mode can change while the screen is open (Settings): checked every tick. */
    private void updateVisibility() {
        boolean hasLink = link != null;
        boolean hide = streamer();
        qr.setHidden(hide || qrUrl == null);
        openBrowser.active = qrUrl != null;
        copyCode.active = hasLink;
        Widgets.setShown(copyCode, !hide && error == null);
        Widgets.setShown(show, hide && hasLink);
        Widgets.setShown(tryAgain, error != null);
    }

    @Override
    public void tick() {
        if (openBrowser != null) updateVisibility();
    }

    @Override
    protected void repositionElements() {
        if (openBrowser == null) return;
        // The panel: title row, the QR code beside the column, then Cancel, centred on the screen.
        int chromeH = PAD + TITLE_H + ROW_GAP + ROW_GAP + BUTTON_H + PAD;
        int contentH = Math.max(60, height - 12 - chromeH);
        codeScale = contentH >= 180 ? 3 : 2;
        int columnH = 24 + ROW_GAP + 12 + 9 * codeScale + ROW_GAP + BUTTON_H + ROW_GAP + BUTTON_H + ROW_GAP + 9;
        int qrSide = qr.sizeFor(Math.min(contentH, 160));
        boolean twoColumns = width >= qrSide + GAP + COLUMN_W + 2 * PAD + 12;
        if (!twoColumns) qrSide = 0;
        int total = (twoColumns ? qrSide + GAP : 0) + COLUMN_W;
        int boxContentH = Math.max(columnH, qrSide);
        int titleW = (int) Math.ceil(font.width(getTitle()) * 1.5f);
        cardW = Math.max(total, Math.min(titleW, width - 12 - 2 * PAD)) + 2 * PAD;
        cardH = chromeH + boxContentH;
        cardX = (width - cardW) / 2;
        cardY = Math.max(6, (height - cardH) / 2);
        int x0 = cardX + (cardW - total) / 2;
        int y0 = cardY + PAD + TITLE_H + ROW_GAP;
        Widgets.setShown(qr, twoColumns);
        qr.setPosition(x0, y0 + Math.max(0, (columnH - qrSide) / 2));
        qr.setWidth(qrSide);
        qr.setHeight(qrSide);
        colX = twoColumns ? x0 + qrSide + GAP : x0;
        colY = twoColumns ? y0 + Math.max(0, (qrSide - columnH) / 2) : y0;
        // Head and name, the "Code" label, the code, Open browser, Copy code, the waiting line
        codeY = colY + 24 + ROW_GAP + 12;
        show.setPosition(colX, codeY);
        int y = codeY + 9 * codeScale + ROW_GAP;
        openBrowser.setPosition(colX, y);
        y += BUTTON_H + ROW_GAP;
        copyCode.setPosition(colX, y);
        tryAgain.setPosition(colX, y);
        y += BUTTON_H + ROW_GAP;
        waitY = y;
        cancelBtn.setPosition(cardX + cardW - PAD - cancelBtn.getWidth(), cardY + cardH - PAD - BUTTON_H);
    }

    @Override
    public void onClose() {
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && !finished) core.auth().cancelLink();
        finished = true;
        close();
        result.failed(core == null ? null : core.auth().state());
    }

    private void close() {
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        Screens.set(minecraft, parent);
    }

    /**
     * Replaced by another screen without Cancel (a disconnect, a death screen, any setScreen): the
     * link is cancelled and the waiting action hears it, so a Get never stays in Signing in.
     */
    @Override
    public void removed() {
        super.removed();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        if (!finished) {
            finished = true;
            if (core != null) core.auth().cancelLink();
            final AuthService.State state = core == null ? null : core.auth().state();
            // After the screen change finished, never in the middle of it.
            minecraft.execute(() -> result.failed(state));
        }
    }

    @Override
    public Component getNarrationMessage() {
        if (error != null) return CommonComponents.joinForNarration(getTitle(), error);
        if (link == null || streamer()) return getTitle();
        return CommonComponents.joinForNarration(getTitle(), Component.translatable("packs.link.code_narration", spaced(link.code)),
                Component.translatable("packs.link.waiting"));
    }

    private static String spaced(String code) {
        StringBuilder sb = new StringBuilder();
        for (char c : code.toCharArray()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(c);
        }
        return sb.toString();
    }

    @Override
    protected void drawMenuBackground(Gfx g) {
        menuBackground(0, 0, width, height);
        if (cardW > 0 && cardH > 0) {
            Theme.modalSurface(g, cardX, cardY, cardW, cardH, 0);
        }
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (openBrowser == null) return;
        Theme.modalTitle(g, cardX + PAD, cardY + PAD, getTitle());
        Mc.playerFace(g, colX, colY, 24);
        g.text(minecraft.getUser().getName(), colX + 32, colY + 3, Theme.TEXT_PRIMARY, true);
        g.text(accountLabel, colX + 32, colY + 14, Theme.TEXT_SECONDARY, true);
        g.text(codeLabel, colX, codeY - 12, Theme.TEXT_SECONDARY, true);
        if (link != null && link.code != null && !streamer()) {
            g.scaledText(link.code, colX, codeY, codeScale, Theme.TEXT_PRIMARY);
        } else if (link == null && error == null) {
            g.text(loadingText, colX, codeY + (9 * codeScale - 8) / 2, Theme.TEXT_SECONDARY, true);
        }
        if (error != null) {
            g.text(error, colX, waitY, Theme.RED, true);
        } else if (link != null) {
            g.text(waitingText, colX, waitY, Theme.TEXT_SECONDARY, true);
        }
    }
}
