package io.github.hiveko.atmospheretweaks;

/**
 * Draws the rings that rain leaves on water: flat squares on the surface, visible from both sides, with a one-pixel
 * ring that grows through eight pre-drawn steps. See rain_ring.vsh.
 */
final class RainRingRenderer {
    static final SpawnDraw RENDERER = new SpawnDraw("rain rings", "rain_ring", "Ring", "atmosphere-tweaks:textures/atmosphere/rain_ring_frames.png",
        false, SpawnStore.RING_LIMIT);

    private RainRingRenderer() {}

    static void draw(Scene scene, SpawnStore.Packet packet) {
        RENDERER.draw(scene, packet, packet.rings());
    }
}
