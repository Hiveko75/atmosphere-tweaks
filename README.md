# Atmosphere Tweaks

Client-side mod for Minecraft Java 26.4.1, 26.3, 26.2, 26.1.2, 1.21.11 and 1.21.1 on Fabric, one jar for each. It brings the effects of the Atmosphere resource pack that
need Polytone there, without Polytone: sky, fog and cloud colours per biome, soft clouds with the sun's and the
moon's light on them, dust and sandstorms, haze in the Nether, the End and five Overworld biomes, rain rings on
water, rain and bubbles in the colour of their biome, and the End Veil sky. The amounts, speeds, colours and lifetimes are the pack's numbers; textures,
sounds, shaders and texts are the pack's files. The code is written for this mod from those numbers and from the
game's own particle code; it contains no code of Polytone.

The sandstorm was rewritten on 25 December 2026 and the other effects added the same day. Everything compiles
against the game and passes the checks listed in [TESTING.md](TESTING.md). Only the grains and End Veil have been
tried in the game so far; the haze, the sky and fog colours and the clouds have not.

See the [project roadmap](ROADMAP.md) for what comes next.

Until 26 December 2026 the mod was called Atmosphere, with the id `vf_atmosphere`. The resource pack keeps the name
Atmosphere and that id. Take the old `atmosphere-0.1.0+26.4.1.jar` out of the mods folder; its settings file is taken
over on the first start.

## What you see

- **Wind.** It blows roughly towards the west, swings slowly and gusts. Its speed is 0.12 blocks per tick in clear
  weather, 0.36 in full rain and 0.61 in a full thunderstorm, give or take the gusts. It depends only on the world's
  game time, so every player in a world sees the same wind.
- **Dust in the air.** Fine grains float around you, also in clear weather; many more in rain, most in thunder. They
  are spawned ahead of you when you move and upwind of you. Under a roof they are hidden, except those whose path
  leads from open sky under cover: they fly on until a block is in the way.
- **Storm grains.** Grains that fly with the wind 1.5 to 13 blocks above sand, red sand, terracotta, coarse dirt and
  savanna grass under open sky. A wall stops them; they slide down it and fade.
- **Ground grains.** In rain and thunder, grains hop off the same blocks in the colour of the block, fall back and
  drift on along the ground with the wind until they fade. A wall ends them.
- Grains are single pixels of a block texture. Those in the air take the colour of their biome (desert, badlands,
  wooded badlands, savanna) with a little variation. All of them are lit by the game's light and fade into its fog.

- **Tumbleweeds.** In a thunderstorm, dead bushes roll with the wind over sand and red sand in deserts and
  badlands: at most eight at a time, never two close together. They have the shape and the texture of the game's
  dead bush.
- **Wind.** A soft wind sounds in rain, a strong one in thunder; in clear weather dry grass rustles now and then.

- **Rain rings.** Where rain lands on still water under open sky, rings grow on the surface in place of the game's
  drops, more of them the harder it rains. Flowing water and waterlogged blocks get no rings. The game's drops are left
  out wherever water is on top, also on flowing water and over a waterlogged bottom slab; they stay on waterlogged top
  slabs and stairs. Different from the resource pack on purpose: there rings can also land on waterlogged blocks, and
  stairs lose the drops on their low half.
- **Rain look.** Slimmer, lighter rain streaks, and rain drops in a colour per biome (greenish in swamps).
- **Water-coloured bubbles.** Bubbles take the water colour of the biome they are in.
- **End Veil.** An End sky with drifting nebulae and twinkling stars. It is rendered natively, with its own shader pipeline, including when Essential is installed. Iris shader packs take priority. Where the resource pack has thin, low pillars of light that stay in place, the mod has soft curtains of light around the horizon: irregular columns that drift slowly, pass each other and slowly change their width and height, and end at most 30 degrees above and below the horizon. Their look follows the End beams of the shader pack Complementary Unbound; the code is the mod's own. A second, much fainter nebula lies at the bottom of the sky: a thin, fairly even scatter around the point straight below, beginning 20 degrees below the horizon; the resource pack has none there. The End's flashes are a purple light behind the nebulae, and it stays inside the flash's own circle. Behind a nebula the flash itself is not drawn: that part of the nebula is drawn again in strong light, the way clouds in front of the low sun are lit, with its thick parts glowing in their own colours, its thin parts and edges in a light purple, and its gaps left dark. In open sky the flash shows as a soft purple light, and it fades out evenly towards a nebula. The stars stay in front. The game's own flash picture, a greyish lilac that it draws on top of the sky, is left out while End Veil is on; the flash's light on the world and its sound are the game's.

