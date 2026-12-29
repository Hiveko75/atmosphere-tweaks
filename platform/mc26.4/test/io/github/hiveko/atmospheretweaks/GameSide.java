package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.resources.Identifier;

/** What the checks need from the game and what differs between its versions. This one is for 26.4. */
final class GameSide {
    /** The checks of 26.4's hooks that name its methods; TestHooks looks at the hooks of every version. */
    static final boolean READS_HOOKS = true;

    /** The game's classes that draw the rain, that keep a particle's picture and that keep its opacity. */
    static final String RAIN_CLASS = "net/minecraft/client/renderer/WeatherEffectRenderer";
    static final String PARTICLE_WITH_PICTURE = "net/minecraft/client/particle/SingleQuadParticle";
    static final Class<?> PARTICLE_WITH_ALPHA = net.minecraft.client.particle.SingleQuadParticle.class;

    /** The method that draws the rain, and the call in it that takes the name of the rain's picture: owner, name, form. */
    static final String[] RAIN = {"prepare", "net/minecraft/client/renderer/texture/TextureManager", "getTexture",
        "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureHandle;"};

    /** The method the mod's own drawing follows. */
    static final String MAIN_STAGE = "lambda$addMainPass$0";

    /** How many steps of 255 a mixed colour may be off. */
    static final double ROUNDING = 2;

    private GameSide() {}

