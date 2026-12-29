package io.github.hiveko.atmospheretweaks;

/** Draws the haze puffs of the Nether, the End and the Overworld, added onto the picture. See haze.vsh. */
final class HazeRenderer {
    // true: colour x alpha is added to what is there
    static final SpawnDraw RENDERER = new SpawnDraw("haze", "haze", "Haze", "atmosphere-tweaks:textures/atmosphere/haze.png",
        true, SpawnStore.DEEP_LIMIT, SpawnStore.HAZE_LIMIT, SpawnStore.MIST_LIMIT);

    private HazeRenderer() {}

    static void draw(Scene scene, SpawnStore.Packet packet) {
        RENDERER.draw(scene, packet, packet.deep(), packet.haze(), packet.mist());
    }
}
