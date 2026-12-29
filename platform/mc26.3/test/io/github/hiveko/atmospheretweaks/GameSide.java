package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What the checks need from the game and what differs between its versions. This one is for 26.3. */
final class GameSide {
    /** The checks of 26.4's hooks that name its methods; TestHooks looks at the hooks of every version. */
    static final boolean READS_HOOKS = false;

    /** The game's classes that draw the rain, that keep a particle's picture and that keep its opacity. */
    static final String RAIN_CLASS = "net/minecraft/client/renderer/WeatherEffectRenderer";
    static final String PARTICLE_WITH_PICTURE = "net/minecraft/client/particle/SingleQuadParticle";
    static final Class<?> PARTICLE_WITH_ALPHA = net.minecraft.client.particle.SingleQuadParticle.class;

    /** The method that draws the rain, and the call in it that takes the name of the rain's picture: owner, name, form. */
    static final String[] RAIN = {"prepare", "net/minecraft/client/renderer/texture/TextureManager", "getTexture",
        "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/AbstractTexture;"};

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
        return RenderPipelines.END_SKY;
    }

    static RenderPipeline sunset() {
        return RenderPipelines.SUNRISE_SUNSET;
    }

    static RenderPipeline skyDisc() {
        return RenderPipelines.SKY;
    }

    static RenderPipeline clouds(boolean cull) {
        return cull ? RenderPipelines.CLOUDS : RenderPipelines.FLAT_CLOUDS;
    }

    /** The clouds' pipelines of further passes, where the version has them. */
    static java.util.List<RenderPipeline> transparentClouds() {
        List<RenderPipeline> all = new java.util.ArrayList<>();
        for (var set : List.of(RenderPipelines.OIT_CLOUDS, RenderPipelines.OIT_FLAT_CLOUDS)) {
            for (var stage : net.minecraft.client.renderer.oit.OitStage.values()) all.add(set.getPipeline(stage));
        }
        return all;
    }

    /** A client world that is never constructed; the checks fill it in by hand. */
    abstract static class BlankLevel extends net.minecraft.client.multiplayer.ClientLevel {
        BlankLevel() {
            super(null, null, null, null, 0, 0, null, false, 0, 0);
        }

        // The fields of a world that was never constructed are empty, so the game's way to a biome is made here.
        @Override public net.minecraft.world.level.biome.BiomeManager getBiomeManager() {
            return new net.minecraft.world.level.biome.BiomeManager(this, 0L);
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

        @Override public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedNoiseBiome(int x, int y, int z) {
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
        chunk.fillBiomesFromNoise((x, y, z) -> biome);
    }

    private static String read(Path resources, String path) {
        try {
            Path local = TestResources.resolve(resources, path, "26.3");
            if (Files.isRegularFile(local)) return Files.readString(local);
            try (var in = GameSide.class.getClassLoader().getResourceAsStream(path)) {
                return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static Object call(Object on, String name) throws Exception {
        for (Class<?> c = on.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 0) continue;
                m.setAccessible(true);
                return m.invoke(on);
            }
        }
        throw new NoSuchMethodException(on.getClass() + "." + name);
    }

    private static String signature(Object variable) throws Exception {
        var type = ((com.mojang.renderpearl.backend.api.SpvModule.Reflection.InterfaceVariable) variable).type();
        String shape = type.baseType() + ":" + type.dimensions() + ":" + type.vectorSize();
        for (int i = 0; i < type.arrayDimensions(); i++) shape += "[" + type.arrayLength(i) + "]";
        return shape;
    }

    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        return compile(pipeline, resources, zeroToOne, Set.of("Globals", "DynamicTransforms", "Projection"));
    }

    /**
     * Runs the game's own shader compiler over a pipeline's two shaders, without a graphics card. What one hands over has
     * to be what the other takes, every uniform has to be in the pipeline's bind groups, and expected names some that
     * have to be there.
     */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne, Set<String> expected) throws Exception {
        var info = new DeviceInfo("test", "test", "test", zeroToOne, "test", 1f, new DeviceLimits(16, 256, 16384, 1L << 30, 1, 1, 65536),
            new DeviceFeatures(false, false, false, false, false, false, false, false),
            Set.of(), new HintsAndWorkarounds(false, false, false, false), DeviceType.DISCRETE);
        var held = RenderSystem.class.getDeclaredField("DEVICE");
        held.setAccessible(true);
        Object before = held.get(null);
        held.set(null, Proxy.newProxyInstance(GpuDevice.class.getClassLoader(), new Class<?>[]{GpuDevice.class},
            (proxy, method, args) -> method.getName().equals("getDeviceInfo") ? info : null));
        try {
            var compiler = GlslCompiler.class.getConstructor(boolean.class, boolean.class).newInstance(zeroToOne, true);
            ShaderSource source = (ShaderSource) Proxy.newProxyInstance(ShaderSource.class.getClassLoader(), new Class<?>[]{ShaderSource.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("getInclude")) return null;
                    Identifier id = (Identifier) args[0];
                    String text = read(resources, "assets/" + id.getNamespace() + "/shaders/include/" + id.getPath());
                    return text == null ? ShaderSource.CachedIncludeSource.createError("Missing include: " + id) : ShaderSource.CachedIncludeSource.create(id, text);
                });
            Method compile = java.util.Arrays.stream(GlslCompiler.class.getMethods()).filter(m -> m.getName().equals("compileToSpv")).findFirst().orElseThrow();
            Set<String> uniforms = new TreeSet<>(), given = new TreeSet<>(), taken = new TreeSet<>();
            for (ShaderType type : new ShaderType[]{ShaderType.VERTEX, ShaderType.FRAGMENT}) {
                Identifier id = pipeline.getShaders().get(type);
                String text = read(resources, "assets/" + id.getNamespace() + "/shaders/" + id.getPath() + (type == ShaderType.VERTEX ? ".vsh" : ".fsh"));
                assert text != null : id;
                Object reflection = call(compile.invoke(compiler, id.toString(), text, type, pipeline.getShaderDefines(), source), "reflect");
                for (Object descriptor : (List<?>) call(reflection, "descriptors")) uniforms.add((String) call(descriptor, "name"));
                String side = type == ShaderType.VERTEX ? "output" : "input";
                Method list = java.util.Arrays.stream(reflection.getClass().getMethods())
                    .filter(m -> m.getName().toLowerCase().contains(side) && m.getParameterCount() == 0).findFirst().orElseThrow();
                list.setAccessible(true);
                for (Object o : (List<?>) list.invoke(reflection)) (type == ShaderType.VERTEX ? given : taken).add(call(o, "location") + ":" + call(o, "name") + ":" + signature(o));
            }
            assert given.equals(taken) : pipeline.getLocation() + ": " + given + " | " + taken;
            assert uniforms.containsAll(expected) : uniforms;
            String groups = pipeline.getBindGroupLayouts().toString();
            for (String name : uniforms) assert groups.contains(name) : name + " is in no bind group of " + pipeline.getLocation() + ": " + groups;
            System.out.println(pipeline.getLocation() + " shaders accepted (zeroToOne=" + zeroToOne + "): " + uniforms);
            return uniforms;
        } finally {
            held.set(null, before);
        }
    }
}