    /** Whether the game takes a pack with this pack.mcmeta, and as made for this version. */
    static boolean fits(com.google.gson.JsonObject file) {
        var type = net.minecraft.server.packs.metadata.pack.PackMetadataSection.CLIENT_TYPE;
        var formats = type.codec().parse(com.mojang.serialization.JsonOps.INSTANCE, file.get(type.name())).getOrThrow().supportedFormats();
        return net.minecraft.server.packs.repository.PackCompatibility.forVersion(formats,
            net.minecraft.SharedConstants.getCurrentVersion().packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)).isCompatible();
    }

    /** What a pipeline is made of, by name; two of them are compared part by part. */
    static java.util.Map<String, Object> parts(RenderPipeline pipeline) {
        var parts = new java.util.TreeMap<String, Object>();
        parts.put("name", pipeline.getLocation().toString());
        parts.put("vertex", pipeline.getShaders().get(ShaderType.VERTEX).toString());
        parts.put("fragment", pipeline.getShaders().get(ShaderType.FRAGMENT).toString());
        // As sets and as text: the order of the values differs, and some of these compare by identity.
        var values = new java.util.TreeSet<String>();
        pipeline.getBindGroupLayouts().forEach(layout -> values.add(layout.toString()));
        parts.put("values", values);
        parts.put("vertices", pipeline.getVertexFormatBindings().toString());
        parts.put("primitive", pipeline.getPrimitiveTopology().toString());
        parts.put("depth", String.valueOf(pipeline.getDepthStencilState()));
        parts.put("colours", pipeline.getColorTargetStates().toString());
        parts.put("state", pipeline.getPolygonMode() + " " + pipeline.isCull() + " " + pipeline.wantsDepthTexture() + " " + pipeline.pushConstantSize());
        parts.put("defines", pipeline.getShaderDefines());
        return parts;
    }

    static java.util.Set<String> differences(java.util.Map<String, Object> a, java.util.Map<String, Object> b) {
        var different = new java.util.TreeSet<String>();
        assert a.keySet().equals(b.keySet());
        for (String name : a.keySet()) if (!a.get(name).equals(b.get(name))) different.add(name);
        return different;
    }

    static RenderPipeline endSky() {
        return RenderPipelines.sky(new RenderPipelines.SkyParameters(SkyRenderer.SkyElement.END_SKY));
    }

    static RenderPipeline sunset() {
        return RenderPipelines.sky(new RenderPipelines.SkyParameters(SkyRenderer.SkyElement.SUNRISE_SUNSET));
    }

    static RenderPipeline skyDisc() {
        return RenderPipelines.sky(new RenderPipelines.SkyParameters(SkyRenderer.SkyElement.SKY_DISC));
    }

    static RenderPipeline clouds(boolean cull) {
        return RenderPipelines.clouds(new RenderPipelines.CloudParameters(cull));
    }

    /** The clouds' pipelines of further passes, where the version has them. */
    static java.util.List<RenderPipeline> transparentClouds() {
        return java.util.List.of();
    }

    /** A client world that is never constructed; the checks fill it in by hand. */
    abstract static class BlankLevel extends net.minecraft.client.multiplayer.ClientLevel {
        BlankLevel() {
            super(null, null, null, null, 0, 0, null, 0);
        }

        private net.minecraft.world.level.chunk.PalettedContainerFactory containers;

        void biomes(net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome> biomes) {
            containers = net.minecraft.world.level.chunk.PalettedContainerFactory.create(
                new net.minecraft.core.RegistryAccess.ImmutableRegistryAccess(java.util.List.of(biomes)));
        }

        @Override public net.minecraft.world.level.chunk.PalettedContainerFactory palettedContainerFactory() {
            return containers;
        }

        @Override public int getMinY() {
            return -64;
        }

        /** The time of this world, in ticks. */
        abstract long clock();

        @Override public long getDefaultClockTime() {
            return clock();
        }

        /** The biome where no chunk is. */
        abstract net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> elsewhere();

        @Override public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedBiome(int x, int y, int z) {
            return elsewhere();
        }
    }

    /** The biome with the pale mist. */
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> PALE_GARDEN = net.minecraft.world.level.biome.Biomes.PALE_GARDEN;

    static <T> net.minecraft.core.Holder.Reference<T> holder(net.minecraft.core.Registry<T> registry, net.minecraft.resources.ResourceKey<T> key) {
        return registry.getOrThrow(key);
    }

    static net.minecraft.world.level.block.Block block(net.minecraft.resources.Identifier id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(id);
    }

    /** Does light lose anything on its way through this block? */
    static boolean darkens(net.minecraft.world.level.block.state.BlockState state) {
        return state.getLightDampening() > 0;
    }

    /** The block tags the checks need; without a server nothing else hands them out. */
    static java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> tags() {
        return java.util.List.of(net.minecraft.tags.BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP, net.minecraft.tags.BlockTags.REPLACEABLE, net.minecraft.tags.BlockTags.LEAVES);
    }

    static net.minecraft.core.HolderLookup.Provider vanilla() {
        return net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
    }

    /** A colour as the game keeps one among its sky and fog values. */
    static Object colour(float r, float g, float b, float a) {
        return new org.joml.Vector4f(r, g, b, a);
    }

    static Object colour(float r, float g, float b) {
        return new org.joml.Vector3f(r, g, b);
    }

    static org.joml.Vector3f vector(Object colour) {
        return new org.joml.Vector3f((org.joml.Vector3fc) colour);
    }

    /** The fog colour as the game's own code mixes it for a camera. */
    static org.joml.Vector3f baseColour(net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment game,
                                        net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.client.Camera camera, int chunks) {
        return new org.joml.Vector3f(game.getBaseColor(level, camera, chunks, 1));
    }

    /** While it is open the game has a graphics card that only hands on what is written into new buffers. */
    static AutoCloseable standIn(java.util.function.Consumer<java.nio.ByteBuffer> written) throws ReflectiveOperationException {
        var device = java.lang.reflect.Proxy.newProxyInstance(GameSide.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.device.GpuDevice.class}, (proxy, method, parameters) -> {
                if (!method.getName().equals("createBuffer") || !(parameters[2] instanceof java.nio.ByteBuffer data)) throw new UnsupportedOperationException(method.getName());
                written.accept(data);
                return null;
            });
        var field = com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE");
        field.setAccessible(true);
        Object before = field.get(null);
        field.set(null, device);
        return () -> field.set(null, before);
    }

    static void fill(net.minecraft.world.level.chunk.LevelChunk chunk, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        chunk.fillBiomes((x, y, z) -> biome);
    }

    /** Exercise the real 26.4.1 PipelineBuilder and SPIR-V reflection, without creating a graphics device. */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        return compile(pipeline, resources, zeroToOne, Set.of("Globals", "DynamicTransforms", "Projection"));
    }

    /** The same for any pipeline of the mod: expected names the uniforms the compiled shaders must have. */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne, Set<String> expected) throws Exception {
        var info = new DeviceInfo("test", "test", "test", zeroToOne, "test", 1f,
            new DeviceLimits(16, 256, 16384, 1L << 30, 1, 1, 65536),
            new DeviceFeatures(false, false, false, false, false, false, false, false, false),
            Set.of(), new HintsAndWorkarounds(false, false, false, false), DeviceType.DISCRETE);
        List<SPIRVModule> modules = new ArrayList<>();
        GpuDevice device = (GpuDevice) Proxy.newProxyInstance(GpuDevice.class.getClassLoader(),
            new Class<?>[]{GpuDevice.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getDeviceInfo" -> info;
                case "createSpvModule" -> {
                    SPIRVModule module = new SPIRVModule((String) args[0], (ByteBuffer) args[1],
                        (ShaderType) args[2], (String) args[3]);
                    modules.add(module);
                    yield module;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            });
        try (var builder = new PipelineBuilder(device); var source = new Source(resources)) {
            var generate = PipelineBuilder.class.getDeclaredMethod("generateBackendCreateInfo",
                RenderPipeline.class, RenderPassLayout.Subpass.class, ShaderSource.class);
            generate.setAccessible(true);
            var result = (CompiledRenderPipeline.CreateInfo) generate.invoke(builder, pipeline,
                RenderPassLayouts.COLOR_DEPTH.subpass(0), source);
            assert result.shaders().size() == 2;
            Set<String> uniforms = new HashSet<>();
            for (var uniform : result.uniforms()) uniforms.add(uniform.name());
            assert uniforms.containsAll(expected) : uniforms;
            System.out.println(pipeline.getLocation() + " shaders and bind groups accepted (zeroToOne=" + zeroToOne + "): " + uniforms);
            return uniforms;
        } finally {
            for (SPIRVModule module : modules) module.close();
        }
    }

    private static final class Source implements ShaderSource {
        private final Path resources;
        private final Map<Identifier, CachedIncludeSource> includes = new HashMap<>();

        Source(Path resources) {
            this.resources = resources;
        }

        private String read(String path) {
            try {
                Path local = TestResources.resolve(resources, path, "26.4");
                if (Files.isRegularFile(local)) return Files.readString(local);
                try (var in = GameSide.class.getClassLoader().getResourceAsStream(path)) {
                    return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override public String getShader(Identifier id, ShaderType type) {
            return read("assets/" + id.getNamespace() + "/shaders/" + id.getPath() + type.getExtension());
        }

        @Override public CachedIncludeSource getInclude(Identifier id) {
            return includes.computeIfAbsent(id, key -> {
                String text = read("assets/" + key.getNamespace() + "/shaders/include/" + key.getPath());
                return text == null ? CachedIncludeSource.createError("Missing include: " + key) : CachedIncludeSource.create(key, text);
            });
        }

        @Override public void close() {
            includes.values().forEach(CachedIncludeSource::close);
        }
    }
}
