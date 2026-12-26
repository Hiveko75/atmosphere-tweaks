package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** A particle of the game that is a square with a picture, with the names the newer versions have. */
abstract class Quad extends TextureSheetParticle {
    /** The game's way to draw a particle: with the pictures of the particles, or with those of the blocks. */
    enum Layer {
        TRANSLUCENT(ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT), TERRAIN(ParticleRenderType.TERRAIN_SHEET);

        private final ParticleRenderType type;

        Layer(ParticleRenderType type) {
            this.type = type;
        }
    }

    Quad(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z);
        setSprite(sprite);
    }

    protected abstract Layer getLayer();

    @Override
    public ParticleRenderType getRenderType() {
        return getLayer().type;
    }
}
