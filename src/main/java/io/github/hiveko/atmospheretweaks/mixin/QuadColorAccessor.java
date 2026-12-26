package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The colour a particle has now, for {@link BlackRainSplashMixin}, and a way to give it another picture, for the
 * grey rain drops and bubbles.
 */
@Mixin(SingleQuadParticle.class)
public interface QuadColorAccessor {
    @Accessor("rCol")
    float atmosphereTweaks$red();

    @Accessor("gCol")
    float atmosphereTweaks$green();

    @Accessor("bCol")
    float atmosphereTweaks$blue();

    @Invoker("setSprite")
    void atmosphereTweaks$setSprite(TextureAtlasSprite sprite);
}
