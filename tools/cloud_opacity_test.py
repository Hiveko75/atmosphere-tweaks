"""Draws a piece of cloud with the resource pack's cloud shaders and with the mod's, and compares the two.

Run from this repository's folder:
  python3 tools/cloud_opacity_test.py <Minecraft 26.4.1 client jar> <folder of the resource pack's repository>

The mod differs from the pack in three things on purpose (Hiveko, 26 December 2026): all clouds are 20 % less opaque; in
the desert, the badlands and the eroded badlands they stay as faint in rain and thunder as in clear weather; and in the
evening they have the morning's fog colour (tested here apart from the rest). Everything else has to be the same: the colours, and the light of the sun and the moon with the way it goes out in rain, in those
three biomes too. The wooded badlands have ordinary clouds, like the plains. The pack's side is
what make_cloud_shaders.py makes without its list of changes. The fragment shaders run as they are; the parts of the
vertex shader that turn the number in the cloud colour into opacity and weather are cut out of it.
Needs moderngl and numpy and an EGL software renderer (llvmpipe).
"""
from test_support import require, uniform_blocks
import importlib.util, itertools, math, re, struct, sys, zipfile

import moderngl
import numpy as np

jar = zipfile.ZipFile(sys.argv[1])
spec = importlib.util.spec_from_file_location("make_cloud_shaders", "tools/make_cloud_shaders.py")
maker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(maker)
sides = {"pack": maker.shaders(sys.argv[2], []), "mod": maker.shaders(sys.argv[2])}
for path, generated in sides["mod"].items():
    with open("src/main/resources/assets/atmosphere-tweaks/shaders/" + path, encoding="utf-8") as f:
        require(f.read() == generated, path + " is not what make_cloud_shaders.py makes")

ctx = moderngl.create_standalone_context(backend="egl", require=430)
W = H = 96
target = ctx.framebuffer([ctx.texture((W, H), 4, dtype="f4")])


def expand(side, text):
    def include(m):
        source = side["include/" + m.group(2)] if m.group(1) == "atmosphere-tweaks" else \
            jar.read(f"assets/{m[1]}/shaders/include/{m[2]}").decode()
        return expand(side, source)
    text = re.sub(r"#include <([^:>]+):([^>]+)>", include, text)
    return text.replace("#version 330", "#version 430").replace("#extension GL_ARB_separate_shader_objects : require", "")


def program(side, name):
    full = side[f"core/{name}.vsh"]
    lit = "AtmosphereWeather = " in full
    number = re.search(r"    float cloudNumber = .*?\n    CloudsLeft = .*?;\n", full, re.S).group(0)
    globals_include = "#include <atmosphere-tweaks:atmosphere_globals.glsl>\n" if "CloudNumber" in number else ""
    vertex = "#version 430\n" + ("#include <atmosphere-tweaks:atmosphere_globals.glsl>\n#include <atmosphere-tweaks:atmosphere_weather.glsl>\n" if lit else globals_include) + """
uniform vec4 CloudColor; uniform vec3 Middle, Right, Up;
layout(location = 0) out float vertexDistance; layout(location = 1) out vec4 vertexColor; layout(location = 2) out vec3 Pos;
layout(location = 3) out vec3 PlayerPos; layout(location = 4) flat out vec3 FaceNormal; layout(location = 5) out float FaceY;
layout(location = 6) flat out float CloudsLeft; %s
void main() {
    vec2 at = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    gl_Position = vec4(at, 0.0, 1.0);
    PlayerPos = Middle + Right * at.x + Up * at.y;
    vertexDistance = length(PlayerPos); Pos = vec3(6.0, 2.0, 6.0); FaceNormal = vec3(0.0, -1.0, 0.0); FaceY = 0.0;
    vertexColor = vec4(CloudColor.rgb * 0.85, 0.81);
    %s
%s}
""" % ("layout(location = 7) flat out vec4 AtmosphereWeather;" if lit else "", "AtmosphereWeather = atmosphereWeather(CloudColor.a);" if lit else "", number)
    return ctx.program(vertex_shader=expand(side, vertex), fragment_shader=expand(side, side[f"core/{name}.fsh"]))


programs = {(s, n): program(sides[s], n) for s in sides for n in ("clouds_soft", "clouds_lit")}


def padded(prog, name, data):
    return data.ljust(max(prog[name].size, 256), b"\0") if name in prog else data


