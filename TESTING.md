# Atmosphere Tweaks test notes

Until 26 December 2026, 18:00, the mod was called Atmosphere: id and folder `vf_atmosphere`, commands `/atmosphere`,
settings `config/atmosphere.properties`, code package `vf.atmosphere`. The notes below keep the names of their time.

## Sun and moon halo, 2 January 2027

The halo came from Presentation Tweaks' test build 33, where it was part of the last step of the picture. Here it is one
draw of its own after the clouds and the rain and before the hand. The sun's look by day is the one Hiveko chose from a
calculated picture, and the moon's is the one seen in build 33. The low sun's colour is scaled from build 33 and has not
been seen in the game. **Not tried in the game.** Checked without it:

| Check | Result |
| --- | --- |
| `TestHalo` on all six versions | passes: the bodies stand where the game turns them; the shader's view direction is the one the projection gives, for both depth ranges, near and far swapped, and with the view swaying; the strength follows height, weather, moon phase and covering blocks |
| `TestHaze --shaders` on 26.4.1, 26.3, 26.2, 26.1.2 and 1.21.11 | the halo's shaders are accepted in both depth modes |
| `TestDrawing` on 1.21.1, drawn by the PC's graphics card in a hidden window | noon, sunset and moon: the colour at the body is the formula's, 45 degrees away nothing changes, no pixel gets darker by more than a step of 255, the picture's alpha and the game's state stay as they were |
| `TestHooks` on all six versions | every hook finds its place. Read in the game's classes: the draw comes after the clouds, the rain and the last transparency step |
| `TestClient` on 26.4.1 and `TestClouds` on the five newer versions | the halo goes off and on with Atmospherics' lens flare from one tick to the next. An Atmospherics without that setting counts as off |
| All of the mod's Java tests on the versions they are for | 57 of 57 runs pass |

## The haze ring after sunset, 30 December 2026

Hiveko's screenshot from above the clouds showed a purple stripe at the horizon with red fog above and below it. Towards
the sun the game mixes its sunset colour into the fog until about tick 14200. The ring's red ends at 13500, and its night
colour had none of that glow. Now the ring takes the same share of it, from when its red goes. The sunrise, the ring's
heights, and its colours by day, at night and in full rain are as before. **Not tried in the game.** Checked without it:

| Check | Result |
| --- | --- |
| The screenshot's colours against the mod's formulas from before the change | the closest fit is a cold ocean at 13420 (the real biome and time are not known): fog #5F2227 and stripe #40254B, in the screenshot #5F2026 and #432143 |
| `TestClouds` on 26.4.1, 26.3, 26.2, 26.1.2 and 1.21.11: the biome's fog colour with the ring's share of the glow, against the game's own fog calculation, at four times and in four directions | at most 1 of 255 off. In plains at 13775, looking at the sun, the gap between red and blue is 28 or 29 of 255 away from the fog's; without the glow 71 or 72 |
| `TestSky`: when the ring takes the glow | nothing up to 13100 and for the sunrise, all of its share from 13500 on, no jump in between |
| `TestDrawing` on 1.21.1, on Windows with the PC's graphics card in a hidden window | passes. In a desert at 13600 the ring is redder towards the sun, and away from it the same as at midnight |
| All of the mod's Java tests on the versions they are for | 51 of 51 runs pass |

The same day, after Codex's review: a resource pack can set its own times for the red, also ones that run into the
morning. Then the ring took the sunrise's glow. Now it takes the glow only from noon to midnight, and a red window
without a length (24000 to 0) counts as none. The mod's own times don't change. Checked without the game:

| Check | Result |
| --- | --- |
| `TestDrawing` on 1.21.1, red from 22000 to 23400, drawn at 23500 | without the fix the ring is redder towards the sunrise (red 0.93 against 0.81) and the test fails; with it both sides are the same |
| `TestStorm` on all six versions, red from 23000 to 1000, at 1000 | no glow at five sun angles from midnight to noon |
| All of the mod's Java tests and the Python tests | 51 of 51 and 41 of 41 pass |

## Rain on water and waterlogged blocks, 29 December 2026

With rain rings on, still water, seagrass and kelp get rings and no drops. Flowing water and waterlogged bottom slabs get
neither. Waterlogged top slabs and stairs keep the game's drops and get no rings. **Not tried in the game.** Checked
without it, on all six versions:

| Check | Result |
| --- | --- |
| Where the game puts a rain drop, read from its classes | the same in all six: the higher of the block's collision shape and the water's height at that spot. A drop on a top slab is therefore in the block above |
| `TestStorm` with assertions | passes: rings start and land only on still water and water plants; at four places on each kind of block, at the height the game gives, the drop is left out or kept as said above, and always kept with rain rings off |

## The other Minecraft versions, 26 December 2026

The source for 26.3, 26.2, 26.1.2, 1.21.11 and 1.21.1 was written this day. **None of the five has run in the
game.** Test build 25 of 27 December has all six jars. Checked without the game, on Linux:

| Check | Result |
| --- | --- |
| Every version compiled with Gradle against its own Minecraft, Fabric API and Mod Menu | no errors; the source Gradle puts together is the one the tests below ran on |
| `TestDust`, `TestEndVeil`, `TestHaze`, `TestSky`, `TestClouds`, `TestWater`, `TestStorm` and `TestHooks` on 26.4.1, 26.3, 26.2, 26.1.2 and 1.21.11, each with that version's own classes, blocks, biomes and pipelines | all pass. `TestHooks` looks up every hooked class, method, field and call in the version's jar |
| The shaders of 26.2, 26.1.2 and 1.21.11 (OpenGL) compiled and linked with the game's includes on Mesa's software driver | 14 of 14 pairs in each |
| `TestDust`, `TestWater`, `TestStorm` and `TestHooks` on 1.21.1 | pass; 32 hooks, two of them in Sodium 0.8.13 |
| `TestDrawing` on 1.21.1: what the mod draws there, in a real OpenGL 4.5 context on Mesa's software driver | ten pipelines compile; dust, haze, rain rings, the sky disc with its band, the haze ring and End Veil are drawn without an OpenGL error and leave the game's state as it was; `gpu_upload=tick` and `frame` give the same picture, and so do `end_veil_stars=texture` and `tables`; ten of the game's shaders and Sodium's terrain shader compile with the fog of the air |
| The colours and distances the 1.21.1 hooks hand to the game, in a desert at four times of day, dry and in a thunderstorm | the table's numbers; with the setting off the game's own values come back untouched. The blend between biomes is the game's at 500 random places |
| The six jars of test build 25 | every hook finds its place in the game's own classes, for 1.21.11 and 1.21.1 under the names the game has there; every call into the game, Fabric and the libraries exists (5,349 to 5,584 in a jar); the files in them equal the source |
| The pack with the settings for Atmospherics, read with each version's own code | taken as made for that version. It was only marked for 26.4 before |

Found on the way and corrected in 26.4.1 too: dust, haze and rain rings did not move with view bobbing, the tilt of a
hit and nausea, because the game puts those into the projection only at the moment it draws. Test build 24 and the ones
before it still have that.

Not tried: the mod together with the other mods of each pack. Read from its classes: Better End Sky, which the 1.21.11 and
1.21.1 packs have, draws the End sky itself and keeps the game from drawing its own, so End Veil does not show while it
is installed. Better Clouds, in all packs from 1.21.1 to 26.4, draws its own clouds; what it takes over of the mod's cloud
colour was not looked at.

## Rewrite of 25 December 2026

The sandstorm was rewritten to follow the reference pack's storm (see [README.md](README.md)). **It has not run in the game.** What was checked without the game, on Linux with JDK 25:

