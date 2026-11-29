package gg.texturepacks.mod.ornithe.dev;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.DevHooks;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.get.GetFlow;
import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import gg.texturepacks.mod.ornithe.gui.FiltersScreen;
import gg.texturepacks.mod.ornithe.gui.PackScreen;
import gg.texturepacks.mod.ornithe.gui.PacksScreen;
import gg.texturepacks.mod.ornithe.gui.SettingsScreen;
import gg.texturepacks.mod.ornithe.gui.Snackbar;
import gg.texturepacks.mod.ornithe.gui.Tex;
import gg.texturepacks.mod.ornithe.gui.discover.DiscoverPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.KeyBinding;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * End-to-end automated smoke walk for Ornithe 1.8.9 (stripped from release jars). Exercises
 * OneClient/vanilla startup, Discover, Account, Settings, Filters, PackScreen, real download +
 * auto-equip + Undo, and Resource Packs / Packed Packs entry button, capturing GL screenshots.
 */
public final class OrnitheSmoke implements DevHooks {
    private final File outDir;
    private final List<String> lines = new ArrayList<String>();
    private final List<String> failures = new ArrayList<String>();
    private int step;
    private int ticks;
    private int stepTicks;
    private String pendingShot;
    private Screen titleScreen;
    private PacksScreen packsScreen;
    private ModCard picked;
    private int reloadsBefore;
    private boolean finished;

    public OrnitheSmoke() {
        this.outDir = new File(System.getProperty("packs.smoke"));
        this.outDir.mkdirs();
    }

    @Override
    public void init(KeyBinding openKey) {
        note("init: key=" + (openKey != null ? openKey.getName() : "null"));
    }

    @Override
    public void afterFrame() {
        if (pendingShot != null) {
            String name = pendingShot;
            pendingShot = null;
            try {
                Minecraft mc = Minecraft.getInstance();
                Screenshot.take(outDir, name, mc.width, mc.height, mc.getRenderTarget());
                note("shot: " + name);
            } catch (Throwable t) {
                fail("screenshot " + name + " failed: " + t);
            }
        }
    }

    @Override
    public void tick(Minecraft mc) {
        if (finished) return;
        ticks++;
        stepTicks++;
        if (ticks > 20 * 120) {
            fail("timeout at step " + step);
            finish(mc);
            return;
        }
        try {
            runStep(mc);
        } catch (Throwable t) {
            fail("exception at step " + step + ": " + t);
            finish(mc);
        }
    }

    private void advance(int next) {
        step = next;
        stepTicks = 0;
    }

