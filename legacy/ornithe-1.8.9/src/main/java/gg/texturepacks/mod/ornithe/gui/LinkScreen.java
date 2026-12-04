package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.qr.QrCode;
import gg.texturepacks.mod.ornithe.Later;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.get.SignIn;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.input.Keyboard;

import java.util.UUID;

/**
 * Account linking popup with QR code, link code, Open browser, Copy code, and streamer-mode masking, on a flat
 * dark panel over the dimmed background.
 */
public final class LinkScreen extends Screen implements AuthService.Listener {
    private static final int ID_CANCEL = 0;
    private static final int ID_OPEN = 1;
    private static final int ID_COPY = 2;
    private static final int ID_SHOW = 3;
    private static final int ID_RETRY = 4;
    private static final int COLUMN_W = 200;
    private static final int GAP = 16;
    private static final int QUIET = 4;

    private final Screen parent;
    private final SignIn.Result result;
    private ButtonWidget openBrowser;
    private ButtonWidget copyCode;
    private ButtonWidget show;
    private ButtonWidget tryAgain;
    private AuthDtos.Link link;
    private boolean revealed;
    private String qrUrl;
    private QrCode qr;
    private boolean finished;
    private String error;
    private boolean listening;

    private int qrX;
    private int qrY;
    private int qrSide;
    private int colX;
    private int colY;
    private int codeY;
    private int codeScale = 2;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int waitY;

    public LinkScreen(Screen parent, SignIn.Result result) {
        this.parent = parent;
        this.result = result;
    }

