package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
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
 * mesh, the cloud colour, the fog and the draw calls remain the game's.
 */
@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    /** Before the clouds' pass is open: the values the light needs. */
    @Inject(method = "render(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void atmosphereTweaks$values(int color, CloudStatus status, float height, int distance, Vec3 camera, long time, float partial, CallbackInfo info) {
        Clouds.prepare();
    }

    @WrapOperation(method = "render(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void atmosphereTweaks$pipeline(RenderPass pass, RenderPipeline vanilla, Operation<Void> original) {
        RenderPipeline chosen = vanilla;
        try {
            chosen = Clouds.select(vanilla, vanilla.isCull());
        } catch (RuntimeException | LinkageError e) {
            Clouds.fail(e);
        }
        original.call(pass, chosen);
        Clouds.bind(pass);
    }
}