- **Nether haze.** Coloured puffs in the air of the five Nether biomes, each in its own colour and strength. A
  puff has the colour of the biome it stands in, so flying from one biome into the next brings none of the old
  colour along (in the resource pack a puff keeps the colour of the place it was started from).
- **End haze.** Pink puffs two and a half blocks above end stone. They take three tenths of an End flash's light;
  with all of it they glowed far too strongly over the ground.
- **Overworld haze.** A light haze a few blocks above the ground in swamps, sulfur caves and ice caves, and a low
  mist on the ground in the pale garden and in mangrove swamps.
- The Nether's and the End's puffs are drawn at 85 % of the resource pack's opacity; the Overworld's hazes at the
  pack's.
- Haze puffs fade in and out, fade near you and far away, are lit by the game's light and fade into its fog. More
  of them start ahead of you while you move fast. While the mod Atmospherics is installed, the haze is left to it
  and the three switches are not shown.

- **Sky, fog and colours.** Sky, fog and cloud colours for every biome by time of day, rain and thunder, the fog
  distances, the brightness of the stars (also a few by day) and an orange sunrise. The sky keeps its colour down to
  about 10 degrees above the horizon and turns into the fog colour below that; in the red dusk and dawn the band
  reaches up to 28 degrees, behind the haze ring only towards the sun. There are about twice as many stars as in the plain game, each a little smaller. Colours
  and distances blend between biomes as the game's own do and follow a change over about two seconds. Left to the mod
  Atmospherics while that is installed; an Iris shader pack draws its own sky.
- **Haze ring.** A soft band of colour around the horizon, per biome. At dusk and dawn it turns red, and orange towards
  the sun. When a boss darkens the sky, the ring dims with the fog.
  It came from Presentation Tweaks (its sky fade) on 25 December 2026. Left to Atmospherics while that is
  installed. Different from the resource pack on purpose: the ring stands high towards the sun (its top at 65 degrees)
  and sinks evenly to 10 degrees on the other side of the sky, where the pack has 30 all the way round; the orange
  turns into the red over that whole half circle, where in the pack it ends at the sun's sides; and it lasts longer.
  The red runs from 11500 to 13500 and from 22000 to 24000 ticks of the day (the pack: 12000 to 13500 and 22000 to
  23500), the orange from 11300 to 13300 and from 23100 to 1100 (the pack: 11800 to 13300 and 23100 to 600). The red
  band of fog colour in the sky behind the ring sinks with it, and both fade evenly from the horizon up, where the
  pack's fog band is solid up to 12 degrees. The colours are the pack's. After sunset the ring also takes
  on the sunset glow the game mixes into the fog towards the sun, until that is gone (about 14200); otherwise the ring's
  night colour would stand in the red fog as a stripe. With the ring switched off the sky is the pack's.
- **Sun and moon in the rain.** In rain the sun and the moon stay faintly visible; in a thunderstorm they go out.
- **Sun and moon halo.** A wide, soft light around the sun brightens the sky and the clouds in front of it, and a much
  fainter one surrounds the moon. It never makes anything brighter than white, so the sun's square stays visible. It fades
  behind blocks, in rain and while the sun sets; the moon's follows its phase. There is none under water, with Blindness or
  Darkness, with a shader pack, and while the lens flare of Atmospherics (2.6.9 and newer) is on, which has a halo of its
  own. It started in a test build of Presentation Tweaks.
- **Black rain.** In the pale garden the rain and its splashes are dark grey, almost black. This and the sun and the moon in
  the rain came from Presentation Tweaks as well and work beside Atmospherics.
- **Soft clouds.** The game's clouds with soft edges and smooth sides. They are 20 % less opaque than in the
  resource pack. In the desert, the badlands and the eroded badlands they are faint, a quarter as dense as elsewhere,
  in every weather (in the pack only in clear weather). The wooded badlands have ordinary clouds.
  In the evening the clouds have the fog colour of the morning with the sun at the same height, so sunset lights them up
  as strongly as sunrise does (in the pack they are darker and redder at sunset).
