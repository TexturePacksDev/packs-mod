package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.Sharing;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Packs Settings popup (also the Mod Menu / NeoForge configure screen, then over vanilla's menu
 * background): ON/OFF rows for Icons on Players, Look-at Card and Share My Pack, Safe Mode recovery
 * when active, and Done.
 */
public final class PacksSettingsScreen extends PacksPopupScreen {
    private static final int MODAL_W = 340;
    private static final int PAD = 10;
    private static final int BUTTON_H = 20;
    private static final int ROW_GAP = 4;
    /** Space between the title, the option rows and the footer buttons. */
    private static final int GAP = 8;
    /** The 1.5x popup title. */
    private static final int TITLE_H = 12;
    private static final int CLOSE = 14;

    private final Screen parent;
    private final List<AbstractWidget> options = new ArrayList<AbstractWidget>();
    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;
    private final Component loadingText = Component.translatable("packs.discover.loading");

    public PacksSettingsScreen(Screen parent) {
        super(Component.translatable("packs.settings.title"));
        this.parent = parent;
    }

    @Override
    protected Screen popupParent() {
        return parent instanceof PacksScreen ? parent : null;
    }

    @Override
    protected Layout popupLayout() {
        return null;
    }

    /** Opened on its own (Mod Menu), the popup sits on vanilla's menu background. */
    @Override
    protected void drawMenuBackground(Gfx g) {
        if (popupParent() == null) menuBackground(0, 0, width, height);
    }

    @Override
    protected void drawPopupChrome(Gfx g) {
        if (modalW > 0 && modalH > 0) {
            Theme.modalSurface(g, modalX, modalY, modalW, modalH, 0);
        }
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
        options.clear();
        PacksCore core = PacksClient.coreOrNull();
        modalW = Math.min(MODAL_W, Math.max(240, width - 24));
        int innerW = modalW - 2 * PAD;
        int rowH = height >= 260 ? 32 : 22;

        if (core == null) {
            modalH = PAD + TITLE_H + GAP + 12 + GAP + BUTTON_H + PAD;
            placeModal();
            SleekButton done = new SleekButton(innerW, BUTTON_H, CommonComponents.GUI_DONE, Theme.Style.SECONDARY, this::onClose);
            done.setPosition(modalX + PAD, modalY + modalH - PAD - BUTTON_H);
            addRenderableWidget(done);
            PacksClient.whenReady(() -> {
                if (Screens.current(minecraft) == this) rebuildWidgets();
            });
            return;
        }

        Settings s = core.settings();
        SleekToggle showIcons = new SleekToggle(innerW, rowH,
                Component.translatable("packs.settings.show_icons"),
                Component.translatable("packs.settings.show_icons.tooltip"),
                s.showIconsOnOthers, v -> {
            core.editSettings(st -> st.showIconsOnOthers = v);
            Badges.clear();
        });
        showIcons.setTooltip(Tooltip.create(Component.translatable("packs.settings.show_icons.tooltip")));
        options.add(showIcons);

        SleekToggle lookCard = new SleekToggle(innerW, rowH,
                Component.translatable("packs.settings.look_card"),
                Component.translatable("packs.settings.look_card.tooltip"),
                s.lookAtCard, v -> core.editSettings(st -> st.lookAtCard = v));
        lookCard.setTooltip(Tooltip.create(Component.translatable("packs.settings.look_card.tooltip")));
        options.add(lookCard);

        SleekToggle sharePack = new SleekToggle(innerW, rowH,
                Component.translatable("packs.settings.share_pack"),
                Component.translatable("packs.settings.share_pack.tooltip"),
                s.sharePack, Sharing::set);
        sharePack.setTooltip(Tooltip.create(Component.translatable("packs.settings.share_pack.tooltip")));
        options.add(sharePack);

        SleekButton safeBtn = null;
        if (SafeMode.on() || SafeMode.restartNeeded()) {
            safeBtn = new SleekButton(innerW, BUTTON_H,
                    Component.translatable(SafeMode.on() ? "packs.settings.safe_mode.leave" : "packs.settings.safe_mode.restart"),
                    Theme.Style.GOLD, () -> {
                SafeMode.clear();
                Narration.say(Component.translatable("packs.settings.safe_mode.restart"));
                rebuildWidgets();
            });
            safeBtn.active = SafeMode.on();
            safeBtn.setTooltip(Tooltip.create(Component.translatable("packs.settings.safe_mode.tooltip")));
            options.add(safeBtn);
        }

        int rowsH = 0;
        for (AbstractWidget w : options) rowsH += w.getHeight();
        rowsH += Math.max(0, options.size() - 1) * ROW_GAP;
        modalH = PAD + TITLE_H + GAP + rowsH + GAP + BUTTON_H + PAD;
        placeModal();

        int x0 = modalX + PAD;
        int y = modalY + PAD;

        SleekButton close = new SleekButton(CLOSE, CLOSE, Component.literal("\u2715"), Theme.Style.GHOST, this::onClose);
        close.setPosition(modalX + modalW - CLOSE - 6, modalY + 6);
        addRenderableWidget(close);
        y += TITLE_H + GAP;

        for (AbstractWidget w : options) {
            w.setPosition(x0, y);
            w.setWidth(innerW);
            addRenderableWidget(w);
            y += w.getHeight() + ROW_GAP;
        }
        y += GAP - ROW_GAP;

        SleekButton done = new SleekButton(innerW, BUTTON_H, CommonComponents.GUI_DONE,
                Theme.Style.SECONDARY, this::onClose);
        done.setPosition(x0, y);
        addRenderableWidget(done);
    }

    /** Centred; over the Packs screen it stays between the header and the footer when the window allows. */
    private void placeModal() {
        modalX = (width - modalW) / 2;
        int top = 6;
        int bottom = height - 6;
        if (popupParent() != null && modalH <= height - PacksScreen.HEADER_H - PacksScreen.FOOTER_H - 12) {
            top = PacksScreen.HEADER_H + 6;
            bottom = height - PacksScreen.FOOTER_H - 6;
        }
        modalY = Math.max(top, top + (bottom - top - modalH) / 2);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        Theme.modalTitle(g, modalX + PAD, modalY + PAD, getTitle());
        if (PacksClient.coreOrNull() == null) {
            g.centeredText(loadingText, modalX + modalW / 2, modalY + PAD + TITLE_H + GAP, Theme.TEXT_SECONDARY);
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

    @Override
    public void onFilesDrop(List<Path> paths) {
        Drops.onDrop(this, paths);
    }

    /** The option widgets in list order (tests: narration and layout checks). */
    public List<AbstractWidget> optionWidgets() {
        return new ArrayList<AbstractWidget>(options);
    }
}
