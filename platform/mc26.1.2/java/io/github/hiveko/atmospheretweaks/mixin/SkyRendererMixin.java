package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.HazeRing;
import io.github.hiveko.atmospheretweaks.EndVeilRenderer;
import io.github.hiveko.atmospheretweaks.SkyBand;
import io.github.hiveko.atmospheretweaks.Stars;

/** The sky of 26.1.2, where every part of it is drawn in a pass of its own. */
@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    /** The End sky starts by telling End Veil about its flash; the game draws the flash after it. */
    @Inject(method = "renderEndSky", at = @At("HEAD"))
    private void atmosphereTweaks$endFlash(CallbackInfo info) {
        var state = Minecraft.getInstance().gameRenderer.getGameRenderState().levelRenderState.skyRenderState;
        EndVeilRenderer.sky(state.endFlashIntensity, state.endFlashXAngle, state.endFlashYAngle);
    }

    /**
     * The values of the End sky's draw, worked out before its pass is open. While End Veil will draw and there is a
     * flash they carry the flash to its shader; otherwise they are the game's.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DynamicUniforms;writeTransform(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private GpuBufferSlice atmosphereTweaks$endFlashValues(DynamicUniforms uniforms, Matrix4fc modelView, Vector4fc color, Vector3fc offset,
                                                            Matrix4fc texture, Operation<GpuBufferSlice> original) {
        GpuBufferSlice values = original.call(uniforms, modelView, color, offset, texture);
        try {
            return EndVeilRenderer.transformsAhead(values, RenderPipelines.END_SKY);
        } catch (RuntimeException | LinkageError e) {
            EndVeilRenderer.flashFailed(e);
            return values;
        }
    }

    /** Only the pipeline of the End sky's draw changes; its mesh, its clock and its draw call stay the game's. */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void atmosphereTweaks$endVeil(RenderPass pass, RenderPipeline vanilla, Operation<Void> original) {
        RenderPipeline chosen = vanilla;
        try {
            chosen = EndVeilRenderer.select(vanilla);
        } catch (RuntimeException | LinkageError e) {
            EndVeilRenderer.compilationFailed(e);
        }
        if (chosen == vanilla) EndVeilRenderer.withoutVeil();
        original.call(pass, chosen);
    }

    /** The star picture in place of the End sky texture, which End Veil's shader does not read. */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderPass;bindTexture(Ljava/lang/String;Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
    private void atmosphereTweaks$endVeilStars(RenderPass pass, String name, GpuTextureView texture, GpuSampler sampler, Operation<Void> original) {
        GpuTextureView stars = EndVeilRenderer.starPicture();
        if (stars != null) original.call(pass, name, stars, EndVeilRenderer.starSampler());
        else original.call(pass, name, texture, sampler);
    }

    /** The game's flash picture is left out while End Veil shows the flash as light behind the veil. */
    @Inject(method = "renderEndFlash", at = @At("HEAD"), cancellable = true)
    private void atmosphereTweaks$endFlashPicture(PoseStack pose, float intensity, float xAngle, float yAngle, CallbackInfo info) {
        if (EndVeilRenderer.flashInVeil()) info.cancel();
    }

    /** The haze ring comes after the sun, the moon and the stars, where Presentation Tweaks drew it. */
    @Inject(method = "renderSunMoonAndStars", at = @At("RETURN"))
    private void atmosphereTweaks$hazeRing(PoseStack pose, float sunAngle, float moonAngle, float starAngle, MoonPhase phase,
                                           float rainBrightness, float starBrightness, CallbackInfo info) {
        HazeRing.draw(Minecraft.getInstance().getMainRenderTarget(), sunAngle, Minecraft.getInstance().gameRenderer.getGameRenderState().levelRenderState.cameraRenderState.fogData.color);
    }

    /** The band of fog colour at the horizon: the time of day's share of the red in the model offset, see SkyBand. */
    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DynamicUniforms;writeTransform(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private GpuBufferSlice atmosphereTweaks$skyBandValues(DynamicUniforms uniforms, Matrix4fc modelView, Vector4fc color, Vector3fc offset,
                                                           Matrix4fc texture, Operation<GpuBufferSlice> original,
            @Share("bandValues") LocalRef<GpuBufferSlice> band) {
        GpuBufferSlice game = original.call(uniforms, modelView, color, offset, texture);
        Vector3f red = SkyBand.offset();
        if (red != null) band.set(uniforms.writeTransform(modelView, color, red, texture));
        return game;
    }

    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void atmosphereTweaks$skyBand(RenderPass pass, RenderPipeline vanilla, Operation<Void> original,
            @Share("bandSelected") LocalBooleanRef selected) {
        RenderPipeline chosen = vanilla;
        try {
            chosen = SkyBand.select(vanilla);
        } catch (RuntimeException | LinkageError e) {
            SkyBand.fail(e);
        }
        original.call(pass, chosen);
        selected.set(chosen != vanilla);
    }

    /** The transform is prepared before the pipeline is known. Keep the original on every fallback. */
    @WrapOperation(method = "renderSkyDisc", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void atmosphereTweaks$bindBand(RenderPass pass, String name, GpuBufferSlice game, Operation<Void> original,
            @Share("bandValues") LocalRef<GpuBufferSlice> band, @Share("bandSelected") LocalBooleanRef selected) {
        original.call(pass, name, SkyBand.transform(name, game, band.get(), selected.get()));
    }

    /** The mod's star field in place of the game's: the vertices, and the number of indices (read twice). */
    @ModifyExpressionValue(method = "renderStars", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/renderer/SkyRenderer;starBuffer:Lcom/mojang/blaze3d/buffers/GpuBuffer;"))
    private GpuBuffer atmosphereTweaks$stars(GpuBuffer game) {
        return Stars.buffer(game);
    }

    @ModifyExpressionValue(method = "renderStars", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/renderer/SkyRenderer;starIndexCount:I"), require = 2)
    private int atmosphereTweaks$starIndices(int game) {
        return Stars.indexCount(game);
    }
}
