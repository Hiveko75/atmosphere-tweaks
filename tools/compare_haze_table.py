#!/usr/bin/env python3
"""Reads the haze emitters of the Atmosphere resource pack again and compares them with the mod's table of hazes.

Run from this repository's folder: python3 tools/compare_haze_table.py <path to the pack's repository>

The pack starts its haze with particle emitters on air and End stone (Polytone block modifiers); the mod has the
same numbers in the table Haze.Kind in Haze.java. This tool takes the files a Minecraft 26.4.1 game gets (the
pack's own build plan, pack format 104), reads from every emitter its chance, the three numbers of its rate (start,
per block of distance squared, cap), the share it keeps, its size, colour, number and biomes and where the puff
starts above its block, and compares each with the table in the Java source. It also compares the limits and
lifetime of the four haze particles. It only reads; nothing is written.
"""
from test_support import require
import json, os, re, sys
from pathlib import Path
from tool_inputs import pack_plan

FORMAT = 104
NUMBER = r"([0-9.eE+-]+)"


def plan(pack):
    _, files, overlays = pack_plan(pack)
    live = {directory for directory, first, last, _ in overlays if first <= FORMAT <= last}
    return {path: data for path, data in files.items() if path.split("/")[0] in live}


def emitters(files):
    found = []
    for path, data in sorted(files.items()):
        if "/polytone/block_modifiers/" not in path or "haze" not in path:
            continue
        for emitter in json.loads(data)["particle_emitters"]:
            found.append((path, emitter))
    return found


def read(emitter):
    count = emitter["count"]
    chance = float(emitter["chance"])
    head = re.match(fr"r\.rand\(\) \* {NUMBER} < \(", count)
    require(head and float(head.group(1)) == chance, count[:60])
    rate = re.search(fr"\? (?:{NUMBER} \* )?min\({NUMBER}, {NUMBER} \+ {NUMBER} \* \(\(o\.x\(\) - p\.x\(\)\)", count)
    require(rate, count)
    require("* min(2.5, 1 + 2 * max(0, p.speed() - 0.08))" in count, count)
    # The share kept is written in front of the rate (the End) or behind the whole condition (the Nether).
    behind = re.search(fr": 0\) \* {NUMBER} \? 1 : 0$", count)
    require(not (rate.group(1) and behind), count)
    keep = float(rate.group(1)) if rate.group(1) else float(behind.group(1)) if behind else 1.0
    # The Nether: none from height 160, half from 126.
    roof = "o.y() < 160 ?" in count and "* (o.y() < 126 ? 1 : 0.5)" in count
    require(roof or "o.y()" not in count, count)
    lift = re.match(NUMBER, emitter["y"])
    return {
        "chance": chance, "cap": float(rate.group(2)), "start": float(rate.group(3)), "perBlock": float(rate.group(4)),
        "keep": keep, "roof": roof, "lift": float(lift.group(1)),
        "size": float(emitter["size"]) if "size" in emitter else None,
        "colour": tuple(float(emitter[c]) for c in ("red", "green", "blue")) if "red" in emitter else None,
        "number": int(float(emitter["custom"])) if "custom" in emitter else None,
        "biomes": emitter.get("biomes", []), "particle": emitter["particle"], "rise": float(emitter["dy"]),
        "drift": (emitter["dx"], emitter["dz"]),
    }


def java_table():
    text = Path("src/main/java/io/github/hiveko/atmospheretweaks/Haze.java").read_text(encoding="utf-8")
    rows = {}
    for match in re.finditer(r"^\s+([A-Z_]+)\((\d+), Where\.(\w+), ([^)]*)\)[,;]", text, re.M):
        name, number, where, rest = match.groups()
        values = [float(v.strip().rstrip("f")) for v in rest.split(",")]
        rows[name] = {"number": int(number), "where": where, "chance": values[0], "start": values[1], "perBlock": values[2],
                      "cap": values[3], "keep": values[4], "size": values[5], "colour": tuple(values[6:9])}
    store = Path("src/main/java/io/github/hiveko/atmospheretweaks/SpawnStore.java").read_text(encoding="utf-8")
    limits = {name: int(value) for name, value in re.findall(r"\b(\w+_LIMIT) = (\d+)[,;]", store)}
    # A puff's speed: the emitter's and the particle's, added. The mod writes the sums down.
    limits["RISE"] = {"MIST": 0.0, "OTHER": float(re.search(r"kind\.where == Where\.MIST \? 0 : ([0-9.]+), drift\(\)", text).group(1))}
    limits["DRIFT"] = re.search(r"return (\(random\.nextDouble\(\).*?);", text).group(1)
    limits["LIFE"] = int(re.search(r"static final float LIFE = (\d+);", text).group(1))
    # The roof rule as the mod has it, for the hazes of the Nether only.
    require("if (where == Where.NETHER) rate *= y >= 160 ? 0 : y >= 126 ? 0.5 : 1;" in text, '"if (where == Where.NETHER) rate *= y >= 160 ? 0 : y >= 126 ? 0.5 : 1;" in text')
    return rows, limits, text


