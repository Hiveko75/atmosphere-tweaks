#!/usr/bin/env python3
"""Draws the red dusk and dawn, the haze ring over the sky's own band, with the mod's shaders and checks the picture.

Run from the repository's folder:
  PYOPENGL_PLATFORM=egl python3 tools/haze_ring_test.py <Minecraft 26.4.1 client jar> [picture.png]
Needs moderngl and numpy and an EGL software renderer (llvmpipe). The mesh is built here as HazeRing.corners does, the
values as HazeRing.draw and SkyBand.offset hand them over. The picture goes once round the horizon. Checked against a
calculation of its own (Hiveko's choice of 26 December 2026): the ring's top stands at 65 degrees towards the sun and at
10 opposite it, both fade evenly from the horizon up, the orange turns into the red over the whole half circle, sunrise is the sunset turned round, and a
ring without a direction is the same on all sides.
"""
import json, re, struct, sys, zipfile
from pathlib import Path

import moderngl
import numpy as np

W, H = 360, 240                      # one column a direction, for the picture round the horizon
LOW, HIGH = -20.0, 80.0              # degrees above the horizon
ROWS = 12
jar, mod = zipfile.ZipFile(sys.argv[1]), Path('src/main/resources')
INCLUDE = re.compile(r'#include <([^:>]+):([^>]+)>')
settings = json.loads((mod / 'assets/atmosphere-tweaks/atmosphere/haze.json').read_text())
RED, ORANGE = (np.array([int(settings[k]['color'][i:i + 2], 16) for i in (1, 3, 5)]) / 255 for k in ('violet', 'twilight'))
TOP, AWAY = settings['violet']['top'], settings['violet']['top_away']
desert = settings['biomes']['minecraft:desert']


def read(path):
    return (mod / path).read_text() if (mod / path).is_file() else jar.read(path).decode()


def expand(text):
    return INCLUDE.sub(lambda m: expand(read(f'assets/{m[1]}/shaders/include/{m[2]}')), text)


def program(vertex, fragment):
    return ctx.program(vertex_shader=expand(read(vertex + '.vsh')), fragment_shader=expand(read(fragment + '.fsh')))


def ease(u):
    u = np.clip(u, 0, 1)
    return u * u * (3 - 2 * u)


def rows(u):
    """The opacity across a band: the curve at the mesh's edges, straight in between."""
    edges = np.linspace(0, 1, ROWS + 1)
    return np.interp(u, edges, ease(edges))


def share(along, power):
    return np.maximum(0.5 + 0.5 * along, 0) ** power


def band(up, one_side, segments=48):
    out = []
    for row in range(ROWS):
        u = (row / ROWS, (row + 1) / ROWS)
        for i in range(segments):
            a, b = ((i if up else i + 1) * 2 * np.pi / segments, (i + 1 if up else i) * 2 * np.pi / segments)
            corner = [(np.cos(p), (1 if up else -1) * u[r], np.sin(p), 1, 1, 1, ease(u[r]) * (share(np.cos(p), 1.25) if one_side else 1))
                      for p, r in ((a, 0), (b, 0), (b, 1), (a, 1))]
            out += [corner[k] for k in (1, 2, 0, 2, 3, 0)]
    return ctx.buffer(np.array(out, 'f4').tobytes())


ctx = moderngl.create_standalone_context(require=330, backend='egl')
core = 'assets/atmosphere-tweaks/shaders/core/'
ring, sky = program(core + 'haze_ring', 'assets/minecraft/shaders/core/position_color'), program(core + 'sky_band', core + 'sky_band')
buffers = {name: ctx.buffer(reserve=size) for name, size in (('DynamicTransforms', 160), ('Projection', 64), ('Fog', 48))}
for slot, (block_name, buffer) in enumerate(buffers.items()):
    buffer.bind_to_uniform_block(slot)
    for pipeline in (ring, sky):
        if block_name in pipeline:
            pipeline[block_name].binding = slot
