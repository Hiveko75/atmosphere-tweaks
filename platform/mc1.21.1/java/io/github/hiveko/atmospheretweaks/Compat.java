package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.hiveko.atmospheretweaks.gl.CommandEncoder;
import io.github.hiveko.atmospheretweaks.gl.FrameValues;
import io.github.hiveko.atmospheretweaks.gl.GpuBuffer;
import io.github.hiveko.atmospheretweaks.gl.GpuSampler;
import io.github.hiveko.atmospheretweaks.gl.GpuTexture;
import io.github.hiveko.atmospheretweaks.gl.GpuTextureView;
import io.github.hiveko.atmospheretweaks.gl.RenderPass;
import io.github.hiveko.atmospheretweaks.gl.RenderPipeline;
import io.github.hiveko.atmospheretweaks.gl.RenderSystem;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourcePackActivationType;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL31C;

import java.util.List;
import java.util.function.Supplier;

/** The calls that differ between the Minecraft versions, all in one place. This one is for 1.21.1. */
public final class Compat {
    private static final Matrix4f view = new Matrix4f();
    private static boolean inSky;

    private Compat() {}

    /** Not in this version: with an Iris shader pack the dust, the haze and the rain rings are drawn as without one. */
    static final boolean AFTER_SHADER_PACK = false;

    static void keepFog() {}

    static void withKeptFog(Runnable draw) {
        draw.run();
    }

    /** A pass that adds to the picture the game is drawing. */
    static RenderPass pass(CommandEncoder encoder, String name, RenderTarget target) {
        return new RenderPass(inSky);
    }

    static void use(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(pipeline);
    }

    /** The pipeline, or an error if its shaders do not compile. */
    static RenderPipeline working(RenderPipeline pipeline) {
        return pipeline.ready();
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

    static Vec3 place(Camera camera) {
        return camera.getPosition();
    }

    /** Has this dimension the sky of the Overworld? */
    static boolean overworldSky(Level level) {
        return !(level instanceof ClientLevel client) || client.effects().skyType() == DimensionSpecialEffects.SkyType.NORMAL;
    }

    /** Called from the game's sky, after the sun, the moon and the stars. */
    public static void ring(Matrix4f turn, Matrix4f projection, float partial) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        view.set(turn);
        RenderSystem.frame(projection);
        inSky = true;
        try {
            HazeRing.draw(target(), level.getSunAngle(partial), new Vector4f(com.mojang.blaze3d.systems.RenderSystem.getShaderFogColor()));
        } finally {
            inSky = false;
        }
    }

    /** This frame's sky for the halo, or null where the game draws no sun and no moon. The moon stands opposite the sun here. */
    static HaloSky haloSky(ClientLevel level) {
        Camera camera = camera();
        if (!overworldSky(level) || camera.getFluidInCamera() != FogType.NONE) return null;
        float partial = camera.getPartialTickTime(), sun = level.getSunAngle(partial);
        return new HaloSky(sun, sun + (float) Math.PI, 1 - level.getRainLevel(partial), level.getMoonPhase(), view, camera.getPosition());
    }

    static RenderTarget target() {
        return Minecraft.getInstance().getMainRenderTarget();
    }

    /** The picture with the light of every block light and sky light. */
    static GpuTextureView lightMap() {
        var light = Minecraft.getInstance().gameRenderer.lightTexture();
        light.turnOnLightLayer();
        int id = com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(2);
        light.turnOffLightLayer();
        return new GpuTextureView(id);
    }

    static float bossDarkening(GameRenderer renderer, float partial) {
        return renderer.getDarkenWorldAmount(partial);
    }

    /** The part of a tick that has passed, as the game draws its world with. */
    static float partial() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    /** The rustle of dry grass, which this version does not have. */
    static SoundEvent dryGrass() {
        return null;
    }

    static void open(Screen screen) {
        Minecraft.getInstance().setScreen(screen);
    }

    static boolean hasDepth(RenderTarget target) {
        return target.useDepth;
    }

    private static int maxTexels;

