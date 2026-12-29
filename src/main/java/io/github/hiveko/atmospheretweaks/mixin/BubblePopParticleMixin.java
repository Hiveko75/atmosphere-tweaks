package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BubblePopParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.Water;

/**
 * A popping bubble gets the water colour of its biome. It picks its picture by its age, when it is made and on
 * every tick, so both places are handed the mod's grey pictures.
 */
@Mixin(BubblePopParticle.class)
abstract class BubblePopParticleMixin {
    @ModifyArg(method = {"<init>", "tick"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/BubblePopParticle;setSpriteFromAge(Lnet/minecraft/client/particle/SpriteSet;)V"))
    // skipcq: JAVA-W0324
    private SpriteSet atmosphereTweaks$greyPictures(SpriteSet game) {
        return Water.pops(game);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void atmosphereTweaks$colour(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, SpriteSet sprites, CallbackInfo info) {
        Water.pop((SingleQuadParticle) (Object) this, level, x, y, z);
    }
}
