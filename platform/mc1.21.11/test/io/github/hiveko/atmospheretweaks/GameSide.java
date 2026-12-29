package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What the checks need from the game and what differs between its versions. This one is for 1.21.11. */
final class GameSide {
    private static final java.util.regex.Pattern UNIFORM_BLOCK = java.util.regex.Pattern.compile("(?m)^\\s*(?:layout\\(std140\\) uniform (\\w+)|uniform [iu]?sampler\\w+ (\\w+);)");

    /** The checks of 26.4's hooks that name its methods; TestHooks looks at the hooks of every version. */
    static final boolean READS_HOOKS = false;

    /** The game's classes that draw the rain, that keep a particle's picture and that keep its opacity. */
    static final String RAIN_CLASS = "net/minecraft/client/renderer/WeatherEffectRenderer";
    static final String PARTICLE_WITH_PICTURE = "net/minecraft/client/particle/SingleQuadParticle";
    static final Class<?> PARTICLE_WITH_ALPHA = net.minecraft.client.particle.SingleQuadParticle.class;

    /** The method that draws the rain, and the call in it that takes the name of the rain's picture: owner, name, form. */
    static final String[] RAIN = {"render", "net/minecraft/client/renderer/rendertype/RenderTypes", "weather",
        "(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;"};

    /** The method the mod's own drawing follows. */
    static final String MAIN_STAGE = "method_62214";

    /** How many steps of 255 a mixed colour may be off. This version rounds to them after every step. */
    static final double ROUNDING = 3;

