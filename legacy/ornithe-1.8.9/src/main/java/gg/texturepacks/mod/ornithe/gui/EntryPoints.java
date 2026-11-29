package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.options.OptionsScreen;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.LanguageButton;
import net.minecraft.client.gui.widget.OptionButtonWidget;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.language.I18n;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Entry points into Packs on Ornithe 1.8.9, driven non-invasively through {@code ScreenMixin}
 * and {@code MinecraftMixin}:
 * <ul>
 *   <li>Browse Packs in both vanilla {@link ResourcePacksScreen} and Packed Packs' replacement
 *       screen ({@code PackedPacksScreen}, used in OneClient);</li>
 *   <li>a 20x20 blue Packs icon button on the title screen, avoiding overlap with buttons added
 *       by OneClient / PolyPlus / OneConfig / BetterScreens;</li>
 *   <li>key B (rebindable) in game and on title, pause, options, and resource-pack screens.</li>
 * </ul>
 */
public final class EntryPoints {
    public static final int BROWSE_ID = 0x7ac5;
    public static final int TITLE_ID = 0x7ac6;
    private static final String PACKED_PACKS_SCREEN = "io.github.fishstiz.packed_packs.gui.screens.PackedPacksScreen";
    private static final String POLYPLUS_MAIN_MENU = "org.polyfrost.polyplus.client.gui.PolyPlusMainMenuScreen";
    private static final String POLYPLUS_LOBBY = "org.polyfrost.polyplus.client.gui.PolyPlusLobbyScreen";
    private static final String ONECLIENT_PAUSE = "org.polyfrost.polyplus.client.gui.pausescreen.OneClientPauseScreen";

    private static KeyBinding key;
    private static ButtonWidget iconButton;
    private static WeakReference<Screen> iconScreen = new WeakReference<Screen>(null);
    private static final Map<Screen, Screen> resourcePacksParents = new WeakHashMap<Screen, Screen>();
    private static WeakReference<Screen> browsedFrom = new WeakReference<Screen>(null);
    private static int reloadsAtBrowse;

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

    private static boolean isResourcePacks(Screen s) {
        if (s == null) return false;
        return s instanceof ResourcePacksScreen || PACKED_PACKS_SCREEN.equals(s.getClass().getName());
    }

    public static void onInit(Screen screen, List<ButtonWidget> buttons) {
        iconButton = null;
        iconScreen = new WeakReference<Screen>(screen);
        if (buttons == null) return;
        if (isResourcePacks(screen)) addBrowse(screen, buttons);
        else if (screen instanceof TitleScreen) addTitleIcon(screen, buttons);
    }

    private static void addBrowse(Screen screen, List<ButtonWidget> buttons) {
        // Avoid adding twice if a subclass invokes init(mc, w, h) recursively.
        for (ButtonWidget b : buttons) {
            if (b.id == BROWSE_ID) return;
        }
        ButtonWidget folder = null;
        ButtonWidget done = null;
        for (ButtonWidget b : buttons) {
            if (!(b instanceof OptionButtonWidget)) continue;
            if (b.id == 2) folder = b;
            else if (b.id == 1) done = b;
        }
        if (folder != null && done != null && folder.y == done.y) {
            int belowY = done.y + Ui.buttonHeight(done) + 4;
            int hintRight = screen.width / 2 - 77 + Ui.width(I18n.translate("resourcePack.folderInfo")) / 2;
            int bx = Math.max(done.x, hintRight + 4);
            int bw = done.x + done.getWidth() - bx;
            ButtonWidget browse;
            if (belowY + 20 <= screen.height - 2 && bw >= Math.max(80, Ui.width(Ui.tr("packs.browse")) + 16)) {
                browse = new ButtonWidget(BROWSE_ID, bx, belowY, bw, 20, Ui.tr("packs.browse"));
            } else {
                int left = Math.min(folder.x, done.x);
                browse = new IconButton(BROWSE_ID, Math.max(2, left - 24), folder.y);
                iconButton = browse;
            }
            buttons.add(browse);
            return;
        }
        // Custom Resource Packs layout (e.g. Packed Packs in OneClient): place a compact button
        // in the top-right header strip (y = 2, h = 15) right-aligned to the screen margin so it
        // never overlaps Packed Packs' toolbar row (y = 18) or the centered title text.
        String label = Ui.tr("packs.browse");
        int bw = 16 + Ui.width(label) + 10;
        int titleRight = screen.width / 2 + Ui.width(I18n.translate("resourcePack.title")) / 2 + 8;
        if (screen.width - 8 - bw < titleRight) {
            label = Ui.tr("packs.title.button");
            bw = 16 + Ui.width(label) + 10;
        }
        int bx = Math.max(titleRight, screen.width - 8 - bw);
        int by = 2;
        int bh = 14;
        if (!overlapsAny(buttons, bx, by, bw, bh)) {
            buttons.add(new CompactBrowseButton(BROWSE_ID, bx, by, bw, bh, label));
            return;
        }
        int x = screen.width - 26;
        int y = 6;
        while (x > 6 && overlapsAny(buttons, x, y, 20, 20)) {
            x -= 24;
        }
        iconButton = new IconButton(BROWSE_ID, Math.max(4, x), y);
        buttons.add(iconButton);
    }

