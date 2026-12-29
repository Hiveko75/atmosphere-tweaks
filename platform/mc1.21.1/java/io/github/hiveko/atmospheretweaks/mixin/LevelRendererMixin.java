package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import io.github.hiveko.atmospheretweaks.AirFog;
import io.github.hiveko.atmospheretweaks.Compat;
import io.github.hiveko.atmospheretweaks.HazeRing;
import io.github.hiveko.atmospheretweaks.SkyColours;
import io.github.hiveko.atmospheretweaks.Stars;
import io.github.hiveko.atmospheretweaks.Water;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The sky, the clouds' fog and the rain of 1.21.1, which draws all of them in one class. See {@link SkyColours}. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    /** The sky disc is the first of the three meshes of the Overworld's sky; the stars and the dark disc follow. */
    @WrapOperation(method = "renderSky", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V"))
    // skipcq: JAVA-W0324
    private void atmosphereTweaks$skyBand(VertexBuffer disc, Matrix4f pose, Matrix4f projection, ShaderInstance shader, Operation<Void> original) {
        if (SkyColours.disc(disc, pose)) return;
        disc.bind();
        original.call(disc, pose, projection, shader);
    }

    @ModifyExpressionValue(method = "renderSky", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;getSunriseColor(FF)[F"))
    // skipcq: JAVA-W0324
    private float[] atmosphereTweaks$sunrise(float[] colour) {
        return SkyColours.sunrise(colour);
    }

    @ModifyExpressionValue(method = "renderSky", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    // skipcq: JAVA-W0324
    private float atmosphereTweaks$sunInRain(float rain, @Local(argsOnly = true) float partial) {
        return SkyColours.rainOnSun(rain, partial);
    }

    @ModifyExpressionValue(method = "renderSky", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getStarBrightness(F)F"))
    // skipcq: JAVA-W0324
    private float atmosphereTweaks$starBrightness(float brightness, @Local(argsOnly = true) float partial) {
        return SkyColours.stars(brightness, partial);
    }

    /** The mod's star field in place of the game's: where it is bound and where it is drawn. */
    @ModifyExpressionValue(method = "renderSky", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;starBuffer:Lcom/mojang/blaze3d/vertex/VertexBuffer;"), require = 2)
    // skipcq: JAVA-W0324
    private VertexBuffer atmosphereTweaks$stars(VertexBuffer game) {
        return Stars.buffer(game);
    }

    /** The haze ring comes after the sun, the moon and the stars, where blending is about to be switched off. */
    @Inject(method = "renderSky", at = @At(value = "INVOKE", ordinal = 0, target = "Lcom/mojang/blaze3d/systems/RenderSystem;disableBlend()V"))
    private void atmosphereTweaks$hazeRing(Matrix4f view, Matrix4f projection, float partial, Camera camera, boolean foggy, Runnable fog, CallbackInfo info) {
        Compat.ring(view, projection, partial);
    }

    @Inject(method = "renderEndSky", at = @At("HEAD"), cancellable = true)
    private void atmosphereTweaks$endVeil(PoseStack pose, CallbackInfo info) {
        if (!SkyColours.endSky(pose.last().pose())) return;
        // As the game's own method leaves it.
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        info.cancel();
    }

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;isFoggyAt(II)Z"))
    // skipcq: JAVA-W0324
    private boolean atmosphereTweaks$thick(boolean thick) {
        return SkyColours.thick(thick);
    }

    @Inject(method = "renderClouds", at = @At("HEAD"))
    private void atmosphereTweaks$cloudsBegin(CallbackInfo info) {
        AirFog.pause(true);
    }

    @Inject(method = "renderClouds", at = @At("RETURN"))
    private void atmosphereTweaks$cloudsEnd(CallbackInfo info) {
        AirFog.pause(false);
    }

    /** Rain look: the falling rain is drawn from the mod's own picture; the snow's name is left alone. */
    @ModifyArg(method = "renderSnowAndRain", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V"))
    // skipcq: JAVA-W0324
    private ResourceLocation atmosphereTweaks$rainLook(ResourceLocation asked) {
        return Water.streaks(asked);
    }
}
