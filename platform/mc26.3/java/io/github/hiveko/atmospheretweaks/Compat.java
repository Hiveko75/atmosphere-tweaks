package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.GaussianSampler;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.OptionalDouble;

/** The calls that differ between the Minecraft versions, all in one place. This one is for 26.3. */
final class Compat {
    private Compat() {}

    /** A pipeline that has the game's Globals block (the clock). */
    static RenderPipeline.Builder globals() {
        return RenderPipeline.builder().withBindGroupLayout(BindGroupLayouts.GLOBALS);
    }

    /** A pass that adds to a picture with depth. */
    static RenderPass pass(CommandEncoder encoder, String name, RenderTarget target) {
        return encoder.createRenderPass(() -> name, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
    }

    static void use(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
    }

    static void picture(RenderPass pass, String name, GpuTextureView picture, GpuSampler sampler) {
        pass.setUniform(name, picture, sampler);
    }

    static void upload(NativeImage image, GpuTexture texture) {
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, image);
    }

    static boolean hasDepth(RenderTarget target) {
        return target.hasDepth();
    }

    static float partial(LevelRenderState state) {
        return state.worldPartialTicks;
    }

    /**
     * The largest buffer of texels a shader can read here. This version does not say what the graphics card can do, so
     * this is what OpenGL 3.1 and Vulkan ask of every one. The mod's largest buffer has 36,000.
     */
    static long maxTexels() {
        return 65536;
    }

    /** Does this pipeline still have both of the game's shaders of that name? */
    static boolean uses(RenderPipeline pipeline, Identifier shader) {
        return shader.equals(pipeline.getShaders().get(ShaderType.VERTEX)) && shader.equals(pipeline.getShaders().get(ShaderType.FRAGMENT));
    }

    /**
     * The biome the game takes a sky or fog value from at a block: the one of its grid cell. Level.getBiome, which this
     * version uses for everything else, moves the borders between biomes about by some blocks.
     */
    static Holder<Biome> biome(Level level, BlockPos at) {
        return level.getBiomeManager().getNoiseBiomeAtPosition(at);
    }

    /** See {@link Sky#cells}. */
    static void cells(Vec3 place, Sky.Cell cell) {
        GaussianSampler.<BlockPos>sample(place.scale(0.25),
            (x, y, z) -> new BlockPos(QuartPos.toBlock(x) + 2, QuartPos.toBlock(y) + 2, QuartPos.toBlock(z) + 2),
            (weight, at) -> cell.accept(at.getX(), at.getY(), at.getZ(), weight));
    }
}
