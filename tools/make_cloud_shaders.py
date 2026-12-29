"""Copies the Atmosphere resource pack's cloud shaders for each Minecraft version into the mod.

Run from this repository's folder: python3 tools/make_cloud_shaders.py <path to the pack's repository>

The pack replaces the game's cloud shaders; the mod draws the clouds with pipelines of its own, so the files go
under the mod's own name: core/clouds_soft (Soft clouds) and core/clouds_lit (with the sun's and the moon's light).
Two things change on the way: the includes point to the mod's copies, and the sun angle and the day time, which
the pack takes from Polytone's block of values, come from the mod's block AtmosphereSky with the same two names.
Three more are asked for by Hiveko (26 December 2026) and differ from the pack, see CHANGES: all clouds are 20 % less
opaque; in the desert, the badlands and the eroded badlands they stay as faint in rain and thunder as in clear
weather (make_sky_table.py sets that; the light needs the rain from somewhere else then); and in the evening the clouds
have the fog colour of the morning with the sun at the same height (CloudFog.java works out the difference).
One more keeps the pack's look beside Atmospherics, which sets the cloud colour's alpha to 255 while its own clouds
are off: the clouds with light then take their number from the mod's block.
26.4's files are in src/main. 26.3 draws clouds in three more passes with Improved Transparency; its two fragment shaders
are in platform/mc26.3 and take the place of 26.4's in that version's jar. For 26.2 and older make_old_shaders.py calls this
one and writes the files.
The cloud shaders are based on Fluffy Fancy Clouds by Water_puddle (MIT, see LICENSE-Fluffy-Fancy-Clouds.txt).
"""
import os, re, shutil, sys
from tool_inputs import pack_plan

# resource pack format: the pack's overlays with the two sets, and where the files go
VERSIONS = {104: ("_26_4", "src/main"), 97: ("", "platform/mc26.3"), 88: ("_26_2_down", None)}
OWN = {"atmosphere_globals.glsl", "atmosphere_weather.glsl", "atmosphere_cloud_light.glsl", "fluffy_soft_edges.glsl"}
GLOBALS = """// The values the light on the clouds needs from the mod, filled in before the clouds are drawn.
layout(std140) uniform AtmosphereSky {
    float PolySunAngle;   // the game's sun angle in radians, minus a quarter turn
    float PolyDayTime;    // the Overworld clock in ticks (not wrapped at the end of a day)
    float RainNumber;     // the resource pack's number for clouds and rain (see clouds_lit.vsh); 0: take the clouds' own
    float CloudNumber;    // the clouds' own number, for when another mod has changed the cloud colour's alpha; 0: none
    vec3 CloudFogShift;   // what the clouds' fog colour has more than FogColor in the evening; 0 in the morning
};
"""
# The same numbers as 26.4's file, written differently in the file for 26.2 and older.
OLD_SPELLING = [("clamp(mix(color, FogColor, 0.5), 0, 0.9)", "clamp(mix(color, FogColor, 0.5), 0.0, 0.9)"),
                ("vec3(0.85,0.9,1.3)", "vec3(0.85, 0.9, 1.3)")]
# What is different from the pack on purpose: file (a core file of one set by its name in the mod), text of the pack, text
# of the mod.
CHANGES = [
    ("clouds.fsh", "#include <minecraft:fog.glsl>\n", "#include <minecraft:fog.glsl>\n#include <atmosphere-tweaks:atmosphere_globals.glsl>\n"),
    ("clouds.fsh", "    color = clamp(mix(color, FogColor, 0.5), 0.0, 0.9);\n",
     "    // In the evening the clouds have the morning's fog colour (Hiveko, 26 December 2026). FogColor.a is 0 while the\n"
     "    // game's fog is switched off (F3 + F).\n"
     "    vec4 cloudFog = vec4(FogColor.rgb + CloudFogShift * FogColor.a, FogColor.a);\n"
     "    color = clamp(mix(color, cloudFog, 0.5), 0.0, 0.9);\n"),
    ("clouds.fsh", "mix(vec3(1.3), FogColor.rgb, 0.25)", "mix(vec3(1.3), cloudFog.rgb, 0.25)"),
    ("clouds.fsh", "mix(vec3(0.85, 0.9, 1.3), FogColor.rgb, 0.25)", "mix(vec3(0.85, 0.9, 1.3), cloudFog.rgb, 0.25)"),
    ("clouds.fsh", "void main() {\n", "// All clouds are 20 % less opaque than the resource pack's (Hiveko, 26 December 2026).\n"
     "const float CLOUD_OPACITY = 0.8;\n\nvoid main() {\n"),
    ("clouds.fsh", "    color.a *= CloudsLeft; // clear weather in the desert and the badlands: faint clouds\n",
     "    color.a *= CloudsLeft * CLOUD_OPACITY; // CloudsLeft: faint clouds in the desert and the badlands\n"),
    ("clouds.vsh", "    //   19         clear weather in the desert and the badlands: a quarter of the clouds' opacity is left (17 to 19\n"
     "    //              arrive, 23 to 27 %)\n",
     "    //   19         the desert and the badlands in any weather: a quarter of the clouds' opacity is left (17 to 19\n"
     "    //              arrive, 23 to 27 %)\n"),
    ("atmosphere_weather.glsl", "    float code = alpha * 255.0;\n",
     "    // In the desert and the badlands the clouds' own number stays at 19 in rain, so the mod hands over the pack's.\n"
     "    float code = RainNumber > 0.0 ? RainNumber : alpha * 255.0;\n"),
    ("clouds_soft.vsh", "#include <minecraft:fog.glsl>\n",
     "#include <minecraft:fog.glsl>\n#include <atmosphere-tweaks:atmosphere_globals.glsl>\n"),
    ("clouds.vsh", "    float cloudNumber = CloudColor.a * 255.0;\n",
     "    float cloudNumber = CloudColor.a * 255.0;\n"
     "    // Atmospherics sets the alpha to 255 while its own clouds are off. The mod hands the number over as well.\n"
     "    if (cloudNumber > 202.5 && CloudNumber > 0.0) cloudNumber = CloudNumber;\n"),
]


