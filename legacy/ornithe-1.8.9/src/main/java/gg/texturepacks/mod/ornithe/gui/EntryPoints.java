package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.ui.PackScreens;
import gg.texturepacks.mod.ornithe.Later;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.options.OptionsScreen;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.LanguageButton;
import net.minecraft.client.gui.widget.OptionButtonWidget;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.language.I18n;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Entry points into Packs on Ornithe 1.8.9, driven through {@code ScreenMixin}, {@code
 * MinecraftMixin} and {@code GameRendererMixin}:
 * <ul>
 *   <li>Browse Packs in the vanilla {@link ResourcePacksScreen} and in any screen a mod or custom
 *       client puts in its place (OneClient has two: Packed Packs and its own). A replacement is
 *       recognised by being opened instead of the vanilla one, or by its name. Nothing is expected
 *       of it: the button carries out its own press, is put back when the screen rebuilds its
 *       buttons, and is drawn and clicked by Packs when the screen does not use vanilla buttons;</li>
 *   <li>a 20x20 blue Packs icon button on the title screen, avoiding overlap with buttons added
 *       by OneClient / PolyPlus / OneConfig / BetterScreens;</li>
 *   <li>key B (rebindable) in game and on title, pause, options, and resource-pack screens.</li>
 * </ul>
 */
public final class EntryPoints {
    public static final int BROWSE_ID = 0x7ac5;
    public static final int TITLE_ID = 0x7ac6;
    private static final String POLYPLUS_MAIN_MENU = "org.polyfrost.polyplus.client.gui.PolyPlusMainMenuScreen";
    private static final String POLYPLUS_LOBBY = "org.polyfrost.polyplus.client.gui.PolyPlusLobbyScreen";
    private static final String ONECLIENT_PAUSE = "org.polyfrost.polyplus.client.gui.pausescreen.OneClientPauseScreen";

    private static KeyBinding key;
    /** The button on each open screen (a client may set up screens it is not showing). */
    private static final Map<Screen, EntryButton> placed = new WeakHashMap<Screen, EntryButton>();
    /** Each Resource Packs screen's parent (vanilla keeps it private); a key here is one of them. */
    private static final Map<Screen, Screen> resourcePacksParents = new WeakHashMap<Screen, Screen>();
    private static WeakReference<Screen> browsedFrom = new WeakReference<Screen>(null);
    private static int reloadsAtBrowse;
    /** The vanilla Resource Packs screen being opened now: a screen set up meanwhile replaces it. */
    private static Screen opening;

    private EntryPoints() {
    }

    public static void init(KeyBinding openKey) {
        key = openKey;
    }

    public static boolean isTitle(Screen s) {
        if (s == null) return false;
        if (s instanceof TitleScreen) return true;
        String name = s.getClass().getName();
        return POLYPLUS_MAIN_MENU.equals(name) || POLYPLUS_LOBBY.equals(name);
    }

    private static boolean isPause(Screen s) {
        if (s == null) return false;
        return s instanceof GameMenuScreen || ONECLIENT_PAUSE.equals(s.getClass().getName());
    }

    /** The vanilla Resource Packs screen or whatever stands in for it. */
    public static boolean isResourcePacks(Screen s) {
        if (s == null) return false;
        return s instanceof ResourcePacksScreen || resourcePacksParents.containsKey(s) || PackScreens.looksLikeOne(s.getClass().getName());
    }

    // ------------------------------------------------------------------ opening screens

    /**
     * Before the game opens a screen (ahead of other mods' changes to it): the screen to open.
     * Coming back from Packs to a Resource Packs screen after Packs changed the packs gives a new
     * one, because the old one still holds the old lists and would put the old selection back.
     */
    public static Screen beforeOpen(Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        if (screen != null && screen == browsedFrom.get()) {
            browsedFrom = new WeakReference<Screen>(null);
            Screen parent = resourcePacksParents.get(screen);
            if (parent != null && OrnitheApplier.get().reloads() != reloadsAtBrowse) {
                // A replacement takes the screen that is open as the one to go back to.
                if (!(screen instanceof ResourcePacksScreen)) mc.openScreen(parent);
                screen = new ResourcePacksScreen(parent);
                resourcePacksParents.put(screen, parent);
            }
        }
        if (screen instanceof ResourcePacksScreen) {
            if (!resourcePacksParents.containsKey(screen)) resourcePacksParents.put(screen, mc.screen);
            opening = screen;
        }
        return screen;
    }

    public static void afterOpen() {
        opening = null;
    }

    // ------------------------------------------------------------------ the buttons

