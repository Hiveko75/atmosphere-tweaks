#!/usr/bin/env python3
"""The End flash as light behind End Veil's nebulae, drawn on a software GL context and checked.

Requires moderngl + glcontext, numpy, EGL/OpenGL 3.3 and the Minecraft 26.4.1 client jar.
Run at the repo root: python tools/end_flash_test.py /path/to/26.4.1.jar [--picture preview.png]

The shader gets the flash in ModelOffset: its direction, as long as the flash is strong (0 to 1). Checked for
three flashes (behind a nebula, at a nebula's faint edge, at the horizon) on the cube face they lie on:
  - a zero vector gives the very picture without a flash;
  - a flash only adds light, and does not burn out: the strongest channel (blue) may reach the top, but under 1 %
    of the pixels come near white in all three;
  - the light stays in the flash's circle: the most is added near its middle, and 45 degrees away at most
    one level of 255 on single pixels (under a tenth of a level on average);
  - half the strength adds about a quarter of the light, as the game's own flash picture does.
And for the shader's flash function by itself, with the sky in front of the flash given by hand:
  - in open sky the flash shows: purple (most blue, then red, green under half of the blue), more blue than the
    game's flash picture gives (147 levels in its middle) and clearly less green (91);
  - behind a nebula the flash itself is not drawn: in a gap of the nebula nothing at all is added;
  - the nebula in front is lit instead, brighter the thicker it is, and a thin part far more than its own colour;
  - towards a nebula's outline the flash fades out evenly;
  - the light on a nebula has the falloff of the game's flash picture, so it ends where the flash's circle ends.
With --picture, a preview is saved (needs Pillow): per flash a row of no flash, half strength, full strength,
and the game's way (its flash picture added on top) for comparison.
"""
from test_support import require
import argparse
import math
from pathlib import Path
import re
import struct
import zipfile

import moderngl
import numpy as np

NEW = Path("src/main/resources/")
INCLUDE = re.compile(r"^\s*#include\s+<([^:>]+):([^>]+)>\s*$", re.M)
SIZE = 256
FACE = ((0, 0, 1), (-1, 0, 0), (0, 1, 0))   # the +z face, seen from inside: normal, right, up
# The game's angles of a flash (degrees): xAngle -60 to 10, yAngle -180 to 180 (EndFlashState).
# The nebula's outline (cover in the shader) is 0.78 at the first, 0.13 at the second and 0.00 at the third.
FLASHES = (("behind a nebula", -40.0, -20.0), ("at a faint edge", -25.0, 0.0), ("at the horizon", -5.0, -10.0))


def expand(text, game):
    def include(match):
        namespace, name = match.groups()
        path = f"assets/{namespace}/shaders/include/{name}"
        content = game.read(path).decode("utf-8") if namespace == "minecraft" else (NEW / path).read_text(encoding="utf-8")
        return expand(content, game)
    return INCLUDE.sub(include, text)


def mat4(rows):
    return struct.pack("16f", *(rows[row][column] for column in range(4) for row in range(4)))


def direction(x_angle, y_angle):
    """EndVeilRenderer.flashDirection: the middle of the game's flash picture."""
    x, y = math.radians(x_angle), math.radians(y_angle)
    return np.array((-math.cos(x) * math.sin(y), -math.sin(x), math.cos(x) * math.cos(y)))


