package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.AtmosphereTweaks;

/** The end of the game's main stage of a frame: the body of LevelRenderer.addMainPass, which Fabric API hooks too. */
@Mixin(LevelRenderer.class)
abstract class MainStageMixin {
    @Inject(method = "lambda$addMainPass$0", at = @At("RETURN"))
    private void atmosphereTweaks$draw(CallbackInfo info) {
        AtmosphereTweaks.afterMainStage();
    }
}
