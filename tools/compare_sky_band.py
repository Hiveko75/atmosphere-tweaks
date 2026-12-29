"""Draws the sky disc with the resource pack's sky shader and with the mod's, and compares the two pictures.

Run from the repository's folder:
  python3 tools/compare_sky_band.py <Minecraft 26.4.1 client jar> <folder of the resource pack's repository>
Needs moderngl and numpy and an EGL software renderer (llvmpipe). The camera looks level, up and to a side; the times of
day cover day, night and every part of the red dusk and dawn; the fog colours are warm, cold and in between. The pack's
shader takes the time of day from the clock, the mod's from the model offset, worked out here as SkyBand.redTime does.
"""
from test_support import require
import math, re, struct, sys, zipfile
from pathlib import Path

import moderngl
import numpy as np

W, H = 480, 270
jar = zipfile.ZipFile(sys.argv[1])
pack = Path(sys.argv[2]) / 'pack'
mod = Path('src/main/resources')
INCLUDE = re.compile(r'#include <([^:>]+):([^>]+)>')


def expand(text, own):
    def include(match):
        path = f'assets/{match.group(1)}/shaders/include/{match.group(2)}'
        text = (own / path).read_text() if (own / path).is_file() else jar.read(path).decode()
        return expand(text, own)
    return INCLUDE.sub(include, text)


def program(folder, name, namespace):
    source = [expand((folder / f'assets/{namespace}/shaders/core/{name}.{end}').read_text(), folder) for end in ('vsh', 'fsh')]
    return ctx.program(vertex_shader=source[0], fragment_shader=source[1])


def rise(a, b, x):
    t = min(max((x - a) / (b - a), 0), 1)
    return t * t * (3 - 2 * t)


def red_time(t):
    dusk = rise(12000, 12375, t) * (1 - rise(13125, 13500, t))
    dawn = rise(22000, 22375, t) * (1 - rise(23125, 23500, t))
    return min(1, max(dusk, dawn) * 1.35)


def camera(pitch, yaw):
    c, s = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    a, b = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    return np.array([[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1]], 'f4') @ np.array([[a, 0, b, 0], [0, 1, 0, 0], [-b, 0, a, 0], [0, 0, 0, 1]], 'f4')


ctx = moderngl.create_standalone_context(require=330, backend='egl')
old, new = program(pack, 'sky', 'minecraft'), program(mod, 'sky_band', 'atmosphere-tweaks')
near, far, f = 0.05, 2048, 1 / math.tan(math.radians(35))
projection = np.zeros((4, 4), 'f4')
projection[0, 0], projection[1, 1] = f * H / W, f
projection[2, 2], projection[2, 3], projection[3, 2] = (far + near) / (near - far), 2 * far * near / (near - far), -1
buffers = {name: ctx.buffer(reserve=size) for name, size in (('DynamicTransforms', 160), ('Projection', 64), ('Fog', 48))}
buffers['Projection'].write(projection.T.tobytes())
print('uniform blocks of the pack:', sorted(n for n in old if isinstance(old[n], moderngl.UniformBlock)),
      'of the mod:', sorted(n for n in new if isinstance(new[n], moderngl.UniformBlock)))
clock = None
for pipeline in (old, new):
    for slot, block_name in enumerate(buffers):
        if block_name in pipeline:
            pipeline[block_name].binding = slot
for block_name in old:
    if isinstance(old[block_name], moderngl.UniformBlock) and block_name not in buffers:
        clock = ctx.buffer(reserve=max(old[block_name].size, 16))
        old[block_name].binding = 5
        clock.bind_to_uniform_block(5)
for slot, block_name in enumerate(buffers):
    buffers[block_name].bind_to_uniform_block(slot)

# The game's sky disc (SkyRenderer.buildSkyDisc): a fan around a point 16 above the camera.
disc = [(0, 16, 0)] + [(512 * math.cos(math.radians(a)), 16, 512 * math.sin(math.radians(a))) for a in range(-180, 181, 45)]
vertices = ctx.buffer(np.array(disc, 'f4').tobytes())
fbo = ctx.framebuffer([ctx.texture((W, H), 4, dtype='f4')])
fbo.use()
ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)


def draw(p):
    fbo.clear(-1, -1, -1, -1)
    ctx.vertex_array(p, [(vertices, '3f', 'Position')]).render(moderngl.TRIANGLE_FAN)
    return np.frombuffer(fbo.read(components=4, dtype='f4'), 'f4').reshape(H, W, 4)


sky = (0.40, 0.67, 0.99, 1.0)
fogs = {'cold': (0.61, 0.79, 1.0, 1.0), 'warm': (0.95, 0.55, 0.35, 1.0), 'a little warm': (0.70, 0.66, 0.62, 1.0)}


# The heights themselves, straight ahead by day and in the full red dusk.
def shade(t, fog):
    buffers['Fog'].write(struct.pack('4f6f8x', *fogs[fog], 0, 1000, 0, 192, 192, 1000))
    buffers['DynamicTransforms'].write(camera(-20, 0).T.tobytes() + np.eye(4, dtype='f4').tobytes() + struct.pack('8f', *sky, red_time(t), 0, 0, 0))
    picture = draw(new)[:, W // 2]
    out = {}
    for degrees in (1, 5, 9, 11, 15, 20, 27, 29, 40):
        row = int(round((math.tan(math.radians(degrees - 20)) * f * 0.5 + 0.5) * H - 0.5))
        if 0 <= row < H:
            out[degrees] = round(float((picture[row, 0] - sky[0]) / (fogs[fog][0] - sky[0])), 2)
    return out


def main():
    times = [0, 6000, 11999, 12100, 12250, 12700, 13200, 13400, 18000, 22100, 22300, 22700, 23200, 23450, 23999]
    worst, pictures = 0.0, 0
    for pitch, yaw in ((0, 0), (15, 30), (60, 200), (89, 10)):
        # In the game's view a positive pitch looks down; here the sky is wanted.
        view = camera(-pitch, yaw)
        for fog in fogs.values():
            buffers['Fog'].write(struct.pack('4f6f8x', *fog, 0, 1000, 0, 192, 192, 1000))
            for t in times:
                buffers['DynamicTransforms'].write(view.T.tobytes() + np.eye(4, dtype='f4').tobytes() + struct.pack('8f', *sky, red_time(t), 0, 0, 0))
                if clock is not None:
                    clock.write(np.full(clock.size // 4, t, 'f4').tobytes())
                a, b = draw(old), draw(new)
                require((a[..., 3] == 1).any(), 'the pack drew nothing')
                require(((a[..., 3] == 1) == (b[..., 3] == 1)).all(), 'another part of the picture is covered')
                if not np.isfinite(a).all() or not np.isfinite(b).all():
                    raise AssertionError("Non-finite shader output")
                worst = max(worst, float(np.abs(a - b).max()))
                pictures += 1
    print(f"{ctx.info['GL_RENDERER']}: {pictures} pictures of {W} x {H}, largest difference {worst:.7f} of 1 ({worst * 255:.4f} of 255)")
    require(worst < 1e-3, 'the band is not the pack\'s')

    print('share of fog colour by degrees above the horizon, day:', shade(6000, 'cold'))
    print('red dusk:', shade(12700, 'warm'))


if __name__ == "__main__":
    main()
