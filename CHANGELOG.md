# Changelog

## 1.0.0

Changes since the 0.1.0 files of 27 December 2026. This version has not yet been tested in game.

- On 1.21.11, 26.1.2 and 26.2 the mod leaves the clouds to Atmospherics while Atmospherics' own clouds are on. When they
  are switched off, the clouds chosen here come back, also in a running world.
- With Atmospherics installed and its clouds switched off, the lit clouds over deserts and badlands are as faint as
  without it.
- Sky colours and the haze ring no longer depend on the cloud settings.
- After sunset the haze ring keeps the sunset's glow as long as the fog does. Looking towards the sun, it no longer turns
  into a purple stripe in the red fog.
- The haze ring and its twilight colours now dim with the fog when a boss darkens the sky.
- Rain rings appear only where rain really reaches the water: not under a roof and not on the snowy side of a border.
- On 26.4.1 rain rings no longer appear on flowing water.
- With rain rings on, waterlogged stairs keep the game's rain drops, and rings no longer land on waterlogged blocks.
- A haze kind that is switched off disappears at once, and nothing from an earlier world or an older setting shows up
  late.
- Grains notice sooner when the ground below them has changed.
- The dust sliders move in steps of 5% with the arrow keys.
- New: **Sun and moon halo**, a wide, soft light around the sun and a much fainter one around the moon. It has a switch of
  its own and is off while the lens flare of Atmospherics is on. Not in the files released on 1 January 2027.
- The mod's icon shows its landscape by day instead of at sunset.

## 0.1.0

First files for the Vanilla Finest modpacks, built on 27 December 2026 from the source of test build 25. One jar for
each of Minecraft 26.4.1, 26.3, 26.2, 26.1.2, 1.21.11 and 1.21.1.

The mod does what the Atmosphere resource pack does with Polytone, without Polytone: dust and sandstorms, haze, rain
rings, the sky, fog and cloud colours per biome, soft clouds with the sun's and the moon's light, and End Veil. The
haze ring, black rain and the sun and moon in the rain came over from Presentation Tweaks. What each part does, the
settings and what is different in 1.21.1 are in [README.md](README.md).

File of 27 December, second build:
- Another mod can have a haze kind or the rain rings left out for the moment (`api.Parts`), which Modpack Patches
  uses for its shader pack rules.
- With an Iris shader pack on Minecraft 26.1.2 and newer, the dust in the air, the haze and the rain rings are drawn
  after the shader pack's last pass, so they show on its picture. Not tried in the game.

Not on Modrinth. Only 26.4.1 has run in the game, in earlier test builds; the checks made without the game are in
[TESTING.md](TESTING.md).
