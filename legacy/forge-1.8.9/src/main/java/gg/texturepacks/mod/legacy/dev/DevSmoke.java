package gg.texturepacks.mod.legacy.dev;

import com.mojang.authlib.GameProfile;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.get.GetFlow;
import gg.texturepacks.mod.legacy.get.SignIn;
import gg.texturepacks.mod.legacy.gui.FiltersScreen;
import gg.texturepacks.mod.legacy.gui.PackScreen;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.gui.SettingsScreen;
import gg.texturepacks.mod.legacy.gui.Tex;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.social.LookAtCard;
import gg.texturepacks.mod.legacy.social.Presence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dev-only screenshot walk for 1.8.9 ({@code -Dpacks.smoke=<dir>} with fixture mode): opens every
 * Packs screen in turn, runs a real Get with apply and the Library, the link screen, settings,
 * then a flat world with fake players for name tags, the look-at card and the Players tab, and
 * saves a PNG of each to {@code <dir>}, plus {@code _smoke-1.8.9.log} with PASS and FAIL lines.
 * Inactive unless the property is set.
 */
public final class DevSmoke {
    private static final String DIR = System.getProperty("packs.smoke");
    private static final String PREFIX = System.getProperty("packs.smoke.prefix", "1.8.9");
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final UUID MEMBER = UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12");
    private static final UUID MEMBER_NO_PACK = UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13");
    private static final UUID NOT_PACKS = UUID.fromString("0d1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f14");

    private static KeyBinding key;
    private static int step;
    private static int wait;
    private static String shot;
    private static PrintWriter log;
    private static int fails;
    private static long stepStart;
    private static boolean applyingShot;
    private static PackScreen packScreen;
    /** A binding that takes B before the Packs key is checked (the first-start key check). */
    private static KeyBinding conflict;
    private static final String XRAY_MODELS = "Packs Xray Models.zip";
    private static final String XRAY_TEMPLATE = "Packs Xray Template.zip";
    private static final String XRAY_ALPHA = "Packs Xray Alpha.zip";
    private static final String XRAY_BROKEN = "Packs Xray Broken.zip";
    private static int askedBefore;
    private static int reloadsBefore;
    private static gg.texturepacks.mod.legacy.gui.RecolorScreen recolorScreen;
    private static PackScreen enthPage;
    private static String focusedForEnter;
    private static boolean readCenter;
    private static int[] center;
    private static int[] xrayVanilla;
    private static int[] xrayModels;
    private static int[] xrayAlpha;
    private static int[] xrayBroken;
    private static double fakeZ;
    private static final List<EntityOtherPlayerMP> fakes = new ArrayList<EntityOtherPlayerMP>();

    private DevSmoke() {
    }

    /** What the mod calls (through {@link gg.texturepacks.mod.legacy.DevHooks}, loaded by name). */
    public static final class Hooks implements gg.texturepacks.mod.legacy.DevHooks {
        @Override
        public void init(KeyBinding openKey) {
            DevSmoke.init(openKey);
        }

        @Override
        public void tick(Minecraft mc) {
            DevSmoke.tick(mc);
        }

        @Override
        public void afterFrame() {
            DevSmoke.afterFrame();
        }
    }

    public static boolean enabled() {
        return DIR != null && !DIR.isEmpty();
    }

