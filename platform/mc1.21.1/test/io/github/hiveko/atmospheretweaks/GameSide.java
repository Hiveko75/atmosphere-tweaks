package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.gl.RenderPipeline;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What the checks need from the game and what differs between its versions. This one is for 1.21.1. */
final class GameSide {
    private static final java.util.regex.Pattern UNIFORM_BLOCK = java.util.regex.Pattern.compile("(?m)^\\s*(?:layout\\(std140\\) uniform (\\w+)|uniform [iu]?sampler\\w+ (\\w+);)");

    /** The checks of 26.4's hooks that name its methods; TestHooks looks at the hooks of every version. */
    static final boolean READS_HOOKS = false;

    /** The game's classes that draw the rain, that keep a particle's picture and that keep its opacity. */
    static final String RAIN_CLASS = "net/minecraft/client/renderer/LevelRenderer";
    static final String PARTICLE_WITH_PICTURE = "net/minecraft/client/particle/TextureSheetParticle";
    static final Class<?> PARTICLE_WITH_ALPHA = net.minecraft.client.particle.Particle.class;

    /** The method that draws the rain, and the call in it that takes the name of the rain's picture: owner, name, form. */
    static final String[] RAIN = {"renderSnowAndRain", "com/mojang/blaze3d/systems/RenderSystem", "setShaderTexture",
        "(ILnet/minecraft/resources/ResourceLocation;)V"};

    /** 1.21.1 draws a level in one method; the mod's drawing follows Fabric's events there. */
    static final String MAIN_STAGE = "renderLevel";

    /** How many steps of 255 a mixed colour may be off. This version rounds to them after every step. */
    static final double ROUNDING = 3;

    private GameSide() {}

    /** Whether the game takes a pack with this pack.mcmeta, and as made for this version. */
    static boolean fits(com.google.gson.JsonObject file) {
        var section = net.minecraft.server.packs.metadata.pack.PackMetadataSection.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, file.get("pack")).getOrThrow();
        // As Pack.getDeclaredPackVersions: the list of versions, or the one number.
        var formats = section.supportedFormats().orElse(new net.minecraft.util.InclusiveRange<>(section.packFormat()));
        return net.minecraft.server.packs.repository.PackCompatibility.forVersion(formats,
            net.minecraft.SharedConstants.getCurrentVersion().getPackVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)).isCompatible();
    }

    /** A client world that is never constructed; the checks fill it in by hand. */
    abstract static class BlankLevel extends net.minecraft.client.multiplayer.ClientLevel {
        BlankLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        // The fields of a world that was never constructed are empty, so the game's way to a biome is made here.
        @Override public net.minecraft.world.level.biome.BiomeManager getBiomeManager() {
            return new net.minecraft.world.level.biome.BiomeManager(this, 0L);
        }

        private net.minecraft.core.RegistryAccess registries;

        void biomes(net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome> biomes) {
            registries = new net.minecraft.core.RegistryAccess.ImmutableRegistryAccess(List.of(biomes));
        }

        @Override public net.minecraft.core.RegistryAccess registryAccess() {
            return registries;
        }

        @Override public int getMinBuildHeight() {
            return -64;
        }

        /** The time of this world, in ticks. */
        abstract long clock();

        @Override public long getDayTime() {
            return clock();
        }

        @Override public long dayTime() {
            return clock();
        }

        /** The biome where no chunk is. */
        abstract net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> elsewhere();

        @Override public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedNoiseBiome(int x, int y, int z) {
            return elsewhere();
        }
    }

    /** The biome with the pale mist. This version has none; another one with mist stands in for it. */
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> PALE_GARDEN = net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP;

    static <T> net.minecraft.core.Holder.Reference<T> holder(net.minecraft.core.Registry<T> registry, net.minecraft.resources.ResourceKey<T> key) {
        return registry.getHolderOrThrow(key);
    }

    static net.minecraft.world.level.block.Block block(net.minecraft.resources.ResourceLocation id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id);
    }

    /** Does light lose anything on its way through this block? */
    static boolean darkens(net.minecraft.world.level.block.state.BlockState state) {
        return state.getLightBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO) > 0;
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
        return net.minecraft.util.FastColor.ARGB32.colorFromFloat(a, r, g, b);
    }

    static Object colour(float r, float g, float b) {
        return colour(r, g, b, 1f);
    }

    static void fill(net.minecraft.world.level.chunk.LevelChunk chunk, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        chunk.fillBiomesFromNoise((x, y, z, sampler) -> biome, null);
    }

    static String read(Path resources, String path) {
        try {
            Path local = TestResources.resolve(resources, path, "1.21.1");
            if (Files.isRegularFile(local)) return Files.readString(local);
            try (var in = GameSide.class.getClassLoader().getResourceAsStream(path)) {
                return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        return compile(pipeline, resources, zeroToOne, Set.of("Globals", "DynamicTransforms", "Projection"));
    }

    /**
     * Writes the two shaders out as the mod hands them to the driver, for tools/link_old_shaders.py, and compares the names
     * of the values.
     */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne, Set<String> expected) throws Exception {
        Set<String> uniforms = new TreeSet<>();
        for (boolean vertex : new boolean[]{true, false}) {
            String text = pipeline.source(vertex, id -> {
                String file = read(resources, "assets/" + id.getNamespace() + "/shaders/" + id.getPath());
                assert file != null : id;
                return file;
            });
            assert !text.contains("#moj_import") && text.startsWith("#version 330") : text.substring(0, 200);
            String folder = System.getProperty("shaders.out");
            if (folder != null) {
                Files.createDirectories(Path.of(folder));
                Files.writeString(Path.of(folder, pipeline.getLocation().getPath().replace('/', '-') + (vertex ? ".vert" : ".frag")), text);
            }
            var block = UNIFORM_BLOCK.matcher(text);
            while (block.find()) uniforms.add(block.group(1) == null ? block.group(2) : block.group(1));
        }
        assert uniforms.containsAll(expected) : pipeline.getLocation() + ": " + uniforms;
        System.out.println(pipeline.getLocation() + " shaders written out: " + uniforms);
        return uniforms;
    }
}
