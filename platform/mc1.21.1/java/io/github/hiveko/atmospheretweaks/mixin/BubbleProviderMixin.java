package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.hiveko.atmospheretweaks.Water;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BubbleColumnUpParticle;
import net.minecraft.client.particle.BubbleParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.WaterCurrentDownParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Bubbles get the water colour of their biome. This version picks a particle's picture only after it has made it. */
@Mixin({BubbleParticle.Provider.class, BubbleColumnUpParticle.Provider.class, WaterCurrentDownParticle.Provider.class})
abstract class BubbleProviderMixin {
    @ModifyReturnValue(method = "createParticle(Lnet/minecraft/core/particles/SimpleParticleType;Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("RETURN"))
    // skipcq: JAVA-W0324
    private Particle atmosphereTweaks$colour(Particle particle, @Local(argsOnly = true) ClientLevel level,
            @Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 1) double y, @Local(argsOnly = true, ordinal = 2) double z) {
        if (particle instanceof SingleQuadParticle bubble) Water.bubble(bubble, level, x, y, z);
        return particle;
    }
}
