package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.ui.PackScreens;
import gg.texturepacks.mod.legacy.Later;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiButtonLanguage;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiOptionButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Ways into Packs on 1.8.9, all through Forge screen events (no mixins):
 * <ul>
 *   <li>Browse Packs in the vanilla Resource Packs screen: the footer row is found by the
 *       vanilla buttons' ids and types (Open Pack Folder id 2 and Done id 1, both
 *       GuiOptionButton), never by label or fixed offsets. Browse Packs goes under Done, starting
 *       after vanilla's "(Place resource pack files here)" line, without moving vanilla's buttons;
 *       when there is no room, a 20 px Packs icon button goes left of the row. If Packs changed
 *       the packs while the player was away, the Resource Packs screen they return to is a fresh
 *       one (vanilla's old lists would put the old selection back on Done);</li>
 *   <li>the same button on any screen a mod or custom client opens in its place, recognised by
 *       being opened instead of the vanilla one, or by its name. Nothing is expected of it: the
 *       button carries out its own press, is put back when the screen rebuilds its buttons, and is
 *       drawn and clicked by Packs when the screen does not use vanilla buttons;</li>
 *   <li>a Packs icon button on the title screen, mirroring the language button on the other side
 *       of the row (found by type GuiButtonLanguage and the Quit button's id);</li>
 *   <li>key B (rebindable, category Packs) in game and on the title, pause, options and resource
 *       packs screens, but not with Ctrl.</li>
 * </ul>
 */
public final class EntryPoints {
    public static final int BROWSE_ID = 0x7ac5;
    public static final int TITLE_ID = 0x7ac6;

    private final KeyBinding key;
    /** The button on each open screen (a client may set up screens it is not showing). */
    private static final Map<GuiScreen, EntryButton> placed = new WeakHashMap<GuiScreen, EntryButton>();
    /** Each Resource Packs screen's parent (vanilla keeps it private); a key here is one of them. */
    private static final Map<GuiScreen, GuiScreen> resourcePacksParents = new WeakHashMap<GuiScreen, GuiScreen>();
    private static WeakReference<GuiScreen> browsedFrom = new WeakReference<GuiScreen>(null);
    private static int reloadsAtBrowse;
    /** The vanilla Resource Packs screen being opened now: a screen set up in its place replaces it. */
    private static GuiScreen opening;

    public EntryPoints(KeyBinding key) {
        this.key = key;
    }

    /** The vanilla Resource Packs screen or whatever stands in for it. */
    public static boolean isResourcePacks(GuiScreen s) {
        if (s == null) return false;
        return s instanceof GuiScreenResourcePacks || resourcePacksParents.containsKey(s) || PackScreens.looksLikeOne(s.getClass().getName());
    }

    // ------------------------------------------------------------------ opening screens

    /**
     * Before the game opens a screen (first of all mods). Coming back from Packs to a Resource
     * Packs screen after Packs changed the packs gives a new one, because the old one still holds
     * the old lists and would put the old selection back.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onOpen(GuiOpenEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        opening = null;
        if (event.gui != null && event.gui == browsedFrom.get()) {
            browsedFrom = new WeakReference<GuiScreen>(null);
            GuiScreen parent = resourcePacksParents.get(event.gui);
            if (parent != null && LegacyApplier.get().reloads() != reloadsAtBrowse) {
                GuiScreen fresh = new GuiScreenResourcePacks(parent);
                resourcePacksParents.put(fresh, parent);
                event.gui = fresh;
                // A replacement takes the screen that is open as the one to go back to.
                mc.currentScreen = parent;
            }
        }
        if (event.gui instanceof GuiScreenResourcePacks) {
            if (!resourcePacksParents.containsKey(event.gui)) resourcePacksParents.put(event.gui, mc.currentScreen);
            opening = event.gui;
        }
    }

    // ------------------------------------------------------------------ the buttons

    @SubscribeEvent
    public void onInit(GuiScreenEvent.InitGuiEvent.Post event) {
        GuiScreen screen = event.gui;
        if (opening != null) {
            if (screen != opening && !PacksGui.isPacks(screen) && !(screen instanceof GuiYesNo) && !resourcePacksParents.containsKey(screen)) {
                resourcePacksParents.put(screen, resourcePacksParents.get(opening));
            }
            opening = null;
        }
        placed.remove(screen);
        place(screen, event.buttonList);
    }

    private static void place(GuiScreen screen, List<GuiButton> buttons) {
        EntryButton button = null;
        if (isResourcePacks(screen)) button = browse(screen, buttons);
        else if (screen instanceof GuiMainMenu) button = titleIcon(screen, buttons);
        if (button == null) return;
        placed.put(screen, button);
        buttons.add(button);
    }

    private static EntryButton browse(GuiScreen screen, List<GuiButton> buttons) {
        String label = Ui.tr("packs.browse");
        GuiButton folder = null;
        GuiButton done = null;
        for (GuiButton b : buttons) {
            if (!(b instanceof GuiOptionButton)) continue;
            if (b.id == 2) folder = b;
            else if (b.id == 1) done = b;
        }
        if (screen instanceof GuiScreenResourcePacks && folder != null && done != null && folder.yPosition == done.yPosition) {
            // Vanilla's own buttons stay where they are (its "Place resource pack files here" line is
            // drawn under Open Pack Folder at a fixed spot). Browse Packs takes the free place under
            // Done, the same size; when the window is too short for that row, a 20 px Packs icon
            // button goes left of the row.
            int belowY = done.yPosition + done.height + 4;
            // Vanilla centres its hint at width / 2 - 77 on the row under the buttons: start after it.
            int hintRight = screen.width / 2 - 77 + Ui.width(I18n.format("resourcePack.folderInfo")) / 2;
            int bx = Math.max(done.xPosition, hintRight + 4);
            int bw = done.xPosition + done.width - bx;
            if (belowY + 20 <= screen.height - 2 && bw >= Math.max(80, Ui.width(label) + 16)) {
                return new EntryButton(screen, BROWSE_ID, bx, belowY, bw, 20, label, false);
            }
            int left = Math.min(folder.xPosition, done.xPosition);
            return new EntryButton(screen, BROWSE_ID, Math.max(2, left - 24), folder.yPosition, 20, 20, null, true);
        }
        List<PackScreens.Box> taken = boxes(buttons);
        int full = EntryButton.widthOf(label);
        PackScreens.Box box = taken.isEmpty() ? PackScreens.corner(screen.getClass().getName(), screen.width, full)
                : PackScreens.header(screen.width, screen.height, taken, Ui.width(I18n.format("resourcePack.title")), full, 20);
        return new EntryButton(screen, BROWSE_ID, box.x, box.y, box.w, box.h, box.w > 20 ? label : null, true);
    }

    private static EntryButton titleIcon(GuiScreen screen, List<GuiButton> buttons) {
        GuiButton quit = null;
        boolean language = false;
        for (GuiButton b : buttons) {
            if (b.id == 4) quit = b;
            if (b instanceof GuiButtonLanguage) language = true;
        }
        if (quit == null || !language) return null;
        // Beside Quit, or the next free place to the right when another mod is there.
        for (int x = quit.xPosition + quit.width + 4; x + 20 <= screen.width - 2; x += 24) {
            PackScreens.Box box = new PackScreens.Box(x, quit.yPosition, 20, 20);
            boolean free = true;
            for (PackScreens.Box b : boxes(buttons)) free &= !box.touches(b);
            if (free) return new EntryButton(screen, TITLE_ID, x, quit.yPosition, 20, 20, null, true);
        }
        return null;
    }

    private static List<PackScreens.Box> boxes(List<GuiButton> buttons) {
        List<PackScreens.Box> taken = new ArrayList<PackScreens.Box>();
        for (GuiButton b : buttons) {
            if (b.visible) taken.add(new PackScreens.Box(b.xPosition, b.yPosition, b.width, b.height));
        }
        return taken;
    }

    /** The button on a screen, or null (for tests). */
    public static GuiButton buttonForTest(GuiScreen screen) {
        return placed.get(screen);
    }

    /** At the end of the tick, so the screen is done with the click before it is replaced. */
    static void press(final GuiScreen screen) {
        Later.run(new Runnable() {
            @Override
            public void run() {
                if (Minecraft.getMinecraft().currentScreen == screen) browseFrom(screen);
            }
        });
    }

    private static void browseFrom(GuiScreen screen) {
        if (isResourcePacks(screen)) {
            browsedFrom = new WeakReference<GuiScreen>(screen);
            reloadsAtBrowse = LegacyApplier.get().reloads();
        }
        LegacyClient.openScreen(screen);
    }

    // ------------------------------------------------------------------ frames

    /** Before the screen draws its buttons: a screen that rebuilt them gets ours again. */
    @SubscribeEvent
    public void beforeDraw(GuiScreenEvent.DrawScreenEvent.Pre event) {
        EntryButton b = placed.get(event.gui);
        if (b == null) return;
        b.drawn = false;
        List<GuiButton> buttons = ReflectionHelper.getPrivateValue(GuiScreen.class, event.gui, "buttonList", "field_146292_n");
        if (buttons != null && !buttons.contains(b)) place(event.gui, buttons);
    }

    /** After the screen drew itself: the button when the screen did not draw it, and the icon's tooltip. */
    @SubscribeEvent
    public void onDraw(GuiScreenEvent.DrawScreenEvent.Post event) {
        EntryButton b = placed.get(event.gui);
        if (b == null) return;
        b.overlay = !b.drawn && isResourcePacks(event.gui);
        boolean tooltip = b.iconOnly() && b.contains(event.mouseX, event.mouseY);
        if (!b.overlay && !tooltip) return;
        GlStateManager.disableDepth();
        if (b.overlay) b.drawButton(Minecraft.getMinecraft(), event.mouseX, event.mouseY);
        if (tooltip) {
            String text = Ui.tr(b.id == BROWSE_ID ? "packs.browse" : "packs.title.button");
            int w = Ui.width(text) + 8;
            int x = Math.min(event.mouseX + 12, event.gui.width - w - 4);
            int y = Math.max(4, event.mouseY - 12);
            Ui.tooltipPanel(x - 4, y - 4, w, 16);
            Ui.text(text, x, y, Ui.WHITE);
        }
        GlStateManager.enableDepth();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    /** The click on a button Packs draws, before the screen sees it. */
    @SubscribeEvent
    public void onClick(GuiScreenEvent.MouseInputEvent.Pre event) {
        EntryButton b = placed.get(event.gui);
        if (b == null || !b.overlay || Mouse.getEventButton() != 0 || !Mouse.getEventButtonState()) return;
        Minecraft mc = Minecraft.getMinecraft();
        int mouseX = Mouse.getEventX() * event.gui.width / mc.displayWidth;
        int mouseY = event.gui.height - Mouse.getEventY() * event.gui.height / mc.displayHeight - 1;
        if (!b.mousePressed(mc, mouseX, mouseY)) return;
        b.playPressSound(mc.getSoundHandler());
        event.setCanceled(true);
    }

    // ------------------------------------------------------------------ key in menus

    @SubscribeEvent
    public void onKey(GuiScreenEvent.KeyboardInputEvent.Post event) {
        int code = key.getKeyCode();
        if (code <= 0 || !Keyboard.getEventKeyState() || Keyboard.getEventKey() != code) return;
        open(event.gui);
    }

    /** The Packs key bound to a mouse button (1.8.9 stores those as button - 100). */
    @SubscribeEvent
    public void onMouse(GuiScreenEvent.MouseInputEvent.Post event) {
        int code = key.getKeyCode();
        // Left and right click stay clicks: only the other buttons (middle, side) open Packs here.
        if (code >= 0 || code + 100 < 2 || !Mouse.getEventButtonState() || Mouse.getEventButton() != code + 100) return;
        open(event.gui);
    }

    private static void open(GuiScreen s) {
        if (GuiScreen.isCtrlKeyDown()) return;
        if (s instanceof GuiMainMenu || s instanceof GuiIngameMenu || s instanceof GuiOptions || s instanceof GuiScreenResourcePacks) {
            if (Minecraft.getMinecraft().currentScreen == s) browseFrom(s);
        }
    }
}
