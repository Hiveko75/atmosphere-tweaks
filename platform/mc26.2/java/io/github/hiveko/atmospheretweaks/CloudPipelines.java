package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import net.minecraft.resources.Identifier;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The pipelines of the soft clouds for 26.2, made from the ones the game is about to use: the same state and bind
 * groups, with the mod's shaders and its block of values.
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
            .withPrimitiveTopology(game.getPrimitiveTopology())
            .withPolygonMode(game.getPolygonMode())
            .withDepthStencilState(Optional.ofNullable(game.getDepthStencilState()))
            .withColorTargetState(game.getColorTargetState())
            .withCull(game.isCull());
        for (BindGroupLayout layout : game.getBindGroupLayouts()) builder.withBindGroupLayout(layout);
        return builder.withBindGroupLayout(BindGroupLayout.builder().withUniform("AtmosphereSky", UniformType.UNIFORM_BUFFER).build()).build();
    }
}
