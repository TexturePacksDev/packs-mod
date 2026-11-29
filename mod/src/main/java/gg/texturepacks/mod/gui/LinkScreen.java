package gg.texturepacks.mod.gui;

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
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Linking a Minecraft account that is not linked yet (SPEC section 4): the player's head and
 * name, the link code in large text, Open browser, a QR code of the link (for a phone), and a
 * waiting line. The core long-polls the server; when the browser approves, the screen closes by
 * itself with a "Linked to" toast and the action that needed the account continues. Streamer
 * mode hides the code and the QR code behind a Show button.
 */
public final class LinkScreen extends PacksBaseScreen implements AuthService.Listener {
    private static final int COLUMN_W = 200;
    private static final int GAP = 16;

    private final Screen parent;
    private final SignIn.Result result;
    private HeaderAndFooterLayout layout;
    private final QrView qr = new QrView();
    private Button openBrowser;
    private Button copyCode;
    private Button show;
    private Button tryAgain;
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

    public LinkScreen(Screen parent, SignIn.Result result) {
        super(Component.translatable("packs.link.title"));
        this.parent = parent;
        this.result = result;
    }

    @Override
    protected void init() {
        layout = new HeaderAndFooterLayout(this);
        layout.addTitleHeader(getTitle(), font);
        layout.addToFooter(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).width(200).build());
        openBrowser = Button.builder(Component.translatable("packs.link.open_browser"), b -> {
            if (link != null) Links.openNow(link.url);
        }).width(COLUMN_W).build();
        copyCode = Button.builder(Component.translatable("packs.link.copy"), b -> {
            if (link != null && link.code != null) minecraft.keyboardHandler.setClipboard(link.code);
        }).width(COLUMN_W).build();
        copyCode.setTooltip(Tooltip.create(Component.translatable("packs.link.copy.tooltip")));
        show = Button.builder(Component.translatable("packs.link.show"), b -> {
            revealed = true;
            refresh();
        }).width(COLUMN_W).build();
        tryAgain = Button.builder(Component.translatable("packs.link.try_again"), b -> restart()).width(COLUMN_W).build();
        addRenderableWidget(qr);
        addRenderableWidget(openBrowser);
        addRenderableWidget(copyCode);
        addRenderableWidget(show);
        addRenderableWidget(tryAgain);
        layout.visitWidgets(this::addRenderableWidget);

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
        copyCode.visible = !hide && error == null;
        show.visible = hide && hasLink;
        tryAgain.visible = error != null;
    }

    @Override
    public void tick() {
        if (openBrowser != null) updateVisibility();
    }

    @Override
    protected void repositionElements() {
        if (layout == null) return;
        layout.arrangeElements();
        int top = layout.getHeaderHeight() + 10;
        int bottom = height - layout.getFooterHeight() - 10;
        int contentH = Math.max(60, bottom - top);
        int qrSide = qr.sizeFor(Math.min(contentH, 160));
        boolean twoColumns = width >= qrSide + GAP + COLUMN_W + 20;
        if (!twoColumns) qrSide = 0;
        int total = (twoColumns ? qrSide + GAP : 0) + COLUMN_W;
        int x0 = (width - total) / 2;
        codeScale = contentH >= 180 ? 3 : 2;
        int columnH = 24 + 8 + 10 + 9 * codeScale + 10 + 20 + 4 + 20 + 8 + 10;
        int y0 = top + Math.max(0, (contentH - Math.max(columnH, qrSide)) / 2);
        qr.visible = twoColumns;
        qr.setPosition(x0, y0 + Math.max(0, (columnH - qrSide) / 2));
        qr.setWidth(qrSide);
        qr.setHeight(qrSide);
        colX = twoColumns ? x0 + qrSide + GAP : x0;
        colY = twoColumns ? y0 + Math.max(0, (qrSide - columnH) / 2) : y0;
        int y = colY + 24 + 8;
        codeY = y + 10;
        show.setPosition(colX, codeY);
        y = codeY + 9 * codeScale + 10;
        openBrowser.setPosition(colX, y);
        y += 24;
        copyCode.setPosition(colX, y);
        tryAgain.setPosition(colX, y);
        y += 28;
        waitY = y;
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
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        Mc.playerFace(g, colX, colY, 24);
        g.text(minecraft.getUser().getName(), colX + 32, colY + 3, Colors.TEXT, true);
        g.text(Component.translatable("packs.link.minecraft_account"), colX + 32, colY + 14, Colors.SECONDARY, true);
        g.text(Component.translatable("packs.link.code"), colX, codeY - 12, Colors.SECONDARY, true);
        if (link != null && link.code != null && !streamer()) {
            g.scaledText(link.code, colX, codeY, codeScale, Colors.TEXT);
        } else if (link == null && error == null) {
            g.text(Component.translatable("packs.discover.loading"), colX, codeY + (9 * codeScale - 8) / 2, Colors.SECONDARY, true);
        }
        if (error != null) {
            g.text(error, colX, waitY, Colors.ERROR, true);
        } else if (link != null) {
            g.text(Component.translatable("packs.link.waiting"), colX, waitY, Colors.SECONDARY, true);
        }
    }
}
