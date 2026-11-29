# Architecture & Multi-Version / Multi-Loader Maintainability

Packs is structured in three strict layers so product changes stay at 100% parity across versions and loaders, and adding a new Minecraft version or loader (Fabric, NeoForge, Ornithe, Forge) touches only a tiny adapter surface.

## Layer 1: `core/` (Pure Java 8, zero Minecraft/loader imports)

Enforced by `:core:checkNoMinecraft`. Compiled into every modern and legacy target.

- **Network, Auth, Installer, Presence, Cache:** `core/api`, `core/auth`, `core/install`, `core/presence`, `core/cache`, `core/http`, `core/state`
- **Shared UI & Product Controllers (`core/ui`):**
  - `DiscoverSections`: home section curation (top *Used by players here* row, recents, non-redundant categories `PvP`/`Bedwars`/`Overlays`, cross-row deduplication, hiding *Pack Enthusiasts* for non-members while scattering distinct enthusiast packs into catalog rows).
  - `SiteLinks`: trusted `texturepacks.gg` URL builder (`site`, `packPage`, `userPage`, `enthusiasts`, `safe`).
  - `SharingController`: keeps `showMyIcon` on and reconciles `sharePack` with `PUT /mod/v1/me/presence`.
  - `InstallPolicy`: download/convert allowed signed out; recolors/likes/presence require sign-in.
  - `RecolorPalette`: canonical site color RGB table and hex parser.

When you change product behavior, change it in `core/` once and every version/loader inherits it automatically.

## Layer 2: Strict Compat & Loader Boundary in `mod/`

Enforced automatically on every compile by `:checkCompatBoundary` in `build.gradle.kts`.

- **Zero version/loader `#ifdef`s in feature & UI code:**
  - `DiscoverTab`, `BrowsePanel`, `PackScreen`, `RecolorScreen`, `FiltersScreen`, `AccountTab`, `PacksSettingsScreen`, `EntryPoints`, `Badges`, `LookAtCard`, `SeeThroughGuard`, `Textures`, `ClientHooks` contain **no** `//?` Stonecutter directives.
- **All Minecraft version differences live strictly inside:**
  - `mod/src/main/java/gg/texturepacks/mod/gui/compat/` (`Gfx`, `Mc`, `Keys`, `Widgets`, `PacksBaseScreen`, `PacksPopupScreen`, `PacksWidget`, `PacksTab`, `TabBars`, `TexCompat`)
  - `mod/src/main/java/gg/texturepacks/mod/mixin/` (`NameTagMixin`, `TabListMixin`, `PackRepositoryMixin`, `LoadingOverlayMixin`)
- **Pluggable Loader SPI (`platform/PlatformLoader.java`):**
  - `Loader` delegates to a registered `PlatformLoader` instead of spreading `//? if fabric` / `//? if neoforge` across the codebase.
  - Loader entrypoints (`PacksMod.java`, `neoforge/PacksNeoForge.java`, or future `loader/ornithe/...`) only wire lifecycle/screen/key/HUD events into `ClientHooks` and `EntryPoints`.

## Layer 3: Declarative Target Matrix (`versions.json`)

`versions.json` is the single source of truth read by `settings.gradle.kts` and `mod/stonecutter.gradle.kts`:

```bash
# Scaffold a new Fabric or NeoForge version automatically from live Maven metadata:
python scripts/add_version.py 26.4
python scripts/add_version.py 26.4 --loader neoforge

# Build & verify:
./gradlew :mod:26.4:assemble --max-workers=4
```

### Adding a New Loader (e.g. Ornithe)

1. `versions.json` already lists `"ornithe"` in `"loaders"`, so `stonecutter.gradle.kts` recognizes it with no changes.
2. Add a buildscript (e.g. `mod/build.ornithe.gradle.kts` using Ornithe Ploceus + Fabric Loom, or a separate Stonecutter tree under `legacy/ornithe/` for pre-1.14 Feather/Calamus mappings that shares `core/` directly).
3. Implement `PlatformLoader` + a thin entrypoint wiring tick, keybinds, screen init/key, attack, and HUD render into `ClientHooks` / `EntryPoints` (or `core/ui` for legacy eras).
4. Add target entries to `versions.json` and build.