    public static void onInit(Screen screen, List<ButtonWidget> buttons) {
        if (opening != null && screen != opening && !PacksGui.isPacks(screen) && !(screen instanceof ConfirmScreen)
                && !resourcePacksParents.containsKey(screen)) {
            resourcePacksParents.put(screen, resourcePacksParents.get(opening));
        }
        placed.remove(screen);
        if (buttons != null) place(screen, buttons);
    }

    /** The button on the current screen, or null. */
    public static ButtonWidget button() {
        return placed.get(Minecraft.getInstance().screen);
    }

    private static void place(Screen screen, List<ButtonWidget> buttons) {
        EntryButton button = null;
        if (isResourcePacks(screen)) button = browse(screen, buttons);
        else if (screen instanceof TitleScreen) button = titleIcon(screen, buttons);
        if (button == null) return;
        placed.put(screen, button);
        buttons.add(button);
    }

    /** Before the screen draws its buttons: a screen that rebuilt them gets ours again. */
    public static void beforeRender(Screen screen, List<ButtonWidget> buttons) {
        EntryButton button = placed.get(screen);
        if (button == null || buttons == null || buttons.contains(button)) return;
        place(screen, buttons);
    }

    private static EntryButton browse(Screen screen, List<ButtonWidget> buttons) {
        String label = Ui.tr("packs.browse");
        ButtonWidget folder = null;
        ButtonWidget done = null;
        for (ButtonWidget b : buttons) {
            if (!(b instanceof OptionButtonWidget)) continue;
            if (b.id == 2) folder = b;
            else if (b.id == 1) done = b;
        }
        if (screen instanceof ResourcePacksScreen && folder != null && done != null && folder.y == done.y) {
            int belowY = done.y + Ui.buttonHeight(done) + 4;
            int hintRight = screen.width / 2 - 77 + Ui.width(I18n.translate("resourcePack.folderInfo")) / 2;
            int bx = Math.max(done.x, hintRight + 4);
            int bw = done.x + done.getWidth() - bx;
            if (belowY + 20 <= screen.height - 2 && bw >= Math.max(80, Ui.width(label) + 16)) {
                return new EntryButton(screen, BROWSE_ID, bx, belowY, bw, 20, label, false);
            }
            int left = Math.min(folder.x, done.x);
            return new EntryButton(screen, BROWSE_ID, Math.max(2, left - 24), folder.y, 20, 20, null, true);
        }
        List<PackScreens.Box> taken = new ArrayList<PackScreens.Box>();
        for (ButtonWidget b : buttons) {
            if (b.visible) taken.add(new PackScreens.Box(b.x, b.y, b.getWidth(), Ui.buttonHeight(b)));
        }
        int full = EntryButton.widthOf(label);
        PackScreens.Box box = taken.isEmpty() ? PackScreens.corner(screen.getClass().getName(), screen.width, full)
                : PackScreens.header(screen.width, screen.height, taken, Ui.width(I18n.translate("resourcePack.title")), full, 20);
        return new EntryButton(screen, BROWSE_ID, box.x, box.y, box.w, box.h, box.w > 20 ? label : null, true);
    }

    private static EntryButton titleIcon(Screen screen, List<ButtonWidget> buttons) {
        ButtonWidget quit = null;
        ButtonWidget lang = null;
        for (ButtonWidget b : buttons) {
            if (b.id == 4) quit = b;
            if (b instanceof LanguageButton) lang = b;
        }
        if (quit == null || lang == null) return null;
        int x = quit.x + quit.getWidth() + 4;
        int y = quit.y;
        // Step right if another mod (OneConfig / PolyPlus / BetterScreens) already occupies that slot.
        while (x + 20 <= screen.width - 2 && overlapsAny(buttons, x, y, 20, 20)) {
            x += 24;
        }
        if (x + 20 > screen.width - 2) {
            x = lang.x - 24;
            while (x >= 2 && overlapsAny(buttons, x, y, 20, 20)) {
                x -= 24;
            }
        }
        if (x < 2 || x + 20 > screen.width - 2) return null;
        return new EntryButton(screen, TITLE_ID, x, y, 20, 20, null, true);
    }

    private static boolean overlapsAny(List<ButtonWidget> buttons, int x, int y, int w, int h) {
        PackScreens.Box box = new PackScreens.Box(x, y, w, h);
        for (ButtonWidget b : buttons) {
            if (b.visible && box.touches(new PackScreens.Box(b.x, b.y, b.getWidth(), Ui.buttonHeight(b)))) return true;
        }
        return false;
    }

