package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.hiveko.atmospheretweaks.Clouds;

/**
 * Soft clouds and the light on them: the game's cloud draw with the mod's pipeline in place of the game's. The
 * mesh, the cloud colour, the fog and the draw calls remain the game's. The hooks are in the one method that all of
 * 26.3's cloud draws go through: the ordinary one and the three passes of Improved Transparency.
 */
@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    /** Before the frame's passes: the values the light needs. */
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void atmosphereTweaks$values(int color, CloudStatus status, float height, int distance, Vec3 camera, long time, float partial, CallbackInfo info) {
        Clouds.prepare();
    }

    @WrapOperation(method = "render(Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private CompiledRenderPipeline atmosphereTweaks$pipeline(RenderPipeline vanilla, Operation<CompiledRenderPipeline> original) {
        try {
            RenderPipeline chosen = Clouds.select(vanilla, vanilla.isCull());
            if (chosen != vanilla) return original.call(chosen);
        } catch (RuntimeException | LinkageError e) {
            Clouds.fail(e);
        }
        return original.call(vanilla);
    }

    @Inject(method = "render(Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;drawIndexed(IIIII)V"))
    private void atmosphereTweaks$bind(RenderPass pass, RenderPipeline vanilla, CallbackInfo info) {
        Clouds.bind(pass);
    }
}
