package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.AtmosphereTweaks;
import io.github.hiveko.atmospheretweaks.Compat;

/**
 * Where the mod's particles go: after water and everything else that is see-through. Ordinarily that is the end of the
 * game's main stage. With Improved Transparency this version keeps water, particles, clouds and rain in pictures of their
 * own and puts them together after all stages; what is drawn before that would end up behind them, so the mod waits.
 */
@Mixin(LevelRenderer.class)
abstract class MainStageMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void atmosphereTweaks$begin(GraphicsResourceAllocator resources, DeltaTracker time, boolean outline, Camera camera, Matrix4f view,
                                        Matrix4f projection, Matrix4f cullProjection, GpuBufferSlice fog, Vector4f fogColour, boolean sky, CallbackInfo info) {
        Compat.frameBegins(view, fogColour);
    }

    @Inject(method = "method_62214", at = @At("RETURN"))
    private void atmosphereTweaks$draw(CallbackInfo info) {
        if (!Minecraft.getInstance().options.improvedTransparency().get()) AtmosphereTweaks.afterMainStage();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V"))
    private void atmosphereTweaks$drawLast(FrameGraphBuilder frame, GraphicsResourceAllocator resources, FrameGraphBuilder.Inspector inspector, Operation<Void> original) {
        original.call(frame, resources, inspector);
        AtmosphereTweaks.afterMainStage();
    }
}
