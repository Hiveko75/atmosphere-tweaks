package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A way to give a particle another picture, for the grey rain drops and bubbles. */
@Mixin(TextureSheetParticle.class)
public interface QuadColorAccessor {
    @Invoker("setSprite")
    void atmosphereTweaks$setSprite(TextureAtlasSprite sprite);
}
