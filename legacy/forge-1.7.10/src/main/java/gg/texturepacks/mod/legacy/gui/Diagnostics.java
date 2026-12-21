package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.KeyCheck;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import gg.texturepacks.mod.legacy.PacksLegacyMod;
import gg.texturepacks.mod.legacy.social.TabIcons;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * Settings, "Copy Diagnostics" on 1.7.10 (the same report as the modern line): a plain text report
 * for a bug report, copied to the clipboard. Versions (Packs, Minecraft, Forge, Java, system),
 * whether the API answers (one request to the public config route, timed), the switches, the Packs
 * key, whether the tab list icons are on, and the last 20 warnings and errors. Never a token, a
 * link code, the player's name or a server address: error lines go through {@link Log#redact}.
 */
public final class Diagnostics {
    private static String last;

    private Diagnostics() {
    }

    /** The last text copied (smoke checks). */
    public static String last() {
        return last;
    }

    /** Checks the API on the API executor, then copies the report on the client thread. */
    public static void copy(final Runnable done) {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        core.executors().api(new Callable<Void>() {
            @Override
            public Void call() {
                String api;
                if (core.target().isFixtures()) {
                    api = "fixtures (no network)";
                } else {
                    long t0 = System.nanoTime();
                    try {
                        ApiClient.Fetched<ModConfig> f = core.api().fetch(ApiClient.configPath(), ModConfig.class);
                        long ms = (System.nanoTime() - t0) / 1000000L;
                        api = f.offline ? "unreachable (offline, saved copy used)" : "reachable in " + ms + " ms";
                    } catch (ApiException e) {
                        api = "unreachable (" + e.code + ")";
                    }
                }
                final String apiLine = api;
                LegacyMainThread.enqueue(new Runnable() {
                    @Override
                    public void run() {
                        last = build(core, apiLine);
                        GuiScreen.setClipboardString(last);
                        Toasts.show(Ui.tr("packs.settings.diagnostics.copied"));
                        if (done != null) done.run();
                    }
                });
                return null;
            }
        });
    }

    static String build(PacksCore core, String apiLine) {
        GameInfo game = core.game();
        Settings s = core.settings();
        StringBuilder out = new StringBuilder(2048);
        out.append("Packs diagnostics\n");
        out.append("Packs: ").append(game.modVersion()).append('\n');
        out.append("Minecraft: ").append(game.mcVersion()).append(" (pack format ").append(game.packFormat()).append(")\n");
        out.append("Loader: ").append(game.loader()).append(' ').append(game.loaderVersion()).append('\n');
        out.append("Java: ").append(System.getProperty("java.version", "?")).append(" (").append(System.getProperty("java.vendor", "?")).append(")\n");
        out.append("System: ").append(System.getProperty("os.name", "?")).append(' ').append(System.getProperty("os.version", "?"))
                .append(' ').append(System.getProperty("os.arch", "?")).append('\n');
        out.append("API: ").append(core.target().isFixtures() ? apiLine : core.api().base() + ", " + apiLine).append('\n');
        out.append("Signed in: ").append(core.auth().state().phase.name().toLowerCase(Locale.ROOT)).append('\n');
        out.append("Settings: icons on players ").append(onOff(s.showIconsOnOthers))
                .append(", show my icon ").append(onOff(s.showMyIcon))
                .append(", share my pack ").append(onOff(s.sharePack))
                .append(", look-at card ").append(onOff(s.lookAtCard))
                .append(", reduce motion ").append(onOff(s.reduceMotion))
                .append(", streamer mode ").append(onOff(s.streamerMode))
                .append(", cache ").append(s.cacheSizeMb).append(" MB\n");
        KeyBinding key = PacksLegacyMod.openKey();
        int code = key == null ? 0 : key.getKeyCode();
        out.append("Packs key: ").append(code == 0 ? "not bound" : GameSettings.getKeyDisplayString(code));
        if (code == 0 && KeyCheck.lastClash() != null) out.append(" (left unbound at the first start: ").append(Log.redact(KeyCheck.lastClash())).append(" had it)");
        out.append('\n');
        out.append("Tab list icons: ").append(TabIcons.status()).append('\n');
        out.append("Packs installs: ").append(core.library().entries().size()).append(", likes ").append(core.likes().list().size()).append('\n');
        out.append("Last warnings and errors:\n");
        List<String> problems = Log.recentProblems();
        if (problems.isEmpty()) out.append("  none\n");
        for (String line : problems) out.append("  ").append(Log.redact(line)).append('\n');
        return out.toString();
    }

    private static String onOff(boolean v) {
        return v ? "on" : "off";
    }
}