- **Sun and moon light on the clouds.** The sun and the moon light up the clouds around them; less in rain. The
  light is part of the soft clouds, so those are used while it is on.

On Minecraft 1.21.11, 26.1.2 and 26.2, Atmospherics 2.6.6 passes cloud settings to its own vertex shader.
Replacing that shader would bypass those settings. While Atmospherics clouds are on, Atmosphere Tweaks
pauses soft clouds and cloud lighting. Turning Atmospherics clouds off restores your choices without a restart.

Not in the mod: the pack's switch "Cloud blur" for Minecraft 26.1.2 and 26.2, which is off at first there.

## Settings

The storm is on after installing. The settings screen opens from Mod Menu's Configure button or with
`/atmosphere-tweaks settings`. Its names and descriptions are those of the Atmosphere resource pack, in 17 languages.

| Setting | Values | Kept in |
| --- | --- | --- |
| Sky, fog and colours | on, off | `sky_and_fog` in `config/atmosphere-tweaks.properties` |
| Haze ring | on, off | `haze_ring` in the file |
| Sun and moon in the rain | on, off | `sun_in_rain` in the file |
| Sun and moon halo | on, off | `sun_moon_halo` in the file |
| Black rain | on, off | `black_rain` in the file |
| Soft clouds | on, off | `soft_clouds` in the file |
| Sun and moon light on the clouds | on, off | `cloud_light` in the file |
| Rain look | on, off | `rain_look` in the file |
| Rain rings on water | on, off | `rain_rings` in the file |
| Dust and sandstorms | on, off | `sandstorm` in the file |
| Storm grains | 0 to 100 % | `storm_grains` in the file |
| Ground grains | 0 to 100 % | `ground_grains` in the file |
| Floating dust | 0 to 100 % | `floating_dust` in the file |
| Water-coloured bubbles | on, off | `bubbles` in the file |
| Nether haze | on, off | `nether_haze` in the file |
| End haze | on, off | `end_haze` in the file |
| Overworld haze | on, off | `overworld_haze` in the file |
| End Veil | on, off | `end_veil` in the file |
| End Veil's stars | texture, tables | `end_veil_stars` in the file, not on the settings screen |
| Dust, haze and rain rings on the graphics card | tick, frame | `gpu_upload` in the file, not on the settings screen |
| The End flash with End Veil | veil, game | `end_flash` in the file, not on the settings screen |
| Settings for Atmospherics | on, off | resource pack inside the mod, off at first |

Every part is a setting of the mod and is on after installing. None of them is a resource pack, so a resource
pack profile (Packed Packs, for one) cannot switch a part off, and switching one does not load the resource packs
again. Until 26 December 2026 Sky, fog and colours, Rain look, the bubbles and End Veil were four resource packs
inside the mod; a profile lists its packs one by one, so applying one switched all four off. The only resource
pack left inside the mod is the one with the settings for Atmospherics, off at first, because Atmospherics reads
presets from resource packs.

The pictures Rain look and the bubbles need lie under the mod's own name: the slim rain streaks in
`assets/atmosphere-tweaks/textures/environment/rain.png`, the grey rain drops and bubbles in the mod's particle
folder. While a switch is on, the mod's pictures are used whatever a resource pack says about the game's rain or
bubbles; with the switch off, the game's own (or a resource pack's) are. The haze ring's numbers are in
`assets/atmosphere-tweaks/atmosphere/haze.json`, used while Sky, fog and colours is on; a resource pack's
`assets/sky-fade/haze.json` is read on top of it, with the switch on or off.

End Veil changes only the End sky draw, not the shared vanilla shaders or the portal texture. It uses the same
procedural artwork and normalized game clock as the animated resource pack. Test the native and resource-pack
versions separately; an independently enabled resource pack can still replace the shared vanilla shaders.

