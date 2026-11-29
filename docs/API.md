# Packs mod API contract: `/mod/v1`

Status: `/mod/v1` contract implemented by the texturepacks.gg backend and consumed by `core/api`.

Host: `https://api.texturepacks.gg`. All paths below are relative to it and start with `/mod/v1` (mount the Nest controllers so that is the real public path; check how the existing `/v1/...` routes are mounted and mirror it).

## Conventions

- Request headers from the mod: `User-Agent: PacksMod/<modVersion> (Minecraft <mc>; <loader>; +https://texturepacks.gg)`, `X-Packs-Install: <installId uuid>`, `Authorization: Bearer <token>` when signed in, `Accept-Encoding: gzip`.
- Errors: JSON `{ "error": "<code>", "message": "<short human text>", ... }` with fields per route. Codes listed per route. 429s carry `retryAfterSeconds` and a `Retry-After` header. The mod pauses only the one route (method plus route template) that answered a rate-limit 429; quota 429s (`daily-packs`, `daily-recolors`, `custom-colors`) pause nothing, so browsing keeps working at the cap.
- Public reads: identical for everyone, `Cache-Control: public, max-age=30, s-maxage=60, stale-while-revalidate=300`, strong `ETag`, 304 on `If-None-Match`. Personal routes (`/me`, anything with a token): `private, no-store`.
- Rate limits keyed by principal when a mod token is present, by network otherwise.
- Minecraft sessions (`authMethod = "minecraft"`) are accepted on `/mod/v1/*` only (plus nothing else for now). A guard refuses them on every other route, so a stolen Minecraft account cannot touch security, billing, rewards, deletion, API keys or the dashboard. They never open the sudo window.
- The harvest User-Agent filter must let `PacksMod/` through (it already lets Java through; add an explicit allow for `PacksMod/` and keep the old behaviour otherwise).

## Config

`GET /mod/v1/config` (public, `s-maxage=300`)
```json
{
  "minModVersion": "0.1.0", "latestModVersion": "0.1.0", "message": null,
  "features": { "presence": true, "recolor": true, "enthusiasts": true, "install": true },
  "presence": { "heartbeatSeconds": 90, "lookupTtlSeconds": 300, "maxBatch": 200 },
  "limits": { "free": { "packs": 50, "recolors": 5 }, "member": { "packs": 250, "recolors": 50 }, "conversions": "unlimited" },
  "links": { "site": "https://texturepacks.gg", "enthusiasts": "https://texturepacks.gg/enthusiasts", "privacy": "https://texturepacks.gg/privacy" }
}
```

## Images (no WebP in game)

The site's media is WebP; Minecraft cannot decode it and we will not bundle a decoder. The API transcodes on demand and the CDN caches forever.

`GET /mod/v1/img/<w>/<key>.<jpg|png>`
- `<key>` is the object path on `images.texturepacks.gg` without its extension (for example `published/2747/e11b…`). Validate with a strict regex (no `..`, only `[A-Za-z0-9/_-]`), and only for keys under the public media prefixes.
- `<w>` in {64, 128, 240, 320, 480, 640, 960, 1280}. Never upscale.
- `.jpg`: JPEG quality 80, progressive off, flattened on black for screenshots. `.png`: palette PNG when possible (icons, item tiles), keeps alpha.
- `Cache-Control: public, max-age=31536000, immutable`, strong ETag. Fetch the source from the public R2 bucket or the image CDN with a short timeout; 404 when the source is missing. Use sharp (already in the backend).
- Every image URL in the JSON below is already one of these URLs, so the mod never builds image URLs itself.

## Sign-in: Mojang session handshake

1. `POST /mod/v1/auth/challenge` `{ "uuid": "<dashed>", "name": "Steve", "installId": "<uuid>", "client": { "mc": "1.21.11", "loader": "fabric", "loaderVersion": "0.20.1", "mod": "0.1.0", "os": "windows" } }`
   → `{ "challengeId": "<opaque>", "serverId": "<vanilla-form hash>", "expiresIn": 30 }`. Redis TTL 30 s, single use. 20/min per network. `challengeId` is 8 to 256 chars of `[A-Za-z0-9._~-]` (the mod refuses anything else).
