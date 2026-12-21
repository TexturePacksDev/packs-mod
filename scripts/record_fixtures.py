#!/usr/bin/env python3
"""Records /mod/v1 fixtures from the live public texturepacks.gg API.

The real /mod/v1 routes may not be deployed yet, so this maps the current public routes
(/v1/resource-packs/search, /resource-packs/<slug>, preview-textures, textures) into the
docs/API.md shapes and converts the WebP media to JPEG/PNG (Minecraft cannot decode WebP).

Output (default: <repo>/fixtures):
  config.json home.json filters.json cards.json packs/<slug>.json   (committed)
  img/<w>/<key>.<jpg|png>                                           (gitignored)

Usage:  python -I scripts/record_fixtures.py [--packs 60] [--gallery-packs 15] [--out fixtures]
        python -I scripts/record_fixtures.py --fill-images [--out fixtures]
--fill-images keeps the recorded JSON and makes every image it references exist: a screenshot
with no recorded file gets its 480 and 960 images; one the site no longer has is swapped for a
current screenshot of the same pack that the fixture does not show yet, or dropped. So a fixture
never names an image that is missing, and a missing image in a test is a real bug.
Needs Pillow with WebP support. Keeps traffic small: about 60 packs, 320 w thumbnails for all,
960 w gallery images for the first --gallery-packs packs, 64 px icons, 32 px item tiles.
Read-only GETs with a descriptive User-Agent, paced to stay far below the public rate limits.
"""
import argparse
import base64
import io
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime

from PIL import Image

API = "https://api.texturepacks.gg"
MOD_IMG = API + "/mod/v1/img"
UA = "PacksMod/1.1.2 (fixture recorder; +https://texturepacks.gg)"
PACE_SECONDS = 0.25
SITE_COLORS = ["red", "orange", "yellow", "lime", "green", "cyan", "blue", "purple", "pink",
               "brown", "white", "gray", "black"]
KEY_RE = re.compile(r"^https://images\.texturepacks\.gg/([A-Za-z0-9/_-]+)\.webp$")
SAFE_KEY = re.compile(r"^[A-Za-z0-9/_-]+$")
MAX_IMAGE_BYTES = 4 * 1024 * 1024

stats = {"requests": 0, "image_bytes": 0}


def fetch(url, data=None, accept="application/json"):
    headers = {"User-Agent": UA, "Accept": accept}
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers)
    time.sleep(PACE_SECONDS)
    stats["requests"] += 1
    with urllib.request.urlopen(req, timeout=30) as resp:
        body = resp.read(MAX_IMAGE_BYTES + 1)
        if len(body) > MAX_IMAGE_BYTES:
            raise IOError("response too large: " + url)
        return body


def get_json(path):
    return json.loads(fetch(API + path).decode("utf-8"))


def key_of(url):
    m = KEY_RE.match(url or "")
    return m.group(1) if m else None


def iso_to_epoch(text):
    if not text:
        return 0
    return int(datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp())


def plain_text(markdown, limit=2000):
    """Markdown to plain text, the way the /mod/v1 presenter should."""
    if not markdown:
        return ""
    t = markdown.replace("\r\n", "\n")
    t = re.sub(r"!\[[^\]]*\]\([^)]*\)", "", t)                 # images
    t = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", t)              # links
    t = re.sub(r"^#{1,6}\s*", "", t, flags=re.M)                # headings
    t = re.sub(r"(\*\*|__|\*|_|~~|`)", "", t)                   # emphasis, code
    t = re.sub(r"^\s*[-*+]\s+", "- ", t, flags=re.M)            # bullets
    t = re.sub(r"^>\s?", "", t, flags=re.M)                     # quotes
    t = t.replace("${", "$ {")                                  # log4j lookup breaker (API.md)
    t = re.sub(r"\n{3,}", "\n\n", t).strip()
    return t[:limit]


