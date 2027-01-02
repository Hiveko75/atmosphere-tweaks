package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.Identifier;

/**
 * The mod's own pipelines, apart from the clouds' ({@link CloudPipelines}): which shaders, which values they get, and how
 * what they draw goes onto the picture. Kept in one place because Minecraft versions describe them differently.
 */
final class Pipelines {
    // The game binds Globals, Fog, Projection and Lighting to every shader that has them, named here or not; its own
    // pipelines for the sky leave Globals out, so these do too.

    /** The define that makes a shader read its spawns from the buffer that stays on the graphics card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    /** What a texel of that buffer is here: four bytes, see byte_texels.glsl. */
    private static final TextureFormat TEXEL = TextureFormat.RGBA8;

    private Pipelines() {}

    private static Identifier id(String path) {
        return Identifier.parse("atmosphere-tweaks:" + path);
    }

    private static RenderPipeline.Builder builder(String name, String vertex, String fragment, String... values) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
            .withLocation(id("pipeline/" + name))
            .withVertexShader(Identifier.parse(vertex))
            .withFragmentShader(Identifier.parse(fragment));
        for (String value : values) builder.withUniform(value, UniformType.UNIFORM_BUFFER);
        return builder;
    }

    /** Small squares in the world: tested against the depth, not written to it, lit and in the game's fog. */
    private static RenderPipeline.Builder squares(String name, String shader, boolean picture, BlendFunction blend, String... values) {
        RenderPipeline.Builder builder = builder(name, "atmosphere-tweaks:core/" + shader, "atmosphere-tweaks:core/" + shader, values)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withUniform("Fog", UniformType.UNIFORM_BUFFER)
            .withSampler("Sampler2")
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            .withDepthStencilState(new DepthStencilState(DepthStencilState.DEFAULT.depthTest(), false))
            .withColorTargetState(new ColorTargetState(blend))
            .withCull(false);
        return picture ? builder.withSampler("Sampler0") : builder;
    }

    /** The dust in the air. Resident: its spawns and the height map stay on the graphics card. */
    static RenderPipeline dust(boolean resident) {
        return resident ? squares("dust_resident", "dust", false, BlendFunction.TRANSLUCENT, "DustView").withShaderDefine(RESIDENT_DEFINE)
                .withUniform("DustData", UniformType.TEXEL_BUFFER, TEXEL).build()
            : squares("dust", "dust", false, BlendFunction.TRANSLUCENT, "DustView", "DustGrains", "DustHeights").build();
    }

    /** Spawns with a picture. Glow: their light is added to what is there. Block: how the names of its values start. */
    static RenderPipeline spawns(String shader, String block, boolean glow, boolean resident) {
        BlendFunction blend = glow ? BlendFunction.LIGHTNING : BlendFunction.TRANSLUCENT;
        return resident ? squares(shader + "_resident", shader, true, blend, block + "View").withShaderDefine(RESIDENT_DEFINE)
                .withUniform(block + "Data", UniformType.TEXEL_BUFFER, TEXEL).build()
            : squares(shader, shader, true, blend, block + "View", block + "Spawns").build();
    }

    /** The same values and state as the game's pipeline for the End sky. define: how the shader gets the stars, or null. */
    static RenderPipeline endVeil(String name, String define) {
        var builder = builder(name, "atmosphere-tweaks:core/end_veil", "atmosphere-tweaks:core/end_veil", "DynamicTransforms", "Projection")
            .withSampler("Sampler0")
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS);
        return (define == null ? builder : builder.withShaderDefine(define)).build();
    }

    /** The same state and values as the game's pipeline for the sky disc, with the mod's shaders. */
    static RenderPipeline skyBand() {
        return builder("sky_band", "atmosphere-tweaks:core/sky_band", "atmosphere-tweaks:core/sky_band", "DynamicTransforms", "Projection", "Fog")
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.TRIANGLE_FAN)
            .build();
    }

    /**
     * The game's pipeline for the sunrise glow with two differences: a list of triangles in place of a triangle fan, so
     * that a whole band is one draw call, and a vertex shader that sets the heights.
     */
    static RenderPipeline hazeRing() {
        return builder("haze_ring", "atmosphere-tweaks:core/haze_ring", "minecraft:core/position_color", "DynamicTransforms", "Projection")
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.TRIANGLES)
            .build();
    }

    /** One square over the whole picture, blended as picture * (1 - light) + light; the picture's alpha stays. */
    static RenderPipeline skyHalo() {
        BlendFunction blend = new BlendFunction(SourceFactor.ONE, DestFactor.ONE_MINUS_SRC_COLOR, SourceFactor.ZERO, DestFactor.ONE);
        return builder("sky_halo", "atmosphere-tweaks:core/sky_halo", "atmosphere-tweaks:core/sky_halo", "Projection", "SkyHalo")
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            .withColorTargetState(new ColorTargetState(blend))
            .withCull(false)
            .build();
    }
}
