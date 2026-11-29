package gg.texturepacks.mod.dev;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.FiltersScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.platform.Loader;
import gg.texturepacks.mod.safety.Hooks;
import gg.texturepacks.mod.social.PresenceClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;

import java.io.File;

/**
 * Developer smoke walk for builds without Fabric's client gametest API (Fabric before 1.21.4, and
 * every NeoForge build): {@code -Dpacks.smoke=<dir>} with the fixture API walks the title screen,
 * Resource Packs, Discover home and search, Filters, a pack page, signs in as the fixture member,
 * runs a real Get (one reload), the Library and Account tabs, then a flat world with one fake
 * Packs player for the name tag and tab list hooks, saves a vanilla screenshot of each into
 * {@code <dir>/screenshots/} and quits. Development only: release jars leave this package out and
 * {@code ClientHooks} loads it by name only when the property is set.
 */
public final class DevSmoke {
    // The fixture Enthusiast of fixtures/presence.json (shares Dewier 140k).
    private static final java.util.UUID FAKE = java.util.UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");

    private static int step;
    private static int wait;
    private static int idleTicks;
    private static int reloadsBefore;
    private static ModCard card;
    private static ModCard bare;
    private static net.minecraft.client.KeyMapping fakeKey;

    private DevSmoke() {
    }

