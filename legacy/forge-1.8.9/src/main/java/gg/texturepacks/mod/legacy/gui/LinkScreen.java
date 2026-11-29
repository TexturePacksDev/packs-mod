package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.qr.QrCode;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.get.SignIn;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.UUID;

/**
 * Linking a Minecraft account on 1.8.9 (SPEC section 4): the player's face and name, the link
 * code in large text, Open browser, Copy code, a QR code of the link (whole pixels per module),
 * and "Waiting for the browser...". The core long-polls; when the browser approves, the screen
 * closes by itself with a "Linked to" note and the action that needed the account continues.
 * Streamer mode hides the code and the QR code behind Show code.
 */
public final class LinkScreen extends GuiScreen implements AuthService.Listener {
    private static final int ID_CANCEL = 0;
    private static final int ID_OPEN = 1;
    private static final int ID_COPY = 2;
    private static final int ID_SHOW = 3;
    private static final int ID_RETRY = 4;
    private static final int COLUMN_W = 200;
    private static final int GAP = 16;
    private static final int QUIET = 4;

    private final GuiScreen parent;
    private final SignIn.Result result;
    private GuiButton openBrowser;
    private GuiButton copyCode;
    private GuiButton show;
    private GuiButton tryAgain;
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
    private int waitY;

    public LinkScreen(GuiScreen parent, SignIn.Result result) {
        this.parent = parent;
        this.result = result;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        buttonList.add(new GuiButton(ID_CANCEL, width / 2 - 100, height - 26, 200, 20, Ui.tr("gui.cancel")));
        openBrowser = new GuiButton(ID_OPEN, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.open_browser"));
        copyCode = new GuiButton(ID_COPY, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.copy"));
        show = new GuiButton(ID_SHOW, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.show"));
        tryAgain = new GuiButton(ID_RETRY, 0, 0, COLUMN_W, 20, Ui.tr("packs.link.try_again"));
        buttonList.add(openBrowser);
        buttonList.add(copyCode);
        buttonList.add(show);
        buttonList.add(tryAgain);
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && !listening) {
            listening = true;
            core.auth().addListener(this);
            onAuthState(core.auth().state());
        }
        refresh();
    }

    private boolean streamer() {
        PacksCore core = LegacyClient.coreOrNull();
        return core != null && core.settings().streamerMode && !revealed;
    }

    private void restart() {
        PacksCore core = LegacyClient.coreOrNull();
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
                PacksCore core = LegacyClient.coreOrNull();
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
        openBrowser.enabled = qrUrl != null;
        copyCode.enabled = hasLink;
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
        show.xPosition = colX;
        show.yPosition = codeY;
        y = codeY + 9 * codeScale + 10;
        openBrowser.xPosition = colX;
        openBrowser.yPosition = y;
        y += 24;
        copyCode.xPosition = colX;
        copyCode.yPosition = y;
        tryAgain.xPosition = colX;
        tryAgain.yPosition = y;
        y += 28;
        waitY = y;
    }

    @Override
    public void updateScreen() {
        if (openBrowser != null) updateVisibility();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, Ui.tr("packs.link.title"), width / 2, 15, 0xFFFFFF);
        if (qrSide > 0) drawQr();
        Minecraft mc = Minecraft.getMinecraft();
        UUID id = mc.getSession().getProfile() == null ? null : mc.getSession().getProfile().getId();
        PacksGui.face(id, colX, colY, 24);
        Ui.text(mc.getSession().getUsername(), colX + 32, colY + 3, Ui.WHITE);
        Ui.text(Ui.tr("packs.link.minecraft_account"), colX + 32, colY + 14, Ui.GREY);
        Ui.text(Ui.tr("packs.link.code"), colX, codeY - 12, Ui.GREY);
        if (link != null && link.code != null && !streamer()) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(colX, codeY, 0);
            GlStateManager.scale(codeScale, codeScale, 1);
            fontRendererObj.drawStringWithShadow(link.code, 0, 0, 0xFFFFFF);
            GlStateManager.popMatrix();
        } else if (link == null && error == null) {
            Ui.text(Ui.tr("packs.discover.loading"), colX, codeY + (9 * codeScale - 8) / 2, Ui.GREY);
        }
        if (error != null) Ui.text(error, colX, waitY, Ui.RED);
        else if (link != null) Ui.text(Ui.tr("packs.link.waiting"), colX, waitY, Ui.GREY);
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (copyCode.visible && copyCode.isMouseOver()) {
            drawHoveringText(fontRendererObj.listFormattedStringToWidth(Ui.tr("packs.link.copy.tooltip"), 200), mouseX, mouseY);
        }
    }

    /** Black modules on white with the 4 module quiet zone, whole pixels per module, a black frame. */
    private void drawQr() {
        int x = qrX;
        int y = qrY;
        int side = qrSide;
        Gui.drawRect(x - 1, y - 1, x + side + 1, y + side + 1, 0xFF000000);
        if (streamer() || qr == null) {
            Gui.drawRect(x, y, x + side, y + side, Cards.PLACEHOLDER);
            return;
        }
        int modules = qr.size + 2 * QUIET;
        int px = Math.max(1, side / modules);
        int offset = (side - px * modules) / 2;
        Gui.drawRect(x, y, x + side, y + side, 0xFFFFFFFF);
        int ox = x + offset + QUIET * px;
        int oy = y + offset + QUIET * px;
        // Every dark run of a row as one quad, all in a single draw call.
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        GlStateManager.disableTexture2D();
        GlStateManager.color(0f, 0f, 0f, 1f);
        w.begin(7, DefaultVertexFormats.POSITION);
        for (int row = 0; row < qr.size; row++) {
            int run = -1;
            for (int col = 0; col <= qr.size; col++) {
                boolean dark = col < qr.size && qr.isDark(col, row);
                if (dark && run < 0) run = col;
                if (!dark && run >= 0) {
                    double x1 = ox + run * px, x2 = ox + col * px, y1 = oy + row * px, y2 = oy + (row + 1) * px;
                    w.pos(x1, y2, 0.0D).endVertex();
                    w.pos(x2, y2, 0.0D).endVertex();
                    w.pos(x2, y1, 0.0D).endVertex();
                    w.pos(x1, y1, 0.0D).endVertex();
                    run = -1;
                }
            }
        }
        t.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        switch (b.id) {
            case ID_CANCEL:
                cancel();
                break;
            case ID_OPEN:
                if (link != null) Ui.openLink(link.url);
                break;
            case ID_COPY:
                if (link != null && link.code != null) setClipboardString(link.code);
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

    /** Smoke clicks: the shown code, whether it is revealed, and the link page. */
    public String codeForSmoke() {
        return link == null ? null : link.code;
    }

    public boolean revealedForSmoke() {
        return revealed;
    }

    public String urlForSmoke() {
        return link == null ? null : link.url;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            cancel();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void cancel() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && !finished) core.auth().cancelLink();
        finished = true;
        close();
        result.failed(core == null ? null : core.auth().state());
    }

    private void close() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        listening = false;
        mc.displayGuiScreen(parent);
    }

    /** Replaced by another screen without Cancel: the waiting action hears it (a Get never hangs). */
    @Override
    public void onGuiClosed() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
        listening = false;
        if (!finished) {
            finished = true;
            if (core != null) core.auth().cancelLink();
            final AuthService.State state = core == null ? null : core.auth().state();
            // After the screen change finished, never in the middle of it.
            gg.texturepacks.mod.legacy.Later.run(new Runnable() {
                @Override
                public void run() {
                    result.failed(state);
                }
            });
        }
    }
}