End Veil's 3665 stars are two tables of numbers. With `end_veil_stars=texture`, the setting after installing, the mod
hands them to the shader as a small picture, one number in each pixel, read back exactly. With `end_veil_stars=tables`
they are part of the shader itself, as in the resource pack. Both draw the same sky, pixel for pixel. The picture is
there because a shader built for Vulkan fills its tables in again for every pixel unless the graphics driver removes
that, which can make the End sky very slow. The value `tables` is kept so the two can be compared: change the line in
`config/atmosphere-tweaks.properties` and run `/atmosphere-tweaks`, which reads the file again.

The dust in the air, the haze and the rain rings stay on the graphics card. With `gpu_upload=tick`, the setting after
installing, each tick writes only what is new, a few kilobytes, and a frame draws each kind in one call. With
`gpu_upload=frame` everything is written anew on every frame and drawn in many small calls, as the mod did at first.
Both draw the same picture. The mod goes back to `frame` by itself, with a line in the log, when the graphics card
cannot read a buffer of that size in a shader or the new way fails. The value `frame` is kept to compare the two and
as a way out: change the line and run `/atmosphere-tweaks`.

**Settings for Atmospherics** is only shown while the mod Atmospherics is installed. The mod carries the Atmosphere
pack's settings for Atmospherics as a resource pack of its own, off at first. Switching it on puts that pack into
the game's resource pack list and reloads the packs; Atmospherics then takes the settings over when you join a
world, once for each new version of them. It can also be switched in the game's Resource Packs screen.

| Client command | Effect |
| --- | --- |
| `/atmosphere-tweaks` | Reads the settings file again and shows whether the storm is on |
| `/atmosphere-tweaks settings` | Opens the settings screen |
| `/atmosphere-tweaks on`, `/atmosphere-tweaks off` | Switches the storm and saves that |
| `/atmosphere-tweaks test` | Measures one minute: dust off, on, on, off. Results go to `logs/latest.log` |

The game's Particles setting applies to storm and ground grains, rain rings and the haze the way it does with the
resource pack: Decreased drops one in three, Minimal leaves about one in fifteen. The dust in the air has its own
amount setting and is not affected.

Beside a Presentation Tweaks from before 25 December 2026, which still has the haze ring, black rain and the sun in
the rain itself, the mod leaves those three to it and does not show their switches.

If Polytone is installed and the Atmosphere resource pack with its own storm is loaded, the mod leaves dust, haze,
rain rings and colours to the pack, so nothing is drawn twice.

Another mod can have the Nether haze, the End haze, the Overworld haze (with its low mist) or the rain rings left out
for the moment, through the class `io.github.hiveko.atmospheretweaks.api.Parts`. Modpack Patches does that while an
Iris shader pack is on, by its rules for shader packs (`shaders.hidden_particles` and
`shaders.hidden_particles_by_pack` in `config/modpack-patches.properties`, with the names of the resource pack's
particles, `vf_atmosphere:nether_haze` and so on). While the rain rings are left out, the game's own rain drops on
water are back. Without such a mod nothing is left out.

For the test, stand outdoors in a desert during a thunderstorm and keep the camera still. Each of the four parts
lasts 15 seconds; the first 3 seconds of each are left out. Frame times are the intervals between the game's world
render calls and include the whole game. "Own tick work" is this mod's work on the client tick, "background" its
search for places where dust, haze and rain rings start, which runs beside the client tick. The work of the storm and ground grains is
done by the game's particle engine (or AsyncParticles) and shows only in the frame times.

## How it works

Storm grains, ground grains and tumbleweeds are ordinary particles of the game. The mod creates them on the client tick and hands
them to the game's particle engine, which ticks, fogs and draws them. The grains override none of the game's drawing
methods, so AsyncParticles ticks them on its own threads and draws them on the graphics card, and they count
against limits of their own (1,680 storm grains, 1,600 ground grains, 8 tumbleweeds) through the game's particle limit.

A grain works out its collisions with full blocks itself, with the same result as the game's collision code but far
fewer looks at blocks: only at those its way touches. Slabs, fences and other shapes are left to the game's code. It
looks up its light once a tick.

Everything the resource pack makes with Polytone's GPU particles is drawn by the mod on the graphics card: the two
kinds of dust in the air, the haze of the Nether, the End and the Overworld (light haze and mist), and the rain rings.
None of them touches a block, so nothing is simulated. A spawn is written down once: place, speed, colour, the light at
its place, how long it lives and when it started. The vertex shader works out where it is and how strong, for every
frame. The pack's limits apply; when a kind is full, its oldest spawn gives way. The spawns lie in three buffers on the
graphics card, which the shaders read as buffers of texels (four 32-bit numbers each, the way the game's terrain shader
reads its vertices). A tick adds its new spawns and nothing else. A frame writes the small block with the camera and
the time.

