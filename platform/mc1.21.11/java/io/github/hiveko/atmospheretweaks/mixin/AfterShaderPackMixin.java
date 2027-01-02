package io.github.hiveko.atmospheretweaks.mixin;

import io.github.hiveko.atmospheretweaks.AtmosphereTweaks;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The end of a level's frame, after the clouds and the rain, while the level's matrix is still set. Only the halo of the
 * sun and the moon is drawn here in this version: the draw after an Iris shader pack's last pass is in 26.1.2 and newer.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
abstract class AfterShaderPackMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"))
    private void atmosphereTweaks$levelEnds(CallbackInfo info) {
        AtmosphereTweaks.levelEnds();
    }
}
