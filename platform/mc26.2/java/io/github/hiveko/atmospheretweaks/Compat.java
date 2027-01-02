package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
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
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import org.joml.Matrix4f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/** The calls that differ between the Minecraft versions, all in one place. This one is for 26.2. */
final class Compat {
    private Compat() {}

    /**
     * True where the dust, the haze and the rain rings wait for an Iris shader pack's last pass (AtmosphereTweaks
     * .afterShaderPack): the shader pack writes its finished picture over everything drawn before that.
     */
    static final boolean AFTER_SHADER_PACK = true;

    private static com.mojang.blaze3d.buffers.GpuBufferSlice keptFog;

    /** Remembers the fog of the main stage for a draw later in the frame. */
    static void keepFog() {
        keptFog = RenderSystem.getShaderFog();
    }

    /** Runs a draw with the fog kept by keepFog, then puts back the one that was set. */
    static void withKeptFog(Runnable draw) {
        com.mojang.blaze3d.buffers.GpuBufferSlice kept = keptFog, now = RenderSystem.getShaderFog();
        keptFog = null;
        if (kept == null) {
            draw.run();
            return;
        }
        RenderSystem.setShaderFog(kept);
        try {
            draw.run();
        } finally {
            if (now != null) RenderSystem.setShaderFog(now);
        }
    }

    /** A pipeline that has the game's Globals block (the clock). */
    static RenderPipeline.Builder globals() {
        return RenderPipeline.builder().withBindGroupLayout(BindGroupLayouts.GLOBALS);
    }

    /** A pass that adds to a picture with depth. */
    static RenderPass pass(CommandEncoder encoder, String name, RenderTarget target) {
        return encoder.createRenderPass(() -> name, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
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
        return Minecraft.getInstance().gameRenderer.mainCamera();
    }

    private static CameraRenderState cameraState() {
        return Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
    }

    /** Is the camera in the air? Under water, in lava and in powder snow the fog has a colour of another kind. */
    static boolean fogOfTheAir() {
        FogType fog = cameraState().fogType;
        return fog == FogType.NONE || fog == FogType.ATMOSPHERIC;
    }

    /** The fog colour of the frame being drawn. */
    static Vector4fc fogColour() {
        return cameraState().fogData.color;
    }

    static Vec3 place(Camera camera) {
        return camera.position();
    }

    /** Has this dimension the sky of the Overworld? */
    static boolean overworldSky(Level level) {
        return level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD;
    }

    /** The way the camera looks, as the game's fog asks for it. */
    static Vector3fc looking(Camera camera) {
        return camera.isPanoramicMode() ? camera.panoramicForwards() : camera.forwardVector();
    }

    /** This frame's sky for the halo, or null where the game draws no sun and no moon. */
    static HaloSky haloSky(ClientLevel level) {
        LevelRenderState state = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState;
        SkyRenderState sky = state.skyRenderState;
        if (sky.skybox != DimensionType.Skybox.OVERWORLD || !fogOfTheAir()) return null;
        return new HaloSky(sky.sunAngle, sky.moonAngle, sky.rainBrightness, sky.moonPhase.index(),
            state.cameraRenderState.viewRotationMatrix, state.cameraRenderState.pos);
    }

    static RenderTarget target() {
        return Minecraft.getInstance().gameRenderer.mainRenderTarget();
    }

    /** The picture with the light of every block light and sky light. */
    static GpuTextureView lightMap() {
        return Minecraft.getInstance().gameRenderer.levelLightmap();
    }

    /** How strong night vision is at the moment, 0 to 1. */
    static float nightVision(LivingEntity seeing, float partial) {
        return GameRenderer.nightVisionScale(seeing, partial);
    }

    static float bossDarkening(GameRenderer renderer, float partial) {
        return renderer.bossOverlayWorldDarkening(partial);
    }

    /** The part of a tick that has passed, as the game draws its world with. */
    static float partial() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    /** The rustle of dry grass. */
    static SoundEvent dryGrass() {
        return SoundEvents.DRY_GRASS;
    }

    static void open(Screen screen) {
        Minecraft.getInstance().gui.setScreen(screen);
    }

    static boolean hasDepth(RenderTarget target) {
        return target.getDepthTextureView() != null;
    }

    private static float partial(LevelRenderState state) {
        // The part of a tick the game draws its world with; this version keeps it out of the state it draws from.
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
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
        // The same values may come in groups of another cut, so the values are compared and not the groups.
        return Set.copyOf(BindGroupLayout.flattenUniforms(a.getBindGroupLayouts())).equals(Set.copyOf(BindGroupLayout.flattenUniforms(b.getBindGroupLayouts()))) &&
            Set.copyOf(BindGroupLayout.flattenSamplers(a.getBindGroupLayouts())).equals(Set.copyOf(BindGroupLayout.flattenSamplers(b.getBindGroupLayouts()))) &&
            Arrays.equals(a.getVertexFormatBindings(), b.getVertexFormatBindings()) &&
            a.getPrimitiveTopology() == b.getPrimitiveTopology() &&
            Objects.equals(a.getDepthStencilState(), b.getDepthStencilState()) &&
            a.getPolygonMode() == b.getPolygonMode() && a.isCull() == b.isCull() &&
            a.getShaderDefines().equals(b.getShaderDefines()) &&
            Arrays.equals(a.getColorTargetStates(), b.getColorTargetStates());
    }

    /** An empty picture of 8-bit colours that shaders can read. */
    static GpuTexture texture(String name, int width, int height) {
        return RenderSystem.getDevice().createTexture(() -> name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, width, height, 1, 1);
    }

    /** That many squares, whose corners the vertex shader works out. */
    static void squares(RenderPass pass, int count) {
        pass.draw(4, count, 0, 0);
    }

    static void triangles(RenderPass pass, GpuBuffer vertices, int count) {
        pass.setVertexBuffer(0, vertices.slice());
        pass.draw(count, 1, 0, 0);
    }

    /** Memory for a mesh of at most this many bytes. */
    static ByteBufferBuilder bytes(int size) {
        return ByteBufferBuilder.exactlySized(size);
    }

    static BufferBuilder triangles(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, format);
    }