Where all this starts is worked out beside the client tick, on one of the game's background threads. The client tick
hands over what it knows about the player and the weather, and on the next tick takes the finished list. As the game
does for its own block effects, the search looks at 1,334 random blocks around the player, once for grains and rain
rings and once for the haze. What is drawn on the graphics card counts its age from the tick that asked, so the way
through the other thread does not show; the game's particles start one tick later than they would with the pack. If
a search is not done by the next tick, that tick starts nothing; nothing waits for it. Where no biome with dust or
haze is within 32 blocks and no rain rings are wanted, the search runs once a second.

For the roofs, the mod keeps the height of every column in the 8 × 8 chunks around the camera and hands it to the
dust's shader, which hides open dust under a roof wherever that map reaches. A tick sends only the rows of chunks in
which a height changed.

Dust, haze and rain rings are drawn at the end of the game's main stage, after water and everything else that is
see-through, also with Improved Transparency. That is where the pack's particles are drawn as well. They are tested
against the world's depth and get the game's light map and fog.

The game's own rain drops and bubbles get the mod's grey picture and their colour at the moment they are made, by five
small mixins on those particle classes; a popping bubble, which changes its picture as it ages, is handed the mod's five
grey pictures in the two places where it picks one. A rain drop on water is hidden while rain rings are on, except on
waterlogged stairs. The falling rain itself is drawn from a picture the game asks its texture manager for by name on
every frame; one more mixin exchanges that name for the mod's picture, and leaves the snow's alone.

The End flash reaches End Veil's shader in a value the End sky draw has but does not use (the model offset of its
per-draw values): the direction of the flash, as long as the flash is strong. Without a flash that value is zero,
as the game leaves it, and the sky is exactly the one without this feature. The shader knows for every direction
how much nebula lies there and where a nebula's smooth outline runs; inside the flash's circle it lights the
nebula by the first and shows the flash itself only outside the second. With `end_flash=game` the game draws
its flash picture on top of the veil, as it did before.

The haze ring is four small meshes on a cylinder around the camera, made once; its vertex shader
(`core/haze_ring.vsh`) sets the band heights, which differ with the direction in the red dusk and dawn. Each band is one draw call.

Nothing hooks the game's particle engine. There are no calls into AsyncParticles, and the mod has no threads of its
own. The world is read on the client tick, by the particles themselves and by the search on the game's background
thread, which only reads. The game may change a chunk while it is read; if a reading fails for that reason, that
tick's new spawns are dropped, and after 40 failures in a row the search moves to the client tick.

## Known limits