    /** At the end of the tick, so the screen is done with the click before it is replaced. */
    static void press(final Screen screen) {
        Later.run(new Runnable() {
            @Override
            public void run() {
                if (Minecraft.getInstance().screen == screen) browseFrom(screen);
            }
        });
    }

    private static void browseFrom(Screen screen) {
        if (isResourcePacks(screen)) {
            browsedFrom = new WeakReference<Screen>(screen);
            reloadsAtBrowse = OrnitheApplier.get().reloads();
        }
        OrnitheClient.openScreen(screen);
    }

    // ------------------------------------------------------------------ frames

    public static void beforeFrame() {
        EntryButton b = placed.get(Minecraft.getInstance().screen);
        if (b != null) b.drawn = false;
    }

    /** After the game drew the screen: the tooltip, and whether the screen drew the button. */
    public static void afterFrame() {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        EntryButton b = placed.get(screen);
        if (b == null) return;
        b.overlay = !b.drawn && isResourcePacks(screen);
        late = b.overlay;
        if (b.iconOnly() && !b.overlay && b.isHovered()) draw(mc, screen, b);
    }

    /** True from the end of a frame until it is shown, when the button still has to be drawn. */
    private static boolean late;

    /**
     * Just before the frame is shown: the button on a screen that does not draw vanilla buttons.
     * This late because such clients paint their own layer over the finished frame.
     */
    public static void beforeShow() {
        if (!late) return;
        late = false;
        Minecraft mc = Minecraft.getInstance();
        EntryButton b = placed.get(mc.screen);
        if (b == null) return;
        GlStateManager.pushMatrix();
        draw(mc, mc.screen, b);
        GlStateManager.popMatrix();
    }

    private static void draw(Minecraft mc, Screen screen, EntryButton b) {
        Ui.setupOverlayProjection(mc, new Window(mc));
        GlStateManager.disableDepthTest();
        int mouseX = Mouse.getX() * screen.width / mc.width;
        int mouseY = screen.height - Mouse.getY() * screen.height / mc.height - 1;
        if (b.overlay) b.render(mc, mouseX, mouseY);
        if (b.iconOnly() && b.isHovered()) {
            String text = Ui.tr(b.id == BROWSE_ID ? "packs.browse" : "packs.title.button");
            int w = Ui.width(text) + 8;
            int x = Math.min(mouseX + 12, screen.width - w - 4);
            int y = Math.max(4, mouseY - 12);
            Ui.tooltipPanel(x - 4, y - 4, w, 16);
            Ui.text(text, x, y, Ui.WHITE);
        }
        GlStateManager.enableDepthTest();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    /** A mouse event the screen has not seen yet: true when it was a click on the button Packs draws. */
    public static boolean takeClick(Screen screen) {
        EntryButton b = placed.get(screen);
        if (b == null || !b.overlay) return false;
        if (Mouse.getEventButton() != 0 || !Mouse.getEventButtonState()) return false;
        Minecraft mc = Minecraft.getInstance();
        int mouseX = Mouse.getEventX() * screen.width / mc.width;
        int mouseY = screen.height - Mouse.getEventY() * screen.height / mc.height - 1;
        if (!b.mouseClicked(mc, mouseX, mouseY)) return false;
        b.playClickSound(mc.getSoundManager());
        return true;
    }

    // ------------------------------------------------------------------ key in menus

    public static void onKey(Screen screen) {
        if (key == null) return;
        int code = key.getKeyCode();
        if (code <= 0 || !Keyboard.getEventKeyState() || Keyboard.getEventKey() != code) return;
        open(screen);
    }

    /**
     * A key press a custom client's own menu had no use for (OneClient's menus take every key
     * themselves and only pass on what no text field used).
     */
    public static void onUnusedKey(Screen screen, int code) {
        if (key == null || code <= 0 || code != key.getKeyCode() || Screen.isControlDown()) return;
        if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) return; // onKey
        if (isTitle(screen) || isPause(screen)) press(screen);
    }

    public static void onMouse(Screen screen) {
        if (key == null) return;
        int code = key.getKeyCode();
        if (code >= 0 || code + 100 < 2 || !Mouse.getEventButtonState() || Mouse.getEventButton() != code + 100) return;
        open(screen);
    }

    private static void open(Screen s) {
        if (Screen.isControlDown()) return;
        // Replaced Resource Packs screens have search fields: typing there stays typing, and
        // they have the Browse Packs button.
        if (isTitle(s) || isPause(s) || s instanceof OptionsScreen || s instanceof ResourcePacksScreen) {
            if (Minecraft.getInstance().screen == s) browseFrom(s);
        }
    }
}