meshes = {(up, side): band(up, side) for up in (True, False) for side in (True, False)}
disc = ctx.buffer(np.array([(0, 16, 0)] + [(512 * np.cos(np.radians(a)), 16, 512 * np.sin(np.radians(a))) for a in range(-180, 181, 45)], 'f4').tobytes())
size = 1100
target = ctx.framebuffer([ctx.texture((size, size), 4, dtype='f4')])
target.use()
ctx.disable(moderngl.DEPTH_TEST | moderngl.CULL_FACE)
ctx.blend_func = moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA
f = 1 / np.tan(np.radians(65))
projection = np.array([[f, 0, 0, 0], [0, f, 0, 0], [0, 0, -1.00005, -0.1], [0, 0, -1, 0]], 'f4')
buffers['Projection'].write(projection.T.tobytes())
SKY, FOG = np.array([0.68, 0.81, 0.92]), np.array([0.447, 0.239, 0.251])   # the desert's dusk sky and red fog


def transforms(matrix, colour, offset, by_angle=0.0):
    texture = np.eye(4, dtype='f4')
    texture[0, 3] = by_angle
    buffers['DynamicTransforms'].write(np.asarray(matrix, 'f4').T.tobytes() + texture.T.tobytes() + struct.pack('8f', *colour, *offset, 0))