2. The mod computes the join id itself, never trusting the answer's `serverId`: `serverId = minecraftDigest("texturepacks.gg/mod:" + challengeId)`, where `minecraftDigest` is SHA-1 of the UTF-8 text written as Java's `new BigInteger(sha1).toString(16)` (signed, no leading zeros; the backend's `minecraftDigest()` in `src/mod/minecraft-digest.ts` already does this). The server must generate the same value for the challenge and may keep returning it in the answer (the mod logs a warning when they differ). Domain separation means a compromised server or a `packs.api` override can never hand the mod the `serverId` of a real server login (relay attack). The mod then calls Mojang `join` through the game's own session service with that `serverId` (the access token never reaches Packs).
   - Changed 2026-11-07 (M1 review fix): before, the mod joined with the server's random `serverId`. Backend: replace `newServerId()` with `minecraftDigest("texturepacks.gg/mod:" + challengeId)` and keep using it for `hasJoined`.
3. `POST /mod/v1/auth/verify` `{ "challengeId": "…" }` → server calls `https://sessionserver.mojang.com/session/minecraft/hasJoined?username=<name>&serverId=<serverId>` (no `ip`), requires `id` == claimed uuid.
   - Linked: `{ "state": "signed-in", "token": "<jwt>", "expiresAt": "<iso>", "me": <Me> }`. Token: access JWT, 24 h, on a `Session` row with `authMethod = "minecraft"`, one session per `(userId, installId)`, session expiry 30 days sliding. No refresh token: the mod re-runs the handshake when the token is within 1 h of expiry or on 401.
   - Not linked: `{ "state": "link-required", "link": { "code": "KQ7M2XRD", "url": "https://texturepacks.gg/link/KQ7M2XRD", "expiresAt": "<iso>", "pollToken": "<opaque>" } }`.
   - Errors: 401 `not-verified` (Mojang said no: offline/cracked/expired), 503 `mojang-unavailable` with `retryAfterSeconds`.
4. Auto-link: when the verified uuid has no `MinecraftAccount` but exactly one active user has `User.minecraftUuid` equal to it (site /register through TierTests), link it with `source = "tiertests"` and answer `signed-in` directly.
5. `GET /mod/v1/auth/link/<pollToken>?wait=25` (long poll, returns early on change) → `{ "state": "pending" }` | `{ "state": "signed-in", "token", "expiresAt", "me" }` | `{ "state": "expired" }` | `{ "state": "denied" }`.
6. `POST /mod/v1/auth/logout` (token) → 204, revokes the session.

Website-facing (website server with the user's site session; not used by the mod):
- `GET /mod/v1/link/<code>` → `{ "minecraft": { "uuid", "name", "headUrl" }, "client": { "mc", "loader", "os" }, "existingOwner": { "username" } | null, "expiresAt" }`
- `POST /mod/v1/link/<code>/approve` → creates or moves the `MinecraftAccount` (moving away from another Packs account is allowed because ownership was just proven; that account gets an email if the mailer exists). Max 3 Minecraft accounts per Packs account (409 `too-many-accounts`). Sets `User.minecraftUuid` if empty.
- `POST /mod/v1/link/<code>/deny`
- `GET /mod/v1/me/minecraft` and `DELETE /mod/v1/me/minecraft/<uuid>` for the site's Settings (site session).

Link code: 8 chars from a 32-letter unambiguous alphabet, TTL 10 min, bound to the verified uuid and the challenge's client info.

`MinecraftAccount` table: `uuid` (PK, lowercase dashed), `userId`, `name`, `source` (`mod` | `tiertests`), `verifiedAt`, `presenceVisible` (default true), `sharePack` (default true), `createdAt`; index on `userId`.

## Me

`GET /mod/v1/me` (token)
```json
{
  "user": { "username": "flxme", "displayName": "Flxme", "badges": ["enthusiast"], "profileColor": "gold", "head": "https://…/head.png" },
  "minecraft": { "uuid": "…", "name": "Flxme" },
  "membership": { "active": true, "until": "<iso>|null" },
  "limits": { "resetsAt": "<iso>", "packs": { "used": 3, "limit": 250 }, "recolors": { "used": 0, "limit": 50 }, "conversions": { "unlimited": true } },
  "presence": { "visible": true, "sharePack": true }
}
```
No email, no provider ids. `PUT /mod/v1/me/presence { "visible": bool, "sharePack": bool }` → the new `presence` object (and deletes the live presence key when hidden).

## Catalog (public)

`ModCard` (aim for about 400 B):
```json
{
  "slug": "flxme-50k", "title": "Flxme 50k",
  "author": { "name": "Flxme", "username": "flxme" },
  "res": 16, "fmt": 1, "ver": "1.8.9", "tags": ["pvp"],
  "downloads": 5120, "likes": 12,
  "enthusiast": false,
  "icon": "https://api.texturepacks.gg/mod/v1/img/64/…png",
  "thumb": "https://api.texturepacks.gg/mod/v1/img/320/…jpg",
  "sha256": "…", "updated": 1762484328
}
```
- `GET /mod/v1/home?fmt=<player pack format>` → `{ "sections": [ { "id": "trending|new|popular|enthusiasts", "title": "Trending", "items": [ModCard ×12], "query": SectionQuery|null } ] }`. Trending falls back to downloads when thin.
  - Added 2026-11-07 (M1 review fix, optional): `query` is the `/mod/v1/packs` query that builds the full list behind the row, `{ "sort": "popular", "fmt": 75 | null, "enthusiast": "only"|"hide"|null, "res": [], "tags": [] }`. The mod's "See all" applies exactly this. Without it, the mod maps the id itself, and "Popular" only filters by version when the server's title differs from the plain "Popular" (the server falls back to the general list when a version has too few packs). Keep plain titles ("Trending", "New", "Popular", "Pack Enthusiasts") for rows that are not version specific: the mod translates those, and shows any other title as it is.
- `GET /mod/v1/packs?q=&sort=popular|trending|new|liked&res=16,32&tags=a,b&fmt=<n>&enthusiast=only|hide&limit=24&cursor=` → `{ "items": [ModCard], "next": "<cursor>|null", "total": 123 }`. Cursor is opaque.
- `GET /mod/v1/filters` → `{ "resolutions": [16,32,…], "tags": [{ "id", "label", "count" }], "sorts": [{ "id": "popular", "label": "Popular" }, …] }` (small, cacheable). The live server sends `sorts` as objects; the mod accepts objects or plain ids.
- `GET /mod/v1/packs/<slug>?fmt=<n>` → `{ "card": ModCard, "description": "plain text ≤2000", "screenshots": [{ "w480": url, "w960": url, "w1280": url }], "items": [png url ×8 at 32 px], "size": 13091187, "authors": [{ "username", "name", "head" }], "versions": { "native": 1, "creatorBuilds": [75] }, "recolors": { "site": ["red", "orange", …] }, "install": { "fmt": 75, "mode": "native|creator-build|convert", "ready": true }, "related": [ModCard ×≤8] }`
  - `description` (changed 2026-11-08, Q2): the Discord importer's note ("Imported automatically from Discord harvest." with its Source link, Message and "Shared in the Packs Discord" lines) and raw Discord mentions are removed; when nothing creator-written is left, the summary, then the pack.mcmeta text is used. The site's own pack pages still show the stored text (owner decision).
- `POST /mod/v1/packs/batch { "slugs": [≤100] }` → `{ "items": [ModCard] }`
- `POST /mod/v1/packs/identify { "sha256": [≤100] }` → `{ "matches": { "<sha256>": ModCard } }`

## Install

`POST /mod/v1/packs/<slug>/prepare` (token optional) body `{ "fmt": 75, "color": "red"? }` → `{ "state": "ready|queued|processing", "etaSeconds"?: 3 }`. Never spends the download cap or tool units. Own limit (100/day per account or network, 30/min) and low queue priority.

`POST /mod/v1/packs/<slug>/install` (token required) body `{ "fmt": 75, "color": "red"?, "wait": 20 }`
- Source choice: native file if `fmt` is the pack's format or inside its supported range; else a creator build for `fmt`; else a creator recolor for the colour; else a derivative (`to` normalised to the pack format number so every spelling hits one cache key).
- Enthusiasts-only packs: allowed for the creator, admins, members who unlocked it, OGs for OG packs (reuse the existing enthusiast file checks), including conversion; else 403 `enthusiasts-only` with `unlockable`.
- Budgets at handout, once per file per UTC day: download cap per Packs account (50 free, 250 members) through the existing HarvestGuard sets; recolor units when `color` is set (5/50); conversions never count. 429 body `{ "error": "daily-packs|daily-recolors|custom-colors", "limit", "memberLimit", "member", "resetsAt", "retryAfterSeconds" }`.
- Ready: `{ "state": "ready", "url": "<presigned, 300 s, Range-capable>", "fileName": "Flxme 50k.zip", "size": 123, "sha256": "…", "fmt": 75, "kind": "base|creator-build|creator-recolor|converted|recolored" }`. Record the download (with user id) and tag channel `mod`.
- Not ready within `wait`: `{ "state": "queued|processing", "position": 2, "etaSeconds": 4, "retryAfterMs": 1000 }` (the mod calls install again; the budget is charged only once, when a ready link is handed out).
- Failed: `{ "state": "failed", "error": "<code>", "message": "…" }`. Other errors: 401 `sign-in-required` (no token), 404, 403 `exclusive`, 503 `being-checked`, 503 `busy` with `retryAfterSeconds`.

`GET /mod/v1/packs/<slug>/recolor-preview?color=red&size=32` (public, cacheable by query) → one PNG strip of the 8 item tiles recolored with the server engine (no job, no unit). Redis cached by archive sha + colour.

Mod behaviour (M2): the first install call of a Get sends `wait: 0`, so a file that is still converting shows "Preparing" with the server's `etaSeconds` at once; the following calls long-poll with `wait: 20`. A ready answer whose `size` or `sha256` is null skips that check (the zip is still verified). The mod never retries a quota 429.

## Personal extras (token)

`GET /mod/v1/me/packs/<slug>` → `{ "liked": bool, "downloadedAt": "<iso>|null" }`; `PUT|DELETE /mod/v1/me/likes/<slug>`; `GET /mod/v1/me/history?limit=50` → `{ "items": [ModCard] }`.

`GET /mod/v1/me/likes?limit=200` → `{ "items": [ModCard] }`: the account's liked packs, most recently liked first, at most `limit` (1 to 200). Sends a weak `ETag` and answers `If-None-Match` with 304; `Cache-Control: private` (per account). The mod keeps the list per Minecraft account in `<gameDir>/packs/likes.json` and refreshes with its stored ETag on sign-in; a 404 (an older backend) keeps the local list. Likes replace the old local favourites: on the first signed-in start the mod likes every slug from an old `favorites.json` (`PUT /me/likes/<slug>` each) and then deletes the file.

## Presence

`POST /mod/v1/presence` (token optional) body `{ "uuids": ["<dashed>" ≤200], "pack": { "slug": "flxme-50k" } | null }`
- With a token and the account's `presenceVisible`: refresh `presence:<uuid>` with `EX 180` holding `{ t: "member|enthusiast|staff", c: "<profileColor>", p: "<slug>" (only if sharePack and pack given) }`.
- Then `MGET` the requested uuids. Answer `{ "ttl": 300, "users": { "<uuid>": { "t": "enthusiast", "c": "gold", "pack": { "slug", "title", "icon" }? } } }`. Absent = not a visible Packs player right now. Pack titles/icons from a small Redis-cached slug lookup.
- The mod sends it on world join, then every `heartbeatSeconds` while in a world, batching new uuids it has not looked up for 5 minutes (version 4 uuids only). Rate limits: 10/min per signed-in account; 120/min per network for all calls (was 30 until 2026-11-08, Q2; signed-out lookups no longer meet a 10/min network bucket, so players behind carrier NAT keep their name tags).
- Never receives or stores the server address. Hiding presence deletes the key at once.

## Backend deviations recorded by the A1 backend build (2026-11-07) and how the mod handles them

From the backend report (branch feat/mod-api, merged to packs-backend main as of e0b6d61). The mod follows these:

- ModCard has `exclusive: bool` (listed, never downloadable): the pack page disables Get with "Not available for download".
- Detail adds `versions.supported` and `recolors.creator` (unused until the recolor popup, M3); `install` is null without `fmt` or for exclusive packs (the mod always sends `fmt`; a null `install` only hides the "Works on" line).
- Image URLs are `/mod/v1/img/<w>/published/<packId>/<hash>.<ext>` and widths 16 and 32 are allowed (the mod never builds image URLs).
- `filters.sorts` is `[{id,label}]` (above).
- Prepare may answer `{state:"missing"}` or `{state:"failed"}`: the mod ignores prepare answers apart from "ready".
- Install failed is `{state:"failed", error:"convert-failed", message}`: shown as "This pack could not be converted" with Open in browser.
- 403 `enthusiasts-only` carries `member` and `nextPickAt`: the mod shows "Pack Enthusiasts only" with the Pack Enthusiasts button.
- Extra codes: `disabled` (feature off) shows "Downloads are paused right now"; `unavailable` and `busy` show the try-again line; `sign-in-required` after one fresh handshake shows "Sign in again to download"; everything else falls back to the generic line with Retry.
- `/me` for a website session has `minecraft: null` (the mod only uses Minecraft sessions).

Open contract items for the backend:
- ~~Sign-in join id~~: fixed 2026-11-08 in packs-backend `ef68eea` (`serverIdFor(challengeId)` = `minecraftDigest("texturepacks.gg/mod:" + challengeId)`, stored with the challenge and used for `hasJoined`), deployed the same day. `LiveApiTest` now asserts the live answer MATCHES. A real Mojang join with an online account is still to be run before release.
- Home `sections[].query` (above), optional.

Mod behaviour:
- Presence: `POST /mod/v1/presence` goes out on world join, then every `heartbeatSeconds` while in a world, and for players new in the tab list or the world (checked once a second, batched by the core, at most one call per 6 s, version 4 UUIDs only, answers cached `ttl`). Nothing is sent outside a world. When signed in, every tokened call (lookups included) carries `pack` while **Share My Pack** is on, and omits `pack` when **Share My Pack** is off. Signed-out lookups carry no identity headers (`Authorization` or `X-Packs-Install`). The **Used by players here** Discover section enriches shared pack slugs via an anonymous `POST /mod/v1/packs/batch` (no token, no install ID).
- World join: when this Minecraft account has a saved sign-in whose token is within an hour of expiry or past it, the mod runs the Mojang handshake silently in the background (never opens the link screen; a `link-required` or `account-unavailable` answer clears the saved sign-in quietly). Accounts never signed in on this install make no Mojang call.
- Config: the last `/config` answer is read from the disk cache at startup, refreshed when older than five minutes (`If-None-Match` / 304), and retried after 30 s on failure.
- Prepare: the recolor screen sends `prepare` with `color` once a colour has been selected for 300 ms or after hovering Get recolored for 300 ms (debounced per pack/colour).
- Sharing choices (`PUT /mod/v1/me/presence`): set from Account or Packs Settings when signed in; when `/me` and the local **Share My Pack** choice differ, the more private answer wins on both sides.
- Recolor: `color` in `prepare`, `install` and `recolor-preview` is a site colour name from `recolors.site` or six lower-case hex digits without `#`. The preview is requested at `size=32` and drawn as eight 16 px tiles.

## Backend work outside `/mod/v1`

- Narrow `engineFingerprint()` to the converter, recolor, archive checks and vendor data plus an explicit `ENGINE_VERSION` constant, so unrelated deploys stop cooling the derived cache.
- Prewarm job (worker, low priority, owner-approved): derivatives for the top public packs (by downloads) to the most requested target formats (start: current release, 1.21.11, 1.21.1 formats), re-run after engine version bumps. Bounded concurrency so interactive jobs always go first.
- Tracking: `channel` (`site` | `mod`) on download events.
- Privacy policy entry for the mod and presence (website).
