"""Derive the normally solid (opaque, full cube) blocks, models and textures from vanilla client jars.

Used by the see-through ("x-ray") check in core (SeeThrough, solid-blocks.txt):
- a model is a full cube when the first model of its parent chain that has elements has one
  element from 0,0,0 to 16,16,16 with all six faces (block/cube, cube_mirrored, ...), and it is not
  a leaves style model and does not ask for a non-solid render type;
- a texture qualifies when a full-cube model uses it and the vanilla PNG has no pixel with alpha
  below 255;
- a model qualifies when it is a full cube and every texture it uses is on the texture list;
- a block (blockstate file name) qualifies when every model its blockstate names is on the model
  list.

It also writes the shape of every other vanilla block model, so the mod can judge a solid block
that a pack points at a vanilla model that is not a full cube (water, barrier, cross, slab ...):
- [empty]: no elements anywhere in the parent chain (draws nothing);
- [partial]: the first elements of the chain hold no full six-faced cube;
- [parents]: "child parent" for every model in the parent chains of the solid models (models
  without elements of their own), so the mod can follow a chain through templates a pack
  replaces (an emptied cube_all.json under vanilla stone.json).

Works on 1.8.9 too (block textures in textures/blocks/, blockstates naming models without the
folder). The 1.8.9 list lives in the legacy build (legacy/forge-1.8.9/src/main/resources/...), made
from the 1.8.9 client jar alone.

Usage: python -I scripts/solid_blocks.py <client jar> [<client jar> ...] > solid-blocks.txt
Several jars are merged (union; a model that is a full cube in any jar is never empty or
partial). Prints the sections [textures], [models], [blocks], [empty], [partial] (one name per
line, without the block/ prefix) and [parents] (two names per line), sorted.
"""
import io
import json
import sys
import zipfile

from PIL import Image

SKIP_PARENTS = {"minecraft:block/leaves"}
TEXTURE_FOLDERS = ("block", "blocks")


def tex_norm(ref):
    """A texture reference with its namespace (texture paths keep their folder: blocks/stone)."""
    path = ref.split(":", 1)[1] if ":" in ref else ref
    if "/" not in path:
        return norm(ref)
    return ref if ":" in ref else "minecraft:" + ref


def norm(ref):
    if ref is None:
        return None
    ref = ref if ":" in ref else "minecraft:" + ref
    ns, path = ref.split(":", 1)
    if "/" not in path:
        path = "block/" + path  # 1.8 style blockstates name models without the folder
    return ns + ":" + path


def full_cube(elements):
    if not isinstance(elements, list):
        return False
    for e in elements:
        if not isinstance(e, dict):
            continue
        if e.get("from") == [0, 0, 0] and e.get("to") == [16, 16, 16]:
            faces = e.get("faces") or {}
            if all(f in faces for f in ("down", "up", "north", "south", "west", "east")):
                return True
    return False


def model_refs(state):
    out = []

    def take(v):
        if isinstance(v, dict) and isinstance(v.get("model"), str):
            out.append(norm(v["model"]))
        elif isinstance(v, list):
            for x in v:
                take(x)

    variants = state.get("variants")
    if isinstance(variants, dict):
        for v in variants.values():
            take(v)
    multipart = state.get("multipart")
    if isinstance(multipart, list):
        for part in multipart:
            if isinstance(part, dict):
                take(part.get("apply"))
    return out