def rays():
    normal, right, up = (np.array(v, dtype=float) for v in FACE)
    ys, xs = np.mgrid[0:SIZE, 0:SIZE]
    px = (xs + .5) / SIZE * 2 - 1
    py = 1 - (ys + .5) / SIZE * 2
    ray = normal + right * px[..., None] + up * py[..., None]
    return ray / np.linalg.norm(ray, axis=-1, keepdims=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("client_jar")
    parser.add_argument("--picture")
    args = parser.parse_args()
    ctx = moderngl.create_standalone_context(require=330, backend="egl")
    with zipfile.ZipFile(args.client_jar) as game:
        sky_source = expand((NEW / "assets/atmosphere-tweaks/shaders/include/end_veil_sky.glsl").read_text(), game)
        program = ctx.program(
            vertex_shader=expand((NEW / "assets/atmosphere-tweaks/shaders/core/end_veil.vsh").read_text(), game),
            fragment_shader=expand((NEW / "assets/atmosphere-tweaks/shaders/core/end_veil.fsh").read_text(), game))
        flash_picture = None
        if args.picture:
            from PIL import Image
            flash_picture = np.asarray(Image.open(game.open(
                "assets/minecraft/textures/environment/celestial/end_flash.png")).convert("RGB")).astype(float)
    identity = mat4(((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, 0, 0, 1)))
    transforms = ctx.buffer(reserve=160)
    projection = ctx.buffer(identity)
    globals_ = ctx.buffer(reserve=48)
    for slot, uniform in enumerate(("DynamicTransforms", "Projection", "Globals")):
        program[uniform].binding = slot
    transforms.bind_to_uniform_block(0)
    projection.bind_to_uniform_block(1)
    globals_.bind_to_uniform_block(2)
    globals_.write(struct.pack("3if3ff2f2i", 0, 0, 0, 0, 0, 0, 0, 0.125, SIZE, SIZE, 0, 0))
    fbo = ctx.simple_framebuffer((SIZE, SIZE), components=4, dtype="f1")
    fbo.use()
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)
    normal, right, up = FACE
    corners = bytearray()
    for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
        corners.extend(struct.pack("3f", *(100 * (n + r * x + u * y) for n, r, u in zip(normal, right, up))))
    vao = ctx.vertex_array(program, [(ctx.buffer(bytes(corners)), "3f", "Position")],
                           ctx.buffer(struct.pack("6I", 0, 1, 2, 0, 2, 3)))
    rows = (tuple(x * .01 for x in right) + (0,), tuple(x * .01 for x in up) + (0,), (0, 0, 0, 0), (0, 0, 0, 1))

    def draw(flash):
        # mat4 ModelViewMat, mat4 TextureMat, vec4 ColorModulator, vec3 ModelOffset
        transforms.write(mat4(rows) + identity + struct.pack("8f", 1, 1, 1, 1, *flash, 0))
        fbo.clear()
        vao.render()
        return np.frombuffer(fbo.read(components=3, alignment=1), dtype=np.uint8).reshape(SIZE, SIZE, 3)[::-1].astype(float)

    ray = rays()
    plain = draw((0, 0, 0))
    require(plain.max() > 40, "the sky came out blank")
    require(np.array_equal(plain, draw((0.0, 0.0, 0.0))), 'np.array_equal(plain, draw((0.0, 0.0, 0.0)))')
    checks = 0
    preview = []
    for name, x_angle, y_angle in FLASHES:
        towards = direction(x_angle, y_angle)
        angle = np.degrees(np.arccos(np.clip(ray @ towards, -1, 1)))
        require(angle.min() < 2, f"{name}: the flash is not on the face drawn")
        full = draw(tuple(towards))
        half = draw(tuple(0.5 * towards))
        added = full - plain
        require(added.min() >= 0, f"{name}: a flash took light away ({added.min()})")
        require((half - plain).min() >= 0 and (full - half).min() >= 0, f"{name}: more flash, less light")
        white = (full >= 240).all(-1).mean()
        require(white < 0.01, f"{name}: {white:.1%} of the pixels are near white")
        brightest = np.unravel_index(added.sum(-1).argmax(), added.shape[:2])
        require(angle[brightest] < 30, f"{name}: the most light is {angle[brightest]:.0f} degrees from the flash")
        near = added[angle < 10].mean()
        far = added[angle > 45]
        require(near > 30, f"{name}: only {near:.1f} levels near the flash")
        if far.size:
            require(far.max() <= 1 and far.mean() < 0.1, f"{name}: up to {far.max()} levels 45 degrees away")
        # Half the strength is a quarter of the light, where the holding back near white plays no part.
        low = (added.max(-1) > 4) & (added.max(-1) < 24)
        share = (half - plain)[low].sum() / added[low].sum()
        require(0.2 < share < 0.32, f"{name}: half strength gives {share:.2f} of the light")
        checks += 7
        print(f"{name}: up to {added.max():.0f} levels added, {near:.0f} on average within 10 degrees, "
              f"{white:.2%} near white, half strength {share:.2f} of the light")
        if args.picture:
            # The game's picture: a square reaching 60 to each side at a distance of 100, added times strength squared.
            a = np.cross((0, 1, 0), towards)
            a /= np.linalg.norm(a)
            b = np.cross(towards, a)
            c = ray @ towards
            s = np.where(c > 1e-6, (ray @ a) / np.maximum(c, 1e-6) / 0.6, 9)
            t = np.where(c > 1e-6, (ray @ b) / np.maximum(c, 1e-6) / 0.6, 9)
            inside = (abs(s) < 1) & (abs(t) < 1)
            ix = np.clip(((s + 1) / 2 * 64).astype(int), 0, 63)
            iy = np.clip(((1 - (t + 1) / 2) * 64).astype(int), 0, 63)
            game_way = np.clip(plain + flash_picture[iy, ix] * inside[..., None], 0, 255)
            preview.append(np.concatenate((plain, half, full, game_way), 1))
    if args.picture:
        from PIL import Image
        Image.fromarray(np.concatenate(preview, 0).astype(np.uint8)).save(args.picture)
        print("preview saved:", args.picture)
    checks += flash_function(ctx, sky_source)
    print(f"{ctx.info['GL_RENDERER']}: {checks + 2} of {checks + 2} checks passed")


