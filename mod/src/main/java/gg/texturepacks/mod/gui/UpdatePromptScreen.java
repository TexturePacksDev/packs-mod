package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Popup shown once per session when a newer Packs release is available on Modrinth for the
 * running Minecraft version and loader: the popup title, the versions, a green Update button (the
 * one main action) and vanilla Skip and Later buttons.
 */
public final class UpdatePromptScreen extends PacksPopupScreen {
    private static final int MODAL_W = 300;
    private static final int PAD = 10;
    private static final int GAP = 8;
    /** The 1.5x popup title. */
    private static final int TITLE_H = 12;
    private static final int LINE = 11;
    private static final int BUTTON_H = 20;

    private final Screen parent;
    private final PacksCore core;
    private final UpdateChecker.UpdateInfo update;
    private final Component headline = Component.translatable("packs.update.headline");
    private final Component versions;
    private final List<FormattedCharSequence> detail = new ArrayList<FormattedCharSequence>();

    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;
    private int textY;

    public UpdatePromptScreen(Screen parent, PacksCore core, UpdateChecker.UpdateInfo update) {
        super(Component.translatable("packs.update.title"));
        this.parent = parent;
        this.core = core;
        this.update = update;
        MutableComponent v = Component.literal("v" + update.currentVersion).withColor(Colors.SECONDARY)
                .append(Component.literal("  ->  ").withColor(Colors.SECONDARY))
                .append(Component.literal("v" + update.latestVersion).withColor(Colors.SUCCESS));
        this.versions = v;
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
        if (modalW > 0 && modalH > 0) Theme.modalSurface(g, modalX, modalY, modalW, modalH, 0);
    }

    @Override
    protected int[] modalBounds() {
        return modalW > 0 && modalH > 0 ? new int[]{modalX, modalY, modalW, modalH} : null;
    }

    @Override
    protected void init() {
        initParent();
        buildModal();
    }

    private void buildModal() {
        clearWidgets();
        modalW = Math.min(MODAL_W, Math.max(200, width - 24));
        int innerW = modalW - 2 * PAD;
        detail.clear();
        detail.addAll(font.split(Component.translatable("packs.update.detail"), innerW));

        int textH = 2 * LINE + GAP + detail.size() * LINE - 2;
        modalH = PAD + TITLE_H + GAP + textH + GAP + BUTTON_H + GAP + BUTTON_H + PAD;
        modalX = (width - modalW) / 2;
        modalY = Math.max(6, (height - modalH) / 2);

        int x0 = modalX + PAD;
        textY = modalY + PAD + TITLE_H + GAP;
        int y = textY + textH + GAP;

        SleekButton open = new SleekButton(innerW, BUTTON_H, Component.translatable("packs.update.open"), Theme.Style.PRIMARY_GREEN, () -> {
            Links.openNow(update.url);
            onClose();
        });
        open.setPosition(x0, y);
        addRenderableWidget(open);
        y += BUTTON_H + GAP;

        int halfW = (innerW - GAP) / 2;
        SleekButton skip = new SleekButton(halfW, BUTTON_H, Component.translatable("packs.update.skip"), Theme.Style.SECONDARY, () -> {
            core.editSettings(s -> s.skippedUpdateVersion = update.latestVersion);
            onClose();
        });
        skip.setPosition(x0, y);
        addRenderableWidget(skip);
        SleekButton later = new SleekButton(innerW - halfW - GAP, BUTTON_H, Component.translatable("packs.update.later"),
                Theme.Style.SECONDARY, this::onClose);
        later.setPosition(x0 + halfW + GAP, y);
        addRenderableWidget(later);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (modalW <= 0) return;
        int x0 = modalX + PAD;
        Theme.modalTitle(g, x0, modalY + PAD, getTitle());
        int y = textY;
        g.text(headline, x0, y, Theme.TEXT_PRIMARY, true);
        y += LINE;
        g.text(versions, x0, y, Theme.TEXT_SECONDARY, true);
        y += LINE + GAP;
        for (int i = 0; i < detail.size(); i++) {
            g.text(detail.get(i), x0, y, Theme.TEXT_SECONDARY, true);
            y += LINE;
        }
    }

    @Override
    protected void repositionElements() {
        resizeParent();
        buildModal();
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
    }
}
