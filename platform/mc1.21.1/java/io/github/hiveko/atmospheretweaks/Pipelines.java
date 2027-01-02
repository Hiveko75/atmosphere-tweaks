package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.hiveko.atmospheretweaks.gl.RenderPipeline;
import io.github.hiveko.atmospheretweaks.gl.RenderPipeline.Blend;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/** The mod's own shaders and how they are drawn, for 1.21.1; see the package gl. */
final class Pipelines {
    /** The define that makes a shader read its spawns from the buffer that stays on the graphics card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    /** Stand for what the game draws its End sky and its sky disc with, so that the shared code can ask about them. */
    static final RenderPipeline GAME_END_SKY = game("end_sky", "position_tex_color", DefaultVertexFormat.POSITION_TEX_COLOR, Blend.TRANSLUCENT);
    static final RenderPipeline GAME_SKY = game("sky", "sky", DefaultVertexFormat.POSITION, Blend.NONE);

    private Pipelines() {}

    private static RenderPipeline game(String name, String shader, VertexFormat format, Blend blend) {
        ResourceLocation id = ResourceLocation.withDefaultNamespace("core/" + shader);
        return new RenderPipeline(ResourceLocation.withDefaultNamespace("pipeline/" + name), id, id, Set.of(), format, blend, false);
    }

    private static RenderPipeline own(String name, String shader, String define, VertexFormat format, Blend blend, boolean depthTest) {
        ResourceLocation id = ResourceLocation.parse("atmosphere-tweaks:core/" + shader);
        return new RenderPipeline(ResourceLocation.parse("atmosphere-tweaks:pipeline/" + name), id, id,
            define == null ? Set.of() : Set.of(define), format, blend, depthTest);
    }

    /** The dust in the air. Resident: its spawns and the height map stay on the graphics card. */
    static RenderPipeline dust(boolean resident) {
        return own(resident ? "dust_resident" : "dust", "dust", resident ? RESIDENT_DEFINE : null, DefaultVertexFormat.POSITION, Blend.TRANSLUCENT, true);
    }

    /** Spawns with a picture. Glow: their light is added to what is there. */
    static RenderPipeline spawns(String shader, String block, boolean glow, boolean resident) {
        return own(resident ? shader + "_resident" : shader, shader, resident ? RESIDENT_DEFINE : null, DefaultVertexFormat.POSITION,
            glow ? Blend.LIGHTNING : Blend.TRANSLUCENT, true);
    }

    /** define: how the shader gets the stars, or null. */
    static RenderPipeline endVeil(String name, String define) {
        return own(name, "end_veil", define, DefaultVertexFormat.POSITION_TEX_COLOR, Blend.TRANSLUCENT, false);
    }

    static RenderPipeline skyBand() {
        return own("sky_band", "sky_band", null, DefaultVertexFormat.POSITION, Blend.NONE, false);
    }

    static RenderPipeline hazeRing() {
        return own("haze_ring", "haze_ring", null, DefaultVertexFormat.POSITION_COLOR, Blend.TRANSLUCENT, false);
    }

    /** One square over the whole picture. */
    static RenderPipeline skyHalo() {
        return own("sky_halo", "sky_halo", null, DefaultVertexFormat.POSITION, Blend.SCREEN, false);
    }
}
