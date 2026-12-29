package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;

/**
 * The haze in the air: coloured puffs in the Nether, pink ones above the end stone of the End, and a light haze or
 * a low mist in the pale garden, swamps, mangrove swamps, sulfur caves and ice caves. A puff never touches a
 * block, so nothing is simulated: it is written down once and the vertex shader works out its place and strength
 * for every frame. Puffs start from random blocks around the player, as often and as far as the game looks at
 * blocks for its own effects. Runs in {@link SpawnWork}'s search, not on the client thread.
 */
final class Haze {
    /** Every puff lives this many ticks. */
    static final float LIFE = 120;
    private static final int TRIES = 667;

    enum Where { NETHER, END, MIST, HAZE }

    /**
     * One biome's haze, with the resource pack's numbers. A looked-at block starts a puff with the chance
     * min(chance, min(cap, start + perBlock x distance squared) x a factor for a moving player x keep).
     */
    enum Kind {
        NETHER_WASTES(0, Where.NETHER, 0.15, 0.006, 1.115e-4, 0.2037, 0.55, 4.5121f, 1f, 0.490f, 0.349f),
        CRIMSON_FOREST(1, Where.NETHER, 0.12, 0.006, 8.6e-5, 0.144, 0.6, 4.2027f, 1f, 0.455f, 0.129f),
        WARPED_FOREST(2, Where.NETHER, 0.13, 0.006, 7.5e-5, 0.12, 0.8, 3f, 0.839f, 0.839f, 0.839f),
        SOUL_SAND_VALLEY(3, Where.NETHER, 0.09, 0.006, 5.83e-5, 0.0857, 0.65, 4.0561f, 0f, 0.839f, 1f),
        BASALT_DELTAS(4, Where.NETHER, 0.12, 0.006, 8.6e-5, 0.144, 0.6, 3.763f, 1f, 1f, 1f),
        THE_END(5, Where.END, 0.36, 0.006, 1.016e-4, 0.18, 0.8, 5.1f, 1f, 0.459f, 0.733f),
        PALE_GARDEN(6, Where.MIST, 0.75, 0.015, 0.000225, 0.3, 1, 3f, 0.8f, 0.8f, 0.8f),
        SWAMP(7, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.451f, 0.718f, 0.365f),
        MANGROVE_SWAMP(8, Where.MIST, 0.6, 0.012, 0.00018, 0.24, 1, 3f, 0.769f, 1f, 0.396f),
        SULFUR_CAVES(9, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.549f, 0.722f, 0.192f),
        ICE_CAVES(10, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.75f, 0.88f, 1f);

        final int number;
        final Where where;
        final double chance, start, perBlock, cap, keep;
        final float size, red, green, blue;

        Kind(int number, Where where, double chance, double start, double perBlock, double cap, double keep,
             float size, float red, float green, float blue) {
            this.number = number;
            this.where = where;
            this.chance = chance;
            this.start = start;
            this.perBlock = perBlock;
            this.cap = cap;
            this.keep = keep;
            this.size = size;
            this.red = red;
            this.green = green;
            this.blue = blue;
        }

        /**
         * The chance that a looked-at block of this biome starts a puff, before the blocks around it are checked.
         * distanceSquared: flat distance from the player, squared. speed: the player's, in blocks per tick.
         */
        double rate(double distanceSquared, double speed, int y) {
            double rate = Math.min(cap, start + perBlock * distanceSquared) * Math.min(2.5, 1 + 2 * Math.max(0, speed - 0.08)) * keep;
            // Above the Nether's roof: half as much, and none from height 160.
            if (where == Where.NETHER) rate *= y >= 160 ? 0 : y >= 126 ? 0.5 : 1;
            return Math.min(chance, rate);
        }

        /** How far above the middle of its block a puff starts. */
        double lift() {
            return where == Where.END ? 2.5 : where == Where.MIST ? 0.5 : 1.5;
        }

        /** A mist puff is squashed to 0.4 of its height and does not rise. */
        float aspect() {
            return where == Where.MIST ? 0.4f : 1f;
        }

        boolean on(SpawnWork.HazeKinds kinds) {
            return where == Where.NETHER ? kinds.nether() : where == Where.END ? kinds.end() : kinds.overworld();
        }

