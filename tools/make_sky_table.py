"""Turns the Atmosphere resource pack's sky, fog and cloud formulas into the table the mod reads.

Run from this repository's folder: python3 tools/make_sky_table.py <path to the pack's repository>

The pack keeps one formula per biome and value (sky colour, fog colour, fog distances, star brightness, sunrise
colour, cloud colour) in its biome files. This tool takes the files a Minecraft 26.4.1 game gets (the pack's own
build plan, pack format 104), turns each formula into a list of steps (operands first, then the operation) and
writes assets/atmosphere-tweaks/atmosphere/sky.json. It also works every formula out at a few times and weathers with
Python's own arithmetic and writes those results to src/test/resources/sky_expected.json, which TestSky compares
with what the mod's code gets from the steps.

Three tables: "sky" (Sky, fog and colours on), "sky_plain_clouds" (the same while neither Soft clouds nor the light
on the clouds is on: the cloud colour then carries no rain number) and "cloud_rain" (only the light on the clouds
is on: just the rain number in the cloud colour).
"""
import ast
import json
import math
import operator
import random
import re
import sys
from functools import lru_cache
from tool_inputs import pack_plan

FORMAT = 104
ATTRIBUTES = ["sky_color", "fog_color", "fog_start_distance", "fog_end_distance", "star_brightness",
              "sunrise_sunset_color", "cloud_color"]
COLOURS = {"sky_color", "fog_color", "sunrise_sunset_color", "cloud_color"}
OPS = {ast.Add: "+", ast.Sub: "-", ast.Mult: "*", ast.Div: "/", ast.Mod: "%"}
CALLS = {"lerpColor": 3, "lerp": 3, "smoothstep": 3, "min": 2, "max": 2, "clamp": 3, "withAlpha": 2, "alpha": 1, "timesColor": 2}


def python_form(text):
    return re.sub(r"0x([0-9A-Fa-f]{6})\b", r"C(0x\1)", text)


def game_field(node, field):
    return (isinstance(node, ast.Attribute) and node.attr == field
            and isinstance(node.value, ast.Name) and node.value.id == "g")


def call_parts(node):
    if node.keywords:
        raise ValueError("Formula calls take positional arguments only")
    if game_field(node.func, "dayTime") and not node.args:
        return "time", ()
    if isinstance(node.func, ast.Name):
        name = node.func.id
        if name == "C" and len(node.args) == 1:
            colour = node.args[0]
            if isinstance(colour, ast.Constant) and type(colour.value) is int and 0 <= colour.value <= 0xffffff:
                return f"#{colour.value:06X}", ()
        if CALLS.get(name) == len(node.args):
            return name, node.args
    raise ValueError("Unknown sky function or incorrect argument count")


def parts(node):
    if isinstance(node, ast.Constant) and type(node.value) in (int, float):
        if not math.isfinite(node.value):
            raise ValueError("Non-finite sky constant")
        return float(node.value), ()
    if isinstance(node, ast.Name) and node.id == "v":
        return "v", ()
    if game_field(node, "rain"):
        return "rain", ()
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, ast.USub):
        return "neg", (node.operand,)
    if isinstance(node, ast.BinOp) and type(node.op) in OPS:
        return OPS[type(node.op)], (node.left, node.right)
    if isinstance(node, ast.Call):
        return call_parts(node)
    raise ValueError(f"Unknown sky expression: {ast.dump(node)[:160]}")


@lru_cache(maxsize=256)
def formula(text):
    return ast.parse(python_form(text), mode="eval").body


def steps(text):
    out = []

    def walk(node):
        token, children = parts(node)
        for child in children:
            walk(child)
        out.append(token)

    walk(formula(text))
    return out


def constant(value):
    if isinstance(value, str):
        if not re.fullmatch(r"#[0-9A-Fa-f]{6}", value):
            raise SystemExit("make_sky_table.py: not a colour: " + value)
        return ["#" + value[1:].upper()]
    return [float(value)]


# The same arithmetic as the mod's, written a second time for the expected values.
def C(v):
    return [((v >> 16) & 255) / 255.0, ((v >> 8) & 255) / 255.0, (v & 255) / 255.0, 0.0]


