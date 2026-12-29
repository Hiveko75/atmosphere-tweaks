package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.hiveko.atmospheretweaks.Water;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.WaterDropParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A rain drop gets the colour of its biome, or is hidden where a rain ring is drawn in its place. */
@Mixin(WaterDropParticle.Provider.class)
abstract class WaterDropProviderMixin {
    @ModifyReturnValue(method = "createParticle(Lnet/minecraft/core/particles/SimpleParticleType;Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("RETURN"))
    // skipcq: JAVA-W0324
    private Particle atmosphereTweaks$colour(Particle particle, @Local(argsOnly = true) ClientLevel level,
            @Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 1) double y, @Local(argsOnly = true, ordinal = 2) double z) {
        if (particle instanceof SingleQuadParticle drop) Water.rainDrop(drop, level, x, y, z);
        return particle;
    }
}