| Check | Result |
| --- | --- |
| Compiles against the Minecraft 26.4.1 client and Fabric API 0.169.5+26.4.1 (`javac --release 25`) | no errors |
| `TestDust` with assertions | passes: wind speed within the gust range and always towards the west; the same wind for the same game time; spawn records relative to a near block, exact far from the world's centre; the oldest spawn replaced when full; height packing; a storm grain flies for its 90 ticks at up to 0.9 opacity with 85 % of the wind's speed, and after a wall it only gets fainter, slides down 1 to 5 blocks and is gone within 30 ticks Since 25 Dec, 22:45: a ground grain hops 0.088, 0.254, 0.516, 0.983 and 1.405 blocks high for the start speeds 0.033 to 0.176 (the figures worked out from the pack's rules on 14 Dec); after landing it stays on the ground and drifts on with the wind at about a third of its target speed for the rest of its life; a wall after landing ends it within 8 ticks. The floor and the wall are imitated. |
| `TestHaze` with assertions (25 Dec, evening) | passes: the chance of a puff per looked-at block for every biome, worked out by hand from the pack's emitter lines (at the player, 32 blocks away, at the cap, in fast flight, above the Nether's roof); a puff is kept for 120 ticks, written relative to the packet's block, and the oldest gives way when the list is full. With `--shaders`: the haze and the dust pipeline are accepted by the game's shader compiler, for both depth conventions |
| The haze shader drawn in software OpenGL (llvmpipe) and compared with hand-computed values, `tools/haze_shader_test.py` | 110 of 110: the strength for all eleven biome numbers at three places and three ages; place and size with the roll; mist 0.4 as high; nothing closer than 3 blocks, beyond a biome's height or far limit, or after its life; speed, the packet's origin and the part of a tick; colour times light; fog; three puffs in one call |
| `TestSky` with assertions (25 Dec, late evening) | passes: 1,500 values of 81 of the pack's sky, fog and cloud formulas, worked out by the mod's code from the table, equal the values `tools/make_sky_table.py` got straight from the pack's text with Python's arithmetic (to 1e-9); the table has 68 biomes, all seven values for an Overworld biome and three for a Nether biome; plains at noon and at midnight by hand; which table the settings pick |
| `TestClouds` with assertions (25 Dec, late evening) | passes: the four cloud pipelines have the state and bind groups of the game's own cloud pipelines, plus the block of values for the light; with `--shaders` all four are accepted by the game's shader compiler, for both depth conventions |
| Read from the game by running its classes | the seven sky and fog values depend on the place and are blended between biomes; a colour is four plain numbers, red, green, blue, alpha |
| Haze ring, black rain, sun and moon in the rain (25 Dec, night) | the code is Presentation Tweaks' own for 26.4, moved; every hooked method, field and call was read in the 26.4.1 jar (`WeatherEffectRenderer.prepareInstances` with one `ARGB.white`, `ParticleEngine.makeParticle`, `SingleQuadParticle.rCol/gCol/bCol`, `SkyRenderer.renderSunMoonAndStars`, `SkyRenderer.render`, `SkyRenderState.skybox` and `sunAngle`); `TestSky` reads the mod's own `haze.json` with the ring's reader and gets a ring for plains by day |
| Both dust shaders compiled to SPIR-V with glslang, with the game's `fog.glsl` and `sample_lightmap.glsl` included | no errors |
| The dust shader drawn in software OpenGL (llvmpipe) and compared with hand-computed values | 26 of 26: place on screen with flight, partial tick and origin offset; size; colour; light map texel; fades at both ends of life and near the camera; hidden under a roof and at the roof's edge, drawn above, beside and beyond the height map, also with negative coordinates; fog; four grains per spawn inside their box and the same every frame; the last of 256 spawns in a block |
| The texts of the 17 language files with `check_terms.py` | 0 errors, 0 warnings |
| AsyncParticles 26.4.2.0, read from its classes | it keeps the game's particle limits, and uses its fast drawing only for particles that do not override the drawing methods, which these grains do not |

Tumbleweeds and wind sounds (added later the same day) compile; the tumbleweed's rules were worked through by hand on flat ground and at a step (about 0.2 blocks per tick, hops up to 0.7 blocks, climbs a block). Hiveko tried test build 1 (the grains, before tumbleweeds and sounds) in the game: "looks promising".

Rain rings, rain look, bubbles and End Veil (added the same day) compile. Each of the five mixins was compared with its target: every target class has exactly one constructor and the handler's parameters match it. Every texture named by the mod's resource packs is in them. Not tried in the game.

### Native End Veil

The native mod replaces only the pipeline argument in Minecraft 26.4.1's existing End sky cube draw.
It no longer supplies the shared `position_tex_color` shader or the Essential no-clock overlay.
The standalone Atmosphere resource pack is unchanged and must be tested separately.

Local checks (JDK 25.0.5.1, original Minecraft 26.4.1 client, Fabric Loader 0.20.1,
Fabric API 0.170.1, Mod Menu 22.0.0-rc.3):

- `java Build.java` compiled the entire mod and ran `TestDust` and `TestEndVeil` successfully.
- `TestEndVeil` compares the pipeline render state and bind groups with the game's END_SKY pipeline
  and checks that the targeted bytecode has exactly one matching invocation.
- The optional `TestEndVeil --shaders` uses the actual game's compiler and SPIR-V reflection with
  both depth conventions; it accepted both shaders and the Globals, Projection and DynamicTransforms bindings.
  No real graphics device/pipeline was created by this check.
- `tools/compare_end_veil.py` compared both actual GLSL programs on Mesa llvmpipe at 128x128,
  at four clock phases, on all six faces, with a non-white ColorModulator.
  All 1,572,864 RGBA channels matched exactly. This is an offscreen parity check, not gameplay.

Still to verify in the game, on a disposable Creative copy: resource reloads/toggling and startup with
End Veil on/off; End after boss fog clears; same animation and camera; menus and portals; Essential;
Skyboxify/Atmospherics with no other End sky; Iris with shaders disabled and enabled; OpenGL and Vulkan.
Check the full crash log if any pipeline fails. No gameplay or installed profile was changed for this patch.

Checked again on Linux before the patch went in (JDK 25, Minecraft 26.4.1 client, Fabric API 0.169.5 modules,
Mod Menu 22.0.0-rc.1, MixinExtras 0.5.5 from Fabric Loader 0.20.1):

- The mod and both tests compile; `TestDust`, `TestEndVeil` and `TestEndVeil --shaders` pass.
- `tools/compare_end_veil.py`: 24 comparisons, none of 1,572,864 channels differ.
- Built for Vulkan the way the game does it (shaderc, Vulkan 1.2, no optimising), both shaders pass `spirv-val`. Drawn
  through Vulkan on Mesa's software driver, the sky matches the old shader drawn through OpenGL in 56 views at four
  times of day (largest difference 1 of 255).
- When the pipeline cannot be compiled the game throws from `RenderSystem.getCompiledPipeline` (read in the game's
  code), so the catch in the hook does lead back to the game's own sky.
- Of 53 mods of the 26.4.1 Creative pack looked at (Iris, Sodium, Atmospherics, Skyboxify, Axiom and Presentation
  Tweaks among them), none hooks the same call. Skyboxify injects around the call of `renderEndSky` from outside.

**Still open: the star tables.** Built for Vulkan, the two tables (25.6 KB) are filled in again for every pixel unless
the graphics driver removes that. The software driver does not: 695 ms for a 640 x 360 picture against 25 ms through
OpenGL. Whether NVIDIA's driver or the Mac's does is not known. End Veil has not been seen in the game at all.

### End Veil's stars as a picture

Added on top of the native End Veil (`0f858dd`) as a change of its own, so the two can be tested apart. A second
pipeline, `vf_atmosphere:pipeline/end_veil_star_texture`, builds the same shader with the define
`END_VEIL_STAR_TEXTURE`; the shader then reads a table entry from a picture of 128 x 51 pixels (6404 entries: 1536
tiles, then 4868 star entries), which a second hook binds in place of the End sky texture. `EndVeilStars` reads the
numbers from `end_veil_tables.glsl` when resources load, so the picture and the tables cannot differ.
`end_veil_stars=tables` in the settings file keeps the stars in the shader.

Checked on Linux (JDK 25, Minecraft 26.4.1 client), without the game running:

- The mod and the tests compile; `TestDust`, `TestEndVeil` and `TestEndVeil --shaders` pass. The game's own compiler
  accepts both pipelines with both depth conventions; the picture pipeline asks for `Sampler0`, the other does not.
- `TestEndVeil` reads the 6404 numbers a second way and compares them one by one, checks the layout numbers against
  the shader's text, and checks that the End sky draw has exactly one texture bind for the hook.
- The game's `NativeImage` puts an entry into a pixel byte for byte, lowest byte in red (tried with two entries).
- `tools/compare_end_veil.py`: 24 comparisons of each form with the old shader, none of 1,572,864 channels differ
  for the tables and none for the picture.
- With the tables, the shader built for Vulkan is the same file, byte for byte, as at `0f858dd` (without debug
  information). With the picture it has no table left but the 21 pillars.
- Drawn through Vulkan on Mesa's software driver, 640 x 360, 56 views: both forms match the old shader drawn through
  OpenGL (largest difference 1 of 255). One picture takes 600 ms with the tables and 27 to 41 ms with the star
  picture; OpenGL needs 23 ms. This says what a driver that removes nothing pays, not what a graphics card does.
- The game's Vulkan side frees a closed texture later (`queueForDestroy`), so replacing the picture at a resource
  reload is safe there. Read in the game's code.

Not tried in the game: the picture on a real graphics card, the switch between the two forms, a resource reload
while in the End.

Not checked: anything on screen in the game, both graphics back ends, frame times, shader packs, the storm next to Atmospherics, multiplayer.

The measurements below were made with the first prototype (source `fe70f21`), which drew one simplified kind of grain in two modes. They say nothing about the rewrite.

### Four changes for speed (26 December 2026)

After a review of the code at `bf07793`. None of the four changes what is drawn. Checked on Linux (JDK 25, Minecraft
26.4.1 client) without the game running; **nothing was measured and nothing ran in the game.**

1. **Dust and haze stay on the graphics card.** A tick's spawns, height map and puffs were written anew on every
   frame (at the limits 34 blocks of 16 KiB for the dust and 36 for the haze, one draw call each). Now they are
   written once a tick into a buffer of texels and drawn in two calls (dust) and one (haze). `ResidentBuffer` uses
   the game's `MappableRingBuffer` exactly as `CloudRenderer` does for its cloud faces (usage 258, `rotate()`, then
   `currentBuffer().map(false, true)`, bound whole), and the texel format of the game's terrain vertices
   (`RGBA32_UINT`, floats read with `uintBitsToFloat`). The dust needs 34,624 texels and the haze 36,000; the game
   reports the card's limit (`maxTexelBufferElements`), and the mod uses the old way when it is lower.
   - `TestHaze`: the layout of both buffers (bases, sizes, a float arrives bit for bit, the height word the shader
     reads); with `--shaders` the game's compiler accepts `pipeline/dust_resident` and `pipeline/haze_resident` in
     both depth conventions, with `DustData` / `HazeData` and without the blocks.
   - `tools/resident_buffer_test.py` draws both ways on Mesa llvmpipe and compares the pictures bit for bit: six
     dust cases (up to the most a packet can hold, with and without roofs in the height map) and four haze cases,
     largest difference 0 in all. Two more checks show that the height map in the buffer does hide grains.
   - `tools/haze_shader_test.py`: still 110 of 110 with the changed shader.
   - Not tried: a real graphics card, Vulkan, the Mac. `gpu_upload=frame` in the settings file is the old way.