    public static void tick(Minecraft mc) {
        // -Dpacks.walk: the button walk (dev/walk/ButtonWalk) instead of the screenshot walk.
        if (gg.texturepacks.mod.dev.walk.DevWalk.enabled()) {
            gg.texturepacks.mod.dev.walk.DevWalk.tick(mc);
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        PacksCore core = PacksClient.coreOrNull();
        switch (step) {
            case 0:
                if (!(Screens.current(mc) instanceof TitleScreen) || core == null || !core.settings().keyChecked) return;
                // The first start's key check ran through the loader's tick (ClientHooks.endTick);
                // then a clash on B made up here: the Packs key is left unbound with one toast
                // (the title shot shows it) and set back right after.
                Log.info("smoke: key check ran " + core.settings().keyChecked + ", Packs key "
                        + gg.texturepacks.mod.ClientHooks.openKey().getTranslatedKeyMessage().getString());
                gg.texturepacks.mod.ClientHooks.openKey().setKey(gg.texturepacks.mod.ClientHooks.openKey().getDefaultKey());
                net.minecraft.client.KeyMapping.resetMapping();
                fakeKey = new net.minecraft.client.KeyMapping("key.packs.test_waypoint", gg.texturepacks.mod.ClientHooks.keyboard(),
                        com.mojang.blaze3d.platform.InputConstants.KEY_B, gg.texturepacks.mod.gui.compat.Keys.category(gg.texturepacks.mod.ClientHooks.MOD_ID));
                net.minecraft.client.KeyMapping clash = gg.texturepacks.mod.KeyCheck.resolve(mc, gg.texturepacks.mod.ClientHooks.openKey(),
                        new net.minecraft.client.KeyMapping[]{gg.texturepacks.mod.ClientHooks.openKey(), fakeKey});
                Log.info("smoke: key clash with " + (clash == null ? "nothing" : clash.getName()) + ", Packs key unbound "
                        + gg.texturepacks.mod.ClientHooks.openKey().isUnbound());
                next(60);
                return;
            case 1:
                shot(mc, "title");
                if (fakeKey != null) {
                    fakeKey.setKey(com.mojang.blaze3d.platform.InputConstants.UNKNOWN);
                    gg.texturepacks.mod.ClientHooks.openKey().setKey(gg.texturepacks.mod.ClientHooks.openKey().getDefaultKey());
                    net.minecraft.client.KeyMapping.resetMapping();
                    mc.options.save();
                }
                Screens.set(mc, new PackSelectionScreen(mc.getResourcePackRepository(), repo -> {
                }, mc.getResourcePackDirectory(), Component.translatable("resourcePack.title")));
                next(20);
                return;
            case 2:
                shot(mc, "resource-packs");
                DiscoverState.reset();
                Screens.set(mc, new PacksScreen(new TitleScreen()));
                next(10);
                return;
            case 3:
                if (!settled(mc, core)) return;
                shot(mc, "discover-home");
                ((PacksScreen) Screens.current(mc)).discover().searchBox().setValue("flxme");
                ((PacksScreen) Screens.current(mc)).discover().searchNow();
                next(10);
                return;
            case 4:
                if (!settled(mc, core)) return;
                shot(mc, "discover-search");
                card = DiscoverState.results.items.isEmpty() ? null : DiscoverState.results.items.get(0);
                ((PacksScreen) Screens.current(mc)).openFilters();
                next(20);
                return;
            case 5:
                if (!(Screens.current(mc) instanceof FiltersScreen) || !imagesIdle(core)) return;
                shot(mc, "filters");
                Screens.current(mc).onClose();
                if (card != null) ((PacksScreen) Screens.current(mc)).openPack(card);
                next(20);
                return;
            case 6:
                if (card == null) {
                    next(0);
                    return;
                }
                if (!(Screens.current(mc) instanceof PackScreen) || !imagesIdle(core)) return;
                shot(mc, "pack-" + card.slug);
                next(10);
                return;
            case 7:
                // Sign in as the fixture member, then Get a pack and apply it for real. A clean
                // start: no Packs install from an earlier run in the stack or on disk.
                java.util.List<String> kept = new java.util.ArrayList<String>();
                for (String id : PackApplier.get().stack()) {
                    if (gg.texturepacks.mod.core.install.PackStack.fileName(id) == null) kept.add(id);
                }
                mc.getResourcePackRepository().setSelected(kept);
                mc.options.resourcePacks.clear();
                mc.options.save();
                for (gg.texturepacks.mod.core.install.Library.Entry e : core.library().entries()) {
                    try {
                        core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                    } catch (java.io.IOException ex) {
                        Log.warn("smoke: could not delete " + e.file);
                    }
                }
                System.setProperty("packs.fixtures.account", "member");
                core.auth().signIn();
                next(10);
                return;
            case 8:
                if (core.auth().state().phase != AuthService.Phase.SIGNED_IN) return;
                try {
                    bare = core.api().pack("bare-bones", core.game().packFormat()).card;
                } catch (Exception e) {
                    Log.warn("smoke: no bare-bones fixture");
                    next(0);
                    step = 11;
                    return;
                }
                Screens.set(mc, new PacksScreen(new TitleScreen()));
                ((PacksScreen) Screens.current(mc)).openPack(bare);
                next(20);
                return;
            case 9:
                reloadsBefore = PackApplier.get().reloads();
                GetFlow.of(bare).start();
                next(2);
                return;
            case 10:
                GetFlow flow = GetFlow.peek("bare-bones");
                if (flow.running() || PackApplier.get().busy() || Screens.hasOverlay(mc)) return;
                Log.info("smoke: Get " + flow.stage() + ", reloads " + (PackApplier.get().reloads() - reloadsBefore)
                        + ", click to applied " + PackApplier.get().lastClickToAppliedMs() + " ms, reload "
                        + PackApplier.get().lastReloadMs() + " ms");
                Log.info("smoke: seamless overlays claimed " + gg.texturepacks.mod.apply.SeamlessReload.claimed + ", finished "
                        + gg.texturepacks.mod.apply.SeamlessReload.finished + ", frames " + gg.texturepacks.mod.apply.SeamlessReload.frames
                        + ", fallbacks " + gg.texturepacks.mod.apply.SeamlessReload.fallbacks);
                next(20);
                return;
            case 11:
                if (Screens.current(mc) instanceof PackScreen) shot(mc, "get-applied");
                Screens.set(mc, new PacksScreen(new TitleScreen()));
                ((PacksScreen) Screens.current(mc)).selectTab(1);
                next(40);
                return;
            case 12:
                shot(mc, "library");
                ((PacksScreen) Screens.current(mc)).selectTab(3);
                next(30);
                return;
            case 13:
                shot(mc, "account-member");
                // NeoForge: the Mods list's Config button, through our extension point.
                //? if neoforge {
                /*net.neoforged.fml.ModList.get().getModContainerById("packs")
                        .flatMap(c -> c.getCustomExtension(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class)
                                .map(f -> f.createScreen(c, new TitleScreen())))
                        .ifPresent(screen -> Screens.set(mc, screen));
                *///?}
                next(30);
                return;
            case 14:
                if (Screens.current(mc) instanceof gg.texturepacks.mod.gui.PacksSettingsScreen) shot(mc, "mods-config-settings");
                // A flat creative world with one fake Packs player, so the name tag and tab list
                // hooks really run on this build (the counts prove it, not a merged method).
                Screens.set(mc, null);
                createWorld(mc);
                next(20);
                return;
            case 15:
                if (mc.level == null || mc.player == null || Screens.current(mc) != null || Screens.hasOverlay(mc)) return;
                if (++idleTicks < 60) return;
                addFakePlayer(mc);
                mc.options.keyPlayerList.setDown(true);
                next(40);
                return;
            case 16:
                // The presence answer for the fake player (lookups are spaced 6 s apart), then a moment to draw it.
                if (PresenceClient.user(FAKE) == null && ++idleTicks < 400) return;
                next(20);
                return;
            case 17:
                shot(mc, "world-nametag-tablist");
                mc.options.keyPlayerList.setDown(false);
                Screens.set(mc, new PacksScreen(null));
                ((PacksScreen) Screens.current(mc)).selectTab(2);
                next(40);
                return;
            case 18:
                shot(mc, "world-players");
                Screens.set(mc, null);
                Log.info("smoke: hook calls: " + Hooks.report());
                Log.info("smoke: fake player is a Packs player: " + (PresenceClient.user(FAKE) != null));
                System.clearProperty("packs.fixtures.account");
                leaveWorld(mc);
                next(40);
                return;
            default:
                Log.info("smoke run done");
                mc.stop();
        }
    }

    public static void createWorld(Minecraft mc) {
        String name = "packs-smoke-" + System.currentTimeMillis();
        net.minecraft.world.level.WorldDataConfiguration data = net.minecraft.world.level.WorldDataConfiguration.DEFAULT;
        //? if >=26.1 {
        net.minecraft.world.level.LevelSettings settings = new net.minecraft.world.level.LevelSettings(name,
                net.minecraft.world.level.GameType.CREATIVE,
                new net.minecraft.world.level.LevelSettings.DifficultySettings(net.minecraft.world.Difficulty.PEACEFUL, false, false), true, data);
        //?} elif >=1.21.11 {
        /*net.minecraft.world.level.LevelSettings settings = new net.minecraft.world.level.LevelSettings(name,
                net.minecraft.world.level.GameType.CREATIVE, false, net.minecraft.world.Difficulty.PEACEFUL, true,
                new net.minecraft.world.level.gamerules.GameRules(data.enabledFeatures()), data);
        *///?} elif >=1.21.2 {
        /*net.minecraft.world.level.LevelSettings settings = new net.minecraft.world.level.LevelSettings(name,
                net.minecraft.world.level.GameType.CREATIVE, false, net.minecraft.world.Difficulty.PEACEFUL, true,
                new net.minecraft.world.level.GameRules(data.enabledFeatures()), data);
        *///?} else {
        /*net.minecraft.world.level.LevelSettings settings = new net.minecraft.world.level.LevelSettings(name,
                net.minecraft.world.level.GameType.CREATIVE, false, net.minecraft.world.Difficulty.PEACEFUL, true,
                new net.minecraft.world.level.GameRules(), data);
        *///?}
        net.minecraft.world.level.levelgen.WorldOptions options = new net.minecraft.world.level.levelgen.WorldOptions(20261108L, false, false);
        //? if >=1.21.2 {
        mc.createWorldOpenFlows().createFreshLevel(name, settings, options,
                access -> access.lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                        .getOrThrow(net.minecraft.world.level.levelgen.presets.WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
        //?} else {
        /*mc.createWorldOpenFlows().createFreshLevel(name, settings, options,
                access -> access.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                        .getHolderOrThrow(net.minecraft.world.level.levelgen.presets.WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
        *///?}
    }

    /**
     * 1.21.6 and later: nothing here, Minecraft.stop() saves and closes the world
     * (disconnectWithSavingScreen alone waited for an integrated server never told to stop).
     */
    private static void leaveWorld(Minecraft mc) {
        //? if >=1.21.6 {
        if (mc.level == null) return;
        //?} elif >=1.21 {
        /*if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        *///?} else {
        /*if (mc.level != null) mc.level.disconnect();
        mc.clearLevel();
        *///?}
    }

    // One remote player eight blocks ahead (the look-at card keeps away from players closer than 6), looking back, and in the tab list.
    @SuppressWarnings("unchecked")
    private static void addFakePlayer(Minecraft mc) {
        com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(FAKE, "Tenzing");
        net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level, profile);
        p.setId(900_000);
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ() + 8.0;
        mc.player.setYRot(0f);
        mc.player.setXRot(0f);
        //? if >=1.21.5 {
        p.snapTo(x, y, z, 180f, 0f);
        //?} else {
        /*p.moveTo(x, y, z, 180f, 0f);
        *///?}
        p.setYHeadRot(180f);
        mc.level.addEntity(p);
        try {
            net.minecraft.client.multiplayer.PlayerInfo info = new net.minecraft.client.multiplayer.PlayerInfo(profile, false);
            java.lang.reflect.Field map = net.minecraft.client.multiplayer.ClientPacketListener.class.getDeclaredField("playerInfoMap");
            map.setAccessible(true);
            ((java.util.Map<java.util.UUID, net.minecraft.client.multiplayer.PlayerInfo>) map.get(mc.getConnection())).put(FAKE, info);
            java.lang.reflect.Field listed = net.minecraft.client.multiplayer.ClientPacketListener.class.getDeclaredField("listedPlayers");
            listed.setAccessible(true);
            ((java.util.Collection<net.minecraft.client.multiplayer.PlayerInfo>) listed.get(mc.getConnection())).add(info);
        } catch (ReflectiveOperationException e) {
            Log.warn("smoke: could not add a tab list entry: " + e);
        }
    }

    private static void next(int ticks) {
        step++;
        wait = ticks;
        idleTicks = 0;
    }

    private static boolean settled(Minecraft mc, PacksCore core) {
        return Screens.current(mc) instanceof PacksScreen screen && screen.isSettled() && imagesIdle(core);
    }

    private static boolean imagesIdle(PacksCore core) {
        boolean idle = core.images().pendingJobs() == 0 && Textures.get().queuedUploads() == 0;
        idleTicks = idle ? idleTicks + 1 : 0;
        return idleTicks >= 10;
    }

    /** {@code <mc>[-neoforge]-gui<scale>-<name>.png} in {@code <dir>/screenshots/}. */
    private static void shot(Minecraft mc, String name) {
        String prefix = System.getProperty("packs.smoke.prefix");
        String file = Loader.modVersion("minecraft") + ("neoforge".equals(Loader.name()) ? "-neoforge" : "")
                + (prefix != null && !prefix.isEmpty() ? "-" + prefix : "") + "-gui" + mc.options.guiScale().get() + "-" + name + ".png";
        File dir = new File(System.getProperty("packs.smoke"));
        //? if >=26.2 {
        Screenshot.grab(dir, file, mc.gameRenderer.mainRenderTarget(), 1, message -> Log.info("smoke shot " + name));
        //?} elif >=1.21.6 {
        /*Screenshot.grab(dir, file, mc.getMainRenderTarget(), 1, message -> Log.info("smoke shot " + name));
        *///?} else {
        /*Screenshot.grab(dir, file, mc.getMainRenderTarget(), message -> Log.info("smoke shot " + name));
        *///?}
    }
}
