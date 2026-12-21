#!/usr/bin/env python3
"""
Scaffold a new Minecraft version / loader target in one command.

Examples:
    python scripts/add_version.py 26.4
    python scripts/add_version.py 26.4 --loader neoforge
    python scripts/add_version.py 1.21.12 --loader fabric --dry-run

Queries live Maven metadata for Fabric API, Mod Menu, NeoForge, and Parchment,
writes mod/versions/<node>/gradle.properties, and registers the node in versions.json.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "versions.json"

FABRIC_API_META = "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml"
MODMENU_META = "https://api.modrinth.com/maven/maven/modrinth/modmenu/maven-metadata.xml"
NEOFORGE_META = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
PARCHMENT_META = "https://maven.parchmentmc.org/org/parchmentmc/data/parchment-{mc}/maven-metadata.xml"


def fetch_versions(url: str) -> list[str]:
    req = urllib.request.Request(url, headers={"User-Agent": "PacksMod-AddVersion/1.0"})
    with urllib.request.urlopen(req, timeout=15) as resp:
        root = ET.fromstring(resp.read())
    return [el.text.strip() for el in root.findall(".//version") if el.text]


def is_unobfuscated(mc: str) -> bool:
    parts = [int(p) for p in re.findall(r"\d+", mc)]
    return bool(parts) and parts[0] >= 26


PRERELEASE_RE = re.compile(r"-(?:alpha|beta|rc)(?:[.\d-]|$)", re.IGNORECASE)


def is_prerelease(version: str) -> bool:
    return bool(PRERELEASE_RE.search(version))


def version_key(version: str) -> tuple[tuple[int, ...], int, tuple[tuple[int, int, str], ...]]:
    """Sort key ordering versions numerically by semver core, with stable > pre-release."""
    base = version.split("+", 1)[0]
    if "-" in base:
        core, pre = base.split("-", 1)
        pre_flag = 0
        pre_key = tuple(
            (0, int(tok), "") if tok.isdigit() else (1, 0, tok.lower())
            for tok in re.split(r"[.-]", pre)
            if tok
        )
    else:
        core = base
        pre_flag = 1
        pre_key = ()
    core_nums = tuple(int(p) for p in re.findall(r"\d+", core))
    return (core_nums, pre_flag, pre_key)


def latest_matching(versions: list[str], predicate) -> str | None:
    matches = [v for v in versions if predicate(v)]
    return max(matches, key=version_key) if matches else None


def resolve_fabric_deps(mc: str) -> dict[str, str]:
    props: dict[str, str] = {"mod.mc_range": mc}
    fapi = latest_matching(fetch_versions(FABRIC_API_META), lambda v: v.endswith(f"+{mc}"))
    if not fapi:
        raise RuntimeError(f"No Fabric API release found for Minecraft {mc}")
    props["deps.fabric_api"] = fapi

    try:
        mm_all = fetch_versions(MODMENU_META)
        modmenu = latest_matching(mm_all, lambda v: not is_prerelease(v)) or latest_matching(mm_all, lambda _: True)
        if modmenu:
            props["deps.modmenu"] = modmenu
    except Exception:
        props["deps.modmenu"] = "21.0.0"

    if not is_unobfuscated(mc):
        try:
            parchment = latest_matching(fetch_versions(PARCHMENT_META.format(mc=mc)), lambda _: True)
            if parchment:
                props["deps.parchment_mc"] = mc
                props["deps.parchment"] = parchment
        except Exception:
            pass
    return props


def resolve_neoforge_deps(mc: str) -> dict[str, str]:
    # NeoForge versions are either 26.x.y.z (on 26.x) or 21.x.y (on 1.21.x; 1.21 maps to 21.0.).
    if is_unobfuscated(mc):
        prefix = f"{mc}."
    else:
        minor = mc.removeprefix("1.")
        prefix = f"{minor}." if "." in minor else f"{minor}.0."
    neo_versions = fetch_versions(NEOFORGE_META)
    neo = latest_matching(neo_versions, lambda v: v.startswith(prefix) and not is_prerelease(v))
    if not neo:
        neo = latest_matching(neo_versions, lambda v: v.startswith(prefix))
    if not neo:
        raise RuntimeError(f"No NeoForge release found for Minecraft {mc}")
    props: dict[str, str] = {
        "mod.mc_range": f"[{mc}]",
        "mod.neoforge_range": f"[{neo},)",
        "deps.neoforge": neo,
    }
    if not is_unobfuscated(mc):
        try:
            parchment = latest_matching(fetch_versions(PARCHMENT_META.format(mc=mc)), lambda _: True)
            if parchment:
                props["deps.parchment_mc"] = mc
                props["deps.parchment"] = parchment
        except Exception:
            pass
    return props


def main() -> int:
    ap = argparse.ArgumentParser(description="Add a new Minecraft version target to versions.json and mod/versions/.")
    ap.add_argument("mc", help="Minecraft version (e.g. 26.4 or 1.21.12)")
    ap.add_argument("--loader", default="fabric", choices=["fabric", "neoforge"], help="Loader to scaffold")
    ap.add_argument("--dry-run", action="store_true", help="Print generated config without writing files")
    args = ap.parse_args()

    node = args.mc if args.loader == "fabric" else f"{args.mc}-{args.loader}"
    props = resolve_fabric_deps(args.mc) if args.loader == "fabric" else resolve_neoforge_deps(args.mc)
    java_ver = 25 if is_unobfuscated(args.mc) else 21
    header = f"# Minecraft {args.mc} ({args.loader}, Java {java_ver})"
    prop_text = header + "\n" + "\n".join(f"{k}={v}" for k, v in props.items()) + "\n"

    entry: dict[str, str] = {"node": node, "mc": args.mc, "loader": args.loader}
    if args.loader == "neoforge":
        entry["buildscript"] = "build.neoforge.gradle.kts"

    if args.dry_run:
        print(f"--- mod/versions/{node}/gradle.properties ---")
        print(prop_text)
        print("--- versions.json entry ---")
        print(json.dumps(entry, indent=2))
        return 0

    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    if any(t["node"] == node for t in manifest["targets"]):
        print(f"Node '{node}' already exists in versions.json", file=sys.stderr)
        return 1

    node_dir = ROOT / "mod" / "versions" / node
    node_dir.mkdir(parents=True, exist_ok=True)
    (node_dir / "gradle.properties").write_text(prop_text, encoding="utf-8")

    manifest["targets"].append(entry)
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

    print(f"Added {node}:")
    print(f"  - mod/versions/{node}/gradle.properties")
    print(f"  - versions.json")
    print(f"Next: ./gradlew :mod:{node}:assemble --max-workers=4")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