def solid_sets(jar_path):
    with zipfile.ZipFile(jar_path) as z:
        names = set(z.namelist())
        models = {}
        for n in names:
            if n.startswith("assets/minecraft/models/block/") and n.endswith(".json"):
                name = "minecraft:block/" + n[len("assets/minecraft/models/block/"):-5]
                try:
                    models[name] = json.loads(z.read(n))
                except Exception:
                    pass

        def chain(name):
            seen = set()
            out = []
            while name and name not in seen:
                seen.add(name)
                out.append(name)
                m = models.get(name)
                if m is None:
                    break
                name = norm(m.get("parent"))
            return out

        shapes = {}
        for name in models:
            elements = None
            for p in chain(name):
                mm = models.get(p) or {}
                if "elements" in mm:
                    elements = mm["elements"]
                    break
            if elements is None or (isinstance(elements, list) and not elements):
                shapes[name] = "empty"
            elif full_cube(elements):
                shapes[name] = "full"
            else:
                shapes[name] = "partial"

        cube_models = {}
        texture_folder = {}
        for name, m in models.items():
            parents = chain(name)
            elements = None
            for p in parents:
                mm = models.get(p) or {}
                if "elements" in mm:
                    elements = mm["elements"]
                    break
            if not full_cube(elements):
                continue
            if any(p in SKIP_PARENTS for p in parents):
                continue
            # Models that render cutout or translucent say so (render_type) in some versions.
            rt = None
            for p in parents:
                mm = models.get(p) or {}
                if "render_type" in mm:
                    rt = mm["render_type"]
                    break
            if rt and "solid" not in rt:
                continue
            tex = {}
            for p in reversed(parents):
                tex.update((models.get(p) or {}).get("textures", {}))
            used = set()
            for key, ref in tex.items():
                if isinstance(ref, dict):
                    ref = ref.get("sprite")
                if not isinstance(ref, str) or ref.startswith("#"):
                    continue
                ref = tex_norm(ref)
                # 1.13 and newer keep block textures in textures/block/, 1.8 to 1.12 in textures/blocks/.
                for folder in TEXTURE_FOLDERS:
                    if ref.startswith("minecraft:" + folder + "/"):
                        used.add(ref[len("minecraft:" + folder + "/"):])
                        texture_folder[ref[len("minecraft:" + folder + "/"):]] = folder
            if used:
                cube_models[name] = used

        textures = set()
        for used in cube_models.values():
            textures |= used
        solid_textures = set()
        for t in textures:
            path = "assets/minecraft/textures/" + texture_folder.get(t, "block") + "/" + t + ".png"
            if path not in names:
                continue
            if path + ".mcmeta" in names:
                continue  # animated (fire, magma, sea lantern frames): skip, strips are tall
            img = Image.open(io.BytesIO(z.read(path))).convert("RGBA")
            if img.getchannel("A").getextrema()[0] < 255:
                continue
            solid_textures.add(t)

        solid_models = {n[len("minecraft:block/"):] for n, used in cube_models.items() if used <= solid_textures}

        parents = {}
        for model in solid_models:
            for p in chain("minecraft:block/" + model):
                mm = models.get(p)
                if mm is None or "elements" in mm:
                    break
                parent = norm(mm.get("parent"))
                if parent is None or not parent.startswith("minecraft:block/"):
                    break
                parents[p[len("minecraft:block/"):]] = parent[len("minecraft:block/"):]

        solid_blocks = set()
        for n in names:
            if not (n.startswith("assets/minecraft/blockstates/") and n.endswith(".json")):
                continue
            try:
                state = json.loads(z.read(n))
            except Exception:
                continue
            refs = model_refs(state)
            if refs and all(r.startswith("minecraft:block/") and r[len("minecraft:block/"):] in solid_models for r in refs):
                solid_blocks.add(n[len("assets/minecraft/blockstates/"):-5])
        plain_shapes = {n[len("minecraft:block/"):]: v for n, v in shapes.items()}
        return solid_textures, solid_models, solid_blocks, plain_shapes, parents


def main(jars):
    textures, models, blocks = set(), set(), set()
    shapes = {}
    parents = {}
    for jar in jars:
        t, m, b, sh, pa = solid_sets(jar)
        textures |= t
        models |= m
        blocks |= b
        for name, shape in sh.items():
            old = shapes.get(name)
            if old == "full" or shape == "full":
                shapes[name] = "full"
            elif old == "partial" or shape == "partial":
                shapes[name] = "partial"
            else:
                shapes[name] = "empty"
        for child, parent in pa.items():
            parents.setdefault(child, parent)
    empty = {n for n, v in shapes.items() if v == "empty"}
    partial = {n for n, v in shapes.items() if v == "partial"}
    print("# Normally solid block textures, models and blocks (opaque full cubes) of vanilla Minecraft,")
    print("# the vanilla block models that draw nothing or no full cube, and the parent chains of the solid models.")
    print("# Made by scripts/solid_blocks.py from the client jars; used by SeeThrough (x-ray warning).")
    for title, names in (("textures", textures), ("models", models), ("blocks", blocks), ("empty", empty), ("partial", partial)):
        print("[" + title + "]")
        for n in sorted(names):
            print(n)
    print("[parents]")
    for child in sorted(parents):
        print(child + " " + parents[child])


if __name__ == "__main__":
    main(sys.argv[1:])