        /** Where new puffs of this kind go: the resource pack has three kinds of particle for them. */
        SpawnStore.Batch batch(SpawnWork.Result result) {
            return where == Where.MIST ? result.mist : where == Where.HAZE ? result.haze : result.deep;
        }
    }

    /** By name: not every Minecraft version the mod runs in has these. */
    private static ResourceKey<Biome> biome(String name) {
        return ResourceKey.create(Registries.BIOME, Identifier.withDefaultNamespace(name));
    }

    private static final Map<ResourceKey<Biome>, Kind> BIOMES = Map.ofEntries(
        Map.entry(Biomes.NETHER_WASTES, Kind.NETHER_WASTES),
        Map.entry(Biomes.CRIMSON_FOREST, Kind.CRIMSON_FOREST),
        Map.entry(Biomes.WARPED_FOREST, Kind.WARPED_FOREST),
        Map.entry(Biomes.SOUL_SAND_VALLEY, Kind.SOUL_SAND_VALLEY),
        Map.entry(Biomes.BASALT_DELTAS, Kind.BASALT_DELTAS),
        Map.entry(Biomes.THE_END, Kind.THE_END),
        Map.entry(Biomes.END_HIGHLANDS, Kind.THE_END),
        Map.entry(Biomes.END_MIDLANDS, Kind.THE_END),
        Map.entry(Biomes.END_BARRENS, Kind.THE_END),
        Map.entry(Biomes.SMALL_END_ISLANDS, Kind.THE_END),
        Map.entry(biome("pale_garden"), Kind.PALE_GARDEN),
        Map.entry(Biomes.SWAMP, Kind.SWAMP),
        Map.entry(Biomes.MANGROVE_SWAMP, Kind.MANGROVE_SWAMP),
        Map.entry(biome("sulfur_caves"), Kind.SULFUR_CAVES),
        Map.entry(biome("ice_caves"), Kind.ICE_CAVES));

    static Kind kind(Holder<Biome> biome) {
        return biome.unwrapKey().map(BIOMES::get).orElse(null);
    }

    private final RandomSource random = Compat.random();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private boolean near;
    private long nextLook;
    private SpawnWork.HazeKinds lookedFor;

    /** Is a biome near whose haze is on? Looked up once a second. */
    boolean near(SpawnWork.Look look) {
        if (look.tick() >= nextLook || !look.haze().equals(lookedFor)) {
            near = hazeBiomeNear(look.level(), look.haze(), look.blockX(), look.blockY(), look.blockZ());
            nextLook = look.tick() + SpawnWork.REST_TICKS;
            lookedFor = look.haze();
        }
        return near;
    }

    /** This tick's new puffs. */
    void tick(SpawnWork.Look look, SpawnWork.Result result) {
        // The player's speed as the game keeps it, not the way really gone: the resource pack's rules go by it.
        double speed = look.motion().length();
        for (int i = 0; i < TRIES; i++) {
            look(look, result, 16, speed);
            look(look, result, 32, speed);
        }
    }

    /**
     * Is a biome with haze within reach? Checked once a second on a grid of 25 points at three heights, because
     * the cave biomes lie under other biomes.
     */
    private boolean hazeBiomeNear(ClientLevel level, SpawnWork.HazeKinds kinds, int px, int py, int pz) {
        for (int dy = -24; dy <= 24; dy += 24) {
            for (int dx = -32; dx <= 32; dx += 16) {
                for (int dz = -32; dz <= 32; dz += 16) {
                    pos.set(px + dx, py + dy, pz + dz);
                    if (!Sky.arrived(level, pos.getX() >> 4, pos.getZ() >> 4)) continue;
                    Kind kind = kind(level.getBiome(pos));
                    if (kind != null && kind.on(kinds)) return true;
                }
            }
        }
        return false;
    }

