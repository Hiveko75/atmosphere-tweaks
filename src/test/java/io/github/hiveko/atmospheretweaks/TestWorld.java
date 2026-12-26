package io.github.hiveko.atmospheretweaks;

import com.mojang.serialization.Lifecycle;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A piece of desert to test in, without a running game: real chunks of the game with real blocks, biomes and height
 * maps, in a client world of which only the parts the mod reads work. Light is simplified: a column has full sky light
 * from the top down through everything that lets light pass (glass, fences), and none below.
 */
final class TestWorld {
    /** Chunks from -RADIUS to RADIUS exist. */
    static final int RADIUS = 6;
    private static final sun.misc.Unsafe UNSAFE;

    static {
        try {
            var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            UNSAFE = (sun.misc.Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private TestWorld() {}

    /** An object without running a constructor. */
    static <T> T blank(Class<T> type) {
        try {
            return type.cast(UNSAFE.allocateInstance(type));
        } catch (InstantiationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What stands where: the block at a place. */
    interface Terrain {
        BlockState at(int x, int y, int z);
    }

    static final class Level extends ClientLevel {
        Chunks chunks;
        PalettedContainerFactory containers;
        long clock;
        net.minecraft.world.level.dimension.DimensionType type;

        private Level() {
            super(null, null, null, null, 0, 0, null, 0);
        }

        @Override public ClientChunkCache getChunkSource() { return chunks; }
        @Override public PalettedContainerFactory palettedContainerFactory() { return containers; }
        @Override public Holder<Biome> getUncachedBiome(int x, int y, int z) { return registry.getOrThrow(Biomes.PLAINS); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinY() { return -64; }
        @Override public long getGameTime() { return 1000; }
        @Override public boolean isClientSide() { return true; }
        @Override public long getDefaultClockTime() { return clock; }
        @Override public net.minecraft.world.level.dimension.DimensionType dimensionType() { return type; }

        void set(int x, int y, int z, BlockState state) {
            LevelChunk chunk = chunks.chunk(x >> 4, z >> 4);
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x & 15, y & 15, z & 15, state, false);
            chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING).update(x & 15, y, z & 15, state);
        }

        int top(int x, int z) {
            LevelChunk chunk = chunks.chunk(x >> 4, z >> 4);
            return chunk == null ? -1000 : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        }
    }

    static final class Chunks extends ClientChunkCache {
        LevelChunk[] all;
        Light light;

        private Chunks() {
            super(null, 0);
        }

        LevelChunk chunk(int x, int z) {
            return Math.abs(x) > RADIUS || Math.abs(z) > RADIUS ? null : all[x + RADIUS + (2 * RADIUS + 1) * (z + RADIUS)];
        }

        @Override public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean create) { return chunk(x, z); }
        @Override public boolean hasChunk(int x, int z) { return chunk(x, z) != null; }
        @Override public LevelLightEngine getLightEngine() { return light; }
    }

    static final class Light extends LevelLightEngine {
        Level level;
        LayerLightEventListener sky, block;

        private Light() {
            super(null, false, false);
        }

        @Override public LayerLightEventListener getLayerListener(LightLayer layer) {
            return layer == LightLayer.SKY ? sky : block;
        }
    }

    private record Layer(Level level, boolean sky) implements LayerLightEventListener {
        @Override public DataLayer getDataLayerData(SectionPos pos) { return null; }
        @Override public int getLightValue(BlockPos pos) {
            if (!sky) return 0;
            for (int y = level.top(pos.getX(), pos.getZ()) - 1; y >= pos.getY(); y--) {
                BlockState state = level.getBlockState(new BlockPos(pos.getX(), y, pos.getZ()));
                if (state.getLightDampening() > 0 || state.useShapeForLightOcclusion()) return 0;
            }
            return 15;
        }
        @Override public void checkBlock(BlockPos pos) {}
        @Override public boolean hasLightWork() { return false; }
        @Override public int runLightUpdates() { return 0; }
        @Override public void updateSectionStatus(SectionPos pos, boolean empty) {}
        @Override public void setLightEnabled(ChunkPos pos, boolean enabled) {}
        @Override public void propagateLightSources(ChunkPos pos) {}
    }

    private static MappedRegistry<Biome> registry;

    /**
     * Gives the blocks their tags, as a server does when a player joins: the height maps go by a tag. Read from the
     * game's own data files.
     */
    private static void blockTags() throws ReflectiveOperationException {
        Map<Block, Set<TagKey<Block>>> tags = new HashMap<>();
        for (TagKey<Block> tag : List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP, BlockTags.REPLACEABLE, BlockTags.LEAVES)) {
            for (Identifier id : members(tag.location(), new LinkedHashSet<>())) {
                tags.computeIfAbsent(BuiltInRegistries.BLOCK.getValue(id), block -> new HashSet<>()).add(tag);
            }
        }
        var bind = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bind.setAccessible(true);
        for (Block block : BuiltInRegistries.BLOCK) bind.invoke(block.builtInRegistryHolder(), tags.getOrDefault(block, Set.of()));
    }

    private static Set<Identifier> members(Identifier tag, Set<Identifier> into) {
        String path = "/data/" + tag.getNamespace() + "/tags/block/" + tag.getPath() + ".json";
        try (var in = new java.io.InputStreamReader(Blocks.class.getResourceAsStream(path), java.nio.charset.StandardCharsets.UTF_8)) {
            for (var value : com.google.gson.JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("values")) {
                String name = value.getAsString();
                if (name.startsWith("#")) members(Identifier.parse(name.substring(1)), into);
                else into.add(Identifier.parse(name));
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return into;
    }

    @SuppressWarnings("unchecked")
    static Level create(ResourceKey<Biome> biome, Terrain terrain) throws ReflectiveOperationException {
        if (registry == null) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            blockTags();
            var lookup = VanillaRegistries.createWorldLookup().lookupOrThrow(Registries.BIOME);
            registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
            for (ResourceKey<Biome> key : List.of(Biomes.PLAINS, Biomes.DESERT, Biomes.BADLANDS, Biomes.SAVANNA,
                    Biomes.OCEAN, Biomes.PALE_GARDEN, Biomes.THE_END)) {
                registry.register(key, lookup.getOrThrow(key).value(), RegistrationInfo.BUILT_IN);
            }
            registry.freeze();
            var bind = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
            bind.setAccessible(true);
            for (ResourceKey<Biome> key : registry.registryKeySet()) {
                List<TagKey<Biome>> tags = key == Biomes.BADLANDS ? List.of(BiomeTags.IS_BADLANDS)
                    : key == Biomes.SAVANNA ? List.of(BiomeTags.IS_SAVANNA) : List.of();
                bind.invoke(registry.getOrThrow(key), tags);
            }
        }
        Level level = blank(Level.class);
        level.containers = PalettedContainerFactory.create(registry);
        Holder<Biome> everywhere = registry.getOrThrow(biome);
        level.chunks = blank(Chunks.class);
        level.chunks.all = new LevelChunk[(2 * RADIUS + 1) * (2 * RADIUS + 1)];
        level.chunks.light = blank(Light.class);
        level.chunks.light.sky = new Layer(level, true);
        level.chunks.light.block = new Layer(level, false);
        for (int cz = -RADIUS; cz <= RADIUS; cz++) {
            for (int cx = -RADIUS; cx <= RADIUS; cx++) {
                LevelChunk chunk = new LevelChunk(level, new ChunkPos(cx, cz));
                chunk.fillBiomes((x, y, z) -> everywhere);
                for (int y = 40; y < 110; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = terrain.at((cx << 4) + x, y, (cz << 4) + z);
                            if (state != Blocks.AIR.defaultBlockState()) chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, state, false);
                        }
                    }
                }
                Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.WORLD_SURFACE));
                level.chunks.all[cx + RADIUS + (2 * RADIUS + 1) * (cz + RADIUS)] = chunk;
            }
        }
        return level;
    }

    /**
     * Dunes of sand on sandstone, with rock pillars, a wall, a house with a flat roof, slabs, fences and a pond.
     * Everything is worked out from the place, so that every test sees the same.
     */
    static BlockState desert(int x, int y, int z) {
        int ground = ground(x, z);
        if (y <= ground) {
            if (pond(x, z)) return y > 60 ? Blocks.WATER.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
            return y > ground - 4 ? Blocks.SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
        }
        int px = Math.floorMod(x, 23), pz = Math.floorMod(z, 19);
        if (px < 2 && pz < 2 && y < ground + 9) return Blocks.SANDSTONE.defaultBlockState();
        if (px == 11 && pz < 8 && y < ground + 5) return Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        if (px == 15 && pz == 9 && y == ground + 1) return Blocks.SANDSTONE_SLAB.defaultBlockState();
        if (px == 17 && pz == 12 && y == ground + 1) return Blocks.OAK_FENCE.defaultBlockState();
        if (px == 19 && pz == 5 && y <= ground + 3) return Blocks.CACTUS.defaultBlockState();
        if (px == 6 && pz == 14 && y == ground + 1) return Blocks.DEAD_BUSH.defaultBlockState();
        // A roof eight blocks up, open at the sides.
        if (Math.floorMod(x, 64) >= 40 && Math.floorMod(x, 64) < 52 && Math.floorMod(z, 64) >= 8 && Math.floorMod(z, 64) < 24 && y == 78) {
            return Blocks.CUT_SANDSTONE.defaultBlockState();
        }
        // A glass roof, and a ladder up a pillar.
        if (Math.floorMod(x, 64) >= 8 && Math.floorMod(x, 64) < 18 && Math.floorMod(z, 64) >= 30 && Math.floorMod(z, 64) < 40 && y == 84) {
            return Blocks.GLASS.defaultBlockState();
        }
        if (px == 2 && pz == 0 && y > ground && y < ground + 9) return Blocks.LADDER.defaultBlockState().setValue(net.minecraft.world.level.block.LadderBlock.FACING, net.minecraft.core.Direction.EAST);
        return Blocks.AIR.defaultBlockState();
    }

    private static boolean pond(int x, int z) {
        return Math.floorMod(x, 96) >= 80 && Math.floorMod(z, 96) >= 80;
    }

    static int ground(int x, int z) {
        return pond(x, z) ? 63 : 66 + (int) Math.round(3 * Math.sin(x * 0.11) + 2 * Math.cos(z * 0.17));
    }
}
