package io.github.hiveko.atmospheretweaks;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;

/**
 * Draws the rings that rain leaves on water: flat squares on the surface, visible from both sides, with a one-pixel
 * ring that grows through eight pre-drawn steps. See rain_ring.vsh.
 */
final class RainRingRenderer {
    static final SpawnDraw DRAW = new SpawnDraw("rain rings", "rain_ring", "Ring", "atmosphere-tweaks:textures/atmosphere/rain_ring_frames.png",
        BlendFunction.TRANSLUCENT, SpawnStore.RING_LIMIT);

    private RainRingRenderer() {}

    static void draw(LevelTerrainRenderContext ctx, SpawnStore.Packet packet) {
        DRAW.draw(ctx, packet, packet.rings());
    }
}
