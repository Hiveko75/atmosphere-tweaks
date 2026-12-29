"""Draws the resource pack's own particle shaders and the mod's from the same particles and compares the pictures.

The pack's rain rings, haze puffs and dust are drawn by shaders of its own, written for Polytone's GPU particles. Here
they get their inputs from a stand-in written for this test (only the names the pack's shaders use; no Polytone file is
read). Both draw the same 400 random particles of a kind from random cameras, onto the same background, with the same
light map, fog and blending.

Where the mod differs from the pack on purpose, its shader is drawn with the pack's number put back: the Nether's and
the End's puffs at full opacity, the End's puffs with all of the light. The mod scatters the grains of one dust spawn
with a formula of its own, so the dust is compared with one grain a spawn.

For rain rings the pass criterion uses the same quad diagonal and representable time on both sides. A separate
diagnostic draws the original geometry and timing with exactly the same spawns and camera.

Run from the repository's folder:
    PYOPENGL_PLATFORM=egl python3 tools/compare_particles.py <Minecraft 26.4.1 client jar> <resource pack repository>
"""
from test_support import read_source, require, uniform_blocks
import math, random, re, struct, sys, zipfile
import moderngl, numpy as np
from PIL import Image

W = H = 512
jar, PACK = zipfile.ZipFile(sys.argv[1]), sys.argv[2]
ctx = moderngl.create_standalone_context(backend='egl')

STAND_IN = '''
uniform float Time; uniform vec3 Origin; uniform float CameraY; uniform float Gravity; uniform float Drag;
uniform vec2 Fade; uniform float Aspect; uniform int AreaCount; uniform vec4 AreaSize; uniform int KillBelowHeightmap;
uniform vec4 HeightmapInfo; uniform float AlphaCutoff;
'''


def include(text):
    def read(m):
        if m.group(1) == 'polytone':
            return STAND_IN
        return include(jar.read(f'assets/{m.group(1)}/shaders/include/{m.group(2)}').decode())
    return re.sub(r'#include <([^:>]+):([^>]+)>', read, text)


def prepared(path, patches=()):
    text = read_source(path, PACK, MOD)
    for old, new in patches:
        require(text.count(old) == 1, old)
        text = text.replace(old, new)
    text = re.sub(r'#if ATMOSPHERE_GPU_DUST.*?#endif', '', text, flags=re.S)
    return include(text).replace('gl_InstanceIndex', 'gl_InstanceID').replace('gl_VertexIndex', 'gl_VertexID')


def picture(path):
    with Image.open(path) as source:
        image = source.convert('RGBA')
    t = ctx.texture(image.size, 4, image.tobytes())
    t.filter = (moderngl.NEAREST, moderngl.NEAREST)
    t.repeat_x = t.repeat_y = False
    return t


def perspective(fov, near, far):
    f = 1 / math.tan(fov / 2)
    m = np.zeros((4, 4), 'f4')
    m[0, 0] = f; m[1, 1] = f; m[2, 2] = (far + near) / (near - far); m[2, 3] = 2 * far * near / (near - far); m[3, 2] = -1
    return m


def rotation(yaw, pitch):
    a, b = math.cos(yaw), math.sin(yaw)
    c, d = math.cos(pitch), math.sin(pitch)
    m = np.eye(4, dtype='f4')
    m[:3, :3] = np.array([[1, 0, 0], [0, c, -d], [0, d, c]]) @ np.array([[a, 0, b], [0, 1, 0], [-b, 0, a]])
    return m