def draw(side, name, number, light, sun, day, fog=(.75, .85, 1, 1), shift=(0, 0, 0), clouds=0):
    """number: what the biome files put into the cloud colour; light: the pack's number that the mod hands over; shift:
    what the mod adds to the fog colour for the clouds of the evening; clouds: the clouds' own number, handed over too."""
    prog = programs[side, name]
    towards = np.array([-math.cos(sun), -math.sin(sun), 0.0])
    if towards[1] < 0.05:
        towards = np.array([0.6, 0.5, 0.2])
    middle = towards / np.linalg.norm(towards) * 130
    right = np.cross(middle, [0, 0, 1.0]); right *= 110 / np.linalg.norm(right)
    up = np.cross(right, middle); up *= 110 / np.linalg.norm(up)
    for key, value in (("CloudColor", (0.95, 0.97, 1.0, number / 255)), ("Middle", tuple(middle)), ("Right", tuple(right)), ("Up", tuple(up))):
        if key in prog:
            prog[key] = value
    data = {
        "Fog": padded(prog, "Fog", struct.pack("4f", *fog) + struct.pack("6f", 100, 600, 400, 800, 900, 700)),
        "AtmosphereSky": padded(prog, "AtmosphereSky", struct.pack("8f", sun, day, light, clouds, *shift, 0)),
    }
    with uniform_blocks(ctx, prog, data, optional=True, first=1):
        target.use()
        target.clear()
        ctx.disable(moderngl.BLEND)
        ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4)
        return np.frombuffer(target.read(components=4, dtype="f4"), "f4").reshape(-1, 4)


def share(n):
    return min(max((n - 4) / 56, 0), 1) if n <= 202.5 else 1


def usual(rain):
    return 64 + 136 * rain


def smooth(a, b, x):
    t = min(max((x - a) / (b - a), 0), 1)
    return t * t * (3 - 2 * t)


def dry(rain):
    return 19 + 45 * min(rain / .3, 1) + 136 * rain * smooth(.15, .5, rain)


def main():
    # In the evening the mod hands over how the clouds' fog colour differs from the fog's (CloudFog.java). A picture with the
    # difference has to be the one the fog colour itself would give; with the game's fog switched off (all zero) it does nothing.
    red, orange = np.array([.42, .17, .17]), np.array([1, .61, .0])
    for name, (sun, day) in itertools.product(("clouds_soft", "clouds_lit"), ((-math.pi + .15, 12500), (-math.pi / 2, 6000))):
        plain = draw("mod", name, 64, 64, sun, day, (*red, 1))
        shifted = draw("mod", name, 64, 64, sun, day, (*red, 1), orange - red)
        wanted = draw("mod", name, 64, 64, sun, day, (*orange, 1))
        require(np.abs(shifted - wanted).max() * 255 < .02 and np.abs(plain - wanted).max() * 255 > 10, (name, day))
        require(np.abs(plain - draw("pack", name, 64, 64, sun, day, (*red, 1)) * (1, 1, 1, .8)).max() * 255 < .02, (name, day))
        off = [draw("mod", name, 64, 64, sun, day, (0, 0, 0, 0), s) for s in ((0, 0, 0), orange - red)]
        require(np.abs(off[0] - off[1]).max() == 0, (name, day))
    print("the evening's fog colour reaches the clouds in both shaders, and not while the game's fog is off")

    checks, worst, faint = 0, 0.0, 1.0
    rains, suns = (0, .1, .3, .5, .75, 1), ((-math.pi / 2, 6000), (-math.pi + .15, 12500), (math.pi / 2, 18000), (-math.pi / 2 + .6, 3000))
    for name, rain, (sun, day) in itertools.product(("clouds_soft", "clouds_lit"), rains, suns):
        for biome, pack_number, mod_number in (("plains, wooded badlands", usual(rain), usual(rain)), ("desert, badlands, eroded badlands", dry(rain), 19),
                                               ("not set by a biome file", 204, 204)):
            pack = draw("pack", name, pack_number, 0, sun, day)
            mod = draw("mod", name, mod_number, pack_number, sun, day)
            without = draw("mod", name, mod_number, 0, sun, day)      # before the first number has been worked out
            wanted = pack[:, 3] * .8 * share(mod_number) / share(pack_number)
            off = max(np.abs(mod[:, :3] - pack[:, :3]).max(), np.abs(mod[:, 3] - wanted).max()) * 255
            require(off < .02, (name, biome, rain, day, off))
            require(pack[:, 3].max() > .01 and (biome.startswith("desert") or np.abs(without - mod).max() < 1e-6), (name, biome, rain))
            worst, checks = max(worst, off), checks + 1
            # Beside Atmospherics the alpha arrives as 255. The number in the mod's block brings the same picture back.
            require(np.abs(draw("mod", name, mod_number, pack_number, sun, day, clouds=mod_number) - mod).max() == 0, (name, biome, rain))
            replaced = draw("mod", name, 255, pack_number, sun, day, clouds=mod_number)
            require(np.abs(replaced - mod).max() * 255 < .02, (name, biome, rain, "alpha set to 255"))
            if biome.startswith("desert"):
                clear = draw("mod", name, 19, 19, sun, day)
                if name == "clouds_soft":
                    require(np.abs(clear[:, 3] - mod[:, 3]).max() < 1e-6, "the same opacity in every weather")
                else:
                    faint = min(faint, float((mod[:, 3] / clear[:, 3]).min()))
    print(f"ALL PASS {checks} pictures: colours as the pack's, opacity 0.8 of the pack's, in the desert and the badlands the same in every weather; largest difference {worst:.4f} of 255")
    print(f"desert and badlands with the light on, right around the sun: rain has at least {faint:.2f} of the opacity in clear weather (the sun's glow, which clouds only have in clear weather, makes them denser there)")


if __name__ == "__main__":
    main()
