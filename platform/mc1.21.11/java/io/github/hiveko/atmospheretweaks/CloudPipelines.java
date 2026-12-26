package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import net.minecraft.resources.Identifier;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The pipelines of the soft clouds for 1.21.11, made from the ones the game is about to use: the same state and
 * values, with the mod's shaders and its block of values.
 */
final class CloudPipelines {
    private static final Identifier VANILLA_SHADER = Identifier.withDefaultNamespace("core/rendertype_clouds");
    private static final Map<RenderPipeline, RenderPipeline> SOFT = new IdentityHashMap<>(), LIT = new IdentityHashMap<>();

    private CloudPipelines() {}

    /** The mod's pipeline in place of one of the game's for the clouds; a pipeline another mod has put there stays. */
    static RenderPipeline choose(RenderPipeline vanilla, boolean lit, boolean cull) {
        if (!Compat.uses(vanilla, VANILLA_SHADER)) return vanilla;
        return (lit ? LIT : SOFT).computeIfAbsent(vanilla, game -> like(game, lit ? "clouds_lit" : "clouds_soft"));
    }

    private static RenderPipeline like(RenderPipeline game, String shader) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
            .withLocation(Identifier.parse("atmosphere-tweaks:pipeline/" + shader + "/" + game.getLocation().getPath().replace("pipeline/", "")))
            .withVertexShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withFragmentShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withVertexFormat(game.getVertexFormat(), game.getVertexFormatMode())
            .withPolygonMode(game.getPolygonMode())
            .withDepthTestFunction(game.getDepthTestFunction())
            .withDepthWrite(game.isWriteDepth())
            .withDepthBias(game.getDepthBiasScaleFactor(), game.getDepthBiasConstant())
            .withColorWrite(game.isWriteColor(), game.isWriteAlpha())
            .withColorLogic(game.getColorLogic())
            .withCull(game.isCull());
        game.getBlendFunction().ifPresent(builder::withBlend);
        game.getSamplers().forEach(builder::withSampler);
        for (var value : game.getUniforms()) {
            if (value.textureFormat() == null) builder.withUniform(value.name(), value.type());
            else builder.withUniform(value.name(), value.type(), value.textureFormat());
        }
        return builder.withUniform("AtmosphereSky", UniformType.UNIFORM_BUFFER).build();
    }
}