2. **End Veil: tiles of 32 places for the star lookup** (64 before). A pixel goes through 1.03 stars on average,
   not 3.17; the most in one tile is 9, not 21. The picture is 128 x 98 pixels now (12,440 entries: 6,144 tiles, then
   6,296 star entries; 128 x 51 and 6,404 before).
   - `tools/retile_end_veil.py 32` wrote the tables from the old ones. Its result is the same text as the pack's
     generator (`VeilTables.java`) writes with `SIZE=32` (tried with a scratch copy of the generator; the pack's
     repository was not changed and still has 64). Run with 64 it leaves the old file as it was, byte for byte.
   - `TestEndVeil`: every tile lists exactly the stars in it and within 5 places of its edges, all 3,665 stars are
     there, and a star keeps its place in the order in every tile that lists it.
   - `tools/compare_end_veil.py` against the original shader: none of 1,572,864 channels differ at 128 x 128, and
     none of 100,663,296 at 1024 x 1024 (`--resolution 1024`, one pixel for every star place), for the tables and
     for the picture.
   - The tables inside the shader (`end_veil_stars=tables`) are about twice as long now.
3. **Rain rings alone: no looks while no water is in reach.** `GroundEmitter.waterNear` asks the chunk sections
   within 48 blocks twice a second whether their lists of blocks hold water (`LevelChunkSection.maybeHas`, read in
   the game's code: a section with a very long list always answers yes). Only compiled; it needs a world.
   The 16 blocks beyond the looks' reach cover half a second at up to 32 blocks a second; a faster flight can bring
   the first rings at the far edge up to half a second late.
4. **A rain ring looks its light up once a tick.** Before, each of its two sides did on every frame.
   `TestDust`: one lookup a tick over a ring's whole life at six frames a tick.

All five test programs pass with assertions on.

# Sandstorm prototype 0.1.0 (first prototype)

### The haze ring in four draw calls (26 December 2026)

Measured by Codex on the MacBook Air M5 (Vulkan through MoltenVK 1.4.2, test build 7, the same camera at
281 147 -139, time frozen at 23500, 32 chunks, 1470 x 924, Iris shaders off, 30 seconds each after loading):

| Run | ms a frame | fps |
| --- | ---: | ---: |
| Without the mod | 7.44 | 134 |
| The mod with its defaults | 19.17 | 52 |
| `haze_ring=false` (two runs) | 6.94 and 6.62 | 144 and 151 |
| `soft_clouds=false`, `cloud_light=false`, `overworld_haze=false`, `gpu_upload=frame` | 20.71 to 21.01 | 47.6 to 48.3 |

The runs differed in temperature and clock speeds, so the ring-off runs must not be read as faster than the game
without the mod. The ring alone cost about 12.5 ms a frame.

The cause, read in the source: every one of a band's 48 pieces was a triangle fan with a draw call of its own
(`pass.draw(4, 1, i * 4, 0)`) through the game's sunrise pipeline, 96 calls a frame and 192 while the twilight tint
is on. Why that is so dear on a Mac is Codex's hypothesis and not proven: Metal has no triangle fans and MoltenVK
converts each fan draw separately. No Metal capture was made, and nothing was measured on Windows.

The change: the ring has a pipeline of its own, `vf_atmosphere:pipeline/haze_ring`, which is the game's sunrise
pipeline with a list of triangles in place of a fan, and each band is one mesh of 288 vertices drawn with one call:
2 calls a frame, 4 with the twilight tint. The meshes are still made once.

| Check | Result |
| --- | --- |
| `TestSky` | the triangle list names, for all 48 pieces, the two triangles Vulkan's fan over the same four corners gives, in the same order; all triangles of a band turn the same way and both bands the same way as each other; the corners lie on the cylinder with the eased opacity |
| `TestSky`, the pipeline | shaders, defines, bind groups, vertex format, blend, depth, culling and polygon mode equal those of the game's `RenderPipelines.sky` SUNRISE_SUNSET pipeline; only the primitive and the name differ |
| `TestSky --shaders` | the game's shader compiler accepts the pipeline in both depth modes |
| The vertex bytes, compared once with the old mesh code of 4ed562b | all 18,432 bytes of the four bands equal the old fans' vertices, taken in the triangle list's order |
| All five test programs with `--shaders` and assertions | pass |

**Not checked:** anything on a graphics card or in the game: that the picture is the same, and how many
milliseconds the change gives back on the Mac. The 12.5 ms is what switching the ring off gave, not a measurement
of this change.

For comparison, the mod Atmospherics 2.6.9 (its classes read, nothing copied; its licence is all rights reserved)
draws its sky dome with a triangle list too, in one call, but builds the mesh of 6,912 vertices anew and makes a new
buffer on the graphics card on every frame. The ring keeps its four small meshes, so there was nothing further to
take over from it.

### Ring at dusk and dawn, the End flash, and the pack compared again (26 December 2026)

Two changes asked for after test build 8, and a second comparison of the whole mod with the Atmosphere resource
pack as it is in its repository (c296641, the revision the mod's numbers were taken from; it has not changed since).

**Haze ring at dusk and dawn.** Only numbers in the mod's haze ring file (`assets/vf_atmosphere/atmosphere/haze.json` since the afternoon of 26 December): the violet
tint's top 30 to 45 degrees, its windows 12000-13500 to 11500-13500 and 22000-23500 to 22000-24000, the twilight
colour's windows 11800-13300 to 11300-13300 and 23100-600 to 23100-1100. The soft ends of a window are a quarter
of its length, so they are now 500 ticks long where they were 375. `TestSky` checks the windows at their ends and
middles and that the top reaches 45 degrees in plains and in the desert. The fog's own red tint (12000 to 13500
and 22000 to 23500 in `sky.json`) is unchanged, so the ring now turns before the fog at sunset and stays after it
at sunrise.

**The End flash behind the veil.** `SkyRendererMixin` has three more hooks, each checked against the 26.4.1 class
by `TestEndVeil` (one bind of per-draw values in `renderEndSky`, after the pipeline is chosen; one call of
`renderEndFlash` in `render`, after `renderEndSky`). The direction of the flash is the middle of the game's flash
picture: for eight pairs of angles `TestEndVeil` gets the same vector from the game's own `PoseStack` turns.
`tools/end_flash_test.py` draws the shader in software OpenGL (llvmpipe), 23 of 23: a zero vector gives the very
picture without a flash; a flash only adds light; under 1% of the pixels reach white; the most light is within 30
degrees of the flash and at most 8 of 255 levels are added 70 degrees away; half the strength gives a quarter of
the light (0.26 measured). `tools/compare_end_veil.py`, which draws with a zero vector, still finds 0 differing
channels against the pack's shader.

**The comparison with the pack**

| Part | How it was compared | Result |
| --- | --- | --- |
| Sky, fog, star and cloud colours | `tools/make_sky_table.py` run again on the pack | `sky.json` and `sky_expected.json` come out byte for byte as they are in the mod (90 formulas, three tables); `TestSky` gets the pack's 1,500 values |
| Cloud shaders | `tools/make_cloud_shaders.py` run again on the pack | the eight files come out byte for byte as they are in the mod |
| End Veil | the pack's five shader files against the ones `compare_end_veil.py` draws with; then the pictures | the files are identical; 0 of 1,572,864 channels differ at 128 pixels a face, 0 of 25,165,824 at 512 and 0 of 100,663,296 at 1024, for both star forms. (A first form of the flash code, which added the flash's zero inside the sum, changed 3 channels by one level at 512; the sum is now written as it was and the light added only where there is a flash.) |
| Haze: chance, rate, cap, share kept, size, colour, number, kind, start height, the Nether's roof rule, limits, lifetime | new `tools/compare_haze_table.py`, which reads the pack's emitters and particle files for 26.4.1 and the table in `Haze.java` | 11 hazes, 126 values, 0 different |
| Sandstorm, grains, tumbleweeds, rain rings, rain drops, bubbles | every number in the pack's files for 26.4.1 looked for in the mod's code | all found but four, which the mod writes in another form, each read by hand: `4.5 * q` and `5.5 * q` are `(i - 0.5) * step`; `r.rand(0.68, 0.84)` is `0.68 + 0.16 * random`; the ring's height `0.405` above the middle of the block is `+ 0.905` |
| Files taken over as they are (textures, sounds, particle files, the rain look, the bubbles, the settings for Atmospherics) | byte comparison with the pack's file of the same name | 33 identical; the eight rain ring pictures equal the eight frames of the pack's sheet; `dust.png` equals the pack's `grain.png` |
| Texts | the 578 texts whose key the pack also has, in 17 languages | 561 identical; the 17 others are the End Veil description, which names no Minecraft versions in the mod |
| Haze ring settings | `haze.json` against the pack's | identical until this change; now different in the five numbers above, on purpose |

