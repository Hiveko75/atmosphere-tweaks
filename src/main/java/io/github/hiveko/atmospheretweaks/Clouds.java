package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;

import java.nio.ByteOrder;

/**
 * Soft clouds, and the sun's and the moon's light on them: the game's own clouds drawn with the resource pack's
 * shaders (based on Fluffy Fancy Clouds by Water_puddle). The mod swaps the pipeline in the one place where the
 * game draws its clouds; mesh, colour, fog and draw calls stay the game's. The light needs the sun angle, the day
 * time and the rain, and both need the fog colour for the clouds of the evening ({@link CloudFog}); the mod hands
 * them over in a small block of values of its own.
 */
public final class Clouds {
    private static final RenderPipeline[] SOFT = {soft(false), soft(true)};
    private static final RenderPipeline[] LIT = {lit(false), lit(true)};

    private static volatile boolean soft, light;
    private static boolean failed, fogFailed;
    private static GpuBufferSlice values;
    private static boolean drawing;

    private Clouds() {}

    /** The same state and bind groups as the game's cloud pipelines in 26.4.1, with the mod's shaders. */
    private static RenderPipeline.Builder like(String name, String shader, boolean cull) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Identifier.parse("atmosphere-tweaks:pipeline/" + name + (cull ? "" : "_flat")))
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
            .withCull(cull);
    }

    private static RenderPipeline soft(boolean cull) {
        return like("clouds_soft", "clouds_soft", cull).build();
    }

    private static RenderPipeline lit(boolean cull) {
        return like("clouds_lit", "clouds_lit", cull).build();
    }

    /** For the checks. */
    static RenderPipeline pipeline(boolean lit, boolean cull) {
        return (lit ? LIT : SOFT)[cull ? 1 : 0];
    }

    /** The settings: soft clouds, and the light on them (which uses the soft clouds too). */
    static void set(boolean softClouds, boolean cloudLight) {
        soft = softClouds;
        light = cloudLight;
        failed = fogFailed = false;
    }

    static boolean inUse() {
        return (soft || light) && !failed;
    }

    /**
     * Called before the clouds are drawn, outside any pass: writes the sun angle, the day time, the rain number and
     * the evening's fog colour where the shaders find them. Without them the game's own clouds are drawn.
     */
    public static void prepare() {
        values = null;
        if (!inUse()) return;
        try {
            Minecraft client = Minecraft.getInstance();
            ClientLevel level = client.level;
            if (level == null) return;
            float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            // The sun angle the game's own sky uses for this frame, in radians.
            float sunAngle = client.gameRenderer.mainCamera().attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, partial) * 0.017453292f;
            Vector3f fog = eveningFog(client, level, partial);
            var device = RenderSystem.getDevice();
            int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
            try (var block = device.createCommandEncoder().transientMemory().allocateGpuMapped(32L, align, GpuBuffer.USAGE_UNIFORM)) {
                block.data().order(ByteOrder.nativeOrder())
                    .putFloat((float) (sunAngle - Math.PI / 2))
                    .putFloat((float) (level.getOverworldClockTime() % 192000L) + partial)
                    .putFloat(Sky.lightNumber()).putFloat(0f)
                    .putFloat(fog.x).putFloat(fog.y).putFloat(fog.z).putFloat(0f);
                values = block.slice();
            }
        } catch (RuntimeException | LinkageError e) {
            values = null;
            fail(e);
        }
    }

    /** See {@link CloudFog}. If it fails the clouds keep the frame's fog colour and everything else goes on. */
    private static Vector3f eveningFog(Minecraft client, ClientLevel level, float partial) {
        if (!fogFailed) {
            try {
                return CloudFog.shift(client, level, partial);
            } catch (RuntimeException | LinkageError e) {
                fogFailed = true;
                AtmosphereTweaks.LOG.error("Working out the evening's fog colour for the clouds failed. The clouds have the fog's own colour until the settings change", e);
            }
        }
        return new Vector3f();
    }

    /** Called where the game picks its cloud pipeline. Iris shader packs keep the game's. */
    public static RenderPipeline select(RenderPipeline vanilla, boolean cull) {
        drawing = false;
        if (!inUse() || values == null || EndVeilRenderer.shaderPackInUse()) return vanilla;
        drawing = true;
        return (light ? LIT : SOFT)[cull ? 1 : 0];
    }

    /** Called after the game has bound its own values for the cloud pass. */
    public static void bind(RenderPass pass) {
        if (drawing && values != null) pass.setUniform("AtmosphereSky", values);
    }

    public static void fail(Throwable e) {
        if (!failed) AtmosphereTweaks.LOG.error("The mod's clouds failed. The game's own clouds are drawn until the settings change", e);
        failed = true;
        drawing = false;
    }
}
