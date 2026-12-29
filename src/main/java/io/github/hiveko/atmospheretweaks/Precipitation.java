package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

final class Precipitation {
    private Precipitation() {}

    static boolean rainsAt(Biome biome, BlockPos at, ClientLevel level) {
        return biome.getPrecipitationAt(at, level.getSeaLevel()) == Biome.Precipitation.RAIN;
    }
}