What this comparison is not: the sandstorm's and the rain's formulas were not worked out again from the pack's
expressions (their numbers were only looked for; `TestDust` and the two shader tests cover them as before), the
mod's dust and haze shaders are its own and were not compared pixel by pixel with the pack's Polytone-based ones,
and nothing here ran in the game.

**Where the mod differs from the pack on purpose or still lacks something**

- The haze ring at dusk and dawn (above) and the End flash behind the veil: asked for on 26 December. The flash was
  changed again the same afternoon, and a second nebula added below the horizon (section "No resource packs; End
  Veil's lower nebula and flash").
- The pack's band of fog colour at the horizon and its number and size of stars were missing here; they are in the
  mod since the afternoon (section "Horizon band, stars, fade over time, tumbleweed").
- End Veil's star tables are tiled 32 by 32 where the pack's are 64 by 64; the picture is the same.
- End Veil's pillars of light are the mod's own since 26 December (next section).
- A haze puff is the haze of the biome it stands in; the pack's keeps the colour of the block it started from, up
  to 30 blocks back along the flight. Asked for on 26 December after blue puffs in the Nether's red biomes
  (`Haze.placed`, checked in `TestHaze`). A puff whose place has no haze, or a haze of another family, is not
  started.
- The Nether's and the End's haze puffs are drawn at 85 % of the pack's opacity (26 December, next sections).
- The End's haze puffs take three tenths of an End flash's light, not all of it (26 December, next sections).
  Whether the pack's puffs flare in a flash was not looked at.
- The pack's cloud blur exists only for Minecraft 26.1.2 and 26.2 and is not in the mod.

### End Veil's beams: soft curtains of light (26 December 2026)

Asked for in three steps the same morning. First, with a screenshot of the End sky: "wide and soft and drift
slowly, changing with and height slowly" (written as 21 wide pillars, test build 9). Then "they are too long, the
maximum lenght could be about 30 degrees up and 30 down". Then, the screenshot being from the shader pack
Complementary Unbound: "A version but should look closer to unbound", A being a picture on the sky shaped by noise.

How that pack does it, read in its r5.10.1 (`shaders/lib/atmospherics/volumetricLight/enderBeams.glsl`): its beams
are volumes of light in the world, found by walking along each pixel's view ray; noise over the world's ground plan
says where columns stand, stronger noise stands taller, and the noise slides slowly. Its licence (Complementary
License Agreement 1.8) reserves all rights outside its grants, so none of its code or textures is in the mod; only
the idea was taken, for a picture on the sky.

The mod's beams now (`evCurtain` and `evPillars` in `end_veil_sky.glsl`): three curtains of light over each other,
a broad, a middle and a fine one. For each, the shader's own smooth noise around the horizon says where light
stands and how strong; a column is as long as its light is strong, the strongest of the broad curtain ending 30
degrees above and below the horizon; a second, finer noise draws soft shafts into it. Each curtain turns around the
sky (one turn in 24,000 ticks, the middle one the other way, the fine one two turns) while its noise changes on a
rhythm of 6 minutes 40 seconds. The pack's pillars are kept behind the define `END_VEIL_PACK_LOOK` (named
`END_VEIL_PACK_PILLARS` until the afternoon, when the lower nebula came under it too).

| Check | Result |
| --- | --- |
| `tools/compare_end_veil.py`, which draws the native shader with that define | everything but the beams is still the pack's picture: 0 differing channels at 128 and at 512 pixels a face, both star forms |
| `tools/end_pillars_test.py` (software OpenGL, the whole horizon) | 7 of 7: the sky closes when the 24,000 ticks start over; no step where the angle around the sky jumps, at five times; the low sky differs between the start and a quarter of the way |
| `tools/end_flash_test.py` with the new beams | 23 of 23 |
| `TestEndVeil --shaders` | the game's shader compiler accepts the shader in both depth modes |

**Not checked:** the look in the game (software-rendered previews were looked at and sent), how close it is to that
shader pack in motion, and the cost on a graphics card: below 30 degrees a pixel now works out nine more noise
values (three curtains of two octaves and one for the shafts); above, nothing.

### Clouds in the End (26 December 2026)

Reported from test build 10 with two screenshots of one End world: clouds at 220 58 -126, none at 132 58 -92.
The cause, read in the code and the game's data, not seen in the game: the game draws clouds only while the cloud
colour is not fully transparent (`LevelExtractor`), the colour's default is transparent, and only the dimension
types `overworld` and `overworld_caves` set one (`#ccffffff`). The mod set its cloud colour by the biome at the
place, in any dimension, so a place in the End with one of the 58 Overworld biomes of the sky table (a map whose
builder painted biomes there) got an opaque cloud colour and with it clouds. In the mod since the cloud colours
came in (test build 5). Now `Sky.apply` leaves a fully transparent cloud colour alone (`Sky.noClouds`, checked in
`TestSky`). The fog and sky colours still follow the biome in every dimension, as the game's own biome colours do.
Whether the resource pack shows the same clouds in such a place is not known (Polytone's code is not read here).

### The End's fog and the time of day (26 December 2026)

Reported from test build 11 at the outer End islands (943 57 -352): the fog is not the pack's purple, and "There
should be no time of day at the end"; also a big lag on reaching the islands.

What reading gave. The pack's End fog is a fixed colour and two fixed distances (`#2c202b`, -50, 350, in its five
End biome files), and the mod's table has exactly these for the five End biomes: `TestSky` now works them out at
six times of day, also in rain, and gets the same every time. The End haze has the pack's colour, size and strength
formula. So nothing the mod does for an End biome follows the time of day. The only way its fog there can change
with the time, or be an Overworld colour, is a biome of the Overworld being named at the camera: the game names
plains for every chunk that has not arrived yet (`ClientChunkCache`'s empty chunk, read in 26.4.1), and a map can
have painted biomes. The plains row is light blue by day and follows the time.

The change: in a dimension without the Overworld's sky, a biome of the Overworld (one with a sky colour in the
table) counts for nothing (`Sky.rowIn`), and in every dimension a chunk that has not arrived counts for nothing.
There the game's own value stays for that share of the blend.

**Not known:** whether this is what he saw. The screenshot was taken standing on loaded ground, where the eight
blocks around the camera that the game blends over are loaded; if the fog is still off in the next build, the cause
is elsewhere (the Biome line of F3 at that spot, and whether `/time set` changes the fog there, would tell). The
lag was not looked into: no log or profile of it here; new chunks being made at the outer islands is a guess.

### No resource packs; End Veil's lower nebula and flash (26 December 2026, afternoon)

**Why.** In the game the rain was the game's own (test build 13). The cause, found by Hiveko: Packed Packs manages
resource pack profiles and writes the list of chosen packs. Read in the 26.4 pack: each of its eight profiles names
its packs one by one, built-in mod packs included, and none named one of the mod's, so applying a profile switched
off Rain look, the bubbles, End Veil and Sky, fog and colours together. Fabric switches a built-in pack on by
itself only the first time it sees it.

**What changed.** The four are settings in `config/atmosphere.properties` (`sky_and_fog`, `end_veil`, `rain_look`,
`bubbles`, all on at first). The four packs are gone from the jar; the pack with the settings for Atmospherics
stays, because Atmospherics reads presets from resource packs.

| Part | Before | Now |
| --- | --- | --- |
| Sky, fog and colours | the pack carried a marker file and the haze ring's `assets/sky-fade/haze.json` | setting; the ring's numbers are the mod's own file `assets/vf_atmosphere/atmosphere/haze.json`, read first while the setting is on, resource packs' `sky-fade/haze.json` on top |
| End Veil | the pack carried a marker file | setting; the star picture is made at every resource load, so switching needs no reload |
| Rain look, the streaks | the pack replaced the game's `textures/environment/rain.png` | `RainLookMixin`: where the game asks its texture manager for that picture (`WeatherEffectRenderer.prepare`, every frame), it is handed `vf_atmosphere:textures/environment/rain.png`; the snow's name passes untouched |
| Rain look, the drops | the pack replaced `particles/rain.json` | the drop's constructor hook sets one of the mod's four grey pictures at random and the colour |
| Bubbles | the pack replaced four particle files | the three bubble constructor hooks set the mod's grey bubble and the colour; a popping bubble is handed the mod's five pictures where it picks one (`<init>` and `tick`) |

A difference in behaviour: while Rain look or the bubbles are on, the mod's pictures win over a resource pack that
changes the game's rain or bubbles. Before, the higher pack in the list won. And a resource pack's haze ring file
now always lies above the mod's.

| Check | Result |
| --- | --- |
| `TestWater` (new) | passes: the four settings are on at first; the rain picture is exchanged for the game's rain only, with the setting on and without the Polytone pack; a popping bubble's picture number equals the game's formula for lifetimes 1 to 8; the files lie under the mod's name and nothing under `assets/minecraft`; one pack folder is left |
| `TestWater`, the game's code (26.4.1) | `WeatherEffectRenderer.prepare` asks `TextureManager.getTexture` twice, for `RAIN_LOCATION` then `SNOW_LOCATION`; `BubblePopParticle` calls `setSpriteFromAge` once in `<init>` and once in `tick`; `SingleQuadParticle` has `setSprite(TextureAtlasSprite)` |
| The 26.4 pack's other mods, 144 jars read (26 Dec) | none mentions `BubblePopParticle`. Five hook `WeatherEffectRenderer`: Flashback, Tweakeroo and MoreCulling in `extractRenderState`; Iris the vertex format and the `prepareInstances` call in `prepare`, and `render`; Presentation Tweaks 1.0.0 `prepareInstances`. None hooks the two `getTexture` calls |
| `TestSky`, `TestEndVeil` | pass with the haze ring file at its new place and End Veil as a setting |