def drawn(sun, away=AWAY, orange=0.85):
    """sun: 1 for the east, -1 for the west, 0 for a sky without a direction. Returns the picture round the horizon."""
    buffers['Fog'].write(struct.pack('4f6f8x', *FOG, 1, 0, 1000, 0, 192, 192, 1000))
    views = {}
    for turn in range(0, 360, 90):
        a = np.radians(turn)     # looks towards (sin a, 0, -cos a)
        view = np.eye(4)
        view[0, :3], view[2, :3] = (np.cos(a), 0, np.sin(a)), (-np.sin(a), 0, np.cos(a))
        target.clear(*FOG, 1)
        ctx.disable(moderngl.BLEND)
        transforms(view, (*SKY, 1), (1, sun, 0))
        ctx.vertex_array(sky, [(disc, '3f', 'Position')]).render(moderngl.TRIANGLE_FAN)
        ctx.enable(moderngl.BLEND)
        base = view @ np.diag([50, 50, 50, 1.0])
        if sun < 0:
            base = base @ np.diag([-1, 1, -1, 1.0])
        middle = np.tan(np.radians(desert['middle']))
        below, above = (desert['bottom'], desert['bottom'], middle), (TOP, away, middle)
        for side, colour in ((False, (*RED, desert['strength'])), (True, (*ORANGE, orange * desert['strength']))):
            if side and not orange:
                continue
            for up, heights in ((True, below), (False, above)):
                transforms(base, colour, heights, 0.0 if up else 1.0)
                ctx.vertex_array(ring, [(meshes[up, side], '3f 4f', 'Position', 'Color')]).render(moderngl.TRIANGLES)
        views[turn] = np.frombuffer(target.read(components=4, dtype='f4'), 'f4').reshape(size, size, 4)[..., :3]
    out = np.zeros((H, W, 3))
    for x in range(W):
        turn = int(((x + 45) // 90) * 90) % 360
        off = np.radians((x - turn + 180) % 360 - 180)
        for y in range(H):
            up = np.tan(np.radians(HIGH - (y + 0.5) / H * (HIGH - LOW)))
            px, py = np.tan(off) * f, up / np.cos(off) * f
            if abs(py) < 0.998:
                out[y, x] = views[turn][int((py + 1) / 2 * size), int((px + 1) / 2 * size)]
            else:
                out[y, x] = np.nan
    return out


def wanted(sun, away=AWAY, orange=0.85):
    direction = np.radians(np.arange(W))[None, :]
    up = np.radians(HIGH - (np.arange(H)[:, None] + 0.5) / H * (HIGH - LOW))
    along = np.sin(direction) * sun
    high = share(along, 1.5) if sun else 1.0
    rise = high
    full, top = (0.0 if sun else 0.208), 0.18 + (0.469 - 0.18) * rise
    shade = 1 - ease((np.sin(up) - full) / (top - full))
    out = np.where((up > 0)[..., None], SKY + (FOG - SKY) * (shade * np.ones((H, W)))[..., None], FOG)
    def tan(degrees):
        return np.tan(np.radians(degrees))

    edge = away + (TOP - away) * high if sun else TOP
    middle, bottom = tan(desert['middle']), tan(desert['bottom'])
    a = np.where(np.tan(up) < middle, rows((np.tan(up) - bottom) / (middle - bottom)), rows((edge - np.degrees(up)) / (edge - desert['middle'])))
    out = out + (RED - out) * (a * desert['strength'])[..., None]
    return out + (ORANGE - out) * (a * desert['strength'] * orange * share(along if sun else 0 * along, 1.25))[..., None]


def main():
    failed = False


    def check(good, text):
        nonlocal failed
        failed |= not good
        print('ok  ' if good else 'FAIL', text)


    dusk, dawn = drawn(-1), drawn(1)
    for name, picture, sun in (('sunset', dusk, -1), ('sunrise', dawn, 1)):
        off = np.abs(picture - wanted(sun))
        # The steepest edge changes by 36 of 255 a degree, and a pixel of the pictures is a tenth of a degree or two.
        check(np.nanmax(off) < 0.02 and np.nanmean(off) < 0.002,
              f'{name}: against the calculation at most {np.nanmax(off) * 255:.1f} of 255 off, {np.nanmean(off) * 255:.2f} on average')
    check(np.nanmax(np.abs(np.roll(dusk, 180, 1) - dawn)) < 0.03, 'sunrise is the sunset turned round')
    steps = np.abs(np.diff(np.concatenate([dusk, dusk[:, :1]], 1), axis=1))
    check(np.nanmax(steps) < 0.05, f'no seam: from one degree to the next at most {np.nanmax(steps) * 255:.1f} of 255')
    tops = {}
    for name, x in (('west', 270), ('northwest', 315), ('north', 0), ('northeast', 45), ('east', 90), ('south', 180)):
        column = dusk[:, x]
        row = int(np.argmax(np.abs(column - SKY).max(-1) > 0.02))
        tops[name] = HIGH - row / H * (HIGH - LOW)
    print('    height where the colour begins (just below the top edge):', {k: round(float(v)) for k, v in tops.items()})
    check(tops['west'] > tops['northwest'] > tops['north'] > tops['northeast'] > tops['east'] and abs(tops['north'] - tops['south']) < 1.5,
          'the height sinks evenly from the sun to the other side')
    red = dusk[int((HIGH + 1) / (HIGH - LOW) * H)]      # just below the horizon, where the ring is solid on all sides
    check((np.diff(red[90:271, 1]) > -0.004).all(), 'the colour goes from red to orange without a turn back')
    check(np.nanmax(np.abs(drawn(0, TOP, 0) - wanted(0, TOP, 0))) < 0.02, 'without a direction the same height on all sides')
    up = np.radians(HIGH - (np.arange(H) + 0.5) / H * (HIGH - LOW))
    light = dusk @ np.array([0.299, 0.587, 0.114]) * 255
    dips = {}
    for name, x in (('west', 270), ('northwest', 315), ('north', 0), ('northeast', 45), ('east', 90)):
        column = light[(up > 0) & ~np.isnan(light[:, x]), x][::-1]      # from the horizon up
        dips[name] = round(float((np.maximum.accumulate(column) - column).max()), 1)
    check(max(dips.values()) < 5, f'from the horizon up it only gets lighter, but for at most {max(dips.values())} of 255: no dark strip {dips}')
    if len(sys.argv) > 2:
        from PIL import Image
        Image.fromarray((np.clip(np.nan_to_num(np.roll(dusk, 180, 1)), 0, 1) * 255 + 0.5).astype('u1')).resize((W * 4, H * 2)).save(sys.argv[2])
    sys.exit(failed)


if __name__ == "__main__":
    main()
