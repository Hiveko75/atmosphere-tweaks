package io.github.hiveko.atmospheretweaks;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.resources.Identifier;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The pipelines of the soft clouds for 26.3. The game has eight for its clouds here: with sides and flat, each for the
 * ordinary draw and for the three passes of Improved Transparency. The mod makes its own from the one the game is about
 * to use: the same state, bind groups and defines, with the mod's shaders and its block of values.
 */
final class CloudPipelines {
    private static final Identifier VANILLA_SHADER = Identifier.withDefaultNamespace("core/clouds");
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
            .withPushConstantSize(game.pushConstantSize())
            .withDepthStencilState(Optional.ofNullable(game.getDepthStencilState()))
            .withCull(game.isCull());
        for (BindGroupLayout layout : game.getBindGroupLayouts()) builder.withBindGroupLayout(layout);
        builder.withBindGroupLayout(BindGroupLayout.builder().withUniform("AtmosphereSky", UniformType.UNIFORM_BUFFER).build());
        for (int i = 0; i < game.getColorTargetStates().size(); i++) {
            var state = game.getColorTargetStates().get(i);
            if (state == null) builder.withUnusedColorTargetState(i);
            else builder.withColorTargetState(i, state);
        }
        game.getShaderDefines().flags().forEach(builder::withShaderDefine);
        game.getShaderDefines().values().forEach((name, value) -> {
            if (value.matches("-?\\d+")) builder.withShaderDefine(name, Integer.parseInt(value));
            else builder.withShaderDefine(name, Float.parseFloat(value));
        });
        return builder.build();
    }
}