class Recorder:
    def __init__(self, out, gallery_packs):
        self.out = out
        self.gallery_packs = gallery_packs
        self.format_versions = {}

    def path(self, *parts):
        p = os.path.join(self.out, *parts)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        return p

    def save_image(self, src_url, width, key, ext, resize_to=None, nearest=False):
        """Downloads a WebP (or PNG) and writes img/<width>/<key>.<ext>. Returns the /mod/v1 URL."""
        if not SAFE_KEY.match(key) or ".." in key:
            raise ValueError("unsafe key " + key)
        target = self.path("img", str(width), key + "." + ext)
        url = "%s/%d/%s.%s" % (MOD_IMG, width, key, ext)
        if os.path.exists(target):
            return url
        raw = fetch(src_url, accept="image/*")
        img = Image.open(io.BytesIO(raw))
        img.load()
        if resize_to and img.width > resize_to:
            h = max(1, round(img.height * resize_to / img.width))
            img = img.resize((resize_to, h), Image.NEAREST if nearest else Image.LANCZOS)
        if ext == "jpg":
            rgba = img.convert("RGBA")
            flat = Image.new("RGB", rgba.size, (0, 0, 0))
            flat.paste(rgba, mask=rgba.split()[3])
            flat.save(target, "JPEG", quality=80, progressive=False, optimize=True)
        else:
            img.convert("RGBA").save(target, "PNG", optimize=True)
        stats["image_bytes"] += os.path.getsize(target)
        return url

    def save_png_bytes(self, data, width, key):
        target = self.path("img", str(width), key + ".png")
        img = Image.open(io.BytesIO(data))
        img.load()
        img.convert("RGBA").save(target, "PNG", optimize=True)
        stats["image_bytes"] += os.path.getsize(target)
        return "%s/%d/%s.png" % (MOD_IMG, width, key)

    def card(self, hit):
        shots = (hit.get("media") or {}).get("screenshots") or []
        thumb = None
        if shots:
            shot = shots[0]
            key = key_of(shot.get("url"))
            v320 = next((v for v in shot.get("variants") or [] if v.get("width") == 320), None)
            if key and v320:
                thumb = self.save_image(v320["url"], 320, key, "jpg")
        icon = None
        icon_key = key_of(hit.get("iconUrl"))
        if icon_key:
            icon = self.save_image(hit["iconUrl"], 64, icon_key, "png", resize_to=64, nearest=True)
        credits = hit.get("authorCredits") or []
        author = {"name": hit.get("primaryAuthor") or (credits[0]["displayName"] if credits else ""),
                  "username": credits[0]["username"] if credits else None}
        fmt = hit.get("packFormat") or 1
        return {
            "slug": hit["slug"],
            "title": hit["title"],
            "author": author,
            "res": hit.get("resolution") or 16,
            "fmt": fmt,
            "ver": self.format_versions.get(fmt, ""),
            "tags": hit.get("tags") or [],
            "downloads": hit.get("downloadCount") or 0,
            "likes": hit.get("likeCount") or 0,
            "enthusiast": bool(hit.get("enthusiastOnly")),
            "icon": icon,
            "thumb": thumb,
            "updated": iso_to_epoch(hit.get("updatedAt")),
        }

    def detail(self, card, index, cards_by_slug, target_fmt):
        slug = card["slug"]
        pack = get_json("/resource-packs/" + urllib.parse.quote(slug))["pack"]
        screenshots = []
        for shot in (pack.get("media") or {}).get("screenshots") or []:
            key = key_of(shot.get("url"))
            if not key:
                continue
            urls = {w: "%s/%d/%s.jpg" % (MOD_IMG, w, key) for w in (480, 960, 1280)}
            if index < self.gallery_packs:
                v960 = next((v for v in shot.get("variants") or [] if v.get("width") == 960), None)
                if v960:
                    self.save_image(v960["url"], 960, key, "jpg")
            screenshots.append({"w480": urls[480], "w960": urls[960], "w1280": urls[1280]})

        items = []
        try:
            preview = get_json("/resource-packs/%s/preview-textures" % urllib.parse.quote(slug))
            paths = [t["path"] for t in preview.get("textures") or []][:8]
            if paths and re.match(r"^[a-z0-9-]+$", slug):
                q = "&".join("path=" + urllib.parse.quote(p) for p in paths)
                batch = get_json("/resource-packs/%s/textures?%s&size=32&format=json" % (urllib.parse.quote(slug), q))
                entries = batch.get("textures") if isinstance(batch, dict) else None
                for entry in entries or []:
                    data = entry.get("data")
                    if not data:
                        continue
                    name = os.path.splitext(os.path.basename(entry.get("path", "item")))[0]
                    name = re.sub(r"[^a-z0-9_]", "_", name.lower())
                    items.append(self.save_png_bytes(base64.b64decode(data), 32, "fixtures/items/%s/%s" % (slug, name)))
        except Exception as e:  # item tiles are optional in fixtures
            print("  items skipped for %s: %s" % (slug, e), file=sys.stderr)

        authors = []
        for a in pack.get("authors") or []:
            user = a.get("user") or {}
            username = user.get("username")
            if not username or not re.match(r"^[A-Za-z0-9_-]+$", username):
                continue
            head = None
            try:
                head = self.save_image(API + "/users/profile/%s/head.png" % username, 8,
                                       "fixtures/heads/" + username.lower(), "png")
            except Exception:
                pass
            authors.append({"username": username, "name": user.get("displayName") or username, "head": head})

        related = []
        try:
            rel = get_json("/resource-packs/%s/related?limit=12" % urllib.parse.quote(slug))
            rel_items = rel.get("packs") if isinstance(rel, dict) else rel
            for r in rel_items or []:
                c = cards_by_slug.get(r.get("slug"))
                if c and c["slug"] != slug:
                    related.append(c)
                if len(related) >= 8:
                    break
        except Exception as e:
            print("  related skipped for %s: %s" % (slug, e), file=sys.stderr)

        native = pack.get("packFormat") or 1
        builds = sorted({v.get("packFormat") for v in pack.get("versionVariants") or [] if v.get("packFormat")})
        if native == target_fmt:
            mode = "native"
        elif target_fmt in builds:
            mode = "creator-build"
        else:
            mode = "convert"
        return {
            "card": card,
            "description": plain_text(pack.get("description")),
            "screenshots": screenshots,
            "items": items,
            "size": pack.get("fileSizeBytes") or 0,
            "authors": authors,
            "versions": {"native": native, "creatorBuilds": builds},
            "recolors": {"site": SITE_COLORS},
            "install": {"fmt": target_fmt, "mode": mode, "ready": mode != "convert"},
            "related": related,
        }