def flash_function(ctx, sky_source):
    """The shader's evFlash by itself: one pixel, the sky in front of the flash given by hand."""
    program = ctx.program(
        vertex_shader="#version 330\nin vec2 p; void main() { gl_Position = vec4(p, 0.0, 1.0); }",
        fragment_shader="#version 330\n" + sky_source + """
uniform vec3 Ray; uniform vec3 Veil; uniform vec3 Flash; uniform float Cloud; uniform float Cover; out vec4 color;
void main() { color = vec4(evFlash(Ray, Veil, Cloud, Cover, Flash), 1.0); }""")
    vao = ctx.vertex_array(program, [(ctx.buffer(struct.pack("8f", -1, -1, 1, -1, -1, 1, 1, 1)), "2f", "p")])
    target = ctx.simple_framebuffer((1, 1), components=4, dtype="f4")
    towards = (0.0, 0.6, 0.8)
    empty = np.array((12.0, 6.0, 26.0))
    nebula = np.array((75.0, 44.0, 104.0))   # a nebula's colour for an amount of 1, about the middle of its two tints

    def light(cloud, cover, strength=1.0, ray=towards, veil=None):
        target.use()
        program["Ray"].value = ray
        program["Veil"].value = tuple(empty + cloud * nebula if veil is None else veil)
        program["Flash"].value = tuple(strength * v for v in towards)
        program["Cloud"].value = cloud
        program["Cover"].value = cover
        target.clear()
        vao.render(moderngl.TRIANGLE_STRIP)
        return np.frombuffer(target.read(components=3, dtype="f4"), dtype=np.float32).astype(float)

    require(not light(0.3, 1.0, strength=0.0).any(), "no flash, but light")
    shown = light(0.0, 0.0)
    require(shown[2] > shown[0] > shown[1] and shown[1] < 0.5 * shown[2], f"the flash in open sky is {shown}")
    require(shown[2] > 147 and shown[1] < 91 - 20, f"the flash in open sky is {shown}; the game's picture gives 123, 91, 147")
    # Behind a nebula, in a gap of it: no nebula to light and no flash to see.
    for cover in (0.30, 0.5, 1.0):
        if not (not light(0.0, cover).any()):
            raise AssertionError(f"a flash shows through a gap, outline {cover}: {light(0.0, cover)}")
    # The nebula itself, from thin to thick: ever brighter (its own light and the flash's together), and a thin
    # part gets far more light than it gives itself.
    amounts = (0.02, 0.05, 0.12, 0.25, 0.5, 1.0)
    lit = [(empty + cloud * nebula + light(cloud, 1.0)).sum() for cloud in amounts]
    require(all(b > a for a, b in zip(lit, lit[1:])), f"a lit nebula by its amount: {lit}")
    if not (light(0.12, 1.0).sum() > 5 * 0.12 * nebula.sum()):
        raise AssertionError(f"a thin nebula gets {light(0.12, 1.0).sum():.0f} levels")
    check_falloff(light)
    print(f"the flash function: open sky adds {np.round(shown)}; a thin nebula {light(0.12, 1.0).round()}, "
          f"a thick one {light(1.0, 1.0).round()}; nothing through a gap")
    return 9


def check_falloff(light):
    # From open sky to the nebula's outline: the flash fades out without a step, at full strength and at a tenth
    # of it (where no holding back plays a part and the largest drop over a hundredth of outline is measured).
    for strength in (1.0, 0.316):
        fade = [light(0.0, cover, strength=strength).sum() for cover in np.linspace(0.0, 0.30, 31)]
        require(all(b <= a for a, b in zip(fade, fade[1:])) and fade[0] > 0 and fade[-1] == 0, f"the fade towards a nebula: {fade}")
    require(max(a - b for a, b in zip(fade, fade[1:])) < 0.08 * fade[0], "the flash ends in a step at a nebula's outline")
    # Away from the flash's middle (at 36.87 degrees up) the light on the nebula falls off as the game's flash
    # picture does: a fifth is left 18 degrees out (where no holding back plays a part, at a tenth of the
    # strength), and nothing 45 degrees out.
    away = [light(0.25, 1.0, strength=0.316, ray=(0.0, math.sin(a), math.cos(a))).sum() for a in np.radians((36.87, 46, 54.87, 66, 81.87))]
    require(all(b < a for a, b in zip(away, away[1:])), f"light on a nebula by its distance: {away}")
    require(0.15 < away[2] / away[0] < 0.30 and away[-1] < 0.001 * away[0], f"light on a nebula by its distance: {away}")


if __name__ == "__main__":
    main()
