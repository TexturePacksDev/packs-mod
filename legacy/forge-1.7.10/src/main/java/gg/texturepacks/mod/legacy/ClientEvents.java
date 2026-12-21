package gg.texturepacks.mod.legacy;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.gui.EntryPoints;
import gg.texturepacks.mod.legacy.gui.PacksGui;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.gui.Tex;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.UpdatePromptScreen;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import gg.texturepacks.mod.legacy.social.LookAtCard;
import gg.texturepacks.mod.legacy.social.Presence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

/**
 * Client-only Forge/FML event handlers for Minecraft 1.7.10. Kept out of {@link PacksLegacyMod}
 * so dedicated servers scanning the {@code @Mod} class never load client-only classes such as
 * {@link RenderGameOverlayEvent} or {@link Minecraft}.
 */
public final class ClientEvents {
    private static final int PREWARM_IDLE_TICKS = 40;

    private final KeyBinding openKey;
    private final EntryPoints entryPoints;
    private final DevHooks dev;
    private int titleIdleTicks;
    private boolean packsOpen;

    ClientEvents(KeyBinding openKey, EntryPoints entryPoints, DevHooks dev) {
        this.openKey = openKey;
        this.entryPoints = entryPoints;
        this.dev = dev;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            // Drain main-thread callbacks before reload execution and input handling.
            LegacyMainThread.drain();
            // A reload armed last tick (its Applying frame has been shown) runs here, before input.
            LegacyApplier.get().tickStart();
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Later.drain();
        if (entryPoints != null) entryPoints.onClientTickEnd(mc);
        KeyCheck.tick(openKey);
        Presence.tick(mc);
        LookAtCard.tick(mc);
        while (openKey.isPressed()) {
            // With the look-at card showing, B opens that player's pack instead of the catalog.
            if (mc.currentScreen == null && !GuiScreen.isCtrlKeyDown() && !LookAtCard.openIfShowing(mc)) LegacyClient.openScreen();
        }
        LegacyApplier.get().tick();
        // A vanilla question asked from Packs (open a link, delete, an old pack) keeps Packs open.
        boolean open = PacksGui.isPacks(mc.currentScreen) || (packsOpen && mc.currentScreen instanceof GuiYesNo);
        if (packsOpen && !open) Tex.get().trim(Tex.KEEP_ON_CLOSE);
        packsOpen = open;
        // The one start-up task: after the title screen has been idle for 2 s, warm the config, the
        // home lists and the first thumbnails, so the first open paints from cache.
        if (mc.currentScreen instanceof GuiMainMenu) {
            if (++titleIdleTicks == PREWARM_IDLE_TICKS) LegacyClient.prewarm();
        } else if (titleIdleTicks < PREWARM_IDLE_TICKS) {
            titleIdleTicks = 0;
        }
        if (dev == null && (mc.currentScreen instanceof GuiMainMenu || mc.currentScreen instanceof PacksScreen)) {
            PacksCore core = LegacyClient.coreOrNull();
            if (core != null) {
                core.updates().checkAsync();
                UpdateChecker.UpdateInfo update = core.updates().shouldPrompt(core.settings());
                if (update != null) {
                    core.updates().markPrompted();
                    mc.displayGuiScreen(new UpdatePromptScreen(mc.currentScreen, core, update));
                }
            }
        }
        if (dev != null) dev.tick(mc);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            Tex.get().beginFrame();
        } else {
            LegacyApplier.get().renderOverlay();
            Toasts.render();
            if (dev != null) dev.afterFrame();
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type == RenderGameOverlayEvent.ElementType.ALL) LookAtCard.render(event.resolution);
    }
}
