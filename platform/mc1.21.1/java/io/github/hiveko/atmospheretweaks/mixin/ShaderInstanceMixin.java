package io.github.hiveko.atmospheretweaks.mixin;

import io.github.hiveko.atmospheretweaks.AirFog;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the distances of the fog in the air to a shader of the game's each time it is about to draw. */
@Mixin(ShaderInstance.class)
abstract class ShaderInstanceMixin {
    @Shadow
    @Final
    private int programId;

    @Inject(method = "apply", at = @At("TAIL"))
    private void atmosphereTweaks$airFog(CallbackInfo info) {
        AirFog.upload(programId);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void atmosphereTweaks$gone(CallbackInfo info) {
        AirFog.forget(programId);
    }
}
