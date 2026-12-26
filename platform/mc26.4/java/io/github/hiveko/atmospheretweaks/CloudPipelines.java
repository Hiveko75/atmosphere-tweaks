package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;

/** The pipelines of the soft clouds for 26.4, where all see-through things are drawn in one pass. */
final class CloudPipelines {
    private static final RenderPipeline[] SOFT = {like("clouds_soft", false), like("clouds_soft", true)};
    private static final RenderPipeline[] LIT = {like("clouds_lit", false), like("clouds_lit", true)};

    private CloudPipelines() {}

    /** The same state and bind groups as the game's cloud pipelines in 26.4.1, with the mod's shaders. */
    private static RenderPipeline like(String shader, boolean cull) {
        return Compat.globals()
            .withLocation(Identifier.parse("atmosphere-tweaks:pipeline/" + shader + (cull ? "" : "_flat")))
            .withVertexShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withFragmentShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.CLOUD_INFO)
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("AtmosphereSky", UniformType.UNIFORM_BUFFER).build())
            .withDepthStencilState(DepthStencilState.DEFAULT)
            .withCull(cull)
            .build();
    }

    /** The mod's pipeline in place of one of the game's for the clouds. */
    static RenderPipeline choose(RenderPipeline vanilla, boolean lit, boolean cull) {
        return (lit ? LIT : SOFT)[cull ? 1 : 0];
    }
}
