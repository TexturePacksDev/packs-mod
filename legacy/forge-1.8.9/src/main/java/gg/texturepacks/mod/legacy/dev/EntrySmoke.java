package gg.texturepacks.mod.legacy.dev;

import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.DevHooks;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.gui.EntryPoints;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.ScreenShotHelper;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The ways into Packs by real clicks ({@code -Dpacks.smoke.entry=true}; dev only): the title icon,
 * the vanilla Resource Packs screen, then the screens of a stand-in for a custom client, which
 * swaps the vanilla screen for its own, rebuilds its buttons, or uses no vanilla buttons at all.
 */
public final class EntrySmoke implements DevHooks {
    private static final int VANILLA = 0;
    private static final int BUTTONS = 1;
    private static final int OWN_DRAWING = 2;
    private static final String[] MODES = {"vanilla screen", "client screen", "client screen without vanilla buttons"};

    private final File outDir = new File(System.getProperty("packs.smoke"));
    private int client = VANILLA;
    private int step;
    private int ticks;
    private int failures;
    private boolean finished;
    private String shot;
    private GuiScreen title;
    private GuiScreen packs;

    /** A client's Resource Packs screen: its own actions, and nothing passed on to GuiScreen's. */
    public static final class ClientPacksGui extends GuiScreen {
        final GuiScreen parent;
        private final boolean vanilla;