def lerpColor(a, b, t):
    t = max(0.0, min(1.0, t))
    return [x + (y - x) * t for x, y in zip(a, b)]


def lerp(a, b, t):
    return a + (b - a) * t


def smoothstep(e0, e1, x):
    t = max(0.0, min(1.0, (x - e0) / float(e1 - e0)))
    return t * t * (3 - 2 * t)


def clamp(x, lo, hi):
    return max(lo, min(hi, x))


def withAlpha(c, a):
    return [c[0], c[1], c[2], a]


def alpha(c):
    return c[3]


def timesColor(a, b):
    return [x * y for x, y in zip(a, b)]


FUNCTIONS = {"lerpColor": lerpColor, "lerp": lerp, "smoothstep": smoothstep, "min": min,
             "max": max, "clamp": clamp, "withAlpha": withAlpha, "alpha": alpha, "timesColor": timesColor}
ARITHMETIC = {"+": operator.add, "-": operator.sub, "*": operator.mul, "/": operator.truediv,
              "%": operator.mod, "neg": operator.neg}


def expected(text, time, rain, v):
    """Interpret the source tree independently of the emitted postfix program."""
    variables = {"time": time, "rain": rain, "v": v}

    def value(node):
        token, children = parts(node)
        if isinstance(token, float):
            return token
        if token.startswith("#"):
            return C(int(token[1:], 16))
        if token in variables:
            return variables[token]
        args = [value(child) for child in children]
        if token in ARITHMETIC:
            if any(type(arg) not in (int, float) for arg in args):
                raise ValueError("Arithmetic requires scalar operands")
            return ARITHMETIC[token](*args)
        return FUNCTIONS[token](*args)

    return value(formula(text))


def biome_tables(pack):
    make_packs, files, overlays = pack_plan(pack)
    prefix = "assets/minecraft/polytone/biome_modifiers/"

    def biome_files(names):
        found = {}
        for directory, first, last, _ in overlays:     # later overlays win
            if directory in names and first <= FORMAT <= last:
                for path, data in files.items():
                    if path.startswith(directory + "/" + prefix):
                        found[path[len(directory) + 1 + len(prefix):-5]] = json.loads(data)
        return found

    fog = biome_files({"fog", "fog_26_2_up", "fog_26_3_up", "fog_26_4"})
    plain = dict(fog)
    plain.update(biome_files({"cloud_number_off", "cloud_number_off_26_2_up", "cloud_number_off_26_3_up", "cloud_number_off_26_4"}))
    rain_only = biome_files({"cloud_rain", "cloud_rain_26_2_up", "cloud_rain_26_3_up", "cloud_rain_26_4"})

    # Different from the pack on purpose (Hiveko, 26 December 2026): in the desert, the badlands and the eroded badlands
    # the clouds stay as faint in rain and thunder as in clear weather. The pack lets them thicken there with the rain.
    # The wooded badlands have ordinary clouds, as in the pack.
    # The light on the clouds still reads the rain from the pack's formula, which goes into the table as "cloud_light".
    FAINT = ("desert", "badlands", "eroded_badlands")
    if set(FAINT) != set(make_packs.CLEAR_SKY_BIOMES):
        raise SystemExit(f"make_sky_table.py: the pack has faint clouds in other biomes: {sorted(make_packs.CLEAR_SKY_BIOMES)}")
    pack_own = {}
    for biomes in (fog, rain_only):
        pack_own[id(biomes)] = {name: biomes[name] for name in FAINT}
        for name in FAINT:
            text = json.dumps(biomes[name])
            if text.count(make_packs.CLOUD_CODE_DRY) != 1:
                raise SystemExit(f"make_sky_table.py: {name} does not have the number for faint clouds once")
            biomes[name] = json.loads(text.replace(make_packs.CLOUD_CODE_DRY, "19"))

    return fog, plain, rain_only, pack_own


