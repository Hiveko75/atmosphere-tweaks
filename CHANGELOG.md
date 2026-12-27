# Changelog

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