    static {
        // This version's fog asks the running game whether it takes a panorama: a game that was never constructed.
        try {
            var game = TestWorld.blank(net.minecraft.client.Minecraft.class);
            var renderer = net.minecraft.client.Minecraft.class.getDeclaredField("gameRenderer");
            renderer.setAccessible(true);
            renderer.set(game, TestWorld.blank(net.minecraft.client.renderer.GameRenderer.class));
            var running = net.minecraft.client.Minecraft.class.getDeclaredField("instance");
            running.setAccessible(true);
            running.set(null, game);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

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
        parts.put("vertex", pipeline.getVertexShader().toString());
        parts.put("fragment", pipeline.getFragmentShader().toString());
        // As sets and as text: the order of the values differs, and some of these compare by identity.
        var values = new java.util.TreeSet<String>();
        pipeline.getUniforms().forEach(value -> values.add(value.toString()));
        values.addAll(pipeline.getSamplers());
        parts.put("values", values);
        parts.put("vertices", String.valueOf(pipeline.getVertexFormat()));
        parts.put("primitive", pipeline.getVertexFormatMode().toString());
        parts.put("depth", pipeline.getDepthTestFunction() + " " + pipeline.isWriteDepth() + " " + pipeline.getDepthBiasConstant() + " " + pipeline.getDepthBiasScaleFactor());
        parts.put("colours", pipeline.getBlendFunction() + " " + pipeline.isWriteColor() + " " + pipeline.isWriteAlpha() + " " + pipeline.getColorLogic());
        parts.put("state", pipeline.getPolygonMode() + " " + pipeline.isCull() + " " + pipeline.wantsDepthTexture());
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
        return List.of();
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

        @Override public long getDayTime() {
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
        return state.getLightBlock() > 0;
    }

    /** The block tags the checks need; without a server nothing else hands them out. */
    static java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> tags() {
        return java.util.List.of(net.minecraft.tags.BlockTags.REPLACEABLE, net.minecraft.tags.BlockTags.LEAVES);
    }

    static net.minecraft.core.HolderLookup.Provider vanilla() {
        return net.minecraft.data.registries.VanillaRegistries.createLookup();
    }

    /** A colour as the game keeps one among its sky and fog values. */
    static Object colour(float r, float g, float b, float a) {
        return net.minecraft.util.ARGB.colorFromFloat(a, r, g, b);
    }

    static Object colour(float r, float g, float b) {
        return colour(r, g, b, 1f);
    }

    static org.joml.Vector3f vector(Object colour) {
        return net.minecraft.util.ARGB.vector3fFromRGB24((Integer) colour);
    }

    /** The fog colour as the game's own code mixes it for a camera. */
    static org.joml.Vector3f baseColour(net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment game,
                                        net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.client.Camera camera, int chunks) {
        return vector(game.getBaseColor(level, camera, chunks, 1));
    }

    /** A graphics card that only hands on what is written into new buffers. */
    static AutoCloseable standIn(java.util.function.Consumer<java.nio.ByteBuffer> written) throws ReflectiveOperationException {
        Object card = java.lang.reflect.Proxy.newProxyInstance(GameSide.class.getClassLoader(), new Class<?>[]{com.mojang.blaze3d.systems.GpuDevice.class},
            (self, method, values) -> {
                if (method.getName().equals("createBuffer") && values[2] instanceof java.nio.ByteBuffer data) written.accept(data);
                return null;
            });
        var field = com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE");
        field.setAccessible(true);
        Object before = field.get(null);
        field.set(null, card);
        return () -> field.set(null, before);
    }

    static void fill(net.minecraft.world.level.chunk.LevelChunk chunk, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        chunk.fillBiomesFromNoise((x, y, z, sampler) -> biome, null);
    }

    static String read(Path resources, String path) {
        try {
            Path local = TestResources.resolve(resources, path, "1.21.11");
            if (Files.isRegularFile(local)) return Files.readString(local);
            try (var in = GameSide.class.getClassLoader().getResourceAsStream(path)) {
                return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** A shader as the game hands it to the graphics card: includes put in by the game's own code, and the defines. */
    static String source(Path resources, Identifier id, boolean vertex, net.minecraft.client.renderer.ShaderDefines defines) {
        Set<String> once = new java.util.HashSet<>();
        var preprocessor = new GlslPreprocessor() {
            @Override public String applyImport(boolean relative, String path) {
                Identifier include = Identifier.parse(path);
                if (!once.add(include.toString())) return null;
                String text = read(resources, "assets/" + include.getNamespace() + "/shaders/include/" + include.getPath());
                assert text != null : "no include " + include;
                return text;
            }
        };
        String text = read(resources, "assets/" + id.getNamespace() + "/shaders/" + id.getPath() + (vertex ? ".vsh" : ".fsh"));
        assert text != null : id;
        return GlslPreprocessor.injectDefines(String.join("", preprocessor.process(text)), defines);
    }

    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        return compile(pipeline, resources, zeroToOne, Set.of("Globals", "DynamicTransforms", "Projection"));
    }

    /** The text without the branches that these defines leave out. */
    private static String seen(String text, Set<String> flags) {
        StringBuilder kept = new StringBuilder();
        java.util.ArrayDeque<Boolean> open = new java.util.ArrayDeque<>();
        Set<String> defined = new java.util.HashSet<>(flags);
        for (String line : text.split("\n")) {
            String word = line.strip();
            if (word.startsWith("#ifdef ")) open.push(defined.contains(word.substring(7).strip()));
            else if (word.startsWith("#ifndef ")) open.push(!defined.contains(word.substring(8).strip()));
            else if (word.startsWith("#else")) open.push(!open.pop());
            else if (word.startsWith("#endif")) open.pop();
            else if (!open.contains(false)) {
                if (word.startsWith("#define ")) defined.add(word.substring(8).strip().split("[\\s(]")[0]);
                kept.append(line).append('\n');
            }
        }
        return kept.toString();
    }

    /**
     * This version gives its shaders to the graphics driver only, so here they are written out for
     * tools/link_old_shaders.py, which does that with a software one, and only the names of the values are compared: every
     * one the shaders read has to be the pipeline's, and expected names some that have to be there.
     */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne, Set<String> expected) throws Exception {
        Set<String> uniforms = new TreeSet<>();
        for (boolean vertex : new boolean[]{true, false}) {
            Identifier id = vertex ? pipeline.getVertexShader() : pipeline.getFragmentShader();
            String text = source(resources, id, vertex, pipeline.getShaderDefines());
            String folder = System.getProperty("shaders.out");
            if (folder != null) {
                Files.createDirectories(Path.of(folder));
                Files.writeString(Path.of(folder, pipeline.getLocation().getPath().replace('/', '-') + (vertex ? ".vert" : ".frag")), text);
            }
            text = seen(text, pipeline.getShaderDefines().flags());
            var block = UNIFORM_BLOCK.matcher(text);
            while (block.find()) uniforms.add(block.group(1) == null ? block.group(2) : block.group(1));
        }
        // Globals and the other three the game binds to every shader that has them; all else the pipeline has to name.
        Set<String> named = new TreeSet<>(pipeline.getSamplers());
        pipeline.getUniforms().forEach(value -> named.add(value.name()));
        Set<String> missing = new TreeSet<>(uniforms);
        missing.removeAll(named);
        missing.removeAll(Set.of("Projection", "Lighting", "Fog", "Globals"));
        assert missing.isEmpty() : pipeline.getLocation() + " does not name " + missing;
        assert uniforms.containsAll(expected) : pipeline.getLocation() + ": " + uniforms;
        // End Veil from its tables reads no picture; the game's pipeline it stands in for has one.
        if (!pipeline.getLocation().getPath().equals("pipeline/end_veil"))
            for (String sampler : pipeline.getSamplers()) assert uniforms.contains(sampler) : pipeline.getLocation() + " has no " + sampler;
        System.out.println(pipeline.getLocation() + " shaders written out: " + uniforms);
        return uniforms;
    }
}