**End Veil: a second nebula below the horizon.** Asked for: "i would like to see nebulae at the bottom hemisphere as
well". First written as the same kind of band as the one above, on a wavy line of its own. After the preview:
"the southern nebulae follows very similar sinus like pattern as the northern one. it should be more spread out to
cover bigger part of the hemisphere" (patches over the whole lower half, test build 14). After that build: "I was
wrong with so much nebuale on the southern. Make it much less, spread a bit more evenly and more just at the
bottom and not close to the horizon (0 degree)". Now it is a thin, fairly even scatter around the point straight
below: a slow noise of its own says where it is a little denser, the dust fields the shader works out anyway give
it its fine structure, and its colour swings between the same two tints by that noise, not by the direction around
the sky (which has no meaning straight below). It is about half as strong as in build 14, begins 20 degrees below
the horizon and is at full strength from 50 degrees below. Cost: two more noise values per pixel from 20 degrees
below the horizon downwards, none above that.

**End Veil: the flash.** Asked for in three messages: "end flashes should be stronger, more purple and light up the
nebulae strongly before them"; then "if the end flash is behid the nebula, you do not need to drow the flash. you
need to redrow that part of the nebual with strong light like the cluds during sunrise"; then "only in the circle
of the flash". So: the light is purple (152, 66, 235 where the game's picture is 123, 91, 147) and stays inside the
flash's circle, with the falloff of the game's picture. Behind a nebula the flash itself is not drawn and that part
of the nebula is drawn in strong light, thick parts in their own colours, thin parts and edges in a light purple,
gaps dark. In open sky the flash shows, with three times the light before the holding back below white. What counts
as open sky goes by the nebula's smooth outline, so a gap inside a nebula does not let the flash through and the
flash fades out evenly towards a nebula (a first form that went by the nebula's fine structure drew outlines).
`evVeil` now also returns the amount of nebula and that outline.

| Check | Result |
| --- | --- |
| `tools/compare_end_veil.py` (define `END_VEIL_PACK_LOOK`) | still the pack's picture without a flash: 0 differing channels at 128, 512 and 1024 pixels a face, both star forms |
| The new shader against the one before today (0e6db5a), whole sky, no flash | from 20 degrees below the horizon upwards not one channel differs; below that the sky changes, as meant |
| The lower sky over the clock | closes when the 24,000 ticks start over (largest difference 1 level of 255); differs by 4 levels on average after a quarter |
| `tools/end_flash_test.py`, rewritten | 32 of 32: a flash only adds light; under 1 % of the pixels near white; nothing 45 degrees away but single-pixel rounding; half the strength a quarter of the light. The flash function by itself: purple and more blue than the game's in open sky; nothing at all through a gap of a nebula; a nebula ever brighter from thin to thick; an even fade towards a nebula's outline; the game's falloff |
| `tools/end_pillars_test.py` | 7 of 7 |
| `TestEndVeil --shaders` | the game's shader compiler accepts the shader in both depth modes, both star forms |

**Not checked:** anything in the game. Not on a graphics card: the rain picture's blur setting on a picture under
the mod's name, the grey pictures in the particle atlas (the mod's dust and rain ring pictures get there the same
way and were seen in the game), the hooks loading beside the pack's other mods, and the look of the nebula and the
flash (software-rendered pictures were looked at and sent). The tooltip of Sky, fog and colours still says the haze
ring needs Presentation Tweaks, which has not been true since 25 December; not changed, since a changed text needs
all 17 languages.

### End haze in an End flash (26 December 2026, after test build 15)

Seen in the game, with a screenshot of a bright magenta bank over the end stone: "The end gound puffs can besome too
strong during flashes."

Why, read in the game's files (26.4.1): the End has sky light (`has_skylight` in its dimension type) with a sky
light factor of 0, and a flash adds its strength to that factor (`LightmapRenderStateExtractor`). In the light map
shader a block under open sky then goes from the End's ambient colour (0.25, 0.28, 0.25) to that plus the End's sky
light colour (0.67, 0.38, 0.80) at a full flash: about four times as bright, and magenta. A puff multiplies its pink
by the light at its place, so it took all of that.

Now (`haze.vsh`, `END_FLASH_SHARE` 0.3): an End puff's light is three tenths of the way from the light at its place
without sky light to the light with it. Outside a flash the two are the same, so nothing changes then; at a full
flash under open sky the puff's light is about (0.45, 0.39, 0.48) where it was (0.92, 0.66, 1.0), before the
brightness setting. Other hazes are untouched.

| Check | Result |
| --- | --- |
| `tools/haze_shader_test.py` | 116 of 116: an End puff shows 0.3 of the sky's part of a test light and all of the block's; without sky light it is unchanged; the hazes numbered 0, 4, 6 and 10 show all of the sky's part |
| `tools/resident_buffer_test.py` | 12 of 12 |
| `TestHaze --shaders` | the game's shader compiler accepts the haze shader in both forms and both depth modes |

**Not checked:** the look in the game; whether 0.3 is the right share is for the eye.

### Nether and End haze at 85 % opacity (26 December 2026)

"the puffs are a bit stong overall. This is true for end and nether puffs as well. Can you reduce the opacity a
bit, like 15%?" In `haze.vsh` the strength of a puff of the five Nether biomes and of the End is multiplied by
`NETHER_END_OPACITY` 0.85 after it has been worked out from the pack's numbers, which stay as they are (so
`tools/compare_haze_table.py` still finds all 126 values equal to the pack's). The Overworld's hazes (pale garden,
swamp, mangrove swamp, sulfur caves, ice caves) were not named and are unchanged.

| Check | Result |
| --- | --- |
| `tools/haze_shader_test.py`, its expected strength with the same factor for hazes 0 to 5 | 116 of 116; a Nether wastes puff that had opacity 0.434 has 0.368, an End puff 0.287 where it had 0.338; pale garden and ice caves as before |
| `tools/resident_buffer_test.py`, `tools/compare_haze_table.py` | 12 of 12; 126 values, 0 different |
| `TestHaze --shaders` | the game's shader compiler accepts the shader |

**Not checked:** the look in the game.

### Sky, fog and clouds of plains in every biome (26 December 2026, found after test build 16)

Reported with a screenshot from a pale garden (blue sky, where the game and the mod's table both give grey) and one
from the desert: "sky an (potentiall haze ring) colors dont work at all. Also, cloud opacity does not change in
desert." Measured in the two pictures: clear sky 99, 163, 238 and 107, 175, 253. The table's row for plains is 101,
171, 252; for the pale garden 169, 169, 169; for the desert 174, 208, 235. So the table was applied, with the row
of plains, in both.

**Cause, in the mod since the sky first went in (8add112, test build 5).** Biomes lie on a grid of four blocks. The
game's own blend between biomes (`SpatialAttributeInterpolator.sampleBiomes`, read in 26.4.1) divides the place by
four, lets `GaussianSampler` name grid cells around it, and asks each cell at four times its number plus two. The
mod handed the sampler the place undivided and then multiplied the cells by four, so it asked for the biomes at four
times the player's coordinates. Away from the world's middle no chunk is loaded there, the game answers plains for
such a place, and the mod took the plains row. Where a value is not blended (the lookup at a single block) the place
was right.

**What this explains from earlier the same day.** Clouds and the Overworld's dusk fog in the End (plains at four
times 943, -352), and why no cause was found for "an Overworld biome in the End". The fix of test build 12 (no
Overworld row in a dimension without the Overworld's sky) then hid the plains colours in the End, so the End's fog
since build 12 was the game's own, not the pack's. Its second half, "a chunk that has not arrived counts for
nothing", never did anything: it asked the client world's `hasChunk`, which answers yes for every chunk
(`ClientLevel.hasChunk` is a plain `return true` in 26.4.1).

**Now.** `Sky.cells` does what the game does (the place times 0.25, each cell's middle block). `Sky.arrived` asks the
chunk source, which knows. With this the End's biomes get the pack's fog (`#2c202b`, start -50, end 350) for the
first time since build 12.

| Check | Result |
| --- | --- |
| `TestSky`, new: the blocks asked for five places, among them the two of the screenshots and one 54,000 blocks out | 216 blocks each, every one within 14 blocks of the place along each axis and the middle block of a grid cell; the weights' middle lies within half a block of the place |
| `TestSky`, the game's classes | `sampleBiomes` loads 0.25 and its cell function calls `QuartPos.toBlock` three times, each followed by plus two; `ClientLevel.hasChunk(int, int)` is `return true`; `ChunkSource.hasChunk(int, int)` exists |
| All six test programs | pass |

**The Nether, checked on request ("check nether biome detection as well").**
- The haze: every lookup is `level.getBiome` at a block position with its real height (the Nether's biomes change
  with height), for the block a puff starts from and for the place it is put, so the right biome is found. Its two
  "has the chunk arrived" checks asked the always-yes `hasChunk` too and now ask the chunk source. The second one
  mattered a little: a puff placed into a chunk that was not there was dropped (the game names plains, which has no
  haze) where the comment said it stays.
- Sky, fog and colours: the Nether went through the same wrong lookup, so its five biomes never got the table's
  fog. Until build 11 they got the plains row (not seen in the game as far as known), since build 12 the game's
  own fog. With the fix they get the pack's: nether wastes 112, 16, 7 (the game's 51, 8, 8), crimson forest 135,
  18, 7 (51, 3, 3), warped forest 41, 20, 47 (26, 5, 26), soul sand valley 14, 94, 90 (27, 71, 69), basalt deltas
  131, 115, 99 (104, 95, 112), fog from -50 to 325 blocks where the game's is 10 to 96, the same at every time of
  day. The End's: 44, 32, 43 from -50 to 350 (the game's 24, 19, 24).