    /** The largest buffer of texels a shader can read here. */
    static long maxTexels() {
        if (maxTexels == 0) maxTexels = GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE);
        return maxTexels;
    }

    /** Does this pipeline still have both of the game's shaders of that name? */
    static boolean uses(RenderPipeline pipeline, ResourceLocation shader) {
        return shader.equals(pipeline.getVertexShader()) && shader.equals(pipeline.getFragmentShader());
    }

    /** The game's own state is not looked at in this version: the mod draws its parts of the sky itself. */
    static boolean sameState(RenderPipeline a, RenderPipeline b) {
        return true;
    }

    /** The biome the game takes a sky or fog value from at a block: the one of its grid cell. */
    static Holder<Biome> biome(Level level, BlockPos at) {
        return level.getBiomeManager().getNoiseBiomeAtPosition(at);
    }

    private static final double[] SHARES = {0, 1, 4, 6, 4, 1, 0};

    /** See {@link Sky#cells}. The game's own blend (CubicSampler, read in 1.21.1) hands out colours only, so it is written out here. */
    static void cells(Vec3 place, Sky.Cell cell) {
        double x = place.x * 0.25 - 0.5, y = place.y * 0.25 - 0.5, z = place.z * 0.25 - 0.5;
        int cellX = Mth.floor(x), cellY = Mth.floor(y), cellZ = Mth.floor(z);
        for (int i = 0; i < 6; i++) {
            double wide = Mth.lerp(x - cellX, SHARES[i + 1], SHARES[i]);
            for (int j = 0; j < 6; j++) {
                double high = wide * Mth.lerp(y - cellY, SHARES[j + 1], SHARES[j]);
                for (int k = 0; k < 6; k++) {
                    double weight = high * Mth.lerp(z - cellZ, SHARES[k + 1], SHARES[k]);
                    cell.accept(QuartPos.toBlock(cellX - 2 + i) + 2, QuartPos.toBlock(cellY - 2 + j) + 2, QuartPos.toBlock(cellZ - 2 + k) + 2, weight);
                }
            }
        }
    }

    /** An empty picture of 8-bit colours that shaders can read. */
    static GpuTexture texture(String name, int width, int height) {
        return RenderSystem.getDevice().createTexture(width, height);
    }

    /** That many squares, whose corners the vertex shader works out. */
    static void squares(RenderPass pass, int count) {
        pass.squares(count);
    }

    static void triangles(RenderPass pass, GpuBuffer vertices, int count) {
        pass.triangles(vertices, count);
    }

    /** Memory for a mesh of at most this many bytes. */
    static ByteBufferBuilder bytes(int size) {
        return new ByteBufferBuilder(size);
    }

    static BufferBuilder triangles(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, format);
    }

    static BufferBuilder quads(ByteBufferBuilder bytes, VertexFormat format) {
        return new BufferBuilder(bytes, VertexFormat.Mode.QUADS, format);
    }

    /** The turn of the camera, which the sky is drawn with. */
    static Matrix4f modelView() {
        return new Matrix4f(view);
    }

    private static AtmosphereTweaks.Frame now;
    private static Scene drawing;

    /** frame: what the last tick left to draw. */
    static void frames(Supplier<AtmosphereTweaks.Frame> frame) {
        WorldRenderEvents.START.register(ctx -> {
            FrameValues.nextFrame();
            view.set(ctx.positionMatrix());
            RenderSystem.frame(ctx.projectionMatrix());
            now = frame.get();
        });
        // Where the game's particles have been drawn: ordinarily before the clouds. With the graphics setting Fabulous!
        // water, particles, clouds and rain have pictures of their own until the end; what is drawn before that would end
        // up behind them, so the mod waits.
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
            if (!ctx.advancedTranslucency()) draw(ctx);
        });
        WorldRenderEvents.LAST.register(ctx -> {
            if (ctx.advancedTranslucency()) draw(ctx);
            // The clouds and the rain are drawn by now.
            AtmosphereTweaks.levelEnds();
        });
    }

    private static void draw(WorldRenderContext ctx) {
        AtmosphereTweaks.Frame frame = now;
        now = null;
        if (frame == null) return;
        drawing = new Scene(frame, view, ctx.camera().getPosition(), ctx.tickCounter().getGameTimeDeltaPartialTick(false));
        AtmosphereTweaks.afterMainStage();
    }

    /** The frame to draw. Asked for once a frame. */
    static Scene scene() {
        Scene scene = drawing;
        drawing = null;
        return scene;
    }

    static void reloads(ResourceLocation id, ResourceManagerReloadListener listener) {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public ResourceLocation getFabricId() {
                return id;
            }

            @Override
            public void onResourceManagerReload(ResourceManager resources) {
                RenderPipeline.forgetAll();
                listener.onResourceManagerReload(resources);
            }
        });
    }

    /** A resource pack inside the mod, off at first. */
    static void pack(ModContainer mod, ResourceLocation id, Component name) {
        ResourceManagerHelper.registerBuiltinResourcePack(id, mod, name, ResourcePackActivationType.NORMAL);
    }

    static void tell(LocalPlayer player, Component text) {
        player.displayClientMessage(text, false);
    }

    /** The time of day in the Overworld, in ticks, with the days before. */
    static long time(Level level) {
        return level.getDayTime();
    }

    /** The time this world's sky goes by. */
    static long skyTime(Level level) {
        return level.getDayTime();
    }

    static RandomSource random() {
        return RandomSource.createNewThreadLocalInstance();
    }

    static TextureAtlas particlePictures() {
        return (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
    }

    static TextureAtlas blockPictures() {
        return Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
    }

    /** What an atlas hands out for a picture it does not have. */
    static TextureAtlasSprite missing(TextureAtlas atlas) {
        return atlas.getSprite(MissingTextureAtlasSprite.getLocation());
    }

    /** White with this opacity. */
    static int white(float opacity) {
        return Mth.floor(opacity * 255) << 24 | 0xFFFFFF;
    }

    /** How the game draws a particle with a picture of a block. */
    static Quad.Layer layer(TextureAtlasSprite picture) {
        return Quad.Layer.TERRAIN;
    }

    /** The random numbers the game places its stars with. */
    static RandomSource random(long seed) {
        return RandomSource.create(seed);
    }

    /** One of the mod's colour values as four 8-bit parts, or null if it is none. */
    static Integer argb(Object value) {
        return value instanceof Integer colour ? colour : null;
    }

    static Object colour(Object like, int argb) {
        return argb;
    }

    static double noise(SimplexNoise noise, double x, double y) {
        return noise.getValue(x, y);
    }

    static int light(BlockAndTintGetter level, BlockPos at) {
        return LevelRenderer.getLightColor(level, at);
    }

    /** How far a particle gets, as the game's own particles ask it. */
    static Vec3 collide(Vec3 way, AABB box, Level level, double y) {
        return Entity.collideBoundingBox(null, way, box, level, List.of());
    }

    static Block block(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(name));
    }
}
