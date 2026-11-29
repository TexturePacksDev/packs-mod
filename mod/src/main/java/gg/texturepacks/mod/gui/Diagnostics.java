package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.safety.Hooks;
import gg.texturepacks.mod.safety.SafeMode;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Settings, "Copy Diagnostics": a plain text report for a bug report, copied to the clipboard.
 * Versions (Packs, Minecraft, loader, Java, system), whether the API answers (one request to the
 * public config route, timed), the switches, the mixin hook counts and the last 20 warnings and
 * errors. Never a token, a link code, the player's name or a server address: the error lines are
 * redacted by {@link Log#redact} and nothing else personal is read.
 */
public final class Diagnostics {
    private static String last;

    private Diagnostics() {
    }

    /** The last text copied (tests). */
    public static String last() {
        return last;
    }

    /** Checks the API on the API executor, then copies the report on the main thread. */
    public static void copy(final Runnable done) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        core.executors().api(() -> {
            String api;
            if (core.target().isFixtures()) {
                api = "fixtures (no network)";
            } else {
                long t0 = System.nanoTime();
                try {
                    ApiClient.Fetched<ModConfig> f = core.api().fetch(ApiClient.configPath(), ModConfig.class);
                    long ms = (System.nanoTime() - t0) / 1_000_000L;
                    api = f.offline ? "unreachable (offline, saved copy used)" : "reachable in " + ms + " ms";
                } catch (ApiException e) {
                    api = "unreachable (" + e.code + ")";
                }
            }
            final String apiLine = api;
            Minecraft.getInstance().execute(() -> {
                last = build(core, apiLine);
                Minecraft.getInstance().keyboardHandler.setClipboard(last);
                Mc.toast(Component.translatable("packs.settings.diagnostics.copied"), null);
                if (done != null) done.run();
            });
            return null;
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
                .append(", server profiles ").append(onOff(s.autoSwitchProfiles))
                .append(", cache ").append(s.cacheSizeMb).append(" MB\n");
        out.append("Safe mode: ").append(SafeMode.on() ? "on" : SafeMode.restartNeeded() ? "off after a restart" : "off").append('\n');
        out.append("Hooks: ").append(Hooks.report()).append('\n');
        out.append("Packs installs: ").append(core.library().entries().size()).append(", likes ").append(core.likes().list().size())
                .append(", server profiles ").append(core.profiles().size()).append('\n');
        out.append("Last warnings and errors:\n");
        java.util.List<String> problems = Log.recentProblems();
        if (problems.isEmpty()) out.append("  none\n");
        for (String line : problems) out.append("  ").append(Log.redact(line)).append('\n');
        return out.toString();
    }

    private static String onOff(boolean v) {
        return v ? "on" : "off";
    }
}