- The haze ring and the rain's colours look up the biome at a block position and were right.

**Not checked:** anything in the game. **Found and not changed:** the same always-yes `hasChunk` is asked in
`GroundEmitter` (once) and `AirDust` (four times), where it was meant to skip chunks that have not arrived; those
checks do nothing today.

## Horizon band, stars, fade over time, tumbleweed (26 December 2026, after test build 17)

Every number of the resource pack was compared with the mod once more on request. Four differences nobody had asked
for were then brought in line. **Nothing of this has run in the game yet.**

1. **Horizon band** (`SkyBand`, `sky_band.vsh/.fsh`). The game's sky disc is drawn with a pipeline of the mod: flat
   sky colour, fog colour only in the lowest 10 degrees, up to 28 in the red dusk and dawn, the disc's edge 0.2
   degrees above the horizon where the game's is at 1.8. The game's shader mixes the fog colour in over the whole sky
   (at 12 chunks still 31 % at 20 degrees). The time of day's share of the red dusk travels in the draw's model
   offset, which the game leaves empty there. Drawn while "Sky, fog and colours" is on, not with an Iris shader pack.
2. **Stars** (`Stars`). A star field of the mod's own, 2,996 rolls and 70 % of the size, handed to the game's star
   draw while the same setting is on. The game's field is not touched.
3. **Fade over time** (`Sky.Fade`). The seven values the camera sees go 63 % of the way to a new value in 0.65
   seconds, 95 % in two. The first values in a world, and a changed setting, show at once; the lightning flash is
   added by the game after this and stays sharp. **The length is not the pack's:** Polytone has a setting for it whose
   value is not known here, so the one from Vanilla Finest's settings for Atmospherics is used (0.649). It also means
   that `/time set` now sweeps over instead of jumping.
4. **Tumbleweed**. The pack uses the game's model `block/cross`, whose planes are 1.27 times as wide as high; the mod
   drew squares. A particle can only be drawn as squares, so each plane is now two of them, overlapping in the middle
   with the same part of the texture: 8 squares a bush, at most 8 bushes.

| Check | Result |
| --- | --- |
| New `tools/compare_sky_band.py`: the pack's sky shader and the mod's, drawn by a software renderer from four camera angles, with three fog colours, at 15 times of day | 180 pictures, largest difference 0.0001 of 255 |
| `TestSky`: the band's pipeline against the game's for the sky disc | equal in everything but the shaders and the name; the game's shader compiler accepts it in both depth modes |
| `TestSky`: the star field | with the game's numbers byte for byte the one the game's own method builds; with the pack's 1,553 stars (the game: 780, all kept), sides 0.21 to 0.35 |
| `TestSky`: the fade | 63 % after 0.65 s in 1, 7, 13 or 60 steps; never past the target; arrives; a slowly moving target is followed |
| `TestSky`: the four new hooks | each target is in `SkyRenderer` as often as the hook expects |
| `TestDust`: the tumbleweed | width, height and texture places equal those of the game's `block/cross` file |
| All six test programs, the haze, flash and light curtain checks | pass |

Still different from the pack, known and not changed: puffs beyond 32 blocks and the game's Particles setting (the
pack's haze follows both), the player's speed on the ground (the mod measures the way really moved: more haze and
dust while sprinting), a puff's rise and the smoothing of its picture.

## Everything on the graphics card that is there in the pack (26 December 2026, after test build 18)

Asked for in two steps: less work per tick in the sandstorm, then "do everything on GPU that was GPU based in
Polytone", exactly as there. **The new code has not run in the game yet, and no frame times were measured.**

The pack has ten kinds of particle of its own. Seven are Polytone GPU particles: open and sheltered dust in the air,
Nether haze, End haze, Overworld haze, Overworld mist and rain rings. Until now the mod drew the dust this way, kept
the haze on the processor and sent all of it to the graphics card on every tick, and made the rain rings as
particles of the game, which put two squares a ring together on every frame. Now all seven work like the dust:
written once, sent once, aged and drawn by the shader. The three others (storm grains, ground grains, tumbleweeds)
collide with blocks; they are ordinary particles in the pack and here, and AsyncParticles (26.4.5.1-alpha.1, read from
its classes) ticks them on its threads and draws the two kinds of grains on the graphics card.

1. **One store, one buffer class, one way to draw** (`SpawnStore`, `SpawnBuffer`, `SpawnDraw`; `HazeRenderer`,
   `RainRingRenderer`, `DustRenderer`). A spawn carries its time of birth; only new ones are sent.
2. **Rain rings** have a shader of their own (`rain_ring.vsh/.fsh`) and the pack's picture with the eight steps. The
   particle class and its eight pictures in the particle atlas are gone.
3. **Drawn at the end of the game's main stage** (`MainStageMixin`), where Polytone draws its GPU particles: after
   water also with Improved Transparency, which draws see-through things in a pass of its own after the main one.
4. **The search runs beside the client tick** (`SpawnWork`), for the haze as well.
5. **Grains** work out collisions with full blocks themselves and look their light up once a tick.

**Brought in line with the pack on the way.** The haze follows the game's Particles setting and starts no puff more
than 32 blocks from the camera; its puffs rise 0.002 blocks a tick (they rose 0.001) and drift by both of the pack's
speeds; its picture is not smoothed. Haze and dust go by the player's speed as the game keeps it, not by the way
really gone, so there is less of both while running on the ground. Light is taken from the light map without
blending. These were points 5 to 7 of the comparison after test build 17.

**Taken back.** The commit before this one had bought speed with small differences: no grains from sand under glass,
fences or cactus, grains flying through ladders and heads high on a wall, light every second or fourth tick, a storm
grain in the colour of the biome below it, dust not started under a glass roof. All of that is the pack's rule again.
What is left: storm and ground grains and tumbleweeds start one tick later than with the pack.

Different on purpose, as before: the Nether's and the End's puffs at 85 %, the End's puffs with 0.3 of a flash's
light, and a puff is the haze of the biome it stands in.

| Check | Result |
| --- | --- |
| New `tools/compare_particles.py`: the pack's own shaders for rain rings, haze (all 11 biomes) and dust, and the mod's, drawn from the same 400 random particles with the same light, fog and blending; the two changes on purpose put back | 156 pictures. Rings and dust: largest difference 0.011 of 255. Haze: largest 0.66 of 255 in single pixels, mean at most 0.008 |
| `tools/compare_haze_table.py`, now with rise and drift | 148 values of 11 hazes, 0 different |
| `tools/resident_buffer_test.py`: the buffer that stays on the card against blocks written on every frame, wherever a ring starts | 30 of 30 the same bit for bit: dust, haze, rain rings |
| `tools/haze_shader_test.py` | 116 of 116 |
| `TestStorm`: collisions against the game's `Entity.collideBoundingBox`, with ladders, slabs, fences, cactus, glass, also from inside a block | 400,000 cases, 113,976 with a hit, equal to 0.0000001 blocks |
| `TestStorm`: starts against the pack's rule worked out block by block | 37.9 ground grains a tick (rule 37.9), 28.7 storm grains (29.0); 111.2 rain rings on a sea (112.0 without the 32-block limit) |
| `TestStorm`: the three buffers after each of 400 ticks with walking, a fast flight and left-out frames | hold what the store holds, bit for bit; a second frame of a tick sends nothing |
| `TestStorm`: the hooked method | exists once, one return, after both ways of drawing see-through things |
| `TestHaze`: mist puffs a tick with Particles on All, Decreased, Minimal | 3.18, 2.14, 0.22 (rule 3.19, 2.13, 0.21) |
| `TestHaze --shaders` | the game's shader compiler accepts all six pipelines in both depth modes |
| All seven test programs | pass |

Not compared: how the grains of one dust spawn are scattered (a formula of the mod's own), and the strength below
which Polytone drops a pixel of a ring or grain, which is not known here (the mod: 0.004, the least the pack's shaders
allow).

Times for one tick in a test world of real chunks, without the game, on the Linux machine the mod is written on
(2 cores, JDK 25), medians of 4,000 to 6,000 ticks:

| Work | Test build 18 | Now |
| --- | --- | --- |
| Thunderstorm in a desert, client thread | 0.28 to 0.29 ms | 0.015 ms, and 0.10 ms on the background thread |
| The same: ticking about 3,500 grains, on one thread | 1.9 to 2.0 ms | 0.42 ms |
| The same: sent to the graphics card | 199 KB | 2.3 KB |
| End haze, client thread | 0.15 ms | 0.001 ms, and 0.06 ms in the background |
| Rain on a sea, client thread | 0.15 ms, and 1,220 rings to tick and to put together on every frame | 0.002 ms, and 0.07 ms in the background |

## /tick freeze (26 December 2026, after test build 19)

While `/tick freeze` holds the world, the game's falling rain, its splashes and its particles stand still (read in the
26.4.1 classes: the rain goes by the world's game time, the partial tick stays at 1, the weather tick and the particle
engine are left out). The mod went on: dust, haze and rain rings flew, and storm grains, ground grains and tumbleweeds
waited in the particle engine's queue and came all at once afterwards. Now the mod's count of ticks stands as well and
nothing new starts, so everything goes on from where it was. `/tick step` moves it tick by tick. The dust,
or all haze, still goes at once when it is switched off in the settings; grains already in the air stay. `/atmosphere
test` waits.

