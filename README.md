# Packs

**Every pack on [texturepacks.gg](https://texturepacks.gg), right inside Minecraft.** Find a pack, click **Get**, and keep playing. It's converted for the version you play, automatically.

## Features

- **Any pack, any version.** Play 1.8.9 PvP packs on 26.4 or modern packs on 1.21.
- **No loading screen.** The pack goes on while your screen stays up.
- **Feels like the game.** Vanilla buttons, font and screens. Your resource pack restyles Packs too.
- **Recolor** any pack with a live preview.
- **See what others use.** A Packs icon by players' names. Look at one to see their pack, or browse what players on your server use.
- **Likes** synced with the site, with one-click Undo, Update and Remove.

![Discover](https://cdn.modrinth.com/data/luIt8aWe/images/696e51c7890d418927b1b6f5618173d0fab72277.png)

Press **B** in game, or click **Browse Packs** on the Resource Packs screen.

[Modrinth](https://modrinth.com/mod/packs) · [Website](https://texturepacks.gg) · [Discord](https://discord.gg/resourcepack) · [Privacy](https://texturepacks.gg/privacy)

## Supported Versions

- **Fabric:** 26.4, 26.3, 26.2, 26.1 to 26.1.2, 1.21.11, 1.21.9 to 1.21.10, 1.21.6 to 1.21.8, 1.21.5, 1.21.4, 1.21 to 1.21.1 (requires Fabric API).
- **NeoForge:** 26.4, 26.3, 1.21.11, 1.21.1.
- **Ornithe:** 1.8.9 (requires Ornithe Standard Libraries; compatible with OneClient 1.8.9).
- **Forge:** 1.8.9, 1.7.10.

## Repository Layout

| Path | Description |
|---|---|
| `core/` | Pure Java 8 client with zero Minecraft or loader dependencies: HTTP pipeline, `/mod/v1` API client, caches, image pipeline, installer, auth, presence, settings, see-through check, QR codes, and shared `core/ui` controllers. Tested with JUnit 5 and enforced by `:core:checkNoMinecraft`. |
| `mod/` | Modern multi-version tree using Stonecutter (`mod/src` in 26.3 Fabric form, version/loader configs in `mod/versions/<node>/`). Compat boundary enforced by `:checkCompatBoundary`. |
| `legacy/ornithe-1.8.9/` | Minecraft 1.8.9 Ornithe build (Fabric Loom + Ploceus + Feather Gen 2 + OSL) bundling `:core`. |
| `legacy/forge-1.8.9/` | Standalone Minecraft 1.8.9 Forge build (Gradle 2.14.1 + ForgeGradle 2.1 on JDK 8) with SRG verification (`checkSrgNames`). |
| `legacy/forge-1.7.10/` | Minecraft 1.7.10 Forge build (RetroFuturaGradle 2.x + Forge 10.13.4.1614 + MCP `stable_12`) bundling `:core` with SRG verification (`checkSrgNames`). |
| `versions.json` | Single source of truth for all supported Minecraft versions and loaders. |
| `scripts/` | Build and maintenance helpers (`add_version.py`, `dist.sh`, `record_fixtures.py`, `convert_pack.ts`, `solid_blocks.py`, `check_qr.py`). |
| `docs/` | Architecture (`docs/ARCHITECTURE.md`), API contract (`docs/API.md`), version matrix (`docs/VERSIONS.md`), and Modrinth listing (`docs/MODRINTH.md`). |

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

```bash
./gradlew :ornithe-1.8.9:clean :ornithe-1.8.9:build --max-workers=4
```

### Legacy 1.8.9 (Forge)

Requires **JDK 8** (`JAVA_HOME` set to JDK 8, or `PACKS_JDK8_HOME` on Windows):

```bash
cd legacy/forge-1.8.9
./gradlew clean build --max-workers=4                  # verified SRG jar -> build/dist/packs-forge-<v>+1.8.9.jar
```

### Legacy 1.7.10 (Forge)

Uses the root Gradle build (JDK 25 Gradle JVM with automatic JDK 8 toolchain via RetroFuturaGradle):

```bash
./gradlew :forge-1.7.10:build --max-workers=4          # verified SRG jar -> legacy/forge-1.7.10/build/libs/packs-<v>+forge-1.7.10.jar
```

### All Release JARs

```bash
scripts/dist.sh
```

## License

Licensed under the [MIT License](LICENSE).