def java_lifts(text):
    match = re.search(fr"double\s+lift\(\)\s*\{{\s*return\s+where == Where.END \? {NUMBER} : where == Where.MIST \? {NUMBER} : {NUMBER};", text)
    if not match:
        raise ValueError("Cannot identify the lift calculation in Haze.Kind")
    end, mist, other = map(float, match.groups())
    return {"END": end, "MIST": mist, "HAZE": other, "NETHER": other}


def initializer(files, kind):
    suffix = f"/custom_particles/{kind}.json"
    for path, data in files.items():
        if path.endswith(suffix):
            return json.loads(data)["initializer"]
    raise ValueError(f"Missing particle definition {suffix}")


def compare_row(name, row, e, lifts, problems):
    compared = 0
    for key in ("chance", "start", "perBlock", "cap", "keep"):
        compared += 1
        if abs(row[key] - e[key]) > 1e-12:
            problems.append(f"{name} {key}: pack {e[key]}, mod {row[key]}")
    compared += 1
    if e["roof"] != (row["where"] == "NETHER"):
        problems.append(f"{name}: the Nether's roof rule is {'in' if e['roof'] else 'not in'} the pack's emitter")
    compared += 1
    if lifts[row["where"]] != e["lift"]:
        problems.append(f"{name} starts {e['lift']} above its block in the pack, {lifts[row['where']]} in the mod")
    if e["size"] is not None:
        compared += 1
        if abs(row["size"] - e["size"]) > 1e-4:
            problems.append(f"{name} size: pack {e['size']}, mod {row['size']}")
    if e["colour"] is not None:
        compared += 1
        if any(abs(a - b) > 1e-6 for a, b in zip(row["colour"], e["colour"])):
            problems.append(f"{name} colour: pack {e['colour']}, mod {row['colour']}")
    if e["number"] is not None:
        compared += 1
        if row["number"] != e["number"]:
            problems.append(f"{name} number: pack {e['number']}, mod {row['number']}")
    return compared


def compare_particle(name, row, e, files, limits, problems):
    compared = 0
    kind = e["particle"].split(":")[1]
    particle = initializer(files, kind)
    rise = e["rise"] + float(particle["dy"])
    mod_rise = limits["RISE"]["MIST" if row["where"] == "MIST" else "OTHER"]
    compared += 2
    if abs(rise - mod_rise) > 1e-9:
        problems.append(f"{name} rise: pack {rise}, mod {mod_rise}")
    if (e["drift"], particle["dx"], particle["dz"], limits["DRIFT"]) != (("r.rand(0, 0.000133)",) * 2, "(r.rand() / 75 + 0.00033) * 0.1",
            "(r.rand() / 75 + 0.00033) * 0.1", "(random.nextDouble() / 75 + 0.00033) * 0.1 + between(0, 0.000133)"):
        problems.append(f"{name} drift: pack {e['drift']} and {particle['dx']}, mod {limits['DRIFT']}")
    want = {"nether_haze": "NETHER", "end_haze": "END", "overworld_haze": "HAZE", "overworld_mist": "MIST"}[kind]
    compared += 1
    if row["where"] != want:
        problems.append(f"{name}: the pack's particle is {kind}, the mod's kind is {row['where']}")
    return compared


def main():
    files = plan(sys.argv[1])
    rows, limits, text = java_table()
    lifts = java_lifts(text)
    seen, problems, compared = set(), [], 0
    for path, emitter in emitters(files):
        e = read(emitter)
        names = [b.split(":")[1].upper() for b in e["biomes"]]
        # The End's emitter covers all End biomes and is one row; the others are one row per biome.
        targets = ["THE_END"] if "THE_END" in names else names
        for name in targets:
            row = rows.get(name)
            if row is None:
                problems.append(f"{path}: no row {name} in Haze.Kind")
                continue
            seen.add(name)
            compared += compare_row(name, row, e, lifts, problems)
            compared += compare_particle(name, row, e, files, limits, problems)
    for name in rows:
        if name not in seen:
            problems.append(f"{name} is in Haze.Kind but no emitter of the pack names it")
    particles = {"nether_haze": "DEEP_LIMIT", "end_haze": "DEEP_LIMIT", "overworld_haze": "HAZE_LIMIT", "overworld_mist": "MIST_LIMIT"}
    for path, data in sorted(files.items()):
        name = os.path.basename(path)[:-5]
        if "/polytone/custom_particles/" in path and name in particles:
            particle = json.loads(data)
            compared += 2
            if int(particle["limit"]) != limits[particles[name]]:
                problems.append(f"{name} limit: pack {particle['limit']}, mod {limits[particles[name]]}")
            if int(particle["initializer"]["lifetime"]) != limits["LIFE"]:
                problems.append(f"{name} lifetime: pack {particle['initializer']['lifetime']}, mod {limits['LIFE']}")
    for problem in problems:
        print("DIFFERENT:", problem)
    print(f"{len(seen)} hazes of {len(rows)}, {compared} values compared, {len(problems)} different")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