What the resource pack does with `/tick freeze` is not known. `TestStorm` checks the standing clock of the store and
the waiting frame time test; **not tried in the game yet.**

## The new name (26 December 2026)

Name, id, folders, text keys, commands, settings file, code package and jar. The pictures, sounds, shaders and numbers
are the same files as before. Two places keep `vf_atmosphere` on purpose: the marker file by which the mod recognises
the Atmosphere resource pack, and `provides` in `fabric.mod.json`, so that Fabric Loader starts only one of the two when
the old jar is still there. `TestWater` checks the take-over of the settings file. **Not tried in the game yet.**

## Thinner clouds, and faint ones in the desert and the badlands in every weather (26 December 2026, evening)

Asked for by Hiveko: "i want all clouds to be 20% less opaque, and in the desert rain and thunder should have the same
opacity as clear weather"; asked about the badlands: "yes, like the desert. wooded badlands is different". Both differ from the resource pack on purpose.

- Both cloud shaders end with the opacity times 0.8, also where the sun's glow makes the clouds denser.
- The number in the cloud colour is 19 (a quarter of the opacity) in every weather in the desert, the badlands and the
  eroded badlands. The wooded badlands keep the pack's ordinary clouds.
- That number also told the light on the clouds how much it rains. The mod now hands the pack's number to the light
  separately (`cloud_light` in the table, `RainNumber` in the shader), so the glow still goes out in the rain there.
- With Soft clouds and the light both off the game draws its own clouds; those are not changed.

| Check | Result |
| --- | --- |
| New `tools/cloud_opacity_test.py`: the pack's shaders and the mod's drawn from the same values, both shaders, six strengths of rain, four sun heights, ordinary clouds, faint clouds and a biome without a value of its own | 144 pictures: same colours, opacity 0.8 of the pack's, the faint clouds the same in every weather |
| `TestSky`: the number of the three biomes at 21 strengths of rain and four times of day, the light's number against the pack's formula, and the wooded badlands | 19 everywhere; the light's equal; the wooded badlands 64 to 200 as in the pack |
| Table against the pack's | only the cloud colour of the three biomes differs |
| All seven test programs | pass |

**Not tried in the game yet.**

## A longer change from orange to red, and a red side that sinks (26 December 2026, 19:21)

Asked for by Hiveko after comparing drawn pictures of his desert sunset: "can you produce a longer transition from orange
to to red, and lower the red haze height gradually", then "lets do the 2nd one with my colors". Not tried in the game yet.

| Direction at sunset | Ring's top before | Now | Orange before | Now |
| --- | --- | --- | --- | --- |
| West, the sun | 45 degrees | 45 | all | all |
| Northwest | 45 | 39 | 71 % | 82 % |
| North and south | 45 | 26 | none | 42 % |
| Northeast | 45 | 18 | none | 9 % |
| East | 45 | 16 | none | none |

At sunrise the same, turned round. The red band of fog colour in the sky behind the ring keeps a quarter of its rise
opposite the sun, by the same curve; without that a dull red strip would stay above the low side. Colours, strength
and times are unchanged. By day, at night and in rain nothing changes, apart from the orange of the early morning
(until tick 1100), which reaches round further too.

| Check | Result |
| --- | --- |
| `tools/haze_ring_test.py`, new: the mod's shaders drawn all the way round, against a calculation of its own | at most 2.3 of 255 off, 0.09 on average; no seam; sunrise is the sunset turned round |
| `tools/compare_sky_band.py`: the band without a direction against the resource pack's | 180 pictures, equal |
| `TestSky`: both heights at three strengths of the red, in two biomes, in rain and for a file without `top_away`; the sun's side; the mesh; both pipelines through the game's shader compiler | pass |

The meshes have 48 pieces around in place of 16, so that the curved top edge shows no corners: 288 triangles a band.

After test build 21 (19:31, "big improvement. i think the red part can go even a bit lower"): the top opposite the sun 10
degrees in place of 16, so northwest 38, north and south 22, northeast 12, and the red band of fog colour behind it keeps
nothing of its rise there, which leaves the 10 degrees it has by day. Lower than that the fog's band would show above the
ring. The same checks pass.

