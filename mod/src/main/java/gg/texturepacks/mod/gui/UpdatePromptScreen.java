package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.gui.compat.PacksPopupScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Clean modal popup shown once per session when a newer Packs release is available on Modrinth
 * for the running Minecraft version and loader.
 */
public final class UpdatePromptScreen extends PacksPopupScreen {
    private static final int CONTENT_W = 240;
    private static final int BUTTON_GAP = 6;

    private final Screen parent;
    private final PacksCore core;
    private final UpdateChecker.UpdateInfo update;
    private LinearLayout layout = LinearLayout.vertical();

    public UpdatePromptScreen(Screen parent, PacksCore core, UpdateChecker.UpdateInfo update) {
        super(Component.translatable("packs.update.title"));
        this.parent = parent;
        this.core = core;
        this.update = update;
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
        layout = LinearLayout.vertical();
        layout.spacing(8).defaultCellSetting().alignHorizontallyCenter();

        layout.addChild(new StringWidget(getTitle().copy().withStyle(ChatFormatting.BOLD), font));
        layout.addChild(new StringWidget(Component.translatable("packs.update.headline").withColor(Colors.TEXT), font));

        MutableComponent versions = Component.literal("v" + update.currentVersion).withColor(Colors.SECONDARY)
                .append(Component.literal("  ->  ").withColor(Colors.SECONDARY))
                .append(Component.literal("v" + update.latestVersion).withColor(Colors.SUCCESS));
        layout.addChild(new StringWidget(versions, font));
        layout.addChild(new StringWidget(Component.translatable("packs.update.detail").withColor(Colors.SECONDARY), font));

        int panelW = Math.max(CONTENT_W, Math.min(300, width - 64));
        int halfW = (panelW - BUTTON_GAP) / 2;

        layout.addChild(Button.builder(Component.translatable("packs.update.open"), b -> {
            Links.openNow(update.url);
            onClose();
        }).width(panelW).build());

        LinearLayout secondary = LinearLayout.horizontal().spacing(BUTTON_GAP);
        secondary.addChild(Button.builder(Component.translatable("packs.update.skip"), b -> {
            core.editSettings(s -> s.skippedUpdateVersion = update.latestVersion);
            onClose();
        }).width(halfW).build());
        secondary.addChild(Button.builder(Component.translatable("packs.update.later"), b -> onClose()).width(halfW).build());
        layout.addChild(secondary);

        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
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
}
