package io.github.hiveko.atmospheretweaks.gl;

import com.mojang.blaze3d.shaders.FogShape;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

/** The values the newer versions hand to every shader, taken from what 1.21.1 knows at the moment they are asked for. */
public final class RenderSystem {
    private static final Matrix4f projection = new Matrix4f();
    private static final SamplerCache SAMPLERS = new SamplerCache();
    private static final DynamicUniforms TRANSFORMS = new DynamicUniforms();
    /** The mod's fog in the air, beside the game's at the edge of the view: from and to, or nothing. */
    private static float airStart, airEnd;
    private static boolean air;

    private RenderSystem() {}

    public static GpuDevice getDevice() {
        return GpuDevice.INSTANCE;
    }

    public static void frame(Matrix4fc levelProjection) {
        projection.set(levelProjection);
    }

    public static void airFog(boolean on, float start, float end) {
        air = on;
        airStart = start;
        airEnd = end;
    }

    /** The projection of the level being drawn, with the bobbing of the view in it. */
    public static GpuBufferSlice getProjectionMatrixBuffer() {
        return FrameValues.write(64, bytes -> projection.get(0, bytes));
    }

    /** Fog in the shape of the game's block, see include/game/fog.glsl. */
    public static GpuBufferSlice getShaderFog() {
        float[] colour = com.mojang.blaze3d.systems.RenderSystem.getShaderFogColor();
        float start = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart(), end = com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
        boolean round = com.mojang.blaze3d.systems.RenderSystem.getShaderFogShape() == FogShape.SPHERE;
        return FrameValues.write(48, bytes -> bytes.putFloat(colour[0]).putFloat(colour[1]).putFloat(colour[2]).putFloat(colour[3])
            .putFloat(air ? airStart : 1e9f).putFloat(air ? airEnd : 2e9f).putFloat(start).putFloat(end).putFloat(round ? 1 : 0));
    }

    public static GpuBufferSlice getGlobalSettingsUniform() {
        return FrameValues.write(16, bytes -> bytes.putFloat(com.mojang.blaze3d.systems.RenderSystem.getShaderGameTime()));
    }

    public static void bindDefaultUniforms(RenderPass pass) {
        pass.setUniform("Projection", getProjectionMatrixBuffer());
        pass.setUniform("Fog", getShaderFog());
        pass.setUniform("Globals", getGlobalSettingsUniform());
    }

    public static SamplerCache getSamplerCache() {
        return SAMPLERS;
    }

    public static DynamicUniforms getDynamicUniforms() {
        return TRANSFORMS;
    }

    public static final class SamplerCache {
        public GpuSampler getClampToEdge(FilterMode filter) {
            return new GpuSampler(filter);
        }
    }

    public static final class DynamicUniforms {
        public GpuBufferSlice writeTransform(Matrix4fc modelView, Vector4fc colour, Vector3fc offset, Matrix4fc texture) {
            return FrameValues.write(160, bytes -> {
                modelView.get(0, bytes);
                colour.get(64, bytes);
                offset.get(80, bytes);
                texture.get(96, bytes);
            });
        }
    }
}
