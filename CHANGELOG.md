# Changelog

## 1.2.0

Faster downloads, your downloads at the top of Discover, and packs that replace each other.

- **Downloads:** Discover starts with the packs you got through Packs, newest first, with the one in use marked.
- **Replacing:** a full pack now takes the place of your other full packs instead of stacking on them. Overlays stay on top. Nothing is deleted, and Undo brings your old packs back.
- **Faster Get:** packs that need converting arrive sooner, and a saved sign-in is renewed before you click.
- **Minecraft 1.8.9 and 1.7.10:** applying a pack without sounds no longer restarts the sound system.

## 1.1.2

Minecraft 1.7.10 support and bug fixes across all versions.

- **Minecraft 1.7.10:** Packs now runs on Forge 1.7.10.
- **Update checker:** fixed 1.8.9 Forge and Ornithe showing an update prompt when already up to date.
- **Pack switching:** replacing or updating packs on Windows no longer leaves old pack files locked, and packs with unusual `pack.mcmeta` files now load cleanly.
- **Recolor:** clicking Get right after typing a hex color now uses the color you typed.
- **Resource Packs screen:** pressing B from the Resource Packs screen now refreshes the list when you go back.
- **Sign-out & presence:** signing out stays signed out, and Packs stops checking player presence as soon as you leave a world.
- **Look-at Card & HUD:** stays hidden with F1/F3 and spectators, highlights the bound key cleanly, and fixes a tab list blend issue on Ornithe 1.8.9.
- **Stability:** fixed a texture memory leak on Minecraft 26.4 and flushed saved recents and likes when closing the game.

## 1.1.1

Fixes for Lunar Client and other launchers.

- **Minecraft 26.4:** Packs now runs on Fabric and NeoForge for 26.4. On 26.4, a pack the site has not converted for it yet shows as installed after you get it.
- **Lunar Client:** applying a pack no longer says "The game did not accept this file", and a second pack applied right after the first one keeps both.
- **Resource Packs screen:** pressing Done after using Packs no longer turns your new pack off, and no longer shows a second loading screen.
- **Pack order:** moving a pack up or down before opening Packs is kept.
- **Minecraft 1.8.9:** a pack whose textures fail to load no longer clears the packs your other Minecraft versions use, and a removed Lunar Client subfolder pack stays removed.

## 1.1.0

A cleaner Packs that looks and feels like Minecraft.

- **New look:** vanilla menu background, buttons and fonts, simple Discover and Account tabs, and a plain footer with Open Pack Folder, Resource Packs and Done.
- **Bigger, sharper cards:** full 16:9 pictures in high resolution, with download counts.
- **Pack pages:** Resolution, Downloads, Likes and Size at a glance, a green Get button, and More like this right under the actions.
- **Settings in one place:** Share My Pack, Icons on Players and Look-at Card are on the Account tab.
- **Simpler filters:** resolution, tags and Pack Enthusiasts (All or Only).
- **Faster:** pictures load sooner and pack pages opened from a card show up instantly.
- **Minecraft 1.8.9:** Forge and Ornithe get the same new look.

## 1.0.0

Production release.

### What's New
- **Modrinth Update Checker:** Automatically checks Modrinth (`https://modrinth.com/mod/packs`) in the background for a newer compatible release for your Minecraft version and loader, and prompts cleanly on the Title Screen or Packs screen with **Update on Modrinth**, **Skip Version**, and **Later** across Fabric, NeoForge, Ornithe, and Forge.

## 0.1.0

First release. One jar per Minecraft version and loader (see `dist/README.txt` after running `scripts/dist.sh`).

Supported versions:
- **Fabric:** 26.3, 26.2, 26.1 to 26.1.2, 1.21.11, 1.21.9 to 1.21.10, 1.21.6 to 1.21.8, 1.21.5, 1.21.4, 1.21 to 1.21.1
- **NeoForge:** 26.3, 1.21.11, 1.21.1
- **Ornithe:** 1.8.9 (Fabric Loader + Ornithe Standard Libraries; tested on OneClient 1.8.9)
- **Forge:** 1.8.9

### Browse & Discover
- Packs screen with **Discover** and **Account** tabs drawn with vanilla widgets, font, sounds, and menu backgrounds (restyled by your applied pack).
- Entry points: **Browse Packs** in the vanilla Resource Packs screen (zero mixins on `PackSelectionScreen` for compatibility with custom clients), a centered blue Packs icon button on the title screen, key `B` (rebindable; left unbound if another mod already uses `B`), and Mod Menu / NeoForge Mods config button.
- Discover: search as you type, sorts (Popular, Trending, New, Most liked), filters (resolution, tags, made for my version, Pack Enthusiasts), **Used by players here** section at the top when playing with other Packs users, **Recently viewed**, and curated **Trending**, **New**, **PvP**, **Bedwars**, and **Overlays** sections with See all.
- Pack Enthusiast packs display a corner emblem badge (instead of a gold border) and appear organically across catalog rows for non-enthusiasts.
- Pack pages: screenshot gallery with instant thumbnail strip loading, creator, resolution, version compatibility / conversion status, description, related packs, Recolor, Like, and Website actions.
- Disk and memory caching for lists and images; nothing loads at game startup.

### Download, Convert & Apply
- Clicking **Get** downloads the pack converted for your Minecraft version, cleans Minecraft formatting codes from filenames, and auto-equips it on top of your selected stack with a single resource reload (toast: `<Pack> applied in X.X s`, with Undo).
- Browsing, downloading, and converting plain packs work without signing in (including offline accounts).
- **Recolor:** pick a site colour or custom hex value, preview item textures live, and download/auto-equip the recolored pack (requires a linked texturepacks.gg account).
- **See-through check:** warns once before applying a pack that makes normally solid blocks see-through.

### Players & Account
- Blue Packs icon next to player names in name tags and the tab list (gold for Pack Enthusiasts).
- **Look-at Card:** look at a Packs player to see their active pack and press `B` to open it (automatically hidden during combat, sprinting, item use, or when holding a weapon).
- Account sign-in uses Minecraft's own session verification (your Minecraft login token never leaves the game), with link code, QR code, and clickable linked website username.
- Focused Packs Settings: **Icons on Players**, **Look-at Card**, and **Share My Pack** (plus conditional Safe Mode recovery on modern versions).

### Minecraft 1.8.9 (Ornithe & Forge) & Architecture
- Full feature parity on both **1.8.9 Ornithe** (Fabric Loader + OSL, Calamus Gen 2, tested on OneClient 1.8.9 alongside Argentum, Cera, OneConfig, PolyPlus, Packed Packs, VanillaHUD, and TierTag) and **1.8.9 Forge**, backed by the shared pure-Java-8 `core` and `core/ui` controllers (`DiscoverSections`, `SiteLinks`, `SharingController`, `InstallPolicy`, `RecolorPalette`), including bundled TLS certificates for older Java 8 runtimes and automated SRG verification (`checkSrgNames`).
- Declarative version manifest (`versions.json`), strict compat-boundary verification (`:checkCompatBoundary`), and `scripts/add_version.py` scaffolding for fast updates and new loaders.