    static BufferBuilder quads(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, PrimitiveTopology.QUADS, format);
    }

    static Matrix4f modelView() {
        return RenderSystem.getModelViewMatrixCopy();
    }

    private static final RenderStateDataKey<AtmosphereTweaks.Frame> KEY = RenderStateDataKey.create(() -> "atmosphere-tweaks:dust");
    private static LevelTerrainRenderContext drawing;

    /** now: what the last tick left to draw. The game carries it from where a frame is put together to where it is drawn. */
    static void frames(Supplier<AtmosphereTweaks.Frame> now) {
        LevelExtractionEvents.END_EXTRACTION.register(ctx -> ((FabricRenderState) ctx.levelState()).setData(KEY, now.get()));
        LevelRenderEvents.START_MAIN.register(ctx -> drawing = ctx);
    }

    /** The frame whose main stage has just ended, or null if there is nothing to draw. Asked for once a frame. */
    static Scene scene() {
        LevelTerrainRenderContext ctx = drawing;
        drawing = null;
        AtmosphereTweaks.Frame frame = ctx == null ? null : ((FabricRenderState) ctx.levelState()).getData(KEY);
        if (frame == null) return null;
        CameraRenderState camera = ctx.levelState().cameraRenderState;
        return new Scene(frame, camera.viewRotationMatrix, camera.pos, partial(ctx.levelState()));
    }

    static void reloads(Identifier id, ResourceManagerReloadListener listener) {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(id, listener);
    }

    /** A resource pack inside the mod, off at first. */
    static void pack(ModContainer mod, Identifier id, Component name) {
        ResourceLoader.registerBuiltinPack(id, mod, name, PackActivationType.NORMAL);
    }

    static void tell(LocalPlayer player, Component text) {
        player.sendSystemMessage(text);
    }

    /** The time of day in the Overworld, in ticks, with the days before. */
    static long time(Level level) {
        return level.getOverworldClockTime();
    }

    /** The time this world's sky goes by. */
    static long skyTime(Level level) {
        return level.getDefaultClockTime();
    }

    static RandomSource random() {
        return RandomSource.createThreadLocalInstance();
    }

    static TextureAtlas particlePictures() {
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
    }

    static TextureAtlas blockPictures() {
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
    }

    /** What an atlas hands out for a picture it does not have. */
    static TextureAtlasSprite missing(TextureAtlas atlas) {
        return atlas.missingSprite();
    }

    /** White with this opacity. */
    static int white(float opacity) {
        return ARGB.white(opacity);
    }

    /** How the game draws a particle with a picture of a block. */
    static SingleQuadParticle.Layer layer(TextureAtlasSprite picture) {
        return SingleQuadParticle.Layer.bySprite(picture);
    }

    /** The random numbers the game places its stars with. */
    static RandomSource random(long seed) {
        return RandomSource.createThreadLocalInstance(seed);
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
        return LightCoordsUtil.getLightCoords(level, at);
    }

    /** How far a particle gets, as the game's own particles ask it. */
    static Vec3 collide(Vec3 way, AABB box, Level level, double y) {
        return Entity.collideBoundingBox(CollisionContext.positionContext(y), way, box, level, List.of());
    }

    static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name));
    }
}
