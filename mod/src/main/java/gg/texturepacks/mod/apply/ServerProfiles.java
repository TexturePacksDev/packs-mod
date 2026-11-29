package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Profiles;
import gg.texturepacks.mod.core.util.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Per-server pack profiles (SPEC section 6): the Library's "Use for this server" saves the packs
 * the player has on for the server they are on (singleplayer has one profile of its own). On
 * joining a server with a profile whose packs differ, Packs switches with one reload and the toast
 * "Switched packs for <server>". The address stays in {@code packs/profiles.json} on this computer
 * and is never sent anywhere. Settings, "Server Profiles", turns the switching off. Main thread.
 */
public final class ServerProfiles {
    private static boolean inWorld;
    /** A join seen before the core existed: handled once it is ready. */
    private static boolean joinPending;
    private static int switches;

    private ServerProfiles() {
    }

    /** The profile key of the world we are in: the server's address, or singleplayer; null outside a world. */
    public static String currentKey(Minecraft mc) {
        if (mc.level == null) return null;
        if (mc.hasSingleplayerServer()) return Profiles.SINGLEPLAYER;
        ServerData server = mc.getCurrentServer();
        return server == null ? null : Profiles.key(server.ip);
    }

    /** What the toast and the Library call the current world: the server list name, or "Singleplayer". */
    public static String currentName(Minecraft mc) {
        if (mc.hasSingleplayerServer()) return Component.translatable("menu.singleplayer").getString();
        ServerData server = mc.getCurrentServer();
        if (server == null) return "";
        return server.name != null && !server.name.trim().isEmpty() ? server.name.trim() : server.ip;
    }

    /** Profile switches done this session (tests). */
    public static int switches() {
        return switches;
    }

    /** Every client tick: a world join switches to the world's profile when there is one. */
    public static void tick(Minecraft mc) {
        boolean now = mc.level != null && mc.player != null;
        if (now != inWorld) {
            inWorld = now;
            joinPending = now;
        }
        if (!joinPending) return;
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return; // the presence hook starts it; try again next tick
        joinPending = false;
        if (core.settings().autoSwitchProfiles) switchFor(mc, core);
    }

    /** Switches to the current world's profile; true when a reload was started. */
    public static boolean switchFor(Minecraft mc, PacksCore core) {
        String key = currentKey(mc);
        Profiles.Profile profile = key == null ? null : core.profiles().get(key);
        if (profile == null || profile.stack.isEmpty()) return false;
        String name = currentName(mc);
        boolean started = PackApplier.get().switchTo(profile.stack, name, null);
        if (started) {
            switches++;
            Log.info("Packs: switching to the pack profile of this world");
        }
        return started;
    }

    /** True when the current world has a saved profile. */
    public static boolean hasProfile(Minecraft mc) {
        PacksCore core = PacksClient.coreOrNull();
        String key = currentKey(mc);
        return core != null && key != null && core.profiles().get(key) != null;
    }

    /** The Library's "Use for this server": saves the packs that are on now. False outside a world. */
    public static boolean saveCurrent(Minecraft mc) {
        PacksCore core = PacksClient.coreOrNull();
        String key = currentKey(mc);
        if (core == null || key == null) return false;
        List<String> stack = PackApplier.get().chosenStack();
        core.profiles().put(key, currentName(mc), stack, System.currentTimeMillis());
        return true;
    }
}
