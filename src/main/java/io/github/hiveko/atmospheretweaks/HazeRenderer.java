package io.github.hiveko.atmospheretweaks;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;

/** Draws the haze puffs of the Nether, the End and the Overworld, added onto the picture. See haze.vsh. */
final class HazeRenderer {
    // LIGHTNING: colour x alpha is added to what is there
    static final SpawnDraw DRAW = new SpawnDraw("haze", "haze", "Haze", "atmosphere-tweaks:textures/atmosphere/haze.png",
        BlendFunction.LIGHTNING, SpawnStore.DEEP_LIMIT, SpawnStore.HAZE_LIMIT, SpawnStore.MIST_LIMIT);

    private HazeRenderer() {}

    static void draw(LevelTerrainRenderContext ctx, SpawnStore.Packet packet) {
        DRAW.draw(ctx, packet, packet.deep(), packet.haze(), packet.mist());
    }
}
