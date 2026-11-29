# Packs

The [texturepacks.gg](https://texturepacks.gg) catalog in Minecraft. Find a pack, click Get, play with it.

## Features

### Get
- Every pack works on the version you play: Packs converts it for your game version automatically.
- One reload, and no loading screen on modern versions: the screen stays responsive while progress shows in the button. Your other packs stay on, and the new pack goes on top.
- Undo, Update and Remove in one click, with clean pack filenames in your `resourcepacks` folder.
- Works alongside Minecraft's built-in Resource Packs screen without modifying or breaking custom clients.

### Browse
- Search, sorts and filters (resolution, tags, made for your version, Pack Enthusiasts).
- Curated Discover rows including Trending, New, PvP, Bedwars and Overlays, plus a **Used by players here** section at the top when playing with other Packs users.
- Pack pages with screenshot gallery, creator, resolution, the version a pack was made for and how it runs on yours, description, and related packs.
- Opens from the Resource Packs screen (**Browse Packs**), the title screen icon button, or key `B` (rebindable in Controls; left unbound if another mod already uses `B`).
- Uses vanilla widgets, sprites, font, sounds and menu backgrounds so your applied pack restyles Packs too.

### Recolor
- Pick a site colour or any custom hex value, preview the recolored item textures live, and download the recolored pack directly into your game (requires a linked texturepacks.gg account).

### Players
- A blue Packs icon next to the names of other Packs players in name tags and the tab list (gold for Pack Enthusiasts).
- Look at a Packs player to see the pack they are using, then press `B` to open its page. The card stays hidden during combat, sprinting, item use, or when holding a weapon.
- Packs shared by players on your server appear in **Used by players here** at the top of Discover.
- Toggle **Share My Pack**, **Icons on Players**, and **Look-at Card** anytime in Account or Packs Settings.

### Account
- Browsing, downloading, and converting plain packs work without signing in.
- Linking your Minecraft account to texturepacks.gg (once, with a short code or QR code) unlocks Recolor, Likes synced with the website, and showing your Packs icon and active pack to other players.
- Click your linked username on the Account tab to open your texturepacks.gg profile in your browser.

## What Packs sends

Only this, and only to `texturepacks.gg`:

- Your Minecraft name and UUID, when you sign in or join a world while signed in.
- A random install ID for this game installation.
- Your Minecraft version, mod loader, and operating system (Windows, macOS, or Linux).
- What you search for and the packs you open or download.
- That you use Packs, and the pack you use while **Share My Pack** is enabled.
- The UUIDs of players near you and in the tab list, to look up their Packs icons and shared packs.

Never sent: server addresses, chat, your mod list, or your Minecraft login token. Sign-in uses Minecraft's own session verification; your token never leaves the game. No third-party telemetry. Privacy policy: https://texturepacks.gg/privacy

Your sign-in token is stored per OS user account outside the game directory so modpack exports never include it. Removing Packs does not sign you out: sign out in the Account tab first, or end the session on texturepacks.gg.

## Supported Versions

- **Fabric:** 26.3, 26.2, 26.1 to 26.1.2, 1.21.11, 1.21.9 to 1.21.10, 1.21.6 to 1.21.8, 1.21.5, 1.21.4, 1.21 to 1.21.1 (requires Fabric API).
- **NeoForge:** 26.3, 1.21.11, 1.21.1.
- **Ornithe:** 1.8.9 (requires Ornithe Standard Libraries; compatible with OneClient 1.8.9).
- **Forge:** 1.8.9.

## Repository Layout

| Path | Description |
|---|---|
| `core/` | Pure Java 8 client with zero Minecraft or loader dependencies: HTTP pipeline, `/mod/v1` API client, disk/memory caches, image pipeline, installer, auth, presence, settings, see-through check, QR codes, and shared `core/ui` controllers (`DiscoverSections`, `SiteLinks`, `SharingController`, `InstallPolicy`, `RecolorPalette`). Tested with JUnit 5 and enforced by `:core:checkNoMinecraft`. |
| `mod/` | Modern multi-version tree using Stonecutter (`mod/src` written in 26.3 Fabric form, version/loader configs in `mod/versions/<node>/`). Strict compat boundary enforced by `:checkCompatBoundary`. |
| `legacy/ornithe-1.8.9/` | Minecraft 1.8.9 Ornithe build (Fabric Loom + Ploceus + Feather Gen 2 + OSL) bundling `:core` with surgical mixins compatible with OneClient 1.8.9 (Argentum, Cera, OneConfig, PolyPlus, Packed Packs, VanillaHUD, TierTag). |
| `legacy/forge-1.8.9/` | Standalone Minecraft 1.8.9 Forge build (Gradle 2.14.1 + ForgeGradle 2.1 on JDK 8) compiling `core/` directly as a source directory and verifying SRG names via `checkSrgNames`. |
| `versions.json` | Single source of truth for all supported Minecraft versions and loaders (Fabric, NeoForge, Ornithe, Forge). |
| `fixtures/` | Recorded `/mod/v1` JSON fixtures for offline dev runs and smoke tests (`-Ppacks.fixtures`). |
| `scripts/` | Build and maintenance helpers: `add_version.py`, `dist.sh`, `record_fixtures.py`, `convert_pack.ts`, `solid_blocks.py`, `check_qr.py`. |
| `docs/` | Architecture (`docs/ARCHITECTURE.md`), API contract (`docs/API.md`), version matrix (`docs/VERSIONS.md`), and Modrinth listing copy (`docs/MODRINTH.md`). |

## Building from Source

### Modern (Fabric & NeoForge)

Requires **JDK 25** as the Gradle JVM (Gradle toolchains automatically resolve JDK 21 for 1.21.x targets).

```bash
./gradlew :checkCompatBoundary :core:checkNoMinecraft :core:test --max-workers=4
./gradlew assemble --max-workers=4                     # all modern Fabric & NeoForge jars
./gradlew :mod:26.3:assemble --max-workers=4           # single target
./gradlew :mod:26.3:runClient -Ppacks.fixtures --max-workers=4
```

### Legacy 1.8.9 (Ornithe)

Included in the root Gradle build (`:ornithe-1.8.9`, compiles to Java 8 bytecode with Calamus Gen 2 intermediary mappings):

```bash
./gradlew :ornithe-1.8.9:clean :ornithe-1.8.9:build --max-workers=4
```

### Legacy 1.8.9 (Forge)

Requires **JDK 8** (`JAVA_HOME` set to JDK 8, or `PACKS_JDK8_HOME` on Windows):

```bash
cd legacy/forge-1.8.9
./gradlew clean build --max-workers=4                  # verified SRG jar -> build/dist/packs-forge-<v>+1.8.9.jar
```

Always use `clean build` and take release JARs from `legacy/forge-1.8.9/build/dist/` (not `build/libs/`, which `runClient` rewrites with development MCP names).

### All Release JARs

```bash
scripts/dist.sh
```

### Adding a New Version or Loader

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and run:

```bash
python scripts/add_version.py <version> --loader <fabric|neoforge> --dry-run
```

## Links

- Website: https://texturepacks.gg
- Source code: https://github.com/TexturePacksDev/packs-mod
- Issue tracker: https://github.com/TexturePacksDev/packs-mod/issues
- Pack Enthusiasts: https://texturepacks.gg/enthusiasts
- Privacy: https://texturepacks.gg/privacy

## License

Licensed under the [MIT License](LICENSE).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
