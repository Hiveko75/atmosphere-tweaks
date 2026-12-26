package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** A particle of the game that is a square with a picture. Its own class because the game's differs in 1.21.1. */
abstract class Quad extends SingleQuadParticle {
    Quad(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
    }
}
