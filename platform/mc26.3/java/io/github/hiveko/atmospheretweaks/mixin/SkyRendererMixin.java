package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.HazeRing;
import io.github.hiveko.atmospheretweaks.EndVeilRenderer;
import io.github.hiveko.atmospheretweaks.SkyBand;
import io.github.hiveko.atmospheretweaks.Stars;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    /**
     * Change only the pipeline at the original 36-index sky-cube draw. All other sky state,
     * uniforms, textures, buffers and draw calls remain the game's.
     * WrapOperation can chain with other wrappers instead of replacing their invocation.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private CompiledRenderPipeline atmosphereTweaks$endVeil(RenderPipeline vanilla,
                                                        Operation<CompiledRenderPipeline> original) {
        try {
            RenderPipeline chosen = EndVeilRenderer.select(vanilla);
            if (chosen != vanilla) return original.call(chosen);
        } catch (RuntimeException | LinkageError e) {
            EndVeilRenderer.compilationFailed(e);
        }
        // Never catch a failure of the original pipeline or hide an unrelated renderer bug.
        return original.call(vanilla);
    }

    /**
     * The one texture the End sky draw binds. While End Veil reads its stars from a picture, that picture goes
     * in its place; End Veil's shader does not read the End sky texture. Otherwise the game's texture stays.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V"))
    private void atmosphereTweaks$endVeilStars(RenderPass pass, String name, GpuTextureView texture, GpuSampler sampler,
                                           Operation<Void> original) {
        GpuTextureView stars = EndVeilRenderer.starPicture();
        if (stars != null) original.call(pass, name, stars, EndVeilRenderer.starSampler());
        else original.call(pass, name, texture, sampler);
    }

    /**
     * The End flash, part one: every sky starts by telling End Veil about its flash (none outside the End).
     */
    @Inject(method = "render", at = @At("HEAD"))
    private void atmosphereTweaks$endFlash(GpuBufferSlice fog, SkyRenderState state, CallbackInfo info) {
        if (state.skybox == DimensionType.Skybox.END) {
            EndVeilRenderer.sky(state.endFlashIntensity, state.endFlashXAngle, state.endFlashYAngle);
        } else {
            EndVeilRenderer.sky(0f, 0f, 0f);
        }
    }

    /**
     * Part two: the per-draw values of the End sky draw (the only values bound this way in renderEndSky). While
     * End Veil draws and there is a flash, they carry the flash to its shader; otherwise they are the game's.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"))
    private void atmosphereTweaks$endFlashValues(RenderPass pass, String name, GpuBufferSlice values, Operation<Void> original) {
        GpuBufferSlice chosen = values;
        if ("DynamicTransforms".equals(name)) {
            try {
                chosen = EndVeilRenderer.transforms(values);
            } catch (RuntimeException | LinkageError e) {
                EndVeilRenderer.flashFailed(e);
                chosen = values;
            }
        }
        original.call(pass, name, chosen);
    }

    /**
     * Part three: the game's flash picture, which it draws on top of the End sky, is left out while End Veil
     * shows the flash as light behind the veil. The flash's light on the world and its sound are untouched.
     */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/SkyRenderer;renderEndFlash(Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/blaze3d/vertex/PoseStack;FFF)V"))
    private void atmosphereTweaks$endFlashPicture(SkyRenderer renderer, RenderPass pass, PoseStack pose, float intensity,
                                              float xAngle, float yAngle, Operation<Void> original) {
        if (EndVeilRenderer.flashInVeil()) return;
        original.call(renderer, pass, pose, intensity, xAngle, yAngle);
    }

    /**
     * The haze ring goes into the Overworld's sky pass after the sun, the moon and the stars, where Presentation Tweaks
     * drew it. The sky pass draws into the sky picture that Presentation Tweaks fades the terrain into, so the far
     * terrain fades into the ring as well.
     */
    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/SkyRenderer;renderSunMoonAndStars(Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/blaze3d/vertex/PoseStack;FFFLnet/minecraft/world/level/MoonPhase;FF)V"))
    private void atmosphereTweaks$hazeRing(GpuBufferSlice fog, SkyRenderState state, CallbackInfo info, @Local RenderPass pass) {
        HazeRing.draw(pass, state.sunAngle, Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.fogData.color);
    }

    /**
     * The band of fog colour at the horizon, part one: the sky disc's own values with the time of day's share of the
     * red dusk and dawn in the model offset, which the game leaves at nothing and its sky shader does not read.
     */
    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DynamicGpuData;writeTransform(Lorg/joml/Matrix4f;Lorg/joml/Vector4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private GpuBufferSlice atmosphereTweaks$skyBandValues(DynamicGpuData data, Matrix4f modelView, Vector4f color,
                                                      Operation<GpuBufferSlice> original,
            @Share("bandValues") LocalRef<GpuBufferSlice> band) {
        GpuBufferSlice game = original.call(data, modelView, color);
        Vector3f red = SkyBand.offset();
        if (red != null) band.set(data.writeTransform(modelView, color, red, new Matrix4f()));
        return game;
    }

    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private CompiledRenderPipeline atmosphereTweaks$skyBand(RenderPipeline vanilla,
                                                        Operation<CompiledRenderPipeline> original,
            @Share("bandSelected") LocalBooleanRef selected) {
        try {
            RenderPipeline chosen = SkyBand.select(vanilla);
            if (chosen != vanilla) {
                CompiledRenderPipeline compiled = original.call(chosen);
                selected.set(true);
                return compiled;
            }
        } catch (RuntimeException | LinkageError e) {
            SkyBand.fail(e);
        }
        return original.call(vanilla);
    }

    /** The transform is prepared before the pipeline is known. Keep the original on every fallback. */
    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"))
    private void atmosphereTweaks$bindBand(RenderPass pass, String name, GpuBufferSlice game, Operation<Void> original,
            @Share("bandValues") LocalRef<GpuBufferSlice> band, @Share("bandSelected") LocalBooleanRef selected) {
        original.call(pass, name, SkyBand.transform(name, game, band.get(), selected.get()));
    }

    /** The mod's star field in place of the game's: the vertices, and the number of indices (read twice). */
    @ModifyExpressionValue(method = "renderStars", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/renderer/SkyRenderer;starBuffer:Lcom/mojang/renderpearl/api/buffers/GpuBuffer;"))
    private GpuBuffer atmosphereTweaks$stars(GpuBuffer game) {
        return Stars.buffer(game);
    }

    @ModifyExpressionValue(method = "renderStars", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/renderer/SkyRenderer;starIndexCount:I"), require = 2)
    private int atmosphereTweaks$starIndices(int game) {
        return Stars.indexCount(game);
    }
}