    /** Compact header button (blue Packs icon + label) for custom Resource Packs screens like Packed Packs. */
    private static final class CompactBrowseButton extends ButtonWidget {
        CompactBrowseButton(int id, int x, int y, int w, int h, String label) {
            super(id, x, y, w, h, label);
        }

        @Override
        public void render(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            String label = message;
            message = "";
            super.render(mc, mouseX, mouseY);
            message = label;
            int iconSize = 11;
            int ix = x + 4;
            int iy = y + (height - iconSize) / 2;
            Ui.image(Ui.PACKS_ICON, ix, iy, iconSize, iconSize, 16, 16, active ? 1f : 0.5f);
            int color = !active ? 0xA0A0A0 : (hovered ? 0xFFFFA0 : 0xE0E0E0);
            mc.textRenderer.drawWithShadow(label, ix + iconSize + 3, y + (height - 8) / 2, color);
        }
    }

    private static void addTitleIcon(Screen screen, List<ButtonWidget> buttons) {
        for (ButtonWidget b : buttons) {
            if (b.id == TITLE_ID) return;
        }
        ButtonWidget quit = null;
        ButtonWidget lang = null;
        for (ButtonWidget b : buttons) {
            if (b.id == 4) quit = b;
            if (b instanceof LanguageButton) lang = b;
        }
        if (quit == null || lang == null) return;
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
        if (x < 2 || x + 20 > screen.width - 2) return;
        iconButton = new IconButton(TITLE_ID, x, y);
        buttons.add(iconButton);
    }

    private static boolean overlapsAny(List<ButtonWidget> buttons, int x, int y, int w, int h) {
        for (ButtonWidget b : buttons) {
            if (!b.visible) continue;
            int bw = b.getWidth();
            int bh = Ui.buttonHeight(b);
            if (x < b.x + bw + 1 && x + w + 1 > b.x && y < b.y + bh + 1 && y + h + 1 > b.y) {
                return true;
            }
        }
        return false;
    }

    public static Screen onOpen(Screen screen) {
        if (!isResourcePacks(screen)) return screen;
        Screen current = Minecraft.getInstance().screen;
        if (screen == browsedFrom.get()) {
            browsedFrom = new WeakReference<Screen>(null);
            Screen known = resourcePacksParents.get(screen);
            if (known != null && OrnitheApplier.get().reloads() != reloadsAtBrowse) {
                if (screen instanceof ResourcePacksScreen) {
                    Screen fresh = new ResourcePacksScreen(known);
                    resourcePacksParents.put(fresh, known);
                    return fresh;
                }
            }
            return screen;
        }
        if (!resourcePacksParents.containsKey(screen)) resourcePacksParents.put(screen, current);
        return screen;
    }

    public static void onAction(Screen screen, ButtonWidget button) {
        if (button == null) return;
        if (button.id == BROWSE_ID && isResourcePacks(screen)) {
            browsedFrom = new WeakReference<Screen>(screen);
            reloadsAtBrowse = OrnitheApplier.get().reloads();
            OrnitheClient.openScreen(screen);
        } else if (button.id == TITLE_ID && screen instanceof TitleScreen) {
            OrnitheClient.openScreen(screen);
        }
    }

    public static void onDraw(Screen screen, int mouseX, int mouseY) {
        ButtonWidget b = iconButton;
        if (b == null || iconScreen.get() != screen || !b.visible || !b.isHovered()) return;
        String text = Ui.tr(b.id == BROWSE_ID ? "packs.browse" : "packs.title.button");
        int w = Ui.width(text) + 8;
        int x = Math.min(mouseX + 12, screen.width - w - 4);
        int y = Math.max(4, mouseY - 12);
        GlStateManager.disableDepthTest();
        Ui.tooltipPanel(x - 4, y - 4, w, 16);
        Ui.text(text, x, y, Ui.WHITE);
        GlStateManager.enableDepthTest();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    public static void onKey(Screen screen) {
        if (key == null) return;
        int code = key.getKeyCode();
        if (code <= 0 || !Keyboard.getEventKeyState() || Keyboard.getEventKey() != code) return;
        open(screen);
    }

    public static void onMouse(Screen screen) {
        if (key == null) return;
        int code = key.getKeyCode();
        if (code >= 0 || code + 100 < 2 || !Mouse.getEventButtonState() || Mouse.getEventButton() != code + 100) return;
        open(screen);
    }

    private static void open(Screen s) {
        if (Screen.isControlDown()) return;
        // PackedPacksScreen has text search fields, so avoid hijacking typing there; its header
        // already has the Packs icon button.
        if (isTitle(s) || isPause(s) || s instanceof OptionsScreen || s instanceof ResourcePacksScreen) {
            if (Minecraft.getInstance().screen == s) OrnitheClient.openScreen(s);
        }
    }
}