- The light of a grain in the air, a haze puff and a rain ring is the light at the place and time where it started.
- After a roof is built or removed it can take 8 ticks until the dust in the air is hidden or shown under it.
- With an Iris shader pack (Minecraft 26.1.2 and newer): the shader pack writes its finished picture over everything
  drawn before, so the dust in the air, the haze and the rain rings are drawn just after its last pass, on that
  picture. Walls still hide them (the world's depth is kept), but the shader pack does not light or colour them, and
  what is very close can lie over the hand. Written after the way Modpack Patches drew Polytone's particles on 26.3;
  **not tried in the game on any version.** On 1.21.11 and 1.21.1 they are drawn as without a shader pack, which a
  shader pack's picture covers.

## Minecraft versions

`src/main` is written for Minecraft 26.4.1. What another version calls or does differently is in `platform/`, and
`versions/<version>.properties` names the folders a version takes, the later one first where both have a file.
`versions/<version>.renames` lists the classes and methods that only have another name there.

| | 26.4.1 | 26.3 | 26.2 | 26.1.2 | 1.21.11 | 1.21.1 |
| --- | --- | --- | --- | --- | --- | --- |
| Tried in the game | yes | no | no | no | no | no |
| Java | 25 | 25 | 25 | 25 | 21 | 21 |
| Fabric API | 0.170.0 | 0.170.0 | 0.161.2 | 0.155.5 | 0.141.7 | 0.116.19 |

From 1.21.11 on, everything the mod does is in all of them. The sulfur caves exist from 26.2 on and the ice caves from
26.4 on, so their haze and colours do too.

Minecraft 1.21.1 draws its sky, fog and clouds in another way than the versions after it, and some things the mod
changes do not exist there. What is different in 1.21.1:

- **No soft clouds and no sun and moon light on the clouds.** The two switches are not shown. The clouds get the mod's
  colour, but how opaque they are is fixed in that version, so they are not fainter in the desert and the badlands either.
- **Fog.** From 1.21.6 on the game has two fogs, one in the air and one at the edge of the view; 1.21.1 only has the
  second. The mod adds the first to the game's shaders and to Sodium's terrain shader. The edge of the view keeps the
  fog of 1.21.1, and the two are laid over each other, where the newer versions take the stronger one. So the view gets
  a little foggier where both are at work.
- **No black rain**, because there is no pale garden, and therefore no mist of the pale garden.
- **No End flash**, which is newer, and no rustle of dry grass, whose sound is newer as well.

All the rest is there: dust and sandstorms with tumbleweeds, rain rings, the rain look, bubbles, the haze, sky, fog and
star colours, the haze ring, the sun and the moon in the rain, and End Veil.

## Build with Gradle

`bash .github/mc-gradle.sh 26.4 build -Pmc=26.4` (or 26.3, 26.2, 26.1.2), `./gradlew -p mc1.21.11 build` and
`./gradlew -p mc1.21.1 build` make one jar each; they need JDK 25. The workflow "Build" on GitHub makes all of them and
is started by hand only. The test programs in `src/test` and `platform/*/test` are not part of it.

## Build from a local Modrinth installation

This one is for 26.4.1 only.

Before going offline, save [Objenesis 3.5](https://repo.maven.apache.org/maven2/org/objenesis/objenesis/3.5/objenesis-3.5.jar)
as `.gradle/test-libs/objenesis-3.5.jar` in the checkout. The runner verifies its SHA-256 and adds it only for tests.
The game and distributed mod do not need this library.

Run `java Build.java` at the repository root with the JDK 25 tools on PATH. The offline builder uses an existing
ModrinthApp installation with version `26.4.1-0.20.1`, Fabric API and Mod Menu 22 (for the Configure button). It searches the standard Windows and macOS
locations. For a custom location use `java Build.java "/path/to/ModrinthApp" "/path/to/fabric-api-0.170.0+26.4.1.jar"`.
It compiles, runs the checks in `TestDust`, `TestEndVeil`, `TestHaze`, `TestSky`, `TestClouds`, `TestWater`, `TestStorm` and `TestHalo` with assertions and creates `build/atmosphere-tweaks-1.0.0+26.4.1.jar`.
Only the mod's code, shaders, textures, sounds, texts, its one resource pack (the settings for Atmospherics) and metadata go into that jar.

## Tables and shaders taken from the resource pack

Two tools bring the pack's own files into the mod; both need the pack's repository beside this one.
They and the comparisons read the pack as it was at its commit edcde6b (`git worktree add <folder> edcde6b` in its
repository): since then the pack follows the mod in its sunset and its clouds, so its newer files don't fit them.
`python3 tools/make_sky_table.py <pack>` turns the pack's sky, fog and cloud formulas into
`assets/atmosphere-tweaks/atmosphere/sky.json` and writes the expected values `TestSky` compares with.
`python3 tools/make_cloud_shaders.py <pack>` copies the pack's cloud shaders for Minecraft 26.4.1 under the mod's own
names. Both also make the changes that are different from the pack on purpose (the clouds' opacity and their fog colour in the evening), and
`tools/cloud_opacity_test.py` compares the two sides. The cloud shaders are based on Fluffy Fancy Clouds by Water_puddle (MIT); the notice is in
`LICENSE-Fluffy-Fancy-Clouds.txt` and goes into the jar.

## Sounds

The nine wind sounds are cut from two Pixabay sound effects, "Wind Blowing" by SoundReality and "Strong desert
Wind" by VectorBy, used under the Pixabay Content License. Details are in
[LICENSE-Pixabay-sounds.txt](src/main/resources/LICENSE-Pixabay-sounds.txt), which is also in the jar.