        ClientPacksGui(GuiScreen parent, boolean vanilla) {
            this.parent = parent;
            this.vanilla = vanilla;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void initGui() {
            buttonList.clear();
            if (vanilla) buttonList.add(new GuiButton(1, width / 2 - 100, 30, "Client button"));
        }

        @Override
        protected void actionPerformed(GuiButton button) {
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            if (!vanilla) return;
            try {
                super.mouseClicked(x, y, button);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        protected void keyTyped(char c, int key) {
            if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float delta) {
            Gui.drawRect(0, 0, width, height, 0xFF223344);
            if (vanilla) super.drawScreen(mouseX, mouseY, delta);
        }
    }

    @SubscribeEvent
    public void swap(GuiOpenEvent event) {
        if (client != VANILLA && event.gui instanceof GuiScreenResourcePacks) {
            event.gui = new ClientPacksGui(Minecraft.getMinecraft().currentScreen, client == BUTTONS);
        }
    }

    @Override
    public void init(KeyBinding openKey) {
        outDir.mkdirs();
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void tick(Minecraft mc) {
        if (finished || shot != null) return;
        ticks++;
        try {
            if (run(mc)) {
                step++;
                ticks = 0;
            } else if (ticks > (step == 0 ? 2400 : 400)) {
                fail("step " + step + " timed out on " + mc.currentScreen);
                end(mc);
            }
        } catch (Throwable t) {
            Log.error("EntrySmoke", t);
            fail("step " + step + ": " + t);
            end(mc);
        }
    }

    private boolean run(Minecraft mc) throws Exception {
        switch (step) {
            case 0:
                if (!(mc.currentScreen instanceof GuiMainMenu) || ticks < 60) return false;
                LegacyClient.start();
                mc.gameSettings.pauseOnLostFocus = false;
                title = mc.currentScreen;
                shot = "01-title.png";
                return true;
            case 1:
                click(mc, EntryPoints.TITLE_ID);
                return true;
            case 2:
                if (!(mc.currentScreen instanceof PacksScreen) || LegacyClient.coreOrNull() == null || ticks < 10) return false;
                note("ok: title icon opens Packs");
                return true;
            // Once for each kind of screen (client): 3 to 11.
            case 3:
                mc.displayGuiScreen(title);
                mc.displayGuiScreen(new GuiScreenResourcePacks(title));
                packs = mc.currentScreen;
                note(MODES[client] + ": " + packs.getClass().getName());
                return true;
            case 4:
                if (ticks < 10) return false;
                shot = "0" + (2 + client * 2) + "-screen.png";
                return true;
            case 5:
                if (client == BUTTONS) packs.initGui(); // the client lays its buttons out again by itself
                return true;
            case 6:
                if (ticks < 5) return false;
                click(mc, EntryPoints.BROWSE_ID);
                return true;
            case 7:
                if (!(mc.currentScreen instanceof PacksScreen)) return false;
                note("ok: Browse Packs works on the " + MODES[client]);
                mc.displayGuiScreen(packs);
                if (mc.currentScreen != packs) fail("without a change the same screen should come back");
                click(mc, EntryPoints.BROWSE_ID);
                return true;
            case 8:
                if (!(mc.currentScreen instanceof PacksScreen)) return false;
                countReload();
                return true;
            case 9:
                if (LegacyApplier.get().busy() || ticks < 10) return false;
                mc.displayGuiScreen(packs);
                if (mc.currentScreen == packs || mc.currentScreen.getClass() != packs.getClass()) {
                    fail("a new screen after the packs changed, got " + mc.currentScreen);
                } else note("ok: a new " + MODES[client] + " after the packs changed");
                packs = mc.currentScreen;
                if (packs instanceof ClientPacksGui && ((ClientPacksGui) packs).parent != title) {
                    fail("its Escape should go to the title, not " + ((ClientPacksGui) packs).parent);
                }
                return true;
            case 10:
                if (ticks < 10) return false;
                shot = "0" + (3 + client * 2) + "-after-change.png";
                click(mc, EntryPoints.BROWSE_ID);
                return true;
            case 11:
                if (!(mc.currentScreen instanceof PacksScreen)) return false;
                note("ok: Browse Packs works on the new " + MODES[client]);
                if (client < OWN_DRAWING) {
                    client++;
                    step = 2;
                }
                return true;
            default:
                end(mc);
                return false;
        }
    }

    /** As after a change by Packs, without the time a reload takes. */
    private static void countReload() throws Exception {
        Field f = LegacyApplier.class.getDeclaredField("reloads");
        f.setAccessible(true);
        f.setInt(LegacyApplier.get(), LegacyApplier.get().reloads() + 1);
    }

    /** A left click in LWJGL's own queue, so it takes the whole way a player's click takes. */
    private void click(Minecraft mc, int id) throws Exception {
        GuiButton b = EntryPoints.buttonForTest(mc.currentScreen);
        if (b == null || b.id != id) throw new IllegalStateException("no button on " + mc.currentScreen);
        note("click at " + b.xPosition + "," + b.yPosition + " " + b.width + "x" + b.height + " in " + mc.currentScreen.width + "x" + mc.currentScreen.height);
        int x = (int) ((b.xPosition + b.width / 2 + 0.5) * Display.getWidth() / mc.currentScreen.width);
        int y = Display.getHeight() - 1 - (int) ((b.yPosition + b.height / 2 + 0.5) * Display.getHeight() / mc.currentScreen.height);
        Field f = Mouse.class.getDeclaredField("readBuffer");
        f.setAccessible(true);
        ByteBuffer queue = (ByteBuffer) f.get(null);
        for (int i = -1; i < 2; i++) {
            queue.compact();
            queue.put((byte) (i < 0 ? -1 : 0)).put((byte) (i == 0 ? 1 : 0)).putInt(x).putInt(y).putInt(0).putLong(System.nanoTime());
            queue.flip();
        }
    }

    @Override
    public void afterFrame() {
        String name = shot;
        if (name == null) return;
        shot = null;
        Minecraft mc = Minecraft.getMinecraft();
        new File(outDir, "screenshots").mkdirs();
        ScreenShotHelper.saveScreenshot(outDir, name, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
    }

    private static void note(String s) {
        System.out.println("[EntrySmoke] " + s);
    }

    private void fail(String s) {
        failures++;
        note("FAIL: " + s);
    }

    private void end(Minecraft mc) {
        finished = true;
        note("SUMMARY: failures=" + failures);
        mc.shutdown();
    }
}
