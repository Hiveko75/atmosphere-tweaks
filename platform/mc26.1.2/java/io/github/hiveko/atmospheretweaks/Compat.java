package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.GaussianSampler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;

/** The calls that differ between the Minecraft versions, all in one place. This one is for 26.1.2. */
final class Compat {
    private Compat() {}

    /** A pass that adds to a picture with depth. */
    static RenderPass pass(CommandEncoder encoder, String name, RenderTarget target) {
        makeCorners();
        return encoder.createRenderPass(() -> name, target.getColorTextureView(), OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty());
    }

    static void use(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(working(pipeline));
    }

    /** The pipeline, or an error if its shaders did not compile: this version would only leave the draw out. */
    static RenderPipeline working(RenderPipeline pipeline) {
        if (RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) return pipeline;
        throw new IllegalStateException("The shaders of " + pipeline.getLocation() + " did not compile; the log has the reason");
    }

    static void picture(RenderPass pass, String name, GpuTextureView picture, GpuSampler sampler) {
        pass.bindTexture(name, picture, sampler);
    }

    static void upload(NativeImage image, GpuTexture texture) {
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, image);
    }

    static Camera camera() {
        return Minecraft.getInstance().gameRenderer.getMainCamera();
    }

    /** What the frame being drawn knows about its camera. */
    static CameraRenderState cameraState() {
        return Minecraft.getInstance().gameRenderer.getGameRenderState().levelRenderState.cameraRenderState;
    }

    static RenderTarget target(GameRenderer renderer) {
        return Minecraft.getInstance().getMainRenderTarget();
    }

    /** How strong night vision is at the moment, 0 to 1. */
    static float nightVision(LivingEntity seeing, float partial) {
        return GameRenderer.getNightVisionScale(seeing, partial);
    }

    static void open(Screen screen) {
        Minecraft.getInstance().setScreen(screen);
    }

    static boolean hasDepth(RenderTarget target) {
        return target.getDepthTextureView() != null;
    }

    static float partial(LevelRenderState state) {
        // The part of a tick the game draws its world with; this version keeps it out of the state it draws from.
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    private static int maxTexels;

    /**
     * The largest buffer of the mod's texels a shader can read here. This version's own code for such buffers knows
     * texels of four bytes at most, so four of them are one of the mod's (byte_texels.glsl).
     */
    static long maxTexels() {
        if (maxTexels == 0) maxTexels = GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE);
        return maxTexels / 4;
    }

    /** Does this pipeline still have both of the game's shaders of that name? */
    static boolean uses(RenderPipeline pipeline, Identifier shader) {
        return shader.equals(pipeline.getVertexShader()) && shader.equals(pipeline.getFragmentShader());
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

    /** Does this pipeline draw like that one: the same bind groups, vertices and state? The shaders are not looked at. */
    static boolean sameState(RenderPipeline a, RenderPipeline b) {
        return Set.copyOf(a.getUniforms()).equals(Set.copyOf(b.getUniforms())) && Set.copyOf(a.getSamplers()).equals(Set.copyOf(b.getSamplers())) &&
            a.getVertexFormat().equals(b.getVertexFormat()) && a.getVertexFormatMode() == b.getVertexFormatMode() &&
            Objects.equals(a.getDepthStencilState(), b.getDepthStencilState()) &&
            a.getPolygonMode() == b.getPolygonMode() && a.isCull() == b.isCull() &&
            a.getShaderDefines().equals(b.getShaderDefines()) &&
            Objects.equals(a.getColorTargetState(), b.getColorTargetState());
    }

    /** An empty picture of 8-bit colours that shaders can read. */
    static GpuTexture texture(String name, int width, int height) {
        return RenderSystem.getDevice().createTexture(() -> name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.RGBA8, width, height, 1, 1);
    }

    private static GpuBuffer corners;

    /**
     * That many squares, whose corners the vertex shader works out. This version draws many of a kind only with a list
     * of corner numbers: two triangles over the four corners of a strip.
     */
    static void squares(RenderPass pass, int count) {
        pass.setIndexBuffer(corners, VertexFormat.IndexType.SHORT);
        pass.drawIndexed(0, 0, 6, count);
    }

    /** Made before a pass is open; inside one this version refuses it. */
    private static void makeCorners() {
        if (corners != null) return;
        ByteBuffer numbers = MemoryUtil.memAlloc(12);
        try {
            for (int corner : new int[]{0, 1, 2, 2, 1, 3}) numbers.putShort((short) corner);
            corners = RenderSystem.getDevice().createBuffer(() -> "Atmosphere Tweaks corners", GpuBuffer.USAGE_INDEX, numbers.flip());
        } finally {
            MemoryUtil.memFree(numbers);
        }
    }

    static void triangles(RenderPass pass, GpuBuffer vertices, int count) {
        pass.setVertexBuffer(0, vertices);
        pass.draw(0, count);
    }

    static BufferBuilder triangles(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, format);
    }

    static BufferBuilder quads(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, VertexFormat.Mode.QUADS, format);
    }

    static Matrix4f modelView() {
        return new Matrix4f(RenderSystem.getModelViewMatrix());
    }

    /** Called with what a frame draws from when the game has put it together, and before its main stage ends. */
    static void frames(Consumer<LevelRenderState> put, Consumer<LevelTerrainRenderContext> main) {
        LevelRenderEvents.END_EXTRACTION.register(ctx -> {
            FrameMemory.nextFrame();
            put.accept(ctx.levelState());
        });
        LevelRenderEvents.START_MAIN.register(main::accept);
    }

    /** A sky or fog colour at the camera, 0 to 1; its fourth part is 1 where the game's value has none. */
    static Vector4fc colour(EnvironmentAttributeProbe probe, EnvironmentAttribute<Integer> attribute, float partial) {
        Vector4f colour = ARGB.vector4fFromARGB32(probe.getValue(attribute, partial));
        if (attribute != EnvironmentAttributes.SUNRISE_SUNSET_COLOR) colour.w = 1f;
        return colour;
    }

    /** One of the game's colour values as four 8-bit parts, or null if it is none. This version keeps them that way. */
    static Integer argb(Object value) {
        return value instanceof Integer colour ? colour : null;
    }

    static Object colour(Object like, int argb) {
        return argb;
    }

    /** The fog colour as AtmosphericFogEnvironment.getBaseColor mixes it here: rounded to 8 bits after every step. */
    static float[] mixed(Vector4fc fog, Vector4fc glow, Vector4fc sky, float towards, float share, float rain, float thunder) {
        int mixed = steps(fog);
        if (towards > 0 && glow.w() > 0) mixed = ARGB.srgbLerp(towards * glow.w(), mixed, steps(glow));
        int above = steps(sky);
        if (rain > 0) above = ARGB.scaleRGB(above, 1 - rain * 0.5f, 1 - rain * 0.5f, 1 - rain * 0.4f);
        if (thunder > 0) above = ARGB.scaleRGB(above, 1 - thunder * 0.5f);
        mixed = ARGB.srgbLerp(share, mixed, above);
        return new float[]{ARGB.redFloat(mixed), ARGB.greenFloat(mixed), ARGB.blueFloat(mixed)};
    }

    private static int steps(Vector4fc colour) {
        return ARGB.color(255, Math.round(colour.x() * 255), Math.round(colour.y() * 255), Math.round(colour.z() * 255));
    }

    static double noise(SimplexNoise noise, double x, double y) {
        return noise.getValue(x, y);
    }

    static int light(BlockAndLightGetter level, BlockPos at) {
        return LevelRenderer.getLightCoords(level, at);
    }

    /** How far a particle gets, as the game's own particles ask it. */
    static Vec3 collide(Vec3 way, AABB box, Level level, double y) {
        return Entity.collideBoundingBox(null, way, box, level, List.of());
    }

    static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name));
    }
}