def pick(files, overlays, form, names):
    out = {}
    for directory, first, last, _ in overlays:     # later overlays win
        if directory in names and first <= form <= last:
            for path, data in files.items():
                if path.startswith(directory + "/assets/minecraft/shaders/"):
                    text = data.decode() if isinstance(data, bytes) else data
                    # 26.2 and older: another name for the files and for including one.
                    name = path.split("/shaders/", 1)[1].replace("rendertype_clouds", "clouds")
                    text = text.replace("#moj_import <", "#include <")
                    for before, after in OLD_SPELLING:
                        text = text.replace(before, after)
                    out[name] = text if text.endswith("\n") else text + "\n"
    return out


def rewrite(file, text, changes, done, own=None):
    def include(m):
        name = m.group(1)
        return f"#include <atmosphere-tweaks:{name}>" if name in OWN else m.group(0)
    text = re.sub(r"#include <minecraft:([^>]+)>", include, text)
    if "PolyGlobals" in text.replace("fills PolyGlobals", ""):
        raise SystemExit("make_cloud_shaders.py: a shader still names Polytone's block of values")
    for i, (name, old, new) in enumerate(changes):
        if name in (file, own):
            if text.count(old) != 1:
                raise SystemExit(f"make_cloud_shaders.py: {file} does not have the text of change {i + 1} once")
            text = text.replace(old, new)
            done.add(i)
    return text


def shaders(pack, changes=None, form=104):
    """The mod's cloud shaders of a version as {"core/clouds_lit.fsh": text, ...}; without changes they draw what the pack draws."""
    if changes is None:
        changes = CHANGES
    _, files, overlays = pack_plan(pack)

    own = VERSIONS[form][0]
    sets = {"clouds_soft": pick(files, overlays, form, {"soft_clouds", "soft_clouds" + own}), "clouds_lit": pick(files, overlays, form, {"cloud_light", "cloud_light" + own})}
    includes = {"atmosphere_globals.glsl": GLOBALS}
    out, done = {}, set()

    for name, tree in sets.items():
        for path, text in tree.items():
            folder, file = path.split("/")
            if folder == "core":
                if file not in ("clouds.vsh", "clouds.fsh"):
                    raise ValueError(f"Unexpected cloud shader {path}")
                own_name = name + file[-4:]
                out["core/" + own_name] = rewrite(file, text, changes, done, own_name)
            else:
                if folder != "include" or file not in OWN:
                    raise ValueError(f"Unexpected cloud include {path}")
                new = rewrite(file, text, changes, done)
                if includes.setdefault(file, new) != new:
                    raise SystemExit(f"make_cloud_shaders.py: {file} differs between the two sets")
    if len(done) != len(changes):
        raise SystemExit("make_cloud_shaders.py: a change found no file")
    out.update(("include/" + file, text) for file, text in includes.items())
    return out


def check_overrides(folder, files, shared):
    for path in sorted(shared.keys() - files.keys()):
        old = os.path.join(folder, "resources/assets/atmosphere-tweaks/shaders", path)
        if os.path.isfile(old):
            raise SystemExit(f"Obsolete generated cloud override shadows the shared shader: {old}")


def main():
    pack = sys.argv[1]
    shared = shaders(pack)
    planned = {}
    for form, (_, folder) in VERSIONS.items():
        if folder is None:
            continue
        files = {path: text for path, text in shaders(pack, form=form).items() if form == 104 or shared[path] != text}
        check_overrides(folder, files, shared)
        planned[folder] = files
    for folder, files in planned.items():
        for path, text in files.items():
            to = os.path.join(folder, "resources/assets/atmosphere-tweaks/shaders", path)
            os.makedirs(os.path.dirname(to), exist_ok=True)
            with open(to, "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
        print(folder, sorted(files))
    shutil.copyfile(os.path.join(pack, "LICENSE-Fluffy-Fancy-Clouds.txt"), "src/main/resources/LICENSE-Fluffy-Fancy-Clouds.txt")
    print(len(CHANGES), "changes")


if __name__ == "__main__":
    main()
