package gg.texturepacks.mod.legacy.gui;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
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
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Ways into Packs on 1.7.10, all through Forge screen events (no mixins):
 * <ul>
 *   <li>Browse Packs in the vanilla Resource Packs screen: the footer row is found by the
 *       vanilla buttons' ids and types (Open Pack Folder id 2 and Done id 1, both
 *       GuiOptionButton), never by label or fixed offsets. Browse Packs goes under Done, starting
 *       after vanilla's "(Place resource pack files here)" line, without moving vanilla's buttons;
 *       when there is no room, a 20 px Packs icon button goes left of the row. If Packs changed
 *       the packs while the player was away, the Resource Packs screen they return to is a fresh
 *       one (vanilla's old lists would put the old selection back on Done);</li>
 *   <li>a Packs icon button on the title screen, mirroring the language button on the other side
 *       of the row (found by type GuiButtonLanguage and the Quit button's id);</li>
 *   <li>key B (rebindable, category Packs) in game and on the title, pause, options and resource
 *       packs screens, but not with Ctrl (polled on client tick end because Forge 1.7.10 has no
 *       GuiScreenEvent.KeyboardInputEvent or MouseInputEvent).</li>
 * </ul>
 */
public final class EntryPoints {
    public static final int BROWSE_ID = 0x7ac5;
    public static final int TITLE_ID = 0x7ac6;

    private final KeyBinding key;
    private boolean wasOpenKeyDown;
    /** The icon button added to the current screen (for its tooltip), and that screen. */
    private static GuiButton iconButton;
    /** Weak, so a closed screen is never kept alive by this class. */
    private static WeakReference<GuiScreen> iconScreen = new WeakReference<GuiScreen>(null);

    public EntryPoints(KeyBinding key) {
        this.key = key;
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public void onInit(GuiScreenEvent.InitGuiEvent.Post event) {
        iconButton = null;
        iconScreen = new WeakReference<GuiScreen>(event.gui);
        if (event.gui instanceof GuiScreenResourcePacks) addBrowse(event.gui, event.buttonList);
        else if (event.gui instanceof GuiMainMenu) addTitleIcon(event.buttonList);
    }

    private static void addBrowse(GuiScreen screen, List buttons) {
        GuiButton folder = null;
        GuiButton done = null;
        for (Object o : buttons) {
            GuiButton b = (GuiButton) o;
            if (!(b instanceof GuiOptionButton)) continue;
            if (b.id == 2) folder = b;
            else if (b.id == 1) done = b;
        }
        if (folder == null || done == null || folder.yPosition != done.yPosition) return;
        // Vanilla's own buttons stay where they are (its "Place resource pack files here" line is
        // drawn under Open Pack Folder at a fixed spot). Browse Packs takes the free place under
        // Done, the same size; when the window is too short for that row, a 20 px Packs icon
        // button goes left of the row.
        int belowY = done.yPosition + done.height + 4;
        // Vanilla centres its hint at width / 2 - 77 on the row under the buttons: start after it.
        int hintRight = screen.width / 2 - 77 + Ui.width(I18n.format("resourcePack.folderInfo")) / 2;
        int bx = Math.max(done.xPosition, hintRight + 4);
        int bw = done.xPosition + done.width - bx;
        GuiButton browse;
        if (belowY + 20 <= screen.height - 2 && bw >= Math.max(80, Ui.width(Ui.tr("packs.browse")) + 16)) {
            browse = new GuiButton(BROWSE_ID, bx, belowY, bw, 20, Ui.tr("packs.browse"));
        } else {
            int left = Math.min(folder.xPosition, done.xPosition);
            browse = new IconButton(BROWSE_ID, Math.max(2, left - 24), folder.yPosition);
            iconButton = browse;
        }
        addButton(buttons, browse);
    }

    private static void addTitleIcon(List buttons) {
        GuiButton quit = null;
        boolean language = false;
        for (Object o : buttons) {
            GuiButton b = (GuiButton) o;
            if (b.id == 4) quit = b;
            if (b instanceof GuiButtonLanguage) language = true;
        }
        if (quit == null || !language) return;
        iconButton = new IconButton(TITLE_ID, quit.xPosition + quit.width + 4, quit.yPosition);
        addButton(buttons, iconButton);
    }

    @SuppressWarnings("unchecked")
    private static void addButton(List buttons, GuiButton button) {
        buttons.add(button);
    }

    /** Each Resource Packs screen's parent (vanilla keeps it private), and the one Browse Packs left. */
    private static final Map<GuiScreen, GuiScreen> resourcePacksParents = new WeakHashMap<GuiScreen, GuiScreen>();
    private static WeakReference<GuiScreen> browsedFrom = new WeakReference<GuiScreen>(null);
    private static int reloadsAtBrowse;

    @SubscribeEvent
    public void onOpen(GuiOpenEvent event) {
        if (!(event.gui instanceof GuiScreenResourcePacks)) return;
        GuiScreen current = Minecraft.getMinecraft().currentScreen;
        if (event.gui == browsedFrom.get()) {
            browsedFrom = new WeakReference<GuiScreen>(null);
            GuiScreen known = resourcePacksParents.get(event.gui);
            if (known != null && LegacyApplier.get().reloads() != reloadsAtBrowse) {
                // Packs changed the packs meanwhile: vanilla's screen still holds the old lists and
                // would put the old selection back on Done. A fresh one shows what is on now.
                GuiScreen fresh = new GuiScreenResourcePacks(known);
                resourcePacksParents.put(fresh, known);
                event.gui = fresh;
            }
            return;
        }
        if (!resourcePacksParents.containsKey(event.gui)) resourcePacksParents.put(event.gui, current);
    }

    @SubscribeEvent
    public void onAction(GuiScreenEvent.ActionPerformedEvent.Post event) {
        if (event.button.id == BROWSE_ID && event.gui instanceof GuiScreenResourcePacks) {
            browsedFrom = new WeakReference<GuiScreen>(event.gui);
            reloadsAtBrowse = LegacyApplier.get().reloads();
            LegacyClient.openScreen(event.gui);
        } else if (event.button.id == TITLE_ID && event.gui instanceof GuiMainMenu) {
            LegacyClient.openScreen(event.gui);
        }
    }

    @SubscribeEvent
    public void onDraw(GuiScreenEvent.DrawScreenEvent.Post event) {
        // Tooltip for the icon button (it has no label), as a vanilla tooltip.
        GuiButton b = iconButton;
        if (b == null || iconScreen.get() != event.gui || !b.visible || !b.func_146115_a()) return;
        String text = Ui.tr(b.id == BROWSE_ID ? "packs.browse" : "packs.title.button");
        int w = Ui.width(text) + 8;
        int x = Math.min(event.mouseX + 12, event.gui.width - w - 4);
        int y = Math.max(4, event.mouseY - 12);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        Ui.tooltipPanel(x - 4, y - 4, w, 16);
        Ui.text(text, x, y, Ui.WHITE);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    /**
     * Forge 10.13.4.1614 has no GuiScreenEvent.KeyboardInputEvent or MouseInputEvent.
     * Called on ClientTickEvent.Phase.END to detect a rising edge on the Packs key on
     * eligible menu screens.
     */
    public void onClientTickEnd(Minecraft mc) {
        int code = key.getKeyCode();
        boolean down = false;
        if (code > 0 && code < Keyboard.KEYBOARD_SIZE) {
            down = Keyboard.isCreated() && Keyboard.isKeyDown(code);
        } else if (code < 0 && code + 100 >= 2) {
            // Left and right click stay clicks: only the other buttons (middle, side) open Packs here.
            int button = code + 100;
            down = Mouse.isCreated() && button < Mouse.getButtonCount() && Mouse.isButtonDown(button);
        }
        boolean rising = down && !wasOpenKeyDown;
        wasOpenKeyDown = down;
        GuiScreen s = mc.currentScreen;
        if (!(s instanceof GuiMainMenu || s instanceof GuiIngameMenu || s instanceof GuiOptions || s instanceof GuiScreenResourcePacks)) {
            return;
        }
        if (rising) {
            open(s);
        }
    }

    private static void open(GuiScreen s) {
        if (GuiScreen.isCtrlKeyDown()) return;
        if (s instanceof GuiMainMenu || s instanceof GuiIngameMenu || s instanceof GuiOptions || s instanceof GuiScreenResourcePacks) {
            if (Minecraft.getMinecraft().currentScreen == s) {
                if (s instanceof GuiScreenResourcePacks) {
                    browsedFrom = new WeakReference<GuiScreen>(s);
                    reloadsAtBrowse = LegacyApplier.get().reloads();
                }
                LegacyClient.openScreen(s);
            }
        }
    }
}