    private void runStep(Minecraft mc) {
        switch (step) {
            case 0:
                // Wait for title / OneClient lobby screen and PacksCore ready via title prewarm.
                if (mc.screen != null && EntryPoints.isTitle(mc.screen) && OrnitheClient.coreOrNull() != null) {
                    titleScreen = mc.screen;
                    note("titleScreen=" + mc.screen.getClass().getName() + " coreReady=true");
                    pendingShot = "01-title.png";
                    advance(1);
                }
                break;
            case 1:
                if (stepTicks < 10) return;
                OrnitheClient.openScreen(titleScreen);
                advance(2);
                break;
            case 2:
                if (!(mc.screen instanceof PacksScreen)) {
                    fail("PacksScreen did not open: " + mc.screen);
                    finish(mc);
                    return;
                }
                packsScreen = (PacksScreen) mc.screen;
                if (packsScreen.currentPanel() instanceof DiscoverPanel) {
                    DiscoverPanel dp = (DiscoverPanel) packsScreen.currentPanel();
                    if (dp.homeLoaded() && dp.firstCard() != null && stepTicks >= 35) {
                        picked = dp.firstCard();
                        PacksCore c = OrnitheClient.coreOrNull();
                        if (c != null && c.target().isFixtures()) {
                            ModCard fix = new ModCard();
                            fix.slug = "dewier-140k";
                            fix.title = "Dewier 140k";
                            fix.normalize();
                            picked = fix;
                        }
                        note("discover: sections=" + dp.sectionCount() + " first=" + picked.slug + " texLive=" + Tex.get().live());
                        pendingShot = "02-discover.png";
                        advance(3);
                    }
                }
                break;
            case 3:
                if (stepTicks < 10) return;
                packsScreen.selectTab(PacksScreen.TAB_ACCOUNT);
                advance(4);
                break;
            case 4:
                if (stepTicks == 15) {
                    pendingShot = "03-account.png";
                    advance(5);
                }
                break;
            case 5:
                if (stepTicks < 5) return;
                mc.openScreen(new SettingsScreen(packsScreen));
                advance(6);
                break;
            case 6:
                if (stepTicks == 10) {
                    note("settings: opened=" + (mc.screen instanceof SettingsScreen));
                    mc.openScreen(new FiltersScreen(packsScreen, null));
                    advance(7);
                }
                break;
            case 7:
                if (stepTicks == 10) {
                    note("filters: opened=" + (mc.screen instanceof FiltersScreen));
                    packsScreen.selectTab(PacksScreen.TAB_DISCOVER);
                    mc.openScreen(new PackScreen(packsScreen, picked));
                    advance(8);
                }
                break;
            case 8:
                if (mc.screen instanceof PackScreen) {
                    PackScreen ps = (PackScreen) mc.screen;
                    if (ps.loaded() && stepTicks >= 30) {
                        note("packScreen: loaded=" + picked.slug + " texLive=" + Tex.get().live());
                        pendingShot = "04-pack.png";
                        reloadsBefore = OrnitheApplier.get().reloads();
                        ps.triggerGet();
                        advance(9);
                    }
                }
                break;
            case 9: {
                GetFlow flow = GetFlow.peek(picked.slug);
                if (flow != null && flow.stage() == GetFlow.Stage.ERROR) {
                    fail("GetFlow error: " + flow.errorCode() + " / " + flow.apiError());
                    finish(mc);
                    return;
                }
                if (flow != null && flow.stage() == GetFlow.Stage.DONE && OrnitheApplier.get().reloads() > reloadsBefore) {
                    PacksCore core = OrnitheClient.coreOrNull();
                    int liveCount = OrnitheApplier.liveStack().size();
                    note("applied: slug=" + picked.slug + " reloads=" + OrnitheApplier.get().reloads()
                            + " liveStack=" + liveCount + " optionsPacks=" + mc.options.resourcePacks.size()
                            + " libraryCount=" + (core != null ? core.library().allOf(picked.slug).size() : 0));
                    if (liveCount < 1 || mc.options.resourcePacks.isEmpty()) {
                        fail("pack not active after auto-equip");
                    }
                    pendingShot = "05-applied.png";
                    advance(10);
                }
                break;
            }
            case 10:
                if (stepTicks < 15) return;
                reloadsBefore = OrnitheApplier.get().reloads();
                boolean undone = Snackbar.undo();
                note("undo: triggered=" + undone);
                if (!undone) fail("Snackbar.undo() returned false");
                advance(11);
                break;
            case 11:
                if (OrnitheApplier.get().reloads() > reloadsBefore && !OrnitheApplier.get().busy()) {
                    note("undone: liveStack=" + OrnitheApplier.liveStack().size() + " optionsPacks=" + mc.options.resourcePacks.size());
                    // Open Resource Packs screen (Packed Packs replaces it inside OneClient!)
                    mc.openScreen(new ResourcePacksScreen(titleScreen));
                    advance(12);
                }
                break;
            case 12:
                if (stepTicks == 15) {
                    String screenName = mc.screen == null ? "null" : mc.screen.getClass().getName();
                    boolean hasBrowse = hasButton(mc.screen, EntryPoints.BROWSE_ID);
                    note("resourcePacksScreen=" + screenName + " hasBrowseButton=" + hasBrowse);
                    if (!hasBrowse) fail("Browse button missing on " + screenName);
                    pendingShot = "06-resourcepacks.png";
                    advance(13);
                }
                break;
            case 13:
                if (stepTicks >= 10) finish(mc);
                break;
            default:
                finish(mc);
                break;
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean hasButton(Screen screen, int id) {
        if (screen == null) return false;
        Class<?> c = screen.getClass();
        while (c != null) {
            for (Field f : c.getDeclaredFields()) {
                if (List.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(screen);
                        if (v instanceof List) {
                            for (Object o : (List<?>) v) {
                                if (o instanceof ButtonWidget && ((ButtonWidget) o).id == id) return true;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private void note(String s) {
        lines.add(s);
        Log.info("[OrnitheSmoke] " + s);
    }

    private void fail(String s) {
        failures.add(s);
        lines.add("FAIL: " + s);
        Log.error("[OrnitheSmoke] FAIL: " + s, null);
    }

    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        lines.add("SUMMARY: failures=" + failures.size());
        File report = new File(outDir, "smoke-report.txt");
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(report), StandardCharsets.UTF_8);
            try {
                for (String l : lines) {
                    w.write(l);
                    w.write('\n');
                }
            } finally {
                w.close();
            }
        } catch (Throwable t) {
            Log.error("failed writing smoke-report.txt", t);
        }
        Log.info("[OrnitheSmoke] DONE failures=" + failures.size());
        mc.stop();
    }
}