    @Override
    public void init() {
        buttons.clear();
        buttons.add(new ButtonWidget(ID_CANCEL, width / 2 - 100, height - 26, 200, 20, Ui.tr("gui.cancel")));
        openBrowser = new ButtonWidget(ID_OPEN, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.open_browser"));
        copyCode = new ButtonWidget(ID_COPY, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.copy"));
        show = new ButtonWidget(ID_SHOW, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.show"));
        tryAgain = new ButtonWidget(ID_RETRY, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.try_again"));
        buttons.add(openBrowser);
        buttons.add(copyCode);
        buttons.add(show);
        buttons.add(tryAgain);
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && !listening) {
            listening = true;
            core.auth().addListener(this);
            onAuthState(core.auth().state());
        }
        refresh();
    }

    private boolean streamer() {
        PacksCore core = OrnitheClient.coreOrNull();
        return core != null && core.settings().streamerMode && !revealed;
    }

    private void restart() {
        PacksCore core = OrnitheClient.coreOrNull();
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
                PacksCore core = OrnitheClient.coreOrNull();
                boolean hide = core != null && core.settings().streamerMode;
                Toasts.show(user == null || hide ? Ui.tr("packs.link.linked") : Ui.tr("packs.link.linked_to", user));
                close();
                result.resumedAfterLink();
                result.signedIn();
                return;
            case ERROR:
                link = null;
                error = Ui.tr(AuthService.ERR_LINK_DENIED.equals(state.errorCode) ? "packs.link.denied" : "packs.link.expired");
                break;
            default:
                break;
        }
        refresh();
    }

    private void refresh() {
        if (openBrowser == null) return;
        boolean trusted = link != null && ModConfig.isTrustedLink(link.url);
        String url = trusted ? link.url : null;
        if (url == null ? qrUrl != null : !url.equals(qrUrl)) {
            qrUrl = url;
            qr = url == null ? null : QrCode.encode(url, QrCode.Level.M);
        }
        layout();
        updateVisibility();
    }

    private void updateVisibility() {
        boolean hasLink = link != null;
        boolean hide = streamer();
        openBrowser.active = qrUrl != null;
        copyCode.active = hasLink;
        copyCode.visible = !hide && error == null;
        show.visible = hide && hasLink;
        tryAgain.visible = error != null;
    }

    private void layout() {
        int top = 32 + 10;
        int bottom = height - 32 - 10;
        int contentH = Math.max(60, bottom - top);
        int modules = (qr == null ? 29 : qr.size) + 2 * QUIET;
        int max = Math.min(contentH, 160);
        qrSide = Math.max(1, max / modules) * modules;
        boolean twoColumns = width >= qrSide + GAP + COLUMN_W + 20;
        if (!twoColumns) qrSide = 0;
        int total = (twoColumns ? qrSide + GAP : 0) + COLUMN_W;
        int x0 = (width - total) / 2;
        codeScale = contentH >= 180 ? 3 : 2;
        int columnH = 24 + 8 + 10 + 9 * codeScale + 10 + 20 + 4 + 20 + 8 + 10;
        int y0 = top + Math.max(0, (contentH - Math.max(columnH, qrSide)) / 2);
        qrX = x0;
        qrY = y0 + Math.max(0, (columnH - qrSide) / 2);
        colX = twoColumns ? x0 + qrSide + GAP : x0;
        colY = twoColumns ? y0 + Math.max(0, (qrSide - columnH) / 2) : y0;
        int y = colY + 24 + 8;
        codeY = y + 10;
        show.x = colX;
        show.y = codeY;
        y = codeY + 9 * codeScale + 10;
        openBrowser.x = colX;
        openBrowser.y = y;
        y += 24;
        copyCode.x = colX;
        copyCode.y = y;
        tryAgain.x = colX;
        tryAgain.y = y;
        y += 28;
        waitY = y;
        panelX = x0 - 12;
        panelW = total + 24;
        panelY = Math.max(4, Math.min(colY, qrSide > 0 ? qrY : colY) - 28);
        panelH = Math.max(waitY + 10, qrSide > 0 ? qrY + qrSide : 0) + 10 - panelY;
    }

    @Override
    public void tick() {
        if (openBrowser != null) updateVisibility();
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        renderBackground();
        Ui.scrim(width, height);
        Ui.modal(panelX, panelY, panelW, panelH);
        Ui.modalTitle(Ui.tr("packs.link.title"), panelX, panelY);
        if (qrSide > 0) drawQr();
        Minecraft mc = Minecraft.getInstance();
        UUID id = mc.getSession().getProfile() == null ? null : mc.getSession().getProfile().getId();
        PacksGui.face(id, colX, colY, 24);
        Ui.text(mc.getSession().getUsername(), colX + 32, colY + 3, Ui.WHITE);
        Ui.text(Ui.tr("packs.link.minecraft_account"), colX + 32, colY + 14, Ui.GREY);
        Ui.text(Ui.tr("packs.link.code"), colX, codeY - 12, Ui.GREY);
        if (link != null && link.code != null && !streamer()) {
            GlStateManager.pushMatrix();
            GlStateManager.translatef(colX, codeY, 0);
            GlStateManager.scalef(codeScale, codeScale, 1);
            textRenderer.drawWithShadow(link.code, 0, 0, 0xFFFFFF);
            GlStateManager.popMatrix();
        } else if (link == null && error == null) {
            Ui.text(Ui.tr("packs.discover.loading"), colX, codeY + (9 * codeScale - 8) / 2, Ui.GREY);
        }
        if (error != null) Ui.text(error, colX, waitY, Ui.RED);
        else if (link != null) Ui.text(Ui.tr("packs.link.waiting"), colX, waitY, Ui.GREY);
        Ui.resetColor();
        super.render(mouseX, mouseY, partialTicks);
        if (copyCode.visible && copyCode.isHovered()) {
            renderTooltip(textRenderer.split(Ui.tr("packs.link.copy.tooltip"), 200), mouseX, mouseY);
        }
    }

    private void drawQr() {
        int x = qrX;
        int y = qrY;
        int side = qrSide;
        GuiElement.fill(x - 1, y - 1, x + side + 1, y + side + 1, 0xFF000000);
        if (streamer() || qr == null) {
            GuiElement.fill(x, y, x + side, y + side, Ui.PLACEHOLDER);
            return;
        }
        int modules = qr.size + 2 * QUIET;
        int px = Math.max(1, side / modules);
        int offset = (side - px * modules) / 2;
        GuiElement.fill(x, y, x + side, y + side, 0xFFFFFFFF);
        int ox = x + offset + QUIET * px;
        int oy = y + offset + QUIET * px;
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        GlStateManager.disableTexture();
        GlStateManager.color4f(0f, 0f, 0f, 1f);
        w.begin(7, DefaultVertexFormat.POSITION);
        for (int row = 0; row < qr.size; row++) {
            int run = -1;
            for (int col = 0; col <= qr.size; col++) {
                boolean dark = col < qr.size && qr.isDark(col, row);
                if (dark && run < 0) run = col;
                if (!dark && run >= 0) {
                    double x1 = ox + run * px, x2 = ox + col * px, y1 = oy + row * px, y2 = oy + (row + 1) * px;
                    w.vertex(x1, y2, 0.0D).nextVertex();
                    w.vertex(x2, y2, 0.0D).nextVertex();
                    w.vertex(x2, y1, 0.0D).nextVertex();
                    w.vertex(x1, y1, 0.0D).nextVertex();
                    run = -1;
                }
            }
        }
        t.end();
        GlStateManager.enableTexture();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    @Override
    protected void buttonClicked(ButtonWidget b) {
        switch (b.id) {
            case ID_CANCEL:
                cancel();
                break;
            case ID_OPEN:
                if (link != null) Ui.openLink(link.url);
                break;
            case ID_COPY:
                if (link != null && link.code != null) setClipboard(link.code);
                break;
            case ID_SHOW:
                revealed = true;
                refresh();
                break;
            case ID_RETRY:
                restart();
                break;
            default:
                break;
        }
    }

    @Override
    protected void keyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            cancel();
            return;
        }
        super.keyPressed(typedChar, keyCode);
    }

    private void cancel() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && !finished) core.auth().cancelLink();
        finished = true;
        close();
        result.failed(core == null ? null : core.auth().state());
    }

    private void close() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        listening = false;
        minecraft.openScreen(parent);
    }

    @Override
    public void removed() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        listening = false;
        if (!finished) {
            finished = true;
            if (core != null) core.auth().cancelLink();
            final AuthService.State state = core == null ? null : core.auth().state();
            Later.run(new Runnable() {
                @Override
                public void run() {
                    result.failed(state);
                }
            });
        }
    }
}
