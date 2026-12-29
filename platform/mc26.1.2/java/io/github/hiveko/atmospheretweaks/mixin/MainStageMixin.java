package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.AtmosphereTweaks;

/**
 * Where the mod's particles go: after water and everything else that is see-through. Ordinarily that is the end of the
 * game's main stage. With Improved Transparency this version keeps water, particles, clouds and rain in pictures of their
 * own and puts them together after all stages; what is drawn before that would end up behind them, so the mod waits.
 */
@Mixin(LevelRenderer.class)
abstract class MainStageMixin {
    @Inject(method = "lambda$addMainPass$0", at = @At("RETURN"))
    private void atmosphereTweaks$draw(CallbackInfo info) {
        if (!Minecraft.getInstance().options.improvedTransparency().get()) AtmosphereTweaks.afterMainStage();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V"))
    // skipcq: JAVA-W0324
    private void atmosphereTweaks$drawLast(FrameGraphBuilder frame, GraphicsResourceAllocator resources, FrameGraphBuilder.Inspector inspector, Operation<Void> original) {
        original.call(frame, resources, inspector);
        AtmosphereTweaks.afterMainStage();
    }
}
