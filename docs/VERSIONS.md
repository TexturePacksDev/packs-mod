# Versions and how each is built

## P1 update (2026-11-08): neighbouring versions

Four Fabric jars now claim the neighbouring versions they were launched on (dev runtime on this
PC, fixture server, the jar built from the node with the fixtures kept, through a small Loom
harness that runs it on the target version with that version's Fabric API):

| Jar (node) | Claims (`fabric.mod.json` `minecraft`) | Launched on | Result | Evidence (`scratchpad/shots/P1/`) |
|---|---|---|---|---|
| 1.21.10 | `>=1.21.9 <=1.21.10` | 1.21.9 (Fabric API 0.134.1) | every client gametest: M1 to M5, P1 and the button walk (166 real clicks, 0 without effect), 441 PASS; seamless Get 788 ms | `launch-1.21.9/_gametest-1.21.9.log` |
| 26.1.2 | `>=26.1 <=26.1.2` | 26.1 (0.145.1), 26.1.1 (0.145.4) | the same: 443 and 441 PASS, walk 166 clicks each; Get 961 and 693 ms | `launch-26.1/`, `launch-26.1.1/` |
| 1.21.8 | `>=1.21.6 <=1.21.8` | 1.21.6 (0.128.2), 1.21.7 (0.129.0) | the same: 443 and 441 PASS, walk 166 clicks each; Get 705 and 753 ms | `launch-1.21.6/`, `launch-1.21.7/` |
| 1.21.1 | `>=1.21 <=1.21.1` | 1.21 (0.102.0) | smoke walk (no client gametest API): Get with 1 reload (999 ms), hooks ran (name tag 517, tab list 556, repository 5, seamless 23 frames / 1 reload), fake player recognised, no exception | `launch-1.21/_smoke-1.21.log`, 11 shots |

NeoForge ranges stay exact (no NeoForge jar was launched on a neighbour). 1.21.2 and 1.21.3 are
still not claimed (no node between 1.21.1 and 1.21.4 was launched there). The 1.21.6 fixtures
need `dewier-140k-63.zip` (made with the backend converter, target `1.21.6`). The pack format is
read from the running game (`ModGameInfo.packFormat`), not from compile-time constants, so a jar
asks for the right conversion on each version it claims. `dist/README.txt` shows the range.

## Custom clients and replaced pack screens (1.2.0)

Clients and mods swap the vanilla Resource Packs screen for their own (OneClient, Packed Packs) and
often ignore vanilla's button list, clicks or drawing. No client is named in the pack screen rule:
`core/ui/PackScreens` recognises a screen that opened in place of the vanilla one, or that is named
like a pack list, and picks a free spot for Browse Packs from the widgets it finds. Each loader's
`gui/EntryPoints` puts the button back if the screen drops it, draws it if the screen does not, and
takes the click before the screen sees it.

Test it with `-Ppacks.walk=entry` (modern) or `-Ppacks.smoke.entry=true` (1.8.9, 1.7.10), together
with `-Ppacks.smoke=<folder>` and `-Ppacks.fixtures`. The walk opens stand-in client screens, one
with vanilla buttons and one that draws everything itself. `-Ppacks.devmods=<folder of jars>` adds
the real mods.

## Status (2026-11-08, REL: release prep)

"Launched" means the jar's code ran in that exact game version on this PC: the Fabric client
gametests (M1 to M5, the same 174 checks on every version: browse, Get with exactly one reload,
link, presence, name tag and tab list hooks, recolor, QoL, layout at GUI 1, 2 and 4 and at
854x480, the x-ray scene) or, where Fabric has no client gametest API (1.21.1) and on NeoForge, the
scripted smoke walk (title icon, Browse Packs, Discover, Filters, pack page, sign-in, a real Get
with one reload, Account, a flat world with fake Packs players for the name tag, tab list,
look-at card, and the "Used by players here" Discover row; on NeoForge also the Mods list Config
button). Release jars are collected into `dist/` via `scripts/dist.sh`.
"Get" is click to applied with the fixture server (vanilla's reload is about 1.0 s of it).

| Minecraft | Loader | Java | Release jar | Verification | Notes |
|---|---|---|---|---|---|
| 26.4 | Fabric (Loader 0.20.1+, Fabric API 0.169.3) | 25 | `packs-1.1.2+fabric-26.4.jar` | smoke walk (Get 1 reload / 803 ms, seamless 17 frames / 0 fallbacks, hooks 356/446/5, fake player true) + ButtonWalk (124 PASS, 0 FAIL) | |
| 26.3 | Fabric (Loader 0.20.1+, Fabric API 0.165.2) | 25 | `packs-1.1.2+fabric-26.3.jar` | client gametests + live Modrinth profile tested | |
| 26.2 | Fabric (Fabric API 0.161.0) | 25 | `packs-1.1.2+fabric-26.2.jar`, 563,109 B | gametests: 174 PASS; Get 1357 ms | `_gametest-26.2.log`, `26.2-*.png` | |
| 26.1.2 | Fabric (Fabric API 0.155.3) | 25 | `packs-1.1.2+fabric-26.1.2.jar`, 562,980 B | gametests: 174 PASS; Get 1354 ms | `_gametest-26.1.2.log`, `26.1.2-*.png` | |
| 1.21.11 | Fabric (Fabric API 0.141.6) | 21 | `packs-1.1.2+fabric-1.21.11.jar`, 554,993 B | gametests: 174 PASS; Get 1304 ms | `_gametest-1.21.11.log`, `1.21.11-*.png` | |
| 1.21.10 | Fabric (Fabric API 0.138.4) | 21 | `packs-1.1.2+fabric-1.21.10.jar`, 554,755 B | gametests: 174 PASS; Get 1293 ms | `_gametest-1.21.10.log`, `1.21.10-*.png` | |
| 1.21.8 | Fabric (Fabric API 0.136.1) | 21 | `packs-1.1.2+fabric-1.21.8.jar`, 554,293 B | gametests: 174 PASS; Get 1282 ms | `_gametest-1.21.8.log`, `1.21.8-*.png` | |
| 1.21.5 | Fabric (Fabric API 0.128.2) | 21 | `packs-1.1.2+fabric-1.21.5.jar`, 554,813 B | gametests: 174 PASS; Get 1269 ms | `_gametest-1.21.5.log`, `1.21.5-*.png` | |
| 1.21.4 | Fabric (Fabric API 0.119.4) | 21 | `packs-1.1.2+fabric-1.21.4.jar`, 554,057 B | gametests: 174 PASS; Get 1274 ms | `_gametest-1.21.4.log`, `1.21.4-*.png` | |
| 1.21.1 | Fabric (Fabric API 0.116.17) | 21 | `packs-1.1.2+fabric-1.21.1.jar`, 553,866 B | smoke walk: Get with 1 reload (1276 ms), hooks ran (name tag 728, tab list 976, repository 5), fake player is a Packs player | `_smoke-1.21.1.log`, `smoke-1.21.1/` (11 shots) | no client gametest API: recolor, QoL, layout passes not exercised there |
| 26.4 | NeoForge 26.4.0.10-beta+ | 25 | `packs-1.1.2+neoforge-26.4.jar` | smoke walk (Get 1 reload / 1485 ms, seamless 10 frames / 0 fallbacks, hooks 469/242/5, Mods Config, fake player true) | |
| 26.3 | NeoForge 26.3.0.101+ | 25 | `packs-1.1.2+neoforge-26.3.jar`, 561,991 B | smoke walk: Get 1 reload (1359 ms), hooks (1760, 824, 5), Mods list Config opens Packs Settings | `_smoke-26.3-neoforge.log`, `smoke-26.3-neoforge/` (12 shots) | smoke walk only (no gametest framework on NeoForge) |
| 1.21.11 | NeoForge 21.11.48+ | 21 | `packs-1.1.2+neoforge-1.21.11.jar`, 558,823 B | smoke walk: Get 1 reload (1345 ms), hooks (671, 862, 5), Mods list Config | `_smoke-1.21.11-neoforge.log`, `smoke-1.21.11-neoforge/` | smoke walk only |
| 1.21.1 | NeoForge 21.1.265+ | 21 | `packs-1.1.2+neoforge-1.21.1.jar`, 557,721 B | smoke walk: Get 1 reload (1250 ms), hooks (730, 978, 5), Mods list Config | `_smoke-1.21.1-neoforge.log`, `smoke-1.21.1-neoforge/` | smoke walk only |
| 1.8.9 | Ornithe (Fabric Loader 0.16+, OSL) | 8+ | `packs-1.2.0+ornithe-1.8.9.jar` | EntrySmoke in a copy of a real OneClient 1.8.9 profile (239 mods) with clicks through LWJGL's own queue: 0 failures on Packed Packs, on OneClient's own pack screen, on the vanilla one and with no Packed Packs at all; also plain Ornithe | Calamus Gen 2 (`ploceus` 1.19.2, Feather `build.2`) |
| 1.8.9 | Forge 11.15.1.2318 | 8 | `packs-1.1.2+forge-1.8.9.jar` (SRG checked) | 1.8.9 live smoke walk: 0 failures, fresh download + auto-equip + undo + recolor + world features | `legacy/forge-1.8.9/build/dist/` |
| 1.7.10 | Forge 10.13.4.1614 | 8 | `packs-1.1.2+forge-1.7.10.jar` (SRG checked) | 1.7.10 obfuscated `runObfClient` fixture smoke walk (135/135 PASS, 0 failures, 57/57 clicks, instant equip + undo + recolor + world features) + live API walk | `legacy/forge-1.7.10/build/libs/` (RetroFuturaGradle 2.0.10, MCP `stable_12`) |
| 1.20.1 | Fabric | 17 | no (not a node) | no | | see below |

At REL every jar claimed exactly the version it was launched on. Since P1 (above) four Fabric jars
also claim their launched neighbours; still not claimed: 1.21.2, 1.21.3, and every NeoForge
neighbour. Only a launch may widen a range.

**1.20.1 is not a node yet.** It has no GUI sprite atlas (`blitSprite`, `WidgetSprites`,
`SpriteIconButton` came with 1.20.2), no `PlayerSkin`, and `OptionsSubScreen` lives elsewhere, so
every vanilla-sprite draw in the UI needs a texture-sheet fallback first. Estimated one focused
session; Java 17 and Parchment 2023.09.03 are ready in the build script.

## Layout

One Stonecutter 0.9.8 tree at `mod/` (`settings.gradle.kts`): Fabric nodes are named after the
version (`:mod:26.3`, `:mod:1.21.4`), NeoForge nodes `<mc>-neoforge` (`:mod:26.3-neoforge`) with
their own build script (`mod/build.neoforge.gradle.kts`, ModDevGradle 2.0.148). All nodes share
`mod/src`; the committed sources are the 26.3 Fabric form. Conditions:

- `//? if >=1.21.6 {` by Minecraft version (the node's version, also on NeoForge nodes);
- `//? if fabric {` / `//? if neoforge {` by loader (a constant set in `mod/stonecutter.gradle.kts`
  from the node name). Loader facts live in `platform/Loader` (versions, game folder).
- Loader glue only: `PacksMod` (Fabric: Fabric API events, `fabric.mod.json`, Mod Menu entry) and
  `neoforge/PacksNeoForge` (`@Mod`, mod-bus key mappings and GUI layer, game-bus tick, screen init
  and key events, `IConfigScreenFactory`, `META-INF/neoforge.mods.toml`). Each build excludes the
  other's glue. Everything else, mixins included, is shared: NeoForge 1.20.5+ runs Mojang names,
  so `packs.mixins.json` applies unchanged (listed under `[[mixins]]`).
- NeoForge nodes compile `core/src/main/java` into the mod (a plain library jar is not visible to
  mods in a NeoForge dev run); Fabric nodes merge the core jar as before.
- Development only, left out of release jars (`-Ppacks.jar.fixtures` keeps them): the fixture
  server (`core/fixtures`) and the smoke walk (`gg/texturepacks/mod/dev/DevSmoke`, loaded by name
  only when `-Dpacks.smoke` is set).

### Where the APIs changed (read from the mapped jars, javap; every boundary between two nodes)

| Change | First version with it |
|---|---|
| `extractRenderState` and `extractWidgetRenderState` take only the graphics object (mouse and delta read from it), `AbstractWidget.visible` private (`setVisible`), `isHighlighted` for hover or focus, `GuiPipeline.TEXTURED`, textures through `TextureManager.registerProvider` (no `DynamicTexture`), tab titles passed to `MenuTabBar.Builder.addTab`, bounded `FormattedText.getString`, NeoForge `RegisterHudLayersEvent` | 26.4 |
| `InputConstants.Type.KEYBOARD`, `Blaze3D.openUri/openPath`, `com.mojang.renderpearl` `FilterMode`, `NarrationTrigger` | 26.3 |
| Screens in `Minecraft.gui` (`screen()`, `setScreen`, `overlay()`), `gui.hud`, `gui.toastManager()`, `MenuTabBar`, `Tab.getLayout`, `TabNavigationBar.arrangeElements(int)`, `GameRenderer.mainRenderTarget()`, gametest `getConnection()` | 26.2 |
| `GuiGraphicsExtractor`, `PlayerFaceExtractor`, `LevelSettings.DifficultySettings`, `TabNavigationBar.updateWidth`, gametest `getClientLevel()`, **render layer picked from the texture** (`ChunkSectionLayer.byTransparency`) | 26.1 (seen in 26.1.2) |
| `net.minecraft.util.Util`, `Style.withoutShadow`, `Screen.init/resize(w, h)`, the sampler cache, `gamerules.GameRules` | 1.21.11 |
| `KeyEvent`, `KeyMapping.Category`, `RESOURCE_PACK_FORMAT_MAJOR`, `FontDescription`, `world.entity.player.PlayerSkin`, `Minecraft.hasControlDown`, `CreateWorldScreen.openFresh(mc, Runnable)` | 1.21.9 (seen in 1.21.10, not in 1.21.8) |
| GUI blits through `RenderPipelines`, `Matrix3x2f` pose, `saySystemNow`, abstract `Tab.getTabExtraNarration`, `nextStratum`, `Screenshot.grab(.., int, ..)`, `disconnectWithSavingScreen` | 1.21.6 (seen in 1.21.8, not in 1.21.5) |
| `DynamicTexture(Supplier, NativeImage)`, `NativeImage.getPointer`, `Entity.snapTo`, depth clear through the `CommandEncoder` | 1.21.5 |
| Blits through `RenderType::guiTextured`, `GameRules(FeatureFlagSet)`, `HolderLookup.Provider` world presets, ARGB `NativeImage.setPixel`, `EntityRenderer.getNameTag`, `Style.withShadowColor` (1.21.4) | 1.21.2 (seen in 1.21.4) |

The M0 guesses that were wrong: tabs, screens, toasts and HUD in `Minecraft.gui` were put at 26.1
(they are 26.2); key type, URI opener and `FilterMode` at 26.1 (26.3); `Util` at 1.21.9 (1.21.11);
the sampler cache and `getTabExtraNarration` at 1.21.5 and 1.21.11 (1.21.11 and 1.21.6).

## Build, test, run (Gradle 9.9, JDK 25 as the Gradle JVM; toolchains find JDK 21)

```
# Ensure JAVA_HOME points to JDK 25
./gradlew :core:test --max-workers=4
./gradlew :mod:26.3:assemble :mod:26.3-neoforge:assemble --max-workers=4        # one node each; any node name works
./gradlew :mod:1.21.4:runClientGameTest -Ppacks.shots=<dir> --max-workers=4       # Fabric 1.21.4 and newer
./gradlew :mod:1.21.1:runClient -Ppacks.fixtures -Ppacks.smoke=<dir> --max-workers=4                      # Fabric 1.21.1 smoke walk
./gradlew :mod:26.3-neoforge:runClient -Ppacks.fixtures -Ppacks.fixtures.account=member \
    -Ppacks.smoke=<dir> -Ppacks.width=1920 -Ppacks.height=1080 --max-workers=4                            # NeoForge smoke walk
./gradlew :mod:26.3-neoforge:runClient -Ppacks.fixtures --max-workers=4                                   # play against the fixtures
./gradlew :mod:26.3:runClientGameTest -Ppacks.gametest.only=click --max-workers=4                         # the card and See all click check
./gradlew :mod:26.3:runClientGameTest -Ppacks.gametest.only=p3 --max-workers=4                            # P3: every clickable by real input (about 12 min)
./gradlew :mod:26.3:runClientGameTest -Ppacks.gametest.only=p3 -Ppacks.walk.only=account --max-workers=4  # only the walks whose screen name holds "account"
./gradlew :mod:1.21.1:runClient -Ppacks.fixtures -Ppacks.smoke=<dir> -Ppacks.walk=full -Ppacks.width=1920 -Ppacks.height=1080 --max-workers=4   # P3 walk without the gametest API (also NeoForge; =main for the main path)
./gradlew :mod:26.3:runClientGameTest -Ppacks.gametest.only=p2 --max-workers=4                            # P2 pack page: layout at 3 sizes x GUI 2/3/Auto, gallery input
./gradlew :mod:26.3:runClientGameTest -Ppacks.gametest.live -Ppacks.gametest.only=p2 --max-workers=4      # P2 against the LIVE API: thumbnails drawn within 3 s
./gradlew :mod:26.3:runClientGameTest -Ppacks.devmods=devmods -Ppacks.gametest.only=p1 --max-workers=4    # with devmods/26.3/*.jar (Sodium ...)
```

- Dev and test runs keep their sign-in in the run folder (`-Dpacks.authFile=packs/dev-auth.json`),
  never in the real `~/.texturepacks/mod/auth.json`.
- `-Ppacks.devmods=<dir>` adds `<dir>/<node>/*.jar` to that node's dev runtime only (gitignored,
  never in a release jar). Never put the PacksMC jar there.

- The gametests need `fixtures/files/` with converted zips for the node's pack format
  (`dewier-140k-<fmt>.zip`; 26.x also `bare-bones-<fmt>.zip`): formats 104 (26.4; copies of the 97
  zips, which is what the live server serves until it converts to 104), 97 (26.3), 88 (26.2),
  84 (26.1 to 26.1.2), 75 (1.21.11), 69 (1.21.9, 1.21.10), 64 (1.21.7, 1.21.8), 63 (1.21.6),
  55 (1.21.5), 46 (1.21.4). Made with the
  backend converter (`scripts/convert_pack.ts`, target as a version string, for example `1.21.8`).
- NeoForge run folders need `onboardAccessibility:false` in `mod/versions/<node>/run/options.txt`
  (local, not committed), else the first-launch accessibility screen stops the smoke walk.
- The first configuration of the tree sets up Minecraft for every Fabric node (about 3 minutes,
  once); the first NeoForge compile per version creates its Minecraft artifact (about 1.5 minutes).
- Mouse buttons: 26.3 numbers them the SDL way (1 left, 2 middle, 3 right; up to 26.2 GLFW's 0
  left, 1 right, 2 middle) and its modifier bits too (shift is 3, ctrl 192). Packs widgets get the
  button through `PacksWidget.button()` (0 left on every version) and compare keys and modifiers
  only against `Keys` / `InputConstants`, never literal numbers.
- A click goes to the first child whose box holds the pointer (`getChildAt`), even when that child
  ignores it: a widget's `isMouseOver` must not cover other widgets (the gallery covered its arrows).
- Traps: a Stonecutter branch that holds only `//` comment lines is uncommented when it becomes
  active (put comments outside the condition); before 1.21.9 vanilla's tab bar reads Ctrl from the
  keyboard state, so Packs handles Ctrl+Tab and Ctrl+1..4 from the event's own modifiers;
  NeoForge 26.x shows a warning screen at start for `logoFile` (the build writes `iconFile` there).

## 1.8.9 Forge (Gradle 2.14.1, JDK 8)

`legacy/forge-1.8.9/gradlew.bat` picks JDK 8 by itself (`PACKS_JDK8_HOME`, else the Eclipse Adoptium
`jdk-8*`, else `C:\Program Files\Java\jdk1.8*`). On other systems set `JAVA_HOME` to a JDK 8 and use
`./gradlew`. The first build downloads Gradle 2.14.1, ForgeGradle 2.1, Minecraft 1.8.9, Forge and
MCP into `~/.gradle` (about 40 s here); later builds take about 30 s.

```
cd legacy/forge-1.8.9
gradlew.bat clean build --max-workers=4
```
- **Always `clean build`** for a jar you hand out: an incremental `reobfJar` can go stale and ship MCP
  (dev) names, which run in the dev client but crash a real 1.8.9 client with `NoSuchMethodError`.
  `checkSrgNames` runs after every build: it fails when the jar still calls Minecraft by MCP names,
  has no SRG (`func_`/`field_`) references at all, or is over 1 MB, and copies the checked jar to
  `build/dist/`. **Hand out `build/dist/`, never `build/libs/`**: `runClient` rewrites
  `build/libs/<jar>` with dev names (seen on 2026-11-08: after a smoke run the libs jar called
  `Minecraft.getMinecraft` instead of `func_71410_x`).
- Release jars leave out the smoke walk (`legacy/dev`) and the core's fixture server; both are
  loaded by name only when their system properties are set (`DevHooks`, `LegacyClient.session()`).
  `runClient` keeps them (it runs the jar it builds), and so does `-Ppacks.jar.fixtures`.
- Heap and workers: `gradle.properties` sets `org.gradle.jvmargs=-Xmx2G`, `org.gradle.daemon=false`
  (nothing lingers after a build) and 4 workers. The dev client gets `-Xmx2G`.
- Strings: the build turns the modern `mod/src/main/resources/assets/packs/lang/en_us.json` plus
  `legacy/forge-1.8.9/src/main/lang/en_us.json` (1.8.9 only keys) into `assets/packs/lang/en_US.lang`
  (the 1.8.9 format), and writes "..." for the ellipsis (1.8.9's default font has no glyph for it).
- Art: the logo and the Packs icon glyphs are copied from `mod/src/main/resources` at build time.
- Root certificates for old Java 8: `legacy/forge-1.8.9/src/main/resources/packs-certs/` (README
  there lists sources and fingerprints).

Dev client and the screenshot smoke walk:
```
gradlew.bat runClient --max-workers=4                                     # live API
gradlew.bat runClient -Ppacks.fixtures --max-workers=4                    # repo fixtures, no network
gradlew.bat runClient -Ppacks.fixtures=<dir> -Ppacks.fixtures.account=member ^
    -Ppacks.smoke=<out dir> -Ppacks.smoke.prefix=gui2 -Ppacks.width=1920 -Ppacks.height=1080 ^
    -Ppacks.fixtures.bandwidth=2000000 --max-workers=4                    # smoke walk, then quits
```
The smoke walk needs a fixtures folder with `img/` (recorded images) and
`files/dewier-140k.zip` (the 1.8.9 pack itself; see `fixtures/README.md`), and a clean `run/`
(no `run/packs/`, no installs in `run/resourcepacks/`, `resourcePacks:[]` in `run/options.txt`),
because it checks "exactly one reload" for a fresh Get. GUI scale comes from `run/options.txt`
(`guiScale:2`). The dev audio device often fails on this PC (OpenAL "Invalid Device"); the game
continues without sound.

Check the jar by hand (SRG names, size):
```
javap -c -p -classpath build/dist/packs-forge-1.1.2+1.8.9.jar gg.texturepacks.mod.legacy.apply.LegacyApplier | grep func_
```

### Why ForgeGradle 2.1
It is a battle-tested toolchain for Minecraft 1.8.9 and still resolves cleanly
(`maven.minecraftforge.net` serves FG 2.1-SNAPSHOT, MCP `stable_22`, Forge 11.15.1.2318; Mojang's
1.8.9 jars download). Because Gradle 2.14 cannot join the root Gradle 9 build (no `includeBuild`),
`core/` is compiled directly as a source directory and `legacy/forge-1.8.9/` keeps its own wrapper.

### 1.8.9 traps
- Forge 11.15's FML event bus IS `MinecraftForge.EVENT_BUS`: register handlers once (registering on
  both delivers every event twice).
- `Minecraft.addScheduledTask` runs the task at once when called on the client thread. Work that must
  wait for a screen change uses `Later` (drained at the end of the client tick).
- `refreshResources()` is synchronous: the game freezes until it is done. Packs draws one "Applying"
  frame first and starts the reload at the next client tick start (where vanilla's own screen
  reloads, outside the render section).
- `TextureManager.deleteTexture` only frees the GL texture and keeps the map entry (and a
  DynamicTexture's pixel copy): Packs' images use their own GL ids through `TextureUtil`.
- Mouse key bindings are stored as button - 100 (negative): name keys with
  `GameSettings.getKeyDisplayString`, never `Keyboard.getKeyName`.
- Vanilla lang keys for other-version packs are `resourcePack.incompatible.confirm.new` and `.old`.
- The resource pack repository does not rescan the folder on reload: a new file needs
  `updateRepositoryEntriesAll()` first (what the vanilla screen does when it opens).
- `ScreenShotHelper` only `mkdir()`s its `screenshots` folder (not `mkdirs`).
- Lambdas are fine for `Runnable`-like JDK interfaces after reobf; avoid lambdas or method references
  that implement Minecraft or Forge interfaces.
- Block models (see-through check): 1.8.9's `ModelBlock.Deserializer` refuses a model with neither
  elements nor a parent, or with both, and `BlockPart` an element without faces; Forge's
  `ModelLoader` gives a model with a missing parent the missing model's cube. All of those draw the
  opaque purple-and-black cube, not x-ray, so the core judges 1.8.9 with `SeeThrough.check(file,
  false, true)` (1.8 rules) and the 1.8.9 copy of `solid-blocks.txt` in the legacy resources (made
  from the 1.8.9 client jar by `scripts/solid_blocks.py`). Texture alpha never counts: the SOLID
  layer is drawn with the alpha test and blending off (a clear stone texture shows black).
- Tab list icons without a mixin: `GuiIngame` keeps the tab list in a `protected final` field
  (found by type, set by reflection on Java 8); Packs puts its `GuiPlayerTabOverlay` subclass there
  only while the field holds exactly vanilla's class, copying the old list's state. The overrides
  must keep their SRG names after reobf (`func_175249_a`, `func_175243_a`, `func_175245_a`; check
  with javap on `TabIcons$Overlay`).
- `KeyBinding.hash` keeps one binding per key code: two mods on one key means one never fires.

## 1.7.10 Forge (RetroFuturaGradle 2.x, JDK 8 toolchain)

Built inside the root Gradle 9 build as `:forge-1.7.10` (`legacy/forge-1.7.10/`) using RetroFuturaGradle
2.0.10 (Forge `10.13.4.1614`, MCP `stable_12`, Java 8 toolchain). Bundles `:core` directly and runs
`checkSrgNames` after `reobfJar`.

```
./gradlew :forge-1.7.10:build --max-workers=4                                           # verified SRG jar -> legacy/forge-1.7.10/build/libs/packs-<v>+forge-1.7.10.jar
./gradlew :forge-1.7.10:runObfClient -Ppacks.fixtures -Ppacks.fixtures.account=member \
    -Ppacks.smoke=<out dir> -Ppacks.width=1920 -Ppacks.height=1080 --max-workers=4      # full E2E walk on the obfuscated jar
./gradlew :forge-1.7.10:runObfClient -Ppacks.smoke=<out dir> -Ppacks.smoke.live=true \
    -Ppacks.width=1920 -Ppacks.height=1080 --max-workers=4                              # live API walk
```

### 1.7.10 traps
- `FMLCommonHandler.instance().bus()` and `MinecraftForge.EVENT_BUS` are separate buses (`TickEvent` fires on FML bus; `GuiScreenEvent` / `RenderGameOverlayEvent` / `RenderLivingEvent` fire on Forge bus).
- `Minecraft.addScheduledTask` does not exist: `LegacyMainThread` drains a `ConcurrentLinkedQueue` at `ClientTickEvent.Phase.START`.
- `World.func_147447_a` mutates its first `Vec3` argument in place: always pass a copy so subsequent entity raycasts (`LookAtCard`) keep the true eye origin.
- `GuiScreenEvent.KeyboardInputEvent` and `MouseInputEvent` do not exist in Forge 10.13.4.1614: `EntryPoints.onClientTickEnd` polls rising edges on supported menu screens.
- There is no `GuiPlayerTabOverlay` or `NetworkPlayerInfo`: `TabIcons` hooks `RenderGameOverlayEvent.Pre` (`ElementType.PLAYER_LIST`), mirrors `GuiIngameForge.renderPlayerList`, and resolves player UUIDs from `Presence.uuidForName(...)` (backed by `theWorld.playerEntities`).
- 1.7.10 skins are 64×32 (not 64×64) and there are no JSON block models (`SeeThroughGuard` allows apply immediately without false model warnings).
- `ResourcePackRepository.func_148527_a` and `Minecraft.refreshResources()` do not close old `FileResourcePack` zip handles: `LegacyApplier` closes target/removed `Entry` zip handles explicitly so Windows file replacements and deletions always succeed.
