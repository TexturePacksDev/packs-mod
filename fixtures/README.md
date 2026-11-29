# Fixtures

Recorded `/mod/v1` responses for UI work and screenshot tests without a backend. The core serves
them when the game runs with `-Dpacks.api=fixtures:<this folder>` (the `clientGameTest` run config
sets it). Nothing touches the network in fixture mode.

Recorded on 2026-11-07 from the public texturepacks.gg API by `scripts/record_fixtures.py`
(60 packs: most downloaded, newest, trending, Enthusiasts). The real `/mod/v1` routes were not
deployed yet, so the script maps the current public routes into the docs/API.md shapes.

| File | Route |
|---|---|
| `config.json` | `GET /mod/v1/config` |
| `home.json` | `GET /mod/v1/home` (any `fmt`) |
| `filters.json` | `GET /mod/v1/filters` |
| `cards.json` | every card; `GET /mod/v1/packs` is filtered, sorted and paged from it by `FixtureHttp` (cursor = offset) |
| `packs/<slug>.json` | `GET /mod/v1/packs/<slug>` (any `fmt`; the `install` block is written for format 97) |
| `img/<w>/<key>.<jpg|png>` | `GET /mod/v1/img/<w>/<key>.<ext>`; a missing width falls back to the closest recorded one |
| `me.json` | optional; absent means signed out |
| `presence.json` | `POST /mod/v1/presence`: every fixture Packs player; the answer names only the UUIDs the request asked about, like the server (M3) |
| (generated) | `GET /mod/v1/packs/<slug>/recolor-preview?color=&size=`: the pack's recorded item tiles tinted towards the colour (site name or 6 hex digits) in one `8 * size` by `size` PNG strip (M3) |

M4: a presence call with a fixture token also rewrites that account's own live entry (the last
challenged uuid), naming a pack only when the call carried one, as the backend does, so tests can
see what other players see. `presenceCalls` records `token`/`anonymous` and `install` (the
`X-Packs-Install` header) before each body. `-Dpacks.fixtures.offline=true` makes every request
fail like a dropped connection (offline mode tests). Release jars leave `FixtureHttp` and
`FixtureSession` out (`-Ppacks.jar.fixtures` keeps them); the core loads them by name.

`img/` is gitignored (about 5 MB): run the recorder to get it.

```
python -I scripts/record_fixtures.py --packs 60 --gallery-packs 15
```

Recorded widths: 320 thumbnails for every pack, 960 gallery images for the first 15 packs, 64 px
icons, 32 px item tiles (`img/32/fixtures/items/<slug>/<item>.png`, Enthusiasts-only packs have
none because the public texture route refuses them), 8 px author heads (`img/8/fixtures/heads/`).
Item tiles and heads use fixture-only keys; the real API serves its own URLs.

## Sign-in and installs in fixture mode (M2)

`-Dpacks.fixtures.account=<name>` makes the fixture server and `FixtureSession` act as that account
(read on every request, so tests can switch). Without it the account is offline, like the dev
client's session, which shows the browse-only path.

| Account | What happens |
|---|---|
| `member` | Handshake signs in at once; `/me` from `me-member.json` (Pack Enthusiast, 3 of 250). |
| `free` | Signs in; `me-free.json` (12 of 50, Get Pack Enthusiasts). |
| `capped` | Signs in; `me-capped.json`; every install answers 429 `daily-packs` with `limit`, `memberLimit`, `resetsAt`. |
| `link` | Verify answers `link-required` with code `KQ7M2XRD`; the link poll approves after `-Dpacks.fixtures.linkAfterMs` (default 6000) as the free account. |
| `refused` | The Mojang join throws (Minecraft could not confirm the account). |
| `offline` / unset | Offline account, browse only. |

Installs serve real zips from `files/` (gitignored): `files/<slug>-<fmt>.zip`, else `files/<slug>.zip`
(the pack's own file, kind `base`). Make them with the backend's converter from a packs-backend
export (`git archive origin/main`, `bun install --ignore-scripts`):

```
bun scripts/convert_pack.ts <backend export> "<Dewier 140k>.zip" fixtures/files/dewier-140k-97.zip 97
bun scripts/convert_pack.ts <backend export> "<Dewier 140k>.zip" fixtures/files/dewier-140k-75.zip 75
bun scripts/convert_pack.ts <backend export> "Bare Bones 1.21.11.zip" fixtures/files/bare-bones-97.zip 97
copy "Bare Bones 1.21.11.zip" fixtures/files/bare-bones.zip            (native on 1.21.1 to 1.21.11)
copy "<Dewier 140k>.zip" fixtures/files/dewier-140k-original.zip     (the player's own copy, for identify)
```

`-Dpacks.fixtures.prepareMs=<ms>` answers `processing` with an eta for that long after the first
install call of a pack; `-Dpacks.fixtures.bandwidth=<bytes/s>` slows the download (Get state
screenshots). `-Dpacks.fixtures.filters=filters-many.json` serves 12 tags (Filters popup at 240 px).

`packs/bare-bones.json` is a local test entry (not on texturepacks.gg): a native modern pack.
`cards.json` and `packs/dewier-140k.json` carry the live server's sha256 of Dewier 140k
(`ec40a6c2...`), so `/packs/identify` recognises the player's own copy. The `install` block of every
detail file is written for format 97 (on 1.21.11 it still says converted).

## Presence and recolor in fixture mode (M3)

`presence.json` holds the three Packs players the M3 gametest puts in its world as client-side
remote players (version 4 UUIDs): `0a1d6a52-...-8f11` a Pack Enthusiast sharing Dewier 140k,
`0b1d6a52-...-8f12` a member sharing Flxme 50k, `0c1d6a52-...-8f13` a member sharing nothing. A
fourth player of the test (`...-8f14`) is not in the file, so it is not a Packs player.
`FixtureHttp.presenceCalls` records every presence call ("token" or "anonymous" plus the body) for
the opt-out checks.

The recolor preview is a stand-in for the server's recolor engine (a simple gradient map of the
recorded 32 px item tiles); `-Dpacks.fixtures.previewMs` delays it. An install with a `color`
hands out the same fixture zip as `kind: recolored` under the name `<title> <color>.zip`.

## Related packs (P2 round 2)

The live API answers 8 related packs for nearly every pack (texture-look recommendations); these
recordings are older and mostly have 0 to 2. `FixtureHttp` fills each pack's `related` up to 8 from
the other fixture packs (same resolution first, then the rest, in `cards.json` order), so the pack
page's "More like this" list shows as it does live. Packs without screenshots (bare-bones) keep
their recorded list, as live gives such packs none. `-Dpacks.fixtures.related=recorded` serves the
recorded lists unchanged.