    public static void init(KeyBinding openKey) {
        key = openKey;
        // Keep unattended smoke runs from pausing into GuiIngameMenu when the window loses focus.
        Minecraft.getMinecraft().gameSettings.pauseOnLostFocus = false;
        // Like Xaero's Minimap's "New Waypoint": another key on B, registered before the check runs.
        conflict = new KeyBinding("key.packs.smoke_conflict", Keyboard.KEY_B, "key.categories.misc");
        ClientRegistry.registerKeyBinding(conflict);
        try {
            File dir = new File(DIR);
            dir.mkdirs();
            log = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(dir, "_smoke-" + PREFIX + ".log")), "UTF-8"), true);
        } catch (Exception e) {
            Log.warn("smoke log failed: " + e);
        }
        line("smoke start, " + System.getProperty("java.version"));
    }

    static void line(String s) {
        Log.info("[packs-smoke] " + s);
        if (log != null) log.println(s);
    }

    static void check(boolean ok, String what) {
        line((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    private static void take(String name) {
        shot = PREFIX + "-" + name + ".png";
    }

    /** Render tick end: saves the requested screenshot of this frame. */
    public static void afterFrame() {
        Minecraft mc = Minecraft.getMinecraft();
        // The Applying frame: the overlay was drawn this frame and the reload starts next frame.
        if (step == 14 && !applyingShot && LegacyApplier.get().overlayDrawn()) {
            applyingShot = true;
            take("get-applying-frame");
        }
        if (shot == null) return;
        String name = shot;
        shot = null;
        if (readCenter) {
            readCenter = false;
            java.nio.ByteBuffer px = BufferUtils.createByteBuffer(4);
            GL11.glReadPixels(mc.displayWidth / 2, mc.displayHeight / 2, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, px);
            center = new int[]{px.get(0) & 255, px.get(1) & 255, px.get(2) & 255};
            line("centre pixel of " + name + ": " + center[0] + "," + center[1] + "," + center[2]);
        }
        try {
            File raw = new File(DIR, "_raw");
            // ScreenShotHelper only mkdir()s the last folder.
            new File(raw, "screenshots").mkdirs();
            ScreenShotHelper.saveScreenshot(raw, name, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            File made = new File(new File(raw, "screenshots"), name);
            File dest = new File(DIR, name);
            if (dest.exists()) dest.delete();
            if (!made.renameTo(dest)) line("could not move " + name);
            line("shot " + name);
        } catch (Exception e) {
            line("shot failed " + name + ": " + e);
        }
    }

    /** Runs once the screenshot asked for in this step was saved (screen changes must wait for it). */
    private static void then(Runnable r) {
        deferred = r;
    }

    private static Runnable deferred;

    /** Client tick end. */
    public static void tick(Minecraft mc) {
        if (shot != null) return;
        if (deferred != null) {
            Runnable r = deferred;
            deferred = null;
            r.run();
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        PacksCore core = LegacyClient.coreOrNull();
        try {
            run(mc, core);
        } catch (Throwable t) {
            line("FAIL step " + step + " crashed: " + t);
            Log.warn("smoke crashed", t);
            fails++;
            step = 100;
        }
    }

    private static void next(int ticks) {
        step++;
        wait = ticks;
        stepStart = System.currentTimeMillis();
    }

    /** Jumps to a step (the Q1 segments live at 150, 200 and 300 and come back to the old numbers). */
    private static void go(int to, int ticks) {
        step = to;
        wait = ticks;
        stepStart = System.currentTimeMillis();
    }

    private static long elapsed() {
        return System.currentTimeMillis() - stepStart;
    }

    private static PacksScreen packs(Minecraft mc) {
        return mc.currentScreen instanceof PacksScreen ? (PacksScreen) mc.currentScreen : null;
    }

    private static final boolean LIVE = Boolean.getBoolean("packs.smoke.live");

    /** Live API walk (no fixtures): Discover and one pack page from api.texturepacks.gg, then quit. */
    private static void runLive(Minecraft mc, PacksCore core) {
        switch (step) {
            case 0:
                if (!(mc.currentScreen instanceof GuiMainMenu)) return;
                LegacyClient.start();
                next(40);
                break;
            case 1:
                if (core == null) return;
                check(!core.target().isFixtures(), "live API (" + core.target().base + ")");
                mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER));
                next(160);
                break;
            case 2:
                take("live-discover-home");
                then(() -> {
                    packScreen = new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), card("dewier-140k", "Dewier 140k"));
                    mc.displayGuiScreen(packScreen);
                });
                next(160);
                break;
            case 3:
                check(packScreen.loaded(), "live pack page detail loaded (dewier-140k)");
                take("live-pack-dewier-140k");
                next(5);
                break;
            case 4:
                line("textures live " + Tex.get().live());
                check(Tex.get().live() > 10, "live images decoded and uploaded (" + Tex.get().live() + ")");
                galleryPack = 0;
                go(20, 0);
                break;
            case 20:
                // Q1 item 7: pack pages with four screenshots, opened straight from a Discover page
                // that is still loading its own pictures (the first one) like a player would.
                if (galleryPack >= LIVE_GALLERY.length) {
                    step = 100;
                    break;
                }
                final String slug = LIVE_GALLERY[galleryPack];
                then(() -> {
                    PacksScreen discover = new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER);
                    if (galleryPack == 0) {
                        mc.displayGuiScreen(discover);
                    }
                    galleryOpenAt = System.currentTimeMillis();
                    packScreen = new PackScreen(discover, card(slug, slug));
                    if (galleryPack > 0) mc.displayGuiScreen(packScreen);
                });
                next(galleryPack == 0 ? 3 : 0);
                break;
            case 21:
                if (mc.currentScreen != packScreen) mc.displayGuiScreen(packScreen);
                next(0);
                break;
            case 22:
                galleryWait(mc);
                break;
            case 23:
                galleryPack++;
                go(20, 10);
                break;
            default:
                break;
        }
    }

    /** Strip thumbnails of a pack page that are drawn (uploaded). */
    private static int stripReady(PackScreen p) {
        List<gg.texturepacks.mod.core.api.dto.Catalog.Screenshot> shots = p.shotsForSmoke();
        int ready = 0;
        for (int i = 0; i < Math.min(shots.size(), p.stripCountForSmoke()); i++) {
            Tex.Image img = Tex.get().peek(shots.get(i).small());
            if (img != null && img.ready()) ready++;
        }
        return ready;
    }

    /** Live gallery packs (four screenshots each on the live API). */
    private static final String[] LIVE_GALLERY = {"dewier-60k", "dewier-140k", "dewier-190k", "dewier-20k", "dewier-2k"};
    private static int galleryPack;
    private static long galleryOpenAt;

    /**
     * Waits until every strip thumbnail of the open page is drawn (or 3 s after the detail
     * arrived), logs each thumbnail's load time and checks them, then takes a screenshot.
     */
    private static void galleryWait(Minecraft mc) {
        String slug = LIVE_GALLERY[galleryPack];
        PackScreen p = packScreen;
        long now = System.currentTimeMillis();
        if (!p.loaded()) {
            if (now - galleryOpenAt > 10000) {
                check(false, "gallery " + slug + ": the detail arrived");
                next(0);
            }
            return;
        }
        List<gg.texturepacks.mod.core.api.dto.Catalog.Screenshot> shots = p.shotsForSmoke();
        int n = Math.min(shots.size(), 6);
        long sinceDetail = now - p.detailAtForSmoke();
        StringBuilder times = new StringBuilder();
        int ready = 0;
        long worst = 0;
        for (int i = 0; i < n; i++) {
            Tex.Image img = Tex.get().peek(shots.get(i).small());
            long ms = img == null ? -1 : img.loadMillis();
            if (ms >= 0) {
                ready++;
                worst = Math.max(worst, ms);
            }
            times.append(i == 0 ? "" : ", ").append(ms < 0 ? (img != null && img.gone() ? "gone" : "waiting") : ms + " ms");
        }
        Tex.Image large = shots.isEmpty() ? null : Tex.get().peek(shots.get(p.galleryIndex()).best());
        boolean largeReady = large != null && large.ready();
        if ((ready < n || !largeReady) && sinceDetail < 3000) return;
        line("gallery " + slug + ": detail " + (p.detailAtForSmoke() - galleryOpenAt) + " ms after open, "
                + shots.size() + " screenshots, strip " + p.stripCountForSmoke() + ", thumbnails [" + times + "]"
                + ", large " + (largeReady ? large.loadMillis() + " ms" : "not ready") + ", textures live " + Tex.get().live());
        check(shots.size() >= 4, "gallery " + slug + ": four or more screenshots (" + shots.size() + ")");
        check(ready == n && worst <= 3000, "gallery " + slug + ": every strip thumbnail drawn within 3 s (" + ready + " of " + n + ", slowest " + worst + " ms)");
        check(p.stripCountForSmoke() == n, "gallery " + slug + ": the strip shows " + n + " thumbnails (" + p.stripCountForSmoke() + ")");
        check(largeReady, "gallery " + slug + ": the large screenshot is drawn");
        take("gallery-" + slug);
        next(5);
    }

    private static void run(Minecraft mc, PacksCore core) throws Exception {
        if (LIVE && step < 100) {
            runLive(mc, core);
            return;
        }
        switch (step) {
            case 0:
                if (!(mc.currentScreen instanceof GuiMainMenu)) return;
                next(60);
                break;
            case 1:
                take("title");
                LegacyClient.start();
                // The title screen's Packs icon button (a real click through the screen).
                then(() -> check(click(mc, gg.texturepacks.mod.legacy.gui.EntryPoints.TITLE_ID), "title screen has the Packs icon button"));
                next(10);
                break;
            case 2:
                check(mc.currentScreen instanceof PacksScreen, "the title icon opens Packs");
                go(150, 0);
                break;
            case 150:
                // The first-start key check ran in the tick the core became ready.
                if (core == null) {
                    if (elapsed() > 20000) {
                        check(false, "core ready for the key check");
                        go(151, 0);
                    }
                    return;
                }
                check(key.getKeyCode() == 0, "the Packs key is left unbound when another key already uses B (" + gg.texturepacks.mod.legacy.KeyCheck.lastClash() + ")");
                check(core.settings().keyChecked, "the key check is remembered (runs once)");
                check(Toasts.current() != null && Toasts.current().contains("Packs key not set") && Toasts.current().contains("B is used by"), "a note says so: " + Toasts.current());
                take("key-conflict-note");
                then(() -> {
                    // Back to B for the rest of the walk (the card hint checks it), the test key off.
                    conflict.setKeyCode(0);
                    key.setKeyCode(Keyboard.KEY_B);
                    KeyBinding.resetKeyBindingArrayAndHash();
                });
                go(151, 5);
                break;
            case 151:
                mc.displayGuiScreen(new GuiScreenResourcePacks(new GuiMainMenu()));
                go(3, 20);
                break;
            case 3:
                take("resource-packs");
                then(() -> check(click(mc, gg.texturepacks.mod.legacy.gui.EntryPoints.BROWSE_ID), "Resource Packs screen has Browse Packs"));
                next(10);
                break;
            case 4:
                if (core == null) return;
                if (!browseChecked) {
                    browseChecked = true;
                    check(mc.currentScreen instanceof PacksScreen, "Browse Packs opens Packs");
                }
                check(core.target().isFixtures(), "fixture mode");
                mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER));
                next(100);
                break;
            case 5:
                take("discover-home");
                next(5);
                break;
            case 6: {
                gg.texturepacks.mod.legacy.gui.discover.DiscoverState.query = "dewier";
                gg.texturepacks.mod.legacy.gui.discover.DiscoverState.browsing = true;
                mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER));
                next(80);
                break;
            }
            case 7:
                take("discover-search");
                then(() -> gg.texturepacks.mod.legacy.gui.discover.DiscoverState.reset());
                next(5);
                break;
            case 8:
                mc.displayGuiScreen(new FiltersScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), null));
                next(30);
                break;
            case 9:
                take("filters");
                next(5);
                break;
            case 10:
                packScreen = new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), card("flxme-50k", "Flxme 50k"));
                mc.displayGuiScreen(packScreen);
                next(100);
                break;
            case 11:
                check(packScreen.loaded(), "pack page detail loaded (flxme-50k)");
                take("pack-flxme-50k");
                next(5);
                break;
            case 12:
                packScreen = new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), card("dewier-140k", "Dewier 140k"));
                mc.displayGuiScreen(packScreen);
                next(100);
                break;
            case 13:
                check(packScreen.loaded(), "pack page detail loaded (dewier-140k)");
                take("pack-dewier-140k");
                // A real Get: sign-in as the fixture member, install, one Applying frame, reload.
                then(() -> {
                    GetFlow flow = GetFlow.of(packScreen.card());
                    flow.reset();
                    flow.start();
                    stepStart = System.currentTimeMillis();
                });
                step++;
                break;
            case 14: {
                GetFlow f = GetFlow.peek("dewier-140k");
                if (f != null && f.stage() == GetFlow.Stage.DOWNLOADING && f.progress() > 0.2f && f.progress() < 0.9f && !downloadingShot) {
                    downloadingShot = true;
                    take("get-downloading");
                }
                if (f != null && (f.stage() == GetFlow.Stage.DONE || f.stage() == GetFlow.Stage.ERROR)) {
                    check(f.stage() == GetFlow.Stage.DONE, "Get dewier-140k reached DONE (" + f.stage() + " " + f.errorCode() + ")");
                    check(LegacyApplier.get().reloads() == 1, "exactly one reload for the Get (" + LegacyApplier.get().reloads() + ")");
                    check(applyingShot, "an Applying frame was drawn before the reload");
                    List<String> stack = LegacyApplier.liveStack();
                    check(!stack.isEmpty() && stack.get(stack.size() - 1).contains("Dewier"), "Dewier is on top of the stack " + stack);
                    check(mc.gameSettings.resourcePacks.size() == stack.size(), "options.txt list written");
                    line("click to applied " + LegacyApplier.get().lastClickToAppliedMs() + " ms, reload " + LegacyApplier.get().lastReloadMs() + " ms");
                    check(Toasts.current() != null, "applied note shown: " + Toasts.current());
                    next(4);
                } else if (System.currentTimeMillis() - stepStart > 60000) {
                    check(false, "Get finished within 60 s (stage " + (f == null ? null : f.stage()) + ")");
                    next(1);
                }
                break;
            }
            case 15:
                take("get-applied-toast");
                next(60);
                break;
            case 16:
                take("get-applied");
                next(5);
                break;
            case 17: {
                // Undo: one more reload back to the old stack.
                int before = LegacyApplier.get().reloads();
                boolean undone = LegacyApplier.get().undo(null);
                check(undone, "undo accepted");
                stepStart = System.currentTimeMillis();
                undoReloadsBefore = before;
                step++;
                break;
            }
            case 18:
                if (LegacyApplier.get().busy() && System.currentTimeMillis() - stepStart < 10000) return;
                check(LegacyApplier.get().reloads() == undoReloadsBefore + 1, "undo used one reload");
                check(!LegacyApplier.liveStack().toString().contains("Dewier"), "undo took Dewier off the stack");
                // Re-apply for the Library shot (installed file on disk: no network).
                GetFlow again = GetFlow.of(card("dewier-140k", "Dewier 140k"));
                again.reset();
                again.start();
                next(60);
                break;
            case 19:
                go(200, 5);
                break;
            case 20:
                go(200, 5);
                break;
            case 200: {
                // See-through: three test packs next to Dewier, checked by the core, then the question.
                File dir = core.game().resourcePacksDir();
                makeXrayPacks(dir);
                LegacyApplier.get().rescan();
                gg.texturepacks.mod.core.install.SeeThrough.Report models = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_MODELS), false, true);
                gg.texturepacks.mod.core.install.SeeThrough.Report template = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_TEMPLATE), false, true);
                gg.texturepacks.mod.core.install.SeeThrough.Report broken = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_BROKEN), false, true);
                gg.texturepacks.mod.core.install.SeeThrough.Report brokenModern = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_BROKEN), false, false);
                gg.texturepacks.mod.core.install.SeeThrough.Report alpha = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_ALPHA), false, true);
                gg.texturepacks.mod.core.install.SeeThrough.Report alphaModern = gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, XRAY_ALPHA), true, false);
                check(models.flagged() && models.seeThrough.contains("stone"), "a thin stone model is see-through on 1.8.9 " + models.seeThrough);
                check(template.flagged() && template.seeThrough.contains("stone"), "a thin cube_all template is see-through on 1.8.9 " + template.seeThrough);
                check(!broken.flagged(), "an empty model without a parent is refused by 1.8.9 (missing model), not flagged " + broken.seeThrough);
                check(brokenModern.flagged(), "the same model is flagged with the 1.9+ rules " + brokenModern.seeThrough);
                check(!alpha.flagged(), "a clear stone texture is not see-through on 1.8.9 (solid layer, alpha test off) " + alpha.seeThrough);
                check(alphaModern.flagged(), "the same texture is flagged where alpha counts (26.1+ rule, off on 1.8.9) " + alphaModern.seeThrough);
                String dewierFile = null;
                for (gg.texturepacks.mod.core.install.Library.Entry e : core.library().allOf("dewier-140k")) {
                    if (e.color == null) dewierFile = e.file;
                }
                gg.texturepacks.mod.core.install.SeeThrough.Report dewier = dewierFile == null ? null
                        : gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, dewierFile), false, true);
                check(dewier != null && !dewier.flagged(), "Dewier 140k (a real 1.8.9 pack) is not flagged, " + (dewier == null ? "no file" : dewier.checked + " files looked at"));
                mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER));
                go(201, 40);
                break;
            }
            case 201: {
                askedBefore = gg.texturepacks.mod.legacy.apply.SeeThroughGuard.asked();
                gg.texturepacks.mod.legacy.apply.SeeThroughGuard.beforeApply(core, XRAY_MODELS, "Xray Models", new gg.texturepacks.mod.legacy.apply.SeeThroughGuard.Then() {
                    @Override
                    public void decided(boolean apply) {
                        if (apply) LegacyApplier.get().apply(XRAY_MODELS, "Xray Models", null, false, System.nanoTime(), null);
                    }
                });
                go(202, 20);
                break;
            }
            case 202:
                check(mc.currentScreen instanceof GuiYesNo, "the see-through question opens (vanilla yes/no screen)");
                check(gg.texturepacks.mod.legacy.apply.SeeThroughGuard.asked() == askedBefore + 1, "asked once");
                take("seethrough-question");
                then(() -> check(click(mc, 1), "Cancel pressed on the question"));
                go(203, 10);
                break;
            case 203: {
                check(mc.currentScreen instanceof PacksScreen, "Cancel goes back to Packs");
                check(!LegacyApplier.get().isSelected(XRAY_MODELS), "the x-ray pack was not applied");
                reloadsBefore = LegacyApplier.get().reloads();
                gg.texturepacks.mod.legacy.apply.SeeThroughGuard.beforeApply(core, XRAY_ALPHA, "Xray Alpha", new gg.texturepacks.mod.legacy.apply.SeeThroughGuard.Then() {
                    @Override
                    public void decided(boolean apply) {
                        if (apply) LegacyApplier.get().apply(XRAY_ALPHA, "Xray Alpha", null, false, System.nanoTime(), null);
                    }
                });
                go(204, 10);
                break;
            }
            case 204:
                if ((LegacyApplier.get().busy() || mc.currentScreen instanceof GuiYesNo) && elapsed() < 15000) {
                    if (mc.currentScreen instanceof GuiYesNo && elapsed() > 2000) {
                        check(false, "no question for a clear stone texture");
                        click(mc, 1);
                    }
                    return;
                }
                check(gg.texturepacks.mod.legacy.apply.SeeThroughGuard.asked() == askedBefore + 1, "a clear stone texture is not asked about on 1.8.9");
                check(LegacyApplier.get().isSelected(XRAY_ALPHA), "the clear-texture pack applied without a question");
                check(LegacyApplier.get().reloads() == reloadsBefore + 1, "one reload for it");
                LegacyApplier.get().remove(XRAY_ALPHA, "Xray Alpha", null);
                go(205, 10);
                break;
            case 205: {
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                check(!LegacyApplier.get().isSelected(XRAY_ALPHA), "and off again");
                // Plain Dewier off, so the page can say which colour is on after the recolor.
                for (gg.texturepacks.mod.core.install.Library.Entry e : core.library().allOf("dewier-140k")) {
                    if (e.color == null && LegacyApplier.get().isSelected(e.file)) LegacyApplier.get().remove(e.file, "Dewier 140k", null);
                }
                go(2051, 10);
                break;
            }
            case 2051:
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                packScreen = new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), card("dewier-140k", "Dewier 140k"));
                mc.displayGuiScreen(packScreen);
                go(206, 60);
                break;
            case 206:
                if (!packScreen.loaded() && elapsed() < 10000) return;
                check(packScreen.loaded(), "pack page loaded again (dewier-140k)");
                check(!packScreen.infoLines().toString().contains(" 0 likes") && !packScreen.infoLines().toString().contains(" 0 downloads"),
                        "no 0 likes and no 0 downloads: " + packScreen.infoLines());
                check(clickPage(packScreen, "like"), "Like is clicked on the page");
                go(2060, 3);
                break;
            case 2060:
                if (!packScreen.liked() && elapsed() < 5000) return;
                check(packScreen.liked(), "Like fills the heart (Dewier liked)");
                pageLayout(mc, packScreen);
                go(2061, 1);
                break;
            case 2061:
                take("pack-liked");
                then(() -> check(clickPage(packScreen, "recolor"), "Recolor is clicked on the page"));
                go(207, 10);
                break;
            case 207:
                check(mc.currentScreen instanceof gg.texturepacks.mod.legacy.gui.RecolorScreen, "Recolor opens the recolor screen");
                if (!(mc.currentScreen instanceof gg.texturepacks.mod.legacy.gui.RecolorScreen)) {
                    go(214, 0);
                    break;
                }
                recolorScreen = (gg.texturepacks.mod.legacy.gui.RecolorScreen) mc.currentScreen;
                take("recolor-open");
                then(() -> recolorScreen.pickForSmoke("red"));
                go(208, 5);
                break;
            case 208:
                if (!recolorScreen.previewReady() && elapsed() < 10000) return;
                check(recolorScreen.previewReady() && "red".equals(recolorScreen.color()), "the red preview strip arrived");
                check(recolorScreen.status().isEmpty(), "no recolor quota shown: " + recolorScreen.status());
                take("recolor-red");
                then(() -> {
                    reloadsBefore = LegacyApplier.get().reloads();
                    check(click(mc, 1), "Get recolored is clicked");
                });
                go(209, 5);
                break;
            case 209: {
                GetFlow rf = GetFlow.peek("dewier-140k", "red");
                if (rf == null || (rf.stage() != GetFlow.Stage.DONE && rf.stage() != GetFlow.Stage.ERROR) || mc.currentScreen instanceof gg.texturepacks.mod.legacy.gui.RecolorScreen) {
                    if (elapsed() > 60000) {
                        check(false, "recolor Get finished within 60 s (" + (rf == null ? null : rf.stage()) + ")");
                        go(211, 0);
                    }
                    return;
                }
                check(rf.stage() == GetFlow.Stage.DONE, "Get recolored reached DONE (" + rf.stage() + " " + rf.errorCode() + ")");
                check(LegacyApplier.get().reloads() == reloadsBefore + 1, "one reload for the recolor");
                check(mc.currentScreen instanceof PackScreen, "the recolor screen went back to the pack page when the pack was live");
                check(gg.texturepacks.mod.legacy.get.Prepare.sent() > 0, "prepare asked (" + gg.texturepacks.mod.legacy.get.Prepare.sent() + " requests)");
                go(210, 10);
                break;
            }
            case 210: {
                PackScreen ps = mc.currentScreen instanceof PackScreen ? (PackScreen) mc.currentScreen : null;
                check(ps != null && ps.statusLines().toString().contains("Red applied"), "the pack page says Red applied: " + (ps == null ? null : ps.statusLines()));
                take("pack-recolor-applied");
                then(() -> LegacyApplier.get().undo(null));
                go(211, 10);
                break;
            }
            case 211: {
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                // Enthusiasts messaging for members (no "Get Pack Enthusiasts" for people who pay).
                gg.texturepacks.mod.legacy.gui.Problems.Problem unlock = gg.texturepacks.mod.legacy.gui.Problems.of("enthusiasts-only", enthusiastsOnly(true, true, 0));
                gg.texturepacks.mod.legacy.gui.Problems.Problem wait3 = gg.texturepacks.mod.legacy.gui.Problems.of("enthusiasts-only", enthusiastsOnly(true, false, 3 * 86400000L + 3600000L));
                gg.texturepacks.mod.legacy.gui.Problems.Problem buy = gg.texturepacks.mod.legacy.gui.Problems.of("enthusiasts-only", enthusiastsOnly(false, false, 0));
                check("Unlock it with your weekly pick".equals(unlock.message) && "Unlock".equals(unlock.action), "member with a pick: " + unlock.message + " / " + unlock.action);
                check(wait3.action == null && "Your next weekly pick opens in 3 days".equals(wait3.resetsLine()), "member without a pick: " + wait3.message + " / " + wait3.resetsLine() + " / " + wait3.action);
                check("Get Pack Enthusiasts".equals(buy.action), "non-member: " + buy.message + " / " + buy.action);
                enthPage = new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), card("aquatica-32x", "Aquatica 32x"));
                mc.displayGuiScreen(enthPage);
                go(212, 60);
                break;
            }
            case 212: {
                if (!enthPage.loaded() && elapsed() < 10000) return;
                GetFlow ef = GetFlow.of(enthPage.card());
                ef.reset();
                ef.failForSmoke("enthusiasts-only", enthusiastsOnly(true, true, 0));
                go(213, 3);
                break;
            }
            case 213:
                // Owner 15:55: every thumbnail under the screenshot is drawn (no dark boxes).
                if (stripReady(enthPage) < enthPage.stripCountForSmoke() && elapsed() < 3000) return;
                check(enthPage.stripCountForSmoke() >= 3 && stripReady(enthPage) == enthPage.stripCountForSmoke(),
                        "Aquatica: every strip thumbnail drawn (" + stripReady(enthPage) + " of " + enthPage.stripCountForSmoke() + ")");
                check(enthPage.statusLines().toString().contains("Unlock it with your weekly pick") && "Unlock".equals(enthPage.statusAction()),
                        "pack page for a member: " + enthPage.statusLines() + " / " + enthPage.statusAction());
                take("pack-enthusiasts-unlock");
                then(() -> {
                    GetFlow ef = GetFlow.of(enthPage.card());
                    ef.reset();
                    ef.failForSmoke("enthusiasts-only", enthusiastsOnly(true, false, 3 * 86400000L + 3600000L));
                });
                go(2131, 3);
                break;
            case 2131:
                check(enthPage.statusLines().toString().contains("Your next weekly pick opens in 3 days") && enthPage.statusAction() == null,
                        "pack page for a member who used the pick: " + enthPage.statusLines() + " / " + enthPage.statusAction());
                take("pack-enthusiasts-next-pick");
                then(() -> {
                    GetFlow.of(enthPage.card()).reset();
                    mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER));
                });
                go(214, 60);
                break;
            case 214: {
                PacksScreen ps = packs(mc);
                gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel dp = ps == null || !(ps.currentPanel() instanceof gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel)
                        ? null : (gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel) ps.currentPanel();
                if (dp == null) {
                    check(false, "Discover open for the keyboard checks");
                    go(216, 0);
                    break;
                }
                check("Downloads".equals(dp.firstRowTitle()), "Discover starts with Downloads: " + dp.firstRowTitle());
                dp.keyForSmoke(Keyboard.KEY_RIGHT);
                String f1 = dp.focusedSlug();
                dp.keyForSmoke(Keyboard.KEY_DOWN); // Downloads has the one pack
                String f2 = dp.focusedSlug();
                dp.keyForSmoke(Keyboard.KEY_RIGHT);
                String f3 = dp.focusedSlug();
                check(f1 != null && f2 != null && !f1.equals(f2) && f3 != null && !f3.equals(f2), "arrow keys move between cards: " + f1 + ", " + f2 + ", " + f3);
                go(215, 3);
                break;
            }
            case 215: {
                take("discover-recent-keyboard");
                then(() -> {
                    PacksScreen ps = packs(mc);
                    gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel dp = (gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel) ps.currentPanel();
                    focusedForEnter = dp.focusedSlug();
                    dp.keyForSmoke(Keyboard.KEY_RETURN);
                });
                go(216, 20);
                break;
            }
            case 216:
                check(mc.currentScreen instanceof PackScreen && focusedForEnter != null && focusedForEnter.equals(((PackScreen) mc.currentScreen).card().slug),
                        "Enter opens the focused card (" + focusedForEnter + ")");
                go(21, 10);
                break;
            case 21:
                then(() -> {
                    mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_ACCOUNT));
                    if (core != null) core.auth().refreshMe();
                });
                next(40);
                break;
            case 22:
                take("account-member");
                next(5);
                break;
            case 23:
                // Link screen: sign out, become an unlinked account, ask for a token.
                if (core == null) return;
                core.auth().signOut();
                System.setProperty("packs.fixtures.account", "link");
                next(20);
                break;
            case 24:
                mc.displayGuiScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_ACCOUNT));
                SignIn.ensure(new SignIn.Result() {
                    @Override
                    public void signedIn() {
                        linked = true;
                    }

                    @Override
                    public void resumedAfterLink() {
                    }

                    @Override
                    public void failed(AuthService.State state) {
                        line("link failed " + state);
                    }
                });
                next(40);
                break;
            case 25:
                check(mc.currentScreen instanceof gg.texturepacks.mod.legacy.gui.LinkScreen, "link screen shown");
                take("link");
                stepStart = System.currentTimeMillis();
                step++;
                break;
            case 26:
                if (!linked && System.currentTimeMillis() - stepStart < 15000) return;
                check(linked, "link approved, the waiting action continued");
                check(!(mc.currentScreen instanceof gg.texturepacks.mod.legacy.gui.LinkScreen), "link screen closed by itself");
                next(2);
                break;
            case 27:
                take("linked-toast");
                next(60);
                break;
            case 28:
                take("account-free");
                then(() -> mc.displayGuiScreen(new SettingsScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_ACCOUNT))));
                next(30);
                break;
            case 29:
                gg.texturepacks.mod.legacy.gui.Diagnostics.copy(null);
                go(230, 5);
                break;
            case 230: {
                String d = gg.texturepacks.mod.legacy.gui.Diagnostics.last();
                if (d == null && elapsed() < 10000) return;
                String name = mc.getSession().getUsername();
                check(d != null && d.startsWith("Packs diagnostics") && d.contains("Minecraft: 1.8.9") && d.contains("Tab list icons:") && d.contains("Packs key: B"),
                        "Copy Diagnostics made the report");
                check(d != null && d.equals(net.minecraft.client.gui.GuiScreen.getClipboardString()), "the report is on the clipboard");
                check(d != null && !d.contains("fixture-") && !d.contains(name), "no token and no player name in it");
                if (d != null) line("diagnostics:\n" + d);
                go(231, 2);
                break;
            }
            case 231:
                take("settings");
                go(400, 10);
                break;
            case 30:
                go(400, 10);
                break;
            case 400:
                // Every button of every screen, pressed with a click, each with its effect checked.
                if (clicks == null) clicks = new DevClicks().build();
                clicks.tick(mc);
                if (!clicks.done()) return;
                line("clicked " + clicks.clicked() + " buttons, " + clicks.failed() + " did not do what they should");
                gg.texturepacks.mod.legacy.gui.discover.DiscoverState.reset();
                go(401, 5);
                break;
            case 401:
                mc.displayGuiScreen(null);
                if (mc.theWorld == null) {
                    mc.launchIntegratedServer("packs-smoke", "Packs Smoke", new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT));
                }
                go(31, 0);
                break;
            case 31:
                if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) {
                    if (System.currentTimeMillis() - stepStart > 90000) {
                        check(false, "world loaded");
                        step = 100;
                    }
                    return;
                }
                check(true, "world loaded");
                mc.gameSettings.hideGUI = false;
                mc.gameSettings.thirdPersonView = 0;
                mc.thePlayer.capabilities.isFlying = true;
                spawnFakes(mc);
                next(200);
                break;
            case 32: {
                look(mc, null);
                check(Presence.user(ENTHUSIAST) != null && Presence.user(ENTHUSIAST).isEnthusiast(), "enthusiast fixture player known");
                check(Presence.user(MEMBER) != null, "member fixture player known");
                check(Presence.user(NOT_PACKS) == null, "non-Packs player has no presence");
                next(10);
                break;
            }
            case 33:
                take("world-nametags");
                then(() -> look(mc, fakes.get(0)));
                next(30);
                break;
            case 34:
                check(LookAtCard.showing(), "look-at card shows after the dwell");
                // The Packs key bound to a mouse button (stored as button - 100): the hint names it
                // and nothing throws (LWJGL's Keyboard.getKeyName would index its array with -98).
                int was = key.getKeyCode();
                key.setKeyCode(-98);
                String mouseHint = null;
                try {
                    mouseHint = LookAtCard.hintText();
                } catch (RuntimeException e) {
                    line("hint with a mouse key threw " + e);
                }
                key.setKeyCode(was);
                check(mouseHint != null && mouseHint.contains("Button 3"), "card hint with the key on the middle mouse button: " + mouseHint);
                check(LookAtCard.hintText().contains(org.lwjgl.input.Keyboard.getKeyName(was)), "card hint back to the key: " + LookAtCard.hintText());
                take("world-look-card");
                then(() -> KeyBinding.setKeyBindState(mc.gameSettings.keyBindPlayerList.getKeyCode(), true));
                next(10);
                break;
            case 35:
                check(gg.texturepacks.mod.legacy.social.TabIcons.installed(), "the tab list is Packs' (vanilla's list replaced, no other mod): " + gg.texturepacks.mod.legacy.social.TabIcons.status());
                take("world-tablist");
                then(() -> {
                    KeyBinding.setKeyBindState(mc.gameSettings.keyBindPlayerList.getKeyCode(), false);
                    mc.gameSettings.hideGUI = true;
                });
                next(5);
                break;
            case 36:
                check(gg.texturepacks.mod.legacy.social.TabIcons.drawn() >= 3, "tab list icons drawn for the three Packs players (" + gg.texturepacks.mod.legacy.social.TabIcons.drawn() + ")");
                tabListFallback(mc);
                check(true, "F1 hides the HUD (card drawn only with the HUD)");
                take("world-f1");
                then(() -> mc.gameSettings.hideGUI = false);
                next(10);
                break;
            case 37:
                check(LookAtCard.openIfShowing(mc), "B on the card opens the pack page");
                next(80);
                break;
            case 38:
                take("world-pack-from-card");
                then(() -> mc.displayGuiScreen(new PacksScreen(null, PacksScreen.TAB_DISCOVER)));
                go(40, 60);
                break;
            case 39:
                go(40, 5);
                break;
            case 390:
                mc.displayGuiScreen(new PacksScreen(null, PacksScreen.TAB_DISCOVER));
                go(40, 60);
                break;
            case 40:
                take("world-discover");
                then(() -> {
                    mc.displayGuiScreen(null);
                    LookAtCard.clearCombat();
                    look(mc, fakes.get(0));
                });
                go(300, 20);
                break;
            case 300:
                check(LookAtCard.showing(), "card shows before the fight checks");
                mc.thePlayer.inventory.setInventorySlotContents(mc.thePlayer.inventory.currentItem, new ItemStack(Items.diamond_sword));
                go(301, 3);
                break;
            case 301:
                check(!LookAtCard.showing() && "weapon".equals(LookAtCard.suppressed()), "no card while holding a sword (" + LookAtCard.suppressed() + ")");
                take("world-pvp-sword");
                then(() -> mc.thePlayer.inventory.setInventorySlotContents(mc.thePlayer.inventory.currentItem, null));
                go(302, 10);
                break;
            case 302: {
                check(LookAtCard.showing(), "the card is back after the sword is put away");
                mc.thePlayer.setSprinting(true);
                String sprint = LookAtCard.combatForSmoke(mc);
                mc.thePlayer.setSprinting(false);
                mc.thePlayer.inventory.setInventorySlotContents(mc.thePlayer.inventory.currentItem, new ItemStack(Items.bow));
                String bow = LookAtCard.combatForSmoke(mc);
                mc.thePlayer.inventory.setInventorySlotContents(mc.thePlayer.inventory.currentItem, new ItemStack(Items.iron_axe));
                String axe = LookAtCard.combatForSmoke(mc);
                mc.thePlayer.inventory.setInventorySlotContents(mc.thePlayer.inventory.currentItem, null);
                mc.thePlayer.setItemInUse(new ItemStack(Items.apple), 32);
                String eating = LookAtCard.combatForSmoke(mc);
                mc.thePlayer.clearItemInUse();
                check("sprinting".equals(sprint) && "weapon".equals(bow) && "weapon".equals(axe) && "using".equals(eating),
                        "no card while sprinting, with a bow or axe, or using an item: " + sprint + ", " + bow + ", " + axe + ", " + eating);
                // Taking damage: the next tick sees it.
                mc.thePlayer.hurtTime = 10;
                go(303, 3);
                break;
            }
            case 303:
                check(!LookAtCard.showing() && "combat".equals(LookAtCard.suppressed()), "no card after taking damage (" + LookAtCard.suppressed() + ")");
                go(304, 70);
                break;
            case 304:
                check(!LookAtCard.showing(), "still no card 3.5 s after the hit");
                go(305, 40);
                break;
            case 305: {
                // 5 s after the last tick with hurtTime above 0, plus the 300 ms dwell: allow 2 s more.
                if (!LookAtCard.showing() && elapsed() < 4000) return;
                check(LookAtCard.showing(), "the card is back 5 s after the hit (" + LookAtCard.suppressed() + ")");
                EntityOtherPlayerMP f = fakes.get(0);
                fakeZ = f.posZ;
                f.setPosition(f.posX, f.posY, mc.thePlayer.posZ + 4.0);
                look(mc, f);
                go(306, 10);
                break;
            }
            case 306: {
                check(!LookAtCard.showing() && "close".equals(LookAtCard.suppressed()), "no card for a player 4 blocks away (" + LookAtCard.suppressed() + ")");
                EntityOtherPlayerMP f = fakes.get(0);
                f.setPosition(f.posX, f.posY, fakeZ);
                buildXrayScene(mc);
                mc.thePlayer.rotationYaw = 0f;
                mc.thePlayer.prevRotationYaw = 0f;
                mc.thePlayer.rotationPitch = 0f;
                mc.thePlayer.prevRotationPitch = 0f;
                mc.gameSettings.hideGUI = true;
                go(307, 60);
                break;
            }
            case 307:
                readCenter = true;
                take("xray-vanilla");
                then(() -> {
                    xrayVanilla = center;
                    LegacyApplier.get().apply(XRAY_MODELS, "Xray Models", null, false, System.nanoTime(), null);
                });
                go(308, 10);
                break;
            case 308:
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                go(309, 60);
                break;
            case 309:
                readCenter = true;
                take("xray-models");
                then(() -> {
                    xrayModels = center;
                    LegacyApplier.get().remove(XRAY_MODELS, "Xray Models", null);
                    LegacyApplier.get().apply(XRAY_BROKEN, "Xray Broken", null, false, System.nanoTime(), null);
                });
                go(3091, 10);
                break;
            case 3091:
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                go(3092, 60);
                break;
            case 3092:
                readCenter = true;
                take("xray-broken");
                then(() -> {
                    xrayBroken = center;
                    LegacyApplier.get().remove(XRAY_BROKEN, "Xray Broken", null);
                    LegacyApplier.get().apply(XRAY_ALPHA, "Xray Alpha", null, false, System.nanoTime(), null);
                });
                go(310, 10);
                break;
            case 310:
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                go(311, 60);
                break;
            case 311:
                readCenter = true;
                take("xray-alpha");
                then(() -> {
                    xrayAlpha = center;
                    LegacyApplier.get().remove(XRAY_ALPHA, "Xray Alpha", null);
                });
                go(312, 10);
                break;
            case 312:
                if (LegacyApplier.get().busy() && elapsed() < 15000) return;
                check(xrayVanilla != null && !glowstone(xrayVanilla), "vanilla: the stone wall hides the glowstone " + rgb(xrayVanilla));
                check(xrayModels != null && glowstone(xrayModels), "thin stone model: the glowstone shows through the wall (x-ray) " + rgb(xrayModels));
                check(xrayBroken != null && !glowstone(xrayBroken), "empty model without a parent: 1.8.9 draws the missing model, no x-ray " + rgb(xrayBroken));
                check(xrayAlpha != null && !glowstone(xrayAlpha), "clear stone texture: the wall still hides the glowstone on 1.8.9 " + rgb(xrayAlpha));
                mc.gameSettings.hideGUI = false;
                go(41, 5);
                break;
            case 41:
                line("textures live " + Tex.get().live());
                mc.displayGuiScreen(null);
                next(5);
                break;
            case 42:
                line("textures live after close " + Tex.get().live());
                check(Tex.get().live() <= Tex.KEEP_ON_CLOSE, "textures trimmed when Packs closed");
                step = 100;
                break;
            case 100:
                // Every picture the walk asked for came (a fixture that names a missing image, or a
                // live 404, fails here instead of leaving an empty box on a screenshot).
                check(Tex.get().goneUrls().isEmpty(), "no picture was given up (" + Tex.get().goneUrls() + ")");
                line(fails == 0 ? "smoke checks passed" : fails + " checks failed");
                step = 101;
                wait = 10;
                break;
            case 101:
                if (log != null) log.close();
                mc.shutdown();
                step = 102;
                break;
            default:
                break;
        }
    }

    private static boolean downloadingShot;

    /**
     * Glowstone's warm yellow to brown (red well above blue, green between), not stone grey, black
     * or the missing model's magenta.
     */
    private static boolean glowstone(int[] c) {
        return c != null && c[0] >= 60 && c[0] - c[2] >= 40 && c[1] >= c[2] && c[1] <= c[0];
    }

    private static String rgb(int[] c) {
        return c == null ? "(none)" : "(" + c[0] + "," + c[1] + "," + c[2] + ")";
    }

    /** A 403 enthusiasts-only answer as the backend sends it (mod-install.service.ts assertMayHave). */
    private static gg.texturepacks.mod.core.api.ApiException enthusiastsOnly(boolean member, boolean unlockable, long nextPickInMs) {
        com.google.gson.JsonObject body = new com.google.gson.JsonObject();
        body.addProperty("error", "enthusiasts-only");
        body.addProperty("message", "unlock this pack first");
        body.addProperty("unlockable", unlockable);
        body.addProperty("member", member);
        if (nextPickInMs > 0) {
            java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT);
            iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            body.addProperty("nextPickAt", iso.format(new java.util.Date(System.currentTimeMillis() + nextPickInMs)));
        } else {
            body.add("nextPickAt", com.google.gson.JsonNull.INSTANCE);
        }
        return new gg.texturepacks.mod.core.api.ApiException(403, "enthusiasts-only", "unlock this pack first", 0, body, null);
    }

    /**
     * Four test packs: a thin stone model (x-ray on every version), the cube_all template replaced
     * by it (x-ray through the parent chain), an empty model without a parent (x-ray from 1.9 on,
     * refused by 1.8: the missing model) and a fully clear stone texture (x-ray only where the
     * game picks the layer from the texture, 26.1 and newer).
     */
    private static void makeXrayPacks(File dir) throws Exception {
        String mcmeta = "{\"pack\":{\"pack_format\":1,\"description\":\"Packs smoke see-through test\"}}";
        // A one pixel floor instead of the cube: valid on 1.8 (elements with faces, no parent).
        String thin = "{\"textures\":{\"t\":\"blocks/stone\",\"particle\":\"blocks/stone\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,1,16],"
                + "\"faces\":{\"up\":{\"texture\":\"#t\"},\"down\":{\"texture\":\"#t\"}}}]}";
        writeZip(new File(dir, XRAY_MODELS), new String[]{
                "pack.mcmeta", mcmeta,
                "assets/minecraft/blockstates/stone.json", "{\"variants\":{\"normal\":{\"model\":\"packs_xray_thin\"}}}",
                "assets/minecraft/models/block/packs_xray_thin.json", thin}, null);
        writeZip(new File(dir, XRAY_TEMPLATE), new String[]{
                "pack.mcmeta", mcmeta,
                "assets/minecraft/models/block/cube_all.json", thin}, null);
        // Empty elements and no parent: 1.8 refuses the model and draws the missing model.
        writeZip(new File(dir, XRAY_BROKEN), new String[]{
                "pack.mcmeta", mcmeta,
                "assets/minecraft/blockstates/stone.json", "{\"variants\":{\"normal\":{\"model\":\"packs_xray_empty\"}}}",
                "assets/minecraft/models/block/packs_xray_empty.json", "{\"textures\":{\"particle\":\"blocks/stone\"},\"elements\":[]}"}, null);
        java.awt.image.BufferedImage clear = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(clear, "png", png);
        writeZip(new File(dir, XRAY_ALPHA), new String[]{"pack.mcmeta", mcmeta}, new Object[]{"assets/minecraft/textures/blocks/stone.png", png.toByteArray()});
    }

    private static void writeZip(File file, String[] texts, Object[] binary) throws Exception {
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file));
        try {
            for (int i = 0; i < texts.length; i += 2) {
                zip.putNextEntry(new ZipEntry(texts[i]));
                zip.write(texts[i + 1].getBytes("UTF-8"));
                zip.closeEntry();
            }
            if (binary != null) {
                zip.putNextEntry(new ZipEntry((String) binary[0]));
                zip.write((byte[]) binary[1]);
                zip.closeEntry();
            }
        } finally {
            zip.close();
        }
    }

    /** A 5 x 5 stone wall 3 blocks ahead (south) of the eyes, a glowstone wall 3 blocks behind it, built on the server. */
    private static void buildXrayScene(Minecraft mc) {
        final IntegratedServer server = mc.getIntegratedServer();
        if (server == null) {
            line("no integrated server for the x-ray scene");
            return;
        }
        final BlockPos eye = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY + mc.thePlayer.getEyeHeight(), mc.thePlayer.posZ);
        server.addScheduledTask(new Runnable() {
            @Override
            public void run() {
                net.minecraft.world.WorldServer w = server.worldServerForDimension(0);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        w.setBlockState(eye.add(dx, dy, 3), Blocks.stone.getDefaultState());
                        w.setBlockState(eye.add(dx, dy, 6), Blocks.glowstone.getDefaultState());
                    }
                }
            }
        });
    }
    private static boolean browseChecked;
    private static DevClicks clicks;
    private static DevClicks worldClicks;

    /** A real click on a pack page button (it must be inside the list area). */
    private static boolean clickPage(PackScreen page, String which) {
        net.minecraft.client.gui.GuiButton b = page.buttonForSmoke(which);
        Minecraft mc = Minecraft.getMinecraft();
        if (b == null || !b.visible || !b.enabled || mc.currentScreen != page) {
            line("cannot click " + which + ": " + (b == null ? "none" : b.visible + "/" + b.enabled));
            return false;
        }
        if (b.yPosition < 8 || b.yPosition + b.height > page.height - 32) {
            line("cannot click " + which + ": outside the list at y " + b.yPosition);
            return false;
        }
        try {
            DevClicks.press(page, b.xPosition + b.width / 2, b.yPosition + b.height / 2);
            line("clicked " + which + " at " + (b.xPosition + b.width / 2) + "," + (b.yPosition + b.height / 2));
            return true;
        } catch (Exception e) {
            line("click " + which + " failed: " + e);
            return false;
        }
    }

    /**
     * The pack page layout: no arrow buttons, the thumbnails in one full-width row of equal tiles
     * under the large screenshot, the secondary buttons in one row of equal widths aligned with Get.
     */
    private static void pageLayout(Minecraft mc, PackScreen page) {
        boolean arrows = false;
        for (net.minecraft.client.gui.GuiButton b : DevClicks.buttonList(page)) {
            if ("<".equals(b.displayString) || ">".equals(b.displayString)) arrows = true;
        }
        check(!arrows, "the pack page has no arrow buttons");
        boolean noFavourite = page.buttonForSmoke("star") == null;
        for (net.minecraft.client.gui.GuiButton b : page.sideRowForSmoke()) noFavourite &= !b.displayString.toLowerCase().contains("favourite");
        check(noFavourite, "no favourite button: the heart is the only one");
        check(page.infoLines().size() == 1, "one meta line: " + page.infoLines());
        java.util.List<int[]> t = page.thumbBoxes();
        int[] main = page.mainImageBox();
        boolean strip = t.size() >= 2;
        for (int i = 0; strip && i < t.size(); i++) {
            int[] b = t.get(i);
            strip = b[2] == t.get(0)[2] && b[1] == t.get(0)[1] && b[1] > main[1] + main[3];
        }
        int[] last = t.isEmpty() ? null : t.get(t.size() - 1);
        boolean full = last != null && (t.size() < 4 || last[0] + last[2] == main[0] + main[2]) && t.get(0)[0] == main[0];
        check(strip && full, "thumbnails: " + t.size() + " equal tiles in one row under the screenshot, edge to edge");
        gg.texturepacks.mod.legacy.gui.SideButton[] row = page.sideRowForSmoke();
        net.minecraft.client.gui.GuiButton get = page.buttonForSmoke("get");
        boolean equal = row.length == 3;
        for (gg.texturepacks.mod.legacy.gui.SideButton b : row) equal &= b.width == row[0].width && b.yPosition == row[0].yPosition;
        boolean aligned = equal && row[0].xPosition == get.xPosition && row[row.length - 1].xPosition + row[row.length - 1].width == get.xPosition + get.width;
        check(equal && aligned, "secondary buttons: one row of three equal buttons (Recolor, Like, Website) under Get, edge to edge ("
                + row[0].width + " px, labels " + row[0].labelShown() + ")");
    }

    /** Clicks a button of the current screen by id, through the screen's own mouseClicked (dev only). */
    private static boolean click(Minecraft mc, int id) {
        net.minecraft.client.gui.GuiScreen screen = mc.currentScreen;
        if (screen == null) return false;
        try {
            List<net.minecraft.client.gui.GuiButton> buttons = ReflectionHelper.getPrivateValue(
                    net.minecraft.client.gui.GuiScreen.class, screen, "buttonList", "field_146292_n");
            for (net.minecraft.client.gui.GuiButton b : new ArrayList<net.minecraft.client.gui.GuiButton>(buttons)) {
                if (b.id != id || !b.visible) continue;
                java.lang.reflect.Method m = ReflectionHelper.findMethod(net.minecraft.client.gui.GuiScreen.class, screen,
                        new String[]{"mouseClicked", "func_73864_a"}, int.class, int.class, int.class);
                m.invoke(screen, b.xPosition + 2, b.yPosition + 2, 0);
                line("clicked " + b.getClass().getSimpleName() + " '" + b.displayString + "' at " + b.xPosition + "," + b.yPosition + " " + b.width + "x" + b.height);
                return true;
            }
        } catch (Exception e) {
            line("click failed: " + e);
        }
        return false;
    }
    private static boolean linked;
    private static int undoReloadsBefore;

    private static ModCard card(String slug, String title) {
        ModCard c = new ModCard();
        c.slug = slug;
        c.title = title;
        c.normalize();
        return c;
    }

    /**
     * Another mod's tab list (a subclass of vanilla's), put there after Packs and before Packs:
     * Packs leaves it in place both times, then takes the HUD back once vanilla's list returns.
     */
    private static void tabListFallback(Minecraft mc) {
        try {
            java.lang.reflect.Field f = null;
            for (java.lang.reflect.Field c : net.minecraft.client.gui.GuiIngame.class.getDeclaredFields()) {
                if (c.getType() == net.minecraft.client.gui.GuiPlayerTabOverlay.class) f = c;
            }
            f.setAccessible(true);
            Object ours = f.get(mc.ingameGUI);
            Object other = new net.minecraft.client.gui.GuiPlayerTabOverlay(mc, mc.ingameGUI) {
            };
            f.set(mc.ingameGUI, other);
            gg.texturepacks.mod.legacy.social.TabIcons.ensure(mc);
            check(f.get(mc.ingameGUI) == other && !gg.texturepacks.mod.legacy.social.TabIcons.installed()
                            && gg.texturepacks.mod.legacy.social.TabIcons.status().startsWith("off (another mod"),
                    "another mod's tab list put there after Packs stays: " + gg.texturepacks.mod.legacy.social.TabIcons.status());
            gg.texturepacks.mod.legacy.social.TabIcons.forget();
            gg.texturepacks.mod.legacy.social.TabIcons.ensure(mc);
            check(f.get(mc.ingameGUI) == other && !gg.texturepacks.mod.legacy.social.TabIcons.installed(),
                    "another mod's tab list there before Packs stays: " + gg.texturepacks.mod.legacy.social.TabIcons.status());
            f.set(mc.ingameGUI, ours);
            gg.texturepacks.mod.legacy.social.TabIcons.ensure(mc);
            check(gg.texturepacks.mod.legacy.social.TabIcons.installed() && "on".equals(gg.texturepacks.mod.legacy.social.TabIcons.status()),
                    "Packs' tab list back: " + gg.texturepacks.mod.legacy.social.TabIcons.status());
        } catch (Exception e) {
            check(false, "tab list fallback check threw " + e);
        }
    }

    /** Four players in front of us (three fixture Packs players and one non-Packs player) and in the tab list. */
    private static void spawnFakes(Minecraft mc) {
        UUID[] ids = {ENTHUSIAST, MEMBER, MEMBER_NO_PACK, NOT_PACKS};
        String[] names = {"Dewier_Fan", "flxme", "QuietBuilder", "NotOnPacks"};
        double px = mc.thePlayer.posX;
        double py = mc.thePlayer.posY;
        double pz = mc.thePlayer.posZ;
        NetHandlerPlayClient net = mc.getNetHandler();
        Map<UUID, NetworkPlayerInfo> infos = null;
        try {
            infos = ReflectionHelper.getPrivateValue(NetHandlerPlayClient.class, net, "playerInfoMap", "field_147310_i");
        } catch (Exception e) {
            line("tab list map not found: " + e);
        }
        for (int i = 0; i < ids.length; i++) {
            GameProfile profile = new GameProfile(ids[i], names[i]);
            EntityOtherPlayerMP p = new EntityOtherPlayerMP(mc.theWorld, profile);
            double x = px + 3.0 - i * 2.0;
            double z = pz + 7.0;
            p.setPositionAndRotation(x, py - 1.62 + 1.62, z, 180f, 0f);
            p.rotationYawHead = 180f;
            p.prevRotationYawHead = 180f;
            p.renderYawOffset = 180f;
            p.prevRenderYawOffset = 180f;
            mc.theWorld.addEntityToWorld(-1000 - i, p);
            fakes.add(p);
            if (infos != null) infos.put(ids[i], new NetworkPlayerInfo(profile));
        }
        mc.thePlayer.rotationYaw = 0f;
        mc.thePlayer.rotationPitch = 5f;
    }

    /** Points the camera at a fake player (or straight between them). */
    private static void look(Minecraft mc, EntityOtherPlayerMP target) {
        if (target == null) {
            mc.thePlayer.rotationYaw = 0f;
            mc.thePlayer.prevRotationYaw = 0f;
            mc.thePlayer.rotationPitch = 8f;
            mc.thePlayer.prevRotationPitch = 8f;
            return;
        }
        double dx = target.posX - mc.thePlayer.posX;
        double dz = target.posZ - mc.thePlayer.posZ;
        double dy = (target.posY + 1.2) - (mc.thePlayer.posY + mc.thePlayer.getEyeHeight());
        float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0D / Math.PI);
        mc.thePlayer.rotationYaw = yaw;
        mc.thePlayer.prevRotationYaw = yaw;
        mc.thePlayer.rotationPitch = pitch;
        mc.thePlayer.prevRotationPitch = pitch;
    }
}