MOD_IMG_RE = re.compile(r"^" + re.escape(MOD_IMG) + r"/(\d+)/([A-Za-z0-9/_-]+)\.(jpg|png)$")


def recorded(out, url):
    """True when the fixture server can answer this /mod/v1/img URL (any recorded width)."""
    m = MOD_IMG_RE.match(url or "")
    if not m:
        return False
    img = os.path.join(out, "img")
    if not os.path.isdir(img):
        return False
    return any(os.path.isfile(os.path.join(img, w, m.group(2) + "." + m.group(3))) for w in os.listdir(img))


def fill_images(out):
    rec = Recorder(out, 0)
    packs_dir = os.path.join(out, "packs")
    changed = filled = swapped = dropped = 0
    for name in sorted(os.listdir(packs_dir)):
        path = os.path.join(packs_dir, name)
        with open(path, encoding="utf-8") as f:
            detail = json.load(f)
        shots = detail.get("screenshots") or []
        missing = [i for i, s in enumerate(shots) if not all(recorded(out, s.get(k)) for k in ("w480", "w960", "w1280"))]
        if not missing:
            continue
        slug = name[:-5]
        public = (get_json("/resource-packs/" + urllib.parse.quote(slug))["pack"].get("media") or {}).get("screenshots") or []
        by_key = {key_of(p.get("url")): p for p in public if key_of(p.get("url"))}
        shown = {MOD_IMG_RE.match(s["w960"]).group(2) for s in shots if MOD_IMG_RE.match(s.get("w960") or "")}
        spare = [k for k in by_key if k not in shown]
        keep = []
        for i, s in enumerate(shots):
            if i not in missing:
                keep.append(s)
                continue
            key = MOD_IMG_RE.match(s.get("w960") or "")
            key = key.group(2) if key else None
            if key not in by_key:
                key = spare.pop(0) if spare else None
                if key is None:
                    dropped += 1
                    continue
                swapped += 1
            else:
                filled += 1
            variants = {v.get("width"): v["url"] for v in by_key[key].get("variants") or [] if v.get("url")}
            for w in (480, 960):
                src = variants.get(w) or by_key[key]["url"]
                rec.save_image(src, w, key, "jpg", resize_to=w)
            keep.append({"w480": "%s/480/%s.jpg" % (MOD_IMG, key), "w960": "%s/960/%s.jpg" % (MOD_IMG, key),
                         "w1280": "%s/1280/%s.jpg" % (MOD_IMG, key)})
        detail["screenshots"] = keep
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            json.dump(detail, f, ensure_ascii=False, indent=1)
        changed += 1
        print("%s: %d of %d screenshots had no image" % (slug, len(missing), len(shots)))
    left = []
    for root in [out, packs_dir]:
        for name in os.listdir(root):
            if name.endswith(".json"):
                with open(os.path.join(root, name), encoding="utf-8") as f:
                    left += [u for u in re.findall(r'"(https://[^"]+/mod/v1/img/[^"]+)"', f.read()) if not recorded(out, u)]
    print("fill-images: %d packs changed, %d screenshots filled, %d swapped, %d dropped, %d requests, %.1f MB; "
          "%d image references still missing" % (changed, filled, swapped, dropped, stats["requests"], stats["image_bytes"] / 1e6, len(left)))
    for u in left[:20]:
        print("  missing: " + u)
    return 1 if left else 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--packs", type=int, default=60)
    parser.add_argument("--gallery-packs", type=int, default=15)
    parser.add_argument("--target-fmt", type=int, default=104, help="pack format the detail install block is written for")
    parser.add_argument("--out", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fixtures"))
    parser.add_argument("--fill-images", action="store_true", help="only make every referenced image exist (see above)")
    args = parser.parse_args()
    out = os.path.abspath(args.out)
    if args.fill_images:
        sys.exit(fill_images(out))
    rec = Recorder(out, args.gallery_packs)

    filters = get_json("/v1/resource-packs/filters")
    for f in filters.get("packFormats") or []:
        rec.format_versions[f["value"]] = f.get("version", "")

    def search(sort, limit, extra=""):
        data = get_json("/v1/resource-packs/search?limit=%d&sort=%s&facets=false%s" % (limit, sort, extra))
        return data.get("hits") or []

    popular = search("downloads", min(100, args.packs))
    newest = search("newest", 24)
    trending = search("trending", 24)
    enthusiasts = []
    try:
        enthusiasts = search("downloads", 12, "&enthusiasts=only")
    except Exception as e:
        print("enthusiasts search skipped: %s" % e, file=sys.stderr)

    ordered, seen = [], set()
    for hit in popular[: args.packs - 12] + newest + trending + enthusiasts + popular[args.packs - 12:]:
        if hit["slug"] in seen or len(ordered) >= args.packs:
            continue
        seen.add(hit["slug"])
        ordered.append(hit)

    cards = []
    for i, hit in enumerate(ordered):
        print("[%d/%d] %s" % (i + 1, len(ordered), hit["slug"]))
        cards.append(rec.card(hit))
    by_slug = {c["slug"]: c for c in cards}

    for i, card in enumerate(cards):
        detail = rec.detail(card, i, by_slug, args.target_fmt)
        with open(rec.path("packs", card["slug"] + ".json"), "w", encoding="utf-8") as f:
            json.dump(detail, f, ensure_ascii=False, indent=1)

    def section(sid, title, hits, fallback):
        items = [by_slug[h["slug"]] for h in hits if h["slug"] in by_slug]
        for c in fallback:
            if len(items) >= 12:
                break
            if c not in items:
                items.append(c)
        return {"id": sid, "title": title, "items": items[:12]}

    by_downloads = sorted(cards, key=lambda c: -c["downloads"])
    by_new = sorted(cards, key=lambda c: -c["updated"])
    sections = [
        section("trending", "Trending", trending, by_downloads),
        section("new", "New", newest, by_new),
        section("popular", "Popular", popular, by_downloads),
    ]
    ench = [c for c in cards if c["enthusiast"]]
    if ench:
        sections.append({"id": "enthusiasts", "title": "Pack Enthusiasts", "items": ench[:12]})

    with open(rec.path("home.json"), "w", encoding="utf-8") as f:
        json.dump({"sections": sections}, f, ensure_ascii=False, indent=1)
    with open(rec.path("cards.json"), "w", encoding="utf-8") as f:
        json.dump(cards, f, ensure_ascii=False, indent=1)
    tags = [{"id": t["value"], "label": t["value"].capitalize(), "count": t.get("count", 0)} for t in filters.get("tags") or []]
    with open(rec.path("filters.json"), "w", encoding="utf-8") as f:
        json.dump({"resolutions": [r["value"] for r in filters.get("resolutions") or []],
                   "tags": tags, "sorts": ["popular", "trending", "new", "liked"]}, f, indent=1)
    config = {
        "minModVersion": "1.1.2", "latestModVersion": "1.1.2", "message": None,
        "features": {"presence": True, "recolor": True, "enthusiasts": True, "install": True},
        "presence": {"heartbeatSeconds": 90, "lookupTtlSeconds": 300, "maxBatch": 200},
        "limits": {"free": {"packs": 50, "recolors": 5}, "member": {"packs": 250, "recolors": 50}, "conversions": "unlimited"},
        "links": {"site": "https://texturepacks.gg", "enthusiasts": "https://texturepacks.gg/enthusiasts",
                  "privacy": "https://texturepacks.gg/privacy"},
    }
    with open(rec.path("config.json"), "w", encoding="utf-8") as f:
        json.dump(config, f, indent=1)

    print("done: %d packs, %d requests, %.1f MB of images written to %s"
          % (len(cards), stats["requests"], stats["image_bytes"] / 1e6, out))


if __name__ == "__main__":
    main()
