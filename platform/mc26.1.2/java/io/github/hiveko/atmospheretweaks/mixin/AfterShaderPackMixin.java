package io.github.hiveko.atmospheretweaks.mixin;

import io.github.hiveko.atmospheretweaks.AtmosphereTweaks;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The moment after an Iris shader pack's last pass. Iris finishes the level (its composite and final passes) in a
 * callback of its own just before renderLevel pops its matrix; with a higher priority this callback is placed after Iris'
 * one at the same spot, while the level's matrix is still set. Without a shader pack nothing is kept, and only
 * the halo of the sun and the moon is drawn here.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
abstract class AfterShaderPackMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void atmosphereTweaks$frameBegins(CallbackInfo info) {
        AtmosphereTweaks.levelFrameBegins();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"))
    private void atmosphereTweaks$afterShaderPack(CallbackInfo info) {
        AtmosphereTweaks.afterShaderPack();
        AtmosphereTweaks.levelEnds();
    }
}