    private void look(SpawnWork.Look look, SpawnWork.Result result, int reach, double speed) {
        ClientLevel level = look.level();
        pos.set(look.blockX() + random.nextInt(reach) - random.nextInt(reach),
            look.blockY() + random.nextInt(reach) - random.nextInt(reach),
            look.blockZ() + random.nextInt(reach) - random.nextInt(reach));
        Kind kind = sourceKind(look);
        if (kind == null) return;
        double dx = pos.getX() + 0.5 - look.player().x, dz = pos.getZ() + 0.5 - look.player().z;
        double chance = kind.rate(dx * dx + dz * dz, speed, pos.getY());
        if (chance <= 0 || random.nextDouble() >= chance || !fits(level, kind)) return;

        // Started ahead of a moving player, 10 to 25 ticks of the way and at most 30 blocks, so the haze is there
        // on arrival. The pack draws a number of its own for each direction.
        double ahead = 30 / (speed + 0.01);
        double rise = look.onGround() ? 0 : look.motion().y;
        double x = pos.getX() + look.motion().x * Math.min(between(10, 25), ahead);
        double y = pos.getY() + 0.5 + kind.lift() + rise * Math.min(between(10, 25), ahead);
        double z = pos.getZ() + look.motion().z * Math.min(between(10, 25), ahead);
        if (!look.allows(random, x, y, z)) return;
        probe.set((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        // The puff is the haze of the biome it stands in, not of the one it was started from: flying from the
        // warped forest into the crimson forest, no blue puff is put into the red. (The pack keeps the colour of
        // the block it started from.) Where the chunk has not arrived, the biome is not known and the puff stays.
        // (Asked of the chunk source: the client world's own hasChunk says yes to every chunk, and for a chunk
        // that is not there the game names plains, which has no haze, so such a puff was dropped.)
        if (Sky.arrived(level, probe.getX() >> 4, probe.getZ() >> 4)) {
            kind = placed(kind, kind(level.getBiome(probe)));
            if (kind == null) return;
        }
        int light = level.isOutsideBuildHeight(probe) ? LightCoordsUtil.pack(0, 15) : Compat.light(level, probe);
        // The resource pack gives a puff the same rise twice, where it is started and in the kind of particle.
        SpawnWork.write(kind.batch(result), look, x, y, z, drift(), kind.where == Where.MIST ? 0 : 0.002, drift(), kind.size,
            kind.red, kind.green, kind.blue, kind.number, light, kind.aspect(), LIFE);
    }

    private Kind sourceKind(SpawnWork.Look look) {
        ClientLevel level = look.level();
        BlockState state = level.getBlockState(pos);
        boolean air = state.is(Blocks.AIR), caveAir = state.is(Blocks.CAVE_AIR), endStone = state.is(Blocks.END_STONE);
        if (!air && !caveAir && !endStone) return null;
        Kind kind = kind(level.getBiome(pos));
        if (kind == null || !kind.on(look.haze())) return null;
        // The End's puffs start from end stone, the Nether's from air, the Overworld's from air and cave air.
        if (kind.where == Where.END ? !endStone : kind.where == Where.NETHER ? !air : endStone) return null;
        return kind;
    }

    /**
     * The haze a puff is, by the biome it was started from and the biome at its own place: the haze of its place
     * when that is of the same family (another Nether biome; another of the Overworld's light hazes; another of
     * its mists). No puff where its place has no haze or one of another family, which starts its own.
     */
    static Kind placed(Kind started, Kind there) {
        return there != null && there.where == started.where ? there : null;
    }

    /** The blocks around a looked-at block that its kind of haze asks for. */
    private boolean fits(ClientLevel level, Kind kind) {
        return switch (kind.where) {
            case NETHER -> true;
            // Two blocks above the end stone there is air.
            case END -> empty(level, 2);
            // On a block that is neither air nor leaves, with two blocks of air above.
            case MIST -> {
                BlockState below = level.getBlockState(probe.set(pos.getX(), pos.getY() - 1, pos.getZ()));
                yield !below.isAir() && !below.is(BlockTags.LEAVES) && empty(level, 1) && empty(level, 2);
            }
            // Two blocks of air below and something within the three under those, four blocks of air above.
            case HAZE -> empty(level, -1) && empty(level, -2) && !(empty(level, -3) && empty(level, -4) && empty(level, -5))
                && empty(level, 1) && empty(level, 2) && empty(level, 3) && empty(level, 4);
        };
    }

    private boolean empty(ClientLevel level, int up) {
        return level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + up, pos.getZ()));
    }

    /** A puff hardly moves: at most 0.18 blocks along x and z in its life. The pack's two small speeds, added. */
    private double drift() {
        return (random.nextDouble() / 75 + 0.00033) * 0.1 + between(0, 0.000133);
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }
}