After test build 22 (19:42, "we can try 65, but the gradient should be smoother from bottom up. I see a sudden chenge at
arouznd 15-20 degrees"): the top towards the sun 65 degrees in place of 45, so northwest 53, north and south 29, northeast
13, opposite 10 as before. The sudden change was the fog colour's band behind the ring: solid up to 12 degrees and gone by 28, a dark red that showed
through where the ring gets thinner. Behind the ring it now fades from the horizon up. The ring's own opacity fades evenly by
angle in the red dusk and dawn (before: by height on its cylinder, which keeps a high ring solid far up), and the meshes have
12 rows in place of 3, so the curve has no corners. By day and at night the ring differs by the finer rows only. With the
ring switched off the red band is the resource pack's again, the same height all the way round.

`tools/haze_ring_test.py` now also checks that from the horizon up the sky only gets lighter: 1.2 of 255 at the most
the other way. Calculated for the same sky, test build 22 had a strip 15 of 255 darker than the sky below it.

## The clouds at sunset as bright as at sunrise (26 December 2026, 19:56)

Hiveko, with test build 23: "is it possible that the sunset cloud highlight is not as strong as sunrise?" It was, and
the light is not the reason: it depends only on the height of the sun. About half of a cloud's colour is the fog colour,
and that is not the same on both sides of the day.

- The red fog #6B2B2B comes in from 12000 to 12375, with the sun still 12 to 6 degrees up. In the morning it is gone by
  23500, with the sun 4.5 degrees up.
- Towards the sun the game mixes its sunrise and sunset colour into the fog colour
  (`AtmosphericFogEnvironment.getBaseColor`). Between 23100 and 23950 the pack replaces that colour with the orange
  #FF9B00; in the evening it stays the game's darker one.

`CloudFog` now works out, for the ticks 6000 to 18000, the fog colour that the game would have at the morning's tick with
the sun at the same height (36000 minus the tick), in the same biome and weather and looking the same way, and hands the
difference to the cloud shaders (`CloudFogShift`). Sky, fog and haze ring keep their colours. With "Sky, fog and
colours" off the fog is the game's own, which is a mirror, and nothing changes. After sunset (from about 13200) the
clouds also darken as late as they get lighter in the morning, so they stay a little redder for longer.

Brightness of a cloud's underside in the jungle, of 255, looking at the sun with 16 chunks of render distance, before it
is blended with the sky (worked out from the shader and the game's fog code, not measured in the game). The new evening
is the morning's to within 1.

| Sun | Tick | 10 degrees from the sun | 30 degrees | 60 degrees | Away from it |
| --- | --- | --- | --- | --- | --- |
| 6 degrees up | 12400 | 243, now 251 | 174, now 202 | 143, now 172 | 134, now 164 |
| 3 degrees up | 12600 | 251, now 250 | 180, now 200 | 140, now 161 | 132, now 153 |
| on the horizon | 12800 | 217, now 220 | 156, now 160 | 130, now 135 | 125, now 130 |
| 10 degrees down | 13400 | 55, now 61 | 55, now 61 | 55, now 61 | 55, now 61 |

| Check | Result |
| --- | --- |
| `TestClouds`: the mod's fog, glow and sky values for both moments through the game's own `AtmosphericFogEnvironment`, 58 biomes, five kinds of weather, the whole day, four ways to look and render distances | 167,040 cases: the evening's fog colour plus the shift is the morning's to within 0.84 of 255 (the game rounds colours to whole steps); from 18000 to 6000 the shift is nothing |
| The same darkened (bottom of the world, boss) and with night vision at 0.3, 0.8 and 1 | the shift goes the same way |
| `TestClouds --shaders` | the four cloud pipelines and their block of values are accepted by the game's shader compiler |
| `tools/cloud_opacity_test.py` | both cloud shaders draw the shifted colour as if the fog had it; nothing changes while the game's fog is off (F3 + F); without a shift the 144 pictures are as before |

Not run in the game yet. If the calculation fails there, the clouds keep the fog's own colour and the log has one line.

## RTX 5090, Minecraft 26.4.1

Ran the client with Fabric Loader 0.20.1, Fabric API 0.170.0+26.4.1, Sodium 0.9.4 and AsyncParticles 26.4.2.0 on Windows, NVIDIA driver 621.47. An isolated test client created a fresh flat world for each run. No Iris, Polytone, custom shader pack or full modpack was loaded. The offline test profile logged expected account and Realms errors.

Both timed runs used a 3840 × 2160 window, VSync off, uncapped frame rate, inactivity limit set to Minimized, render distance 6 and simulation distance 5. The camera faced a sandstone corner, a fence and slabs. Rain was requested and 30 vanilla flame particles were emitted per tick during the test. Async weather and AsyncParticles GPU acceleration were enabled. The test client captured a screenshot during each of the first two legs.

| Backend / async tick | Leg | Frame p50 / p95 / p99, ms | Atmosphere CPU tick p95, ms | Frames sampled |
| --- | --- | --- | --- | --- |
| Vulkan / SPLIT | 1 GPU | 0.39 / 0.79 / 1.08 | 0.093 | 27,435 |
| Vulkan / SPLIT | 2 Hybrid | 0.35 / 0.72 / 1.03 | 0.147 | 29,881 |
| Vulkan / SPLIT | 3 Hybrid | 0.34 / 0.70 / 1.02 | 0.123 | 30,536 |
| Vulkan / SPLIT | 4 GPU | 0.35 / 0.69 / 1.07 | 0.085 | 29,799 |
| OpenGL / SEQUENTIAL | 1 GPU | 0.50 / 0.78 / 1.12 | 0.104 | 22,324 |
| OpenGL / SEQUENTIAL | 2 Hybrid | 0.44 / 0.76 / 1.00 | 0.134 | 24,500 |
| OpenGL / SEQUENTIAL | 3 Hybrid | 0.44 / 0.77 / 0.98 | 0.131 | 24,630 |
| OpenGL / SEQUENTIAL | 4 GPU | 0.44 / 0.83 / 0.98 | 0.088 | 24,501 |

Every leg averaged 3,452 submitted grains. Timings are world render callback intervals, not GPU timestamps or isolated draw costs. Compare modes **within a run**. Backend and async tick policy varied together between runs. GPU mode used less client tick time. Hybrid had similar or slightly shorter median frame intervals. The stationary view favours hybrid's collision cache. These runs cannot establish a winner for flight, a full pack or another GPU.

The Vulkan SPLIT run also exercised rapid mode switching, teleports, a resource reload and a Nether round trip. Three shorter smoke tests switched through GPU, hybrid, natural and off with the following configurations. All five clients exited normally with no observed Atmosphere rendering or AsyncParticles tick failures.

| Backend | AsyncParticles tick | AsyncParticles GPU acceleration |
| --- | --- | --- |
| OpenGL | SPLIT | off |
| Vulkan | DISABLE | on |
| Vulkan | mod absent | n/a |

## Reproduction and parity

Run `java Build.java` for the CPU fixture. It checks mask layout, collisions, frame isolation, benchmark sampling and hybrid caching against a full trajectory replay.

The optional `tools/CheckGpu.java` test (removed with the rewrite of 25 December, like `TestStorm`) used OpenGL transform feedback. Compile it after the main build with `build/classes`, `build/tests`, LWJGL core, GLFW and OpenGL 3.4.1 on the classpath. Run `vf.atmosphere.CheckGpu` with those dependencies, its output directory and platform native jars. On macOS use the JVM first-thread flag. It adapts the built-in vertex indices to desktop GL naming and exposes two additional outputs from the original shader. It compared 322,601 endpoint pairs and opacity values to hybrid results exactly on the RTX 5090, including changes to grid origin and obstacles.

## Creative compatibility smoke test

The separate Creative test instance ran at 3840 × 2160 on Vulkan and the RTX 5090. It included 143 enabled profile jars and one test probe. Fabric reported 281 loaded mods, including nested components. The pack's memory check stopped the first launch at 7 GB. The copy completed the script and shut down with a 12 GB heap. This records the successful test setup, not a minimum memory requirement for Atmosphere.

The test used the same Atmosphere jar as the installed 26.4.1 Creative test profile. The SHA-256 was `ad1ab27cc6eb534a3c72cd45b850ff56e260e011f89161a405a7b0c0b088b67b`.

The setup included AsyncParticles 26.4.2.0 in SPLIT mode, GPU acceleration, async weather and light caching enabled, and a particle limit of 8,192. Atmospherics 2.6.9, Skyboxify 3.6.2, Sodium 0.9.4 and Iris 1.12.5 were present. Shader packs were disabled. The pack's Atmospherics and AsyncParticles compatibility fixes were active.

The script requested rain and vanilla flame particles and switched through GPU, hybrid, natural and off. This was a short coexistence check. The timed four-leg benchmark, sustained flight, visual comparison and active shader test in Creative are still open.

## Nether haze and flight reference

The first [Nether pack experiment](https://github.com/Hiveko75/vanilla-finest-atmosphere/commit/58c9c402) used a standalone RTX 5090 OpenGL fixture at 1080p with 24 seeded layouts per case. The linked commit identifies the reference pack. The experimental variant reduced puff probability, increased additive strength and capped movement-related spawns. These are isolated haze draw times for simulated Nether wastes.

| Scene | Original ms | Experiment ms |
| --- | ---: | ---: |
| Stationary, 50% air | 0.1304 | 0.0763 |
| Above the bedrock roof | 0.0560 | 0.0319 |
| Flight at 1.15 blocks/tick, 50% air | 0.0891 | 0.0513 |
| Open cavern, 95% air | 0.2225 | 0.1411 |
| Flight at 1.15 blocks/tick, 95% air | 0.1684 | 0.0950 |
| Flight at 2.5 blocks/tick, 50% air | 0.0745 | 0.0436 |

In open flight, mean red-channel brightness changed from 78.97 to 79.51. In the stationary cavern, spatial variation increased and individual wisps were more distinct. Both open-flight cases exceeded 4,000 spawns over 120 ticks. Check for early replacement of live particles. The 4,000-entry reference buffer is separate from the prototype's 4,096-grain sandstorm cap.

| Reference biome | Spawn probability retained before cap | Cap per sampled block | Puff strength |
| --- | ---: | ---: | ---: |
| Nether wastes | 55% | 15% | 1.80× |
| Crimson forest | 60% | 12% | 1.667× |
| Warped forest | 80% | 13% | 1.25× |
| Soul sand valley | 65% | 9% | 1.54× |
| Basalt deltas | 60% | 12% | 1.667× |

Treat these as starting points. Two earlier 26.3 flight profiles attributed about 3.0–3.3% of sampled render-thread stacks to Polytone, with roughly 44% of those samples involving particles or emitters. This includes other effects and cannot establish the savings from replacing any single emitter.

## Sandstorm pack reference

At full storm intensity and 100% floating dust, the earlier pack experiment reduced requested groups per tick from 122 to 93.5 at rest and from 816 to 310 at 3 blocks/tick. These are expected requests before environmental rejection. Group sizes changed, so do not equate requests with visible grains or compare them directly with Atmosphere's submitted instance count.

The pack harness exercised 321 expression entries, nine CPU collision cases and sixteen sheltered-wall cases. Repeat the behaviours in the [native regression checks](ROADMAP.md#dust-regression-checks). The pack results do not validate native collisions. Sheltered dust at speed remains a priority.

## Earlier Polytone haze reference

These are historical standalone measurements of the reference pack and its optimized particle assets. Atmosphere 0.1.0 has no haze implementation. The results are useful for planning comparisons only.

The RTX 5090 OpenGL fixture used 1080p, 16 seeds, flat terrain, fixed light, a 70° field of view and forward movement at 1.15 blocks per tick for the moving case. The figures measure isolated GPU draws in milliseconds with no live world, terrain occlusion or shader pack.

| Scene | Stationary original | Stationary optimized | Moving original | Moving optimized |
| --- | ---: | ---: | ---: | ---: |
| End haze | 0.0516 | 0.0356 | 0.0315 | 0.0216 |
| Pale Garden mist | 0.0163 | 0.0126 | 0.0110 | 0.0082 |
| Mangrove mist | 0.0075 | 0.0060 | 0.0053 | 0.0042 |
| Swamp haze | 0.0088 | 0.0086 | 0.0064 | 0.0063 |

Source is the local Vanilla Finest Atmosphere particle review for pack revision [22832dd](https://github.com/Hiveko75/vanilla-finest-atmosphere/tree/22832dd07b47cfe335f7822340bb261095e97c0f). The earlier Mangrove summary paired stationary and moving baselines. Compare like-for-like columns. The optimization reduced spawn rates and increased puff strength in the first three scenes. Check visual density, especially on stacked islands and under mangrove canopy. In-game 4K haze costs remain unmeasured.

### Later pack revision

The subsequent review of [24ec0f7](https://github.com/Hiveko75/vanilla-finest-atmosphere/commit/24ec0f71eded3362423609eb36d5072e844eb31c) recorded a different tuning pass. Keep this comparison separate from the experimental table above. The later Mangrove variant increased spawn rate and puff strength.

| Effect | Previous pack ms | Revised pack ms |
| --- | ---: | ---: |
| End | 0.0515 | 0.0488 |
| Pale Garden | 0.0162 | 0.0159 |
| Swamp | 0.0088 | 0.0087 |
| Mangrove | 0.0076 | 0.0128 |

The earlier review found missing `dust_grain` and `haze_puff` shader messages while the pack was disabled. The enabled reload completed without them. Verify active packs and reload order before diagnosing a shader failure. Record the exact reference revision and its visual density for every future comparison.

## Next checks

Follow the [project roadmap](ROADMAP.md) for the full sequence and acceptance checks. Repeat the timed test in Creative and on the MacBook Air M5, then compare moving scenes separately. Record the actual resolution, caps, mode and shader configuration. Include diagonal flight through a shelter, narrow collision shapes, active Unbound EP, resource reloads, dimension changes and long-session memory and frame times. Automatic mode selection is still proposed. Compatibility has been demonstrated only for the configurations exercised above.