rng = random.Random(26122)
light = np.array([[[rng.random(), rng.random(), rng.random(), 1] for _ in range(16)] for _ in range(16)], 'f4')
lightmap = ctx.texture((16, 16), 4, light.tobytes(), dtype='f4')
lightmap.filter = (moderngl.LINEAR, moderngl.LINEAR); lightmap.repeat_x = lightmap.repeat_y = False
target = ctx.framebuffer([ctx.texture((W, H), 4, dtype='f4')])
P = perspective(math.radians(70), 0.05, 400)
FOG = struct.pack('4f', 0.6, 0.5, 0.4, 1) + struct.pack('6f', 5, 60, 30, 70, 0, 0) + b'\0' * 8
TRANSLUCENT = (moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA, moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
ADDED = (moderngl.SRC_ALPHA, moderngl.ONE)
MOD, CORE = 'src/main/resources/assets/atmosphere-tweaks/', '/assets/vf_atmosphere/shaders/core/'
ORIGIN_BLOCK = (120, 64, -300)
NOW = 5000


def begin(prog, blend, texture):
    target.use(); target.clear(0.1, 0.2, 0.3, 1.0)
    ctx.disable(moderngl.DEPTH_TEST | moderngl.CULL_FACE); ctx.enable(moderngl.BLEND); ctx.blend_func = blend
    lightmap.use(1); prog['Sampler2'].value = 1
    if texture is not None and 'Sampler0' in prog:
        texture.use(0); prog['Sampler0'].value = 0


def drawn():
    return np.frombuffer(target.read(components=4, dtype='f4'), 'f4').reshape(H, W, 4).copy()


PACK_QUAD = (0, 1, 2, 2, 3, 0)
# The pack numbers corners around the perimeter. The mod's strip visits pack corners 0, 1, 3, 2.
RAIN_STRIP = (0, 1, 3, 3, 1, 2)


def rain_partial(partial):
    """The pack passes absolute time as one float32. Give the mod the same instant."""
    return struct.unpack('f', struct.pack('f', NOW + partial))[0] - NOW


def pack_picture(prog, blend, texture, spawns, camera, view, partial, settings, corners):
    """spawns: dicts with place, born, speed, life, size, roll, custom, seed, colour, alpha, light."""
    begin(prog, blend, texture)
    vertices, indices = b'', []
    for i, s in enumerate(spawns):
        vertices += struct.pack('3f3f2f4f4f2i', *s['place'], *s['speed'], s['born'], s['life'], s['size'], s['roll'], s['custom'],
                                s['seed'], *s['colour'], s['alpha'], *s['light']) * 4
        indices += [4 * i + k for k in corners]
    values = dict(Time=NOW + partial, Origin=tuple(-c for c in camera), CameraY=0.0, Drag=0.0, AreaCount=1, AreaSize=(0, 0, 0, 0),
                  KillBelowHeightmap=0, HeightmapInfo=(0, 0, 1, 0), AlphaCutoff=0.0, Aspect=1.0, Gravity=0.0, Fade=(0, 0)) | settings
    for name, value in values.items():
        if name in prog: prog[name].value = value
    with uniform_blocks(ctx, prog, {'DynamicTransforms': view.T.tobytes() + np.eye(4, dtype='f4').tobytes() + struct.pack('4f', 1, 1, 1, 1) + b'\0' * 16,
                         'Projection': P.T.tobytes(), 'Fog': FOG}, optional=True):
        names = [('3f', 12, 'Position'), ('3f', 12, 'Velocity'), ('2f', 8, 'SpawnLife'), ('4f', 16, 'Params'), ('4f', 16, 'Color'), ('2i', 8, 'UV2')]
        layout = ' '.join(f if n in prog else f'{size}x' for f, size, n in names)
        ctx.vertex_array(prog, [(ctx.buffer(vertices), layout, *[n for _, _, n in names if n in prog])],
                         index_buffer=ctx.buffer(np.array(indices, 'i4').tobytes())).render(moderngl.TRIANGLES)
    return drawn()


def mod_picture(prog, blend, texture, records, camera, view, partial, block, per_view):
    begin(prog, blend, texture)
    head = view.T.tobytes() + struct.pack('4f', *(-c for c in camera), partial)
    for first in range(0, len(records), 256):
        part = b''.join(records[first:first + 256])
        with uniform_blocks(ctx, prog, {block + 'View': head + per_view, block + ('Grains' if block == 'Dust' else 'Spawns'): part + b'\0' * (16384 - len(part)),
                             'DustHeights': b'\0' * 16384, 'Projection': P.T.tobytes(), 'Fog': FOG}, optional=True):
            ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4, instances=len(part) // 64)
    return drawn()


PICTURES = 12


def original_rain_ok(pixels, peak):
    # 12 seeded scenes on the reference GPU had 17 differing pixels, peak 129.009/255.
    # Allow a little rasterization variance without relaxing the matched comparison.
    return pixels <= 20 and peak <= 130 / 255


def matched_images_ok(worst, mean, pixels):
    # At a texel boundary, rounding can decide which of two unsmoothed texels is sampled.
    return worst < 1 / 255 and mean < 0.01 / 255 and pixels > 100


def compare(name, make, pack_shader, mod_shader, blend, texture_pack, texture_mod, settings, block, per_view, record, patches=()):
    pack_prog = ctx.program(vertex_shader=prepared(PACK + pack_shader + '.vsh'), fragment_shader=prepared(PACK + pack_shader + '.fsh'))
    mod_prog = ctx.program(vertex_shader=prepared(MOD + 'shaders/core/' + mod_shader + '.vsh', patches),
                           fragment_shader=prepared(MOD + 'shaders/core/' + mod_shader + '.fsh'))
    pack_texture = picture(PACK + texture_pack) if texture_pack else None
    mod_texture = picture(MOD + texture_mod) if texture_mod else None

    def draw_pair(spawns, camera, view, partial, corners):
        a = pack_picture(pack_prog, blend, pack_texture, spawns, camera, view, partial, settings, corners)
        b = mod_picture(mod_prog, blend, mod_texture, [record(s) for s in spawns], camera, view, partial, block, per_view)
        if not np.isfinite(a).all() or not np.isfinite(b).all():
            raise AssertionError("Non-finite shader output")
        return a, np.abs(a - b)[..., :3]

    rain = mod_shader == 'rain_ring'
    original_peak = 0.0
    original_pixels = 0
    worst, mean, pixels = 0.0, 0.0, 10 ** 9
    for _ in range(PICTURES):
        camera = [rng.uniform(-1, 1) for _ in range(3)]
        view = rotation(rng.uniform(-math.pi, math.pi), rng.uniform(-1.2, 1.2))
        partial = rng.random()
        spawns = [make() for _ in range(400)]
        if rain:
            _, original = draw_pair(spawns, camera, view, partial, PACK_QUAD)
            original_peak = max(original_peak, float(original.max()))
            original_pixels += int(np.count_nonzero(original.max(axis=2) >= 1 / 255))
            a, delta = draw_pair(spawns, camera, view, rain_partial(partial), RAIN_STRIP)
        else:
            a, delta = draw_pair(spawns, camera, view, partial, PACK_QUAD)
        worst, mean = max(worst, float(delta.max())), max(mean, float(delta.mean()))
        pixels = min(pixels, int((np.abs(a[..., :3] - np.array([0.1, 0.2, 0.3], 'f4')).max(axis=2) > 1e-4).sum()))
    if rain:
        print(f"diagnostic rain rings (original geometry and time): {original_pixels} pixels at or above 1/255, "
              f"largest difference {original_peak * 255:.3f} of 255")
    good = matched_images_ok(worst, mean, pixels) and (not rain or original_rain_ok(original_pixels, original_peak))
    print(f"{'pass' if good else 'FAIL'} {name}: {PICTURES} pictures, largest difference {worst * 255:.3f} and mean {mean * 255:.5f} of 255, at least {pixels} pixels drawn")
    return good


def spawn(reach, height, life, **more):
    life = life() if callable(life) else life
    s = dict(place=(rng.uniform(-reach, reach), rng.uniform(-height, height), rng.uniform(-reach, reach)), speed=(0, 0, 0), life=life,
             born=NOW - rng.randrange(int(life) + 2), size=0.0, roll=0.0, custom=0.0, seed=0.0, alpha=1.0,
             colour=(rng.random(), rng.random(), rng.random()), light=(rng.randrange(16) * 16, rng.randrange(16) * 16))
    return s | more


ONE = struct.pack('4f', NOW, 0, 0, 0) + struct.pack('4i', 0, 2 ** 31 - 1, 0, 0)


def main():
    results = []
    results.append(compare('rain rings', lambda: spawn(9, 5, lambda: rng.uniform(9, 14)), '/pack-rain-rings' + CORE + 'rain_ring', 'rain_ring', TRANSLUCENT,
            '/pack-rain-rings/assets/vf_atmosphere/textures/misc/rain_ring_frames.png', 'textures/atmosphere/rain_ring_frames.png', {}, 'Ring', ONE,
            lambda s: struct.pack('16f', *s['place'], s['born'], 0, 0, 0, s['life'], *s['colour'], 0, *s['light'], 1, 0)))
    for number, biome in enumerate(('nether wastes', 'crimson forest', 'warped forest', 'soul sand valley', 'basalt deltas', 'the End', 'pale garden',
                                    'swamp', 'mangrove swamp', 'sulfur caves', 'ice caves')):
        aspect = 0.4 if number in (6, 8) else 1.0
        results.append(compare('haze, ' + biome, lambda number=number: spawn(30, 12, 120.0, size=rng.uniform(3, 5.1), roll=0.001, custom=number,
                                               speed=tuple(rng.uniform(0, 0.002) for _ in range(3))),
                '/pack' + CORE + 'haze_puff', 'haze', ADDED, '/pack/assets/vf_atmosphere/textures/particle/haze.png', 'textures/atmosphere/haze.png',
                {'Aspect': aspect}, 'Haze', ONE,
                lambda s, number=number, aspect=aspect: struct.pack('16f', *s['place'], s['born'], *s['speed'], s['size'], *s['colour'], number, *s['light'], aspect, 120),
                (('END_FLASH_SHARE = 0.3', 'END_FLASH_SHARE = 1.0'), ('NETHER_END_OPACITY = 0.85', 'NETHER_END_OPACITY = 1.0'))))
    DUST = struct.pack('4f', 0, 0, 0, NOW) + struct.pack('4i', *ORIGIN_BLOCK, 0) + struct.pack('4i', 0, 0, 1, 0) + struct.pack('4i', 0, 2 ** 31 - 1, 0, 0)
    results.append(compare('dust in the air', lambda: spawn(12, 8, lambda: rng.uniform(50, 110), size=0.03125, alpha=0.85, speed=(rng.uniform(-.1, .1), rng.uniform(-.01, .01),
            rng.uniform(-.1, .1))), '/pack' + CORE + 'dust_grain', 'dust', TRANSLUCENT, '/pack/assets/vf_atmosphere/textures/particle/grain.png', None,
            {'Gravity': 0.0001, 'Fade': (0.12, 0.3)}, 'Dust', DUST,
            lambda s: struct.pack('16f', *s['place'], s['born'], *s['speed'], s['life'], *s['colour'], 0, *s['light'], 1, 0)))
    ok = all(results)
    print('ALL PASS' if ok else 'SOME FAILED', len(results) * PICTURES, 'pictures')
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
