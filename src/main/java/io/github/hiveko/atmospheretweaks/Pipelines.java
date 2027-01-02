package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;

/**
 * The mod's own pipelines, apart from the clouds' ({@link CloudPipelines}): which shaders, which values they get, and how
 * what they draw goes onto the picture. Kept in one place because Minecraft versions describe them differently.
 */
final class Pipelines {
    /** The define that makes a shader read its spawns from the buffer that stays on the graphics card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    /** What a texel of that buffer is: four unsigned 32-bit numbers. Floats are stored bit for bit. */
    private static final GpuFormat TEXEL = GpuFormat.RGBA32_UINT;

    private Pipelines() {}

    private static Identifier id(String path) {
        return Identifier.parse("atmosphere-tweaks:" + path);
    }

    /** Small squares in the world: tested against the depth, not written to it, lit and in the game's fog. */
    private static RenderPipeline.Builder squares(String name, String shader, boolean picture, BlendFunction blend) {
        return RenderPipeline.builder()
            .withLocation(id("pipeline/" + name))
            .withVertexShader(id("core/" + shader))
            .withFragmentShader(id("core/" + shader))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(picture ? BindGroupLayouts.SAMPLER0_SAMPLER2 : BindGroupLayouts.SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(DepthStencilState.DEFAULT.depthTest(), false))
            .withColorTargetState(new ColorTargetState(blend))
            .withCull(false);
    }

    /** The dust in the air. Resident: its spawns and the height map stay on the graphics card. */
    static RenderPipeline dust(boolean resident) {
        var values = BindGroupLayout.builder().withUniform("DustView", UniformType.UNIFORM_BUFFER);
        if (resident) {
            return squares("dust_resident", "dust", false, BlendFunction.TRANSLUCENT).withShaderDefine(RESIDENT_DEFINE)
                .withBindGroupLayout(values.withUniform("DustData", UniformType.TEXEL_BUFFER, TEXEL).build()).build();
        }
        return squares("dust", "dust", false, BlendFunction.TRANSLUCENT)
            .withBindGroupLayout(values.withUniform("DustGrains", UniformType.UNIFORM_BUFFER)
                .withUniform("DustHeights", UniformType.UNIFORM_BUFFER).build()).build();
    }

    /** Spawns with a picture. Glow: their light is added to what is there. Block: how the names of its values start. */
    static RenderPipeline spawns(String shader, String block, boolean glow, boolean resident) {
        BlendFunction blend = glow ? BlendFunction.LIGHTNING : BlendFunction.TRANSLUCENT;
        var values = BindGroupLayout.builder().withUniform(block + "View", UniformType.UNIFORM_BUFFER);
        if (resident) {
            return squares(shader + "_resident", shader, true, blend).withShaderDefine(RESIDENT_DEFINE)
                .withBindGroupLayout(values.withUniform(block + "Data", UniformType.TEXEL_BUFFER, TEXEL).build()).build();
        }
        return squares(shader, shader, true, blend)
            .withBindGroupLayout(values.withUniform(block + "Spawns", UniformType.UNIFORM_BUFFER).build()).build();
    }

    /** The same bind groups and state as the game's pipeline for the End sky. define: how the shader gets the stars, or null. */
    static RenderPipeline endVeil(String name, String define) {
        var builder = Compat.globals()
            .withLocation(id("pipeline/" + name))
            .withVertexShader(id("core/end_veil"))
            .withFragmentShader(id("core/end_veil"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS);
        return (define == null ? builder : builder.withShaderDefine(define)).build();
    }

    /** The same state and bind groups as the game's pipeline for the sky disc, with the mod's shaders. */
    static RenderPipeline skyBand() {
        return Compat.globals()
            .withLocation(id("pipeline/sky_band"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withVertexShader(id("core/sky_band"))
            .withFragmentShader(id("core/sky_band"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_FAN)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();
    }

    /**
     * The game's pipeline for the sunrise glow with two differences: a list of triangles in place of a triangle fan, so
     * that a whole band is one draw call, and a vertex shader that sets the heights.
     */
    static RenderPipeline hazeRing() {
        return Compat.globals()
            .withLocation(id("pipeline/haze_ring"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader(id("core/haze_ring"))
            .withFragmentShader("core/position_color")
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();
    }

    /** One square over the whole picture, blended as picture * (1 - light) + light; the picture's alpha stays. */
    static RenderPipeline skyHalo() {
        return RenderPipeline.builder()
            .withLocation(id("pipeline/sky_halo"))
            .withVertexShader(id("core/sky_halo"))
            .withFragmentShader(id("core/sky_halo"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("SkyHalo", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withColorTargetState(new ColorTargetState(new BlendFunction(BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_COLOR, BlendFactor.ZERO, BlendFactor.ONE)))
            .withCull(false)
            .build();
    }
}
