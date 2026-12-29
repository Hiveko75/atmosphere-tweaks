package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.hiveko.atmospheretweaks.SkyColours;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fog colour and distances of 1.21.1, see {@link SkyColours}. */
@Mixin(FogRenderer.class)
abstract class FogRendererMixin {
    @ModifyExpressionValue(method = "setupColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSkyColor(Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    // skipcq: JAVA-W0324
    private static Vec3 atmosphereTweaks$skyInFog(Vec3 sky, @Local(argsOnly = true, ordinal = 0) float partial) {
        return SkyColours.skyInFog(sky, partial);
    }

    @ModifyExpressionValue(method = "setupColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    // skipcq: JAVA-W0324
    private static Vec3 atmosphereTweaks$fog(Vec3 fog) {
        return SkyColours.fog(fog);
    }

    @ModifyExpressionValue(method = "setupColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;getSunriseColor(FF)[F"))
    // skipcq: JAVA-W0324
    private static float[] atmosphereTweaks$sunrise(float[] colour) {
        return SkyColours.sunrise(colour);
    }

    @ModifyExpressionValue(method = "setupColor", at = {
        @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"),
        @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getThunderLevel(F)F")})
    // skipcq: JAVA-W0324
    private static float atmosphereTweaks$darkening(float level) {
        return SkyColours.darkening(level);
    }

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void atmosphereTweaks$distances(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick, float partial, CallbackInfo info) {
        SkyColours.fogDistances(camera, mode);
    }

    @Inject(method = "setupNoFog", at = @At("TAIL"))
    private static void atmosphereTweaks$none(CallbackInfo info) {
        SkyColours.noFog();
    }
}