def attributes(name, biome):
    modifiers = biome.get("attributes_modifiers", {})
    unknown = set(biome) - {"attributes_modifiers"} | set(modifiers) - {"base", "post_process"}
    if unknown:
        raise SystemExit(f"make_sky_table.py: {name} has parts this tool does not know: {sorted(unknown)}")
    post = modifiers.get("post_process", {})
    base = modifiers.get("base", {})
    for key in list(post) + list(base):
        if not key.startswith("minecraft:visual/") or key[17:] not in ATTRIBUTES:
            raise SystemExit(f"make_sky_table.py: {name} sets {key}, which this tool does not know")
    return post, base


def compile_biome(name, biome, program):
    post, base = attributes(name, biome)
    entry = {}
    for attribute in ATTRIBUTES:
        key = "minecraft:visual/" + attribute
        if key in post and isinstance(post[key], dict):
            # {"modifier": "multiply", "argument": formula}: the value so far times the formula's colour
            if set(post[key]) != {"modifier", "argument"} or post[key]["modifier"] != "multiply" or attribute not in COLOURS:
                raise SystemExit(f"make_sky_table.py: {name} has a modifier this tool does not know: {post[key]}")
            entry[attribute] = program(["v"] + steps(post[key]["argument"]) + ["timesColor"],
                                       f"timesColor(v, {post[key]['argument']})")
        elif key in post:
            entry[attribute] = program(steps(post[key]), post[key])
        elif key in base and attribute != "sky_color":
            # A biome's own value that no formula replaces. The game changes none of these afterwards in
            # the Nether and the End, so the mod sets them as the final value.
            entry[attribute] = program(constant(base[key]), None)
        # A base sky colour under a sky colour formula has no effect: the formula does not read it.
        elif key in base and key not in post:
            raise SystemExit(f"make_sky_table.py: {name} has a base sky colour without a formula")
    return entry


def compile_tables(pack):
    fog, plain, rain_only, pack_own = biome_tables(pack)
    programs, index, sources = [], {}, []

    def program(code, source):
        key = json.dumps(code)
        if key not in index:
            index[key] = len(programs)
            programs.append(code)
            sources.append(source)
        return index[key]

    def table(biomes):
        out = {}
        if id(biomes) in pack_own:
            out = {name: {"cloud_light": entry["cloud_color"]} for name, entry in table(pack_own.pop(id(biomes))).items()}
        for name in sorted(biomes):
            entry = compile_biome(name, biomes[name], program)
            out["minecraft:" + name] = {**entry, **out.get("minecraft:" + name, {})}
        return out

    tables = {"sky": table(fog), "sky_plain_clouds": table(plain), "cloud_rain": table(rain_only)}
    doc = {"attributes": ATTRIBUTES, "programs": programs, "tables": tables}
    return doc, sources


def examples(tables, sources):
    rng = random.Random(7)
    cases = []
    for i, source in enumerate(sources):
        if source is None:
            continue
        colour = any(i == entry.get(a) for t in tables.values() for entry in t.values() for a in COLOURS | {"cloud_light"})
        for time in (0, 6000, 11999, 12350, 12900, 13400, 18000, 22050, 22700, 23300, 23800, rng.randrange(24000)):
            for rain in (0.0, 0.02, 0.2, 0.5, 0.77, 1.0):
                v = [rng.random(), rng.random(), rng.random(), rng.random()] if colour else rng.choice([0.0, 0.04, 0.05, 0.5, 1.0])
                value = expected(source, time, rain, v)
                cases.append([i, time, rain, v, value])
    rng.shuffle(cases)
    cases = cases[:1500]
    return cases


def main():
    doc, sources = compile_tables(sys.argv[1])
    tables = doc["tables"]
    cases = examples(tables, sources)
    target = "src/main/resources/assets/atmosphere-tweaks/atmosphere/sky.json"
    with open(target, "w", encoding="utf-8", newline="\n") as f:
        json.dump(doc, f, separators=(",", ":"))
        f.write("\n")

    with open("src/test/resources/sky_expected.json", "w", encoding="utf-8", newline="\n") as f:
        json.dump(cases, f, separators=(",", ":"))
        f.write("\n")
    counts = {key: len(rows) for key, rows in tables.items()}
    print(f"{len(doc['programs'])} programs, tables: {counts}, {len(cases)} expected values")


if __name__ == "__main__":
    main()
