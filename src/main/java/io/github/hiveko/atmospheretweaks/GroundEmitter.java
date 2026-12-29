package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/**
 * Lifts grains off the ground, starts tumbleweeds, wind sounds and rain rings on water. Sand, red sand, terracotta,
 * coarse dirt and savanna grass under open sky give off dust; still water under open sky gets rings.
 * Runs in {@link SpawnWork}'s search, not on the client thread.
 *
 * <p>As the game does for its own block effects, it looks at 667 random blocks within 16 and 667 within 32 blocks
 * of the player on every tick; the numbers here are chances per such look, the resource pack's. Nothing that gives
 * off dust and no water lies above the top block that the game's height map names, so a look above it ends at once.
 */
final class GroundEmitter {
    static final Identifier SOFT_WIND = Identifier.parse("atmosphere-tweaks:sandstorm.soft_wind");
    static final Identifier STRONG_WIND = Identifier.parse("atmosphere-tweaks:sandstorm.strong_wind");
    private static final SoundEvent SOFT = SoundEvent.createVariableRangeEvent(SOFT_WIND);
    private static final SoundEvent STRONG = SoundEvent.createVariableRangeEvent(STRONG_WIND);
    private static final int TRIES = 667;
    /** How far a look can land from the player. */
    private static final int REACH = 32;

    private final RandomSource random = Compat.random();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private boolean near;
    private long nextLook;

    /** Is a biome where dust blows near? Looked up once a second. */
    boolean dustNear(SpawnWork.Look look) {
        if (look.tick() >= nextLook) {
            near = dustBiomeNear(look.level(), look.blockX(), look.blockY(), look.blockZ());
            nextLook = look.tick() + SpawnWork.REST_TICKS;
        }
        return near;
    }

    /** Dust where a dust biome is near; rain rings follow their own setting. */
    void tick(SpawnWork.Look look, SpawnWork.Result result) {
        boolean dust = result.near;
        if (!dust && !look.rings()) return;
        for (int i = 0; i < TRIES; i++) {
            look(look, result, REACH / 2, dust);
            look(look, result, REACH, dust);
        }
    }

    /** Is a desert, badlands or savanna within reach? Checked on a grid of 25 points. */
    private boolean dustBiomeNear(ClientLevel level, int px, int py, int pz) {
        for (int dx = -32; dx <= 32; dx += 16) {
            for (int dz = -32; dz <= 32; dz += 16) {
                // For a chunk that has not arrived the game names plains, where no dust blows.
                if (Dust.blowsIn(level.getBiome(pos.set(px + dx, py, pz + dz)))) return true;
            }
        }
        return false;
    }

    private void look(SpawnWork.Look look, SpawnWork.Result result, int reach, boolean dust) {
        int x = look.blockX() + random.nextInt(reach) - random.nextInt(reach);
        int y = look.blockY() + random.nextInt(reach) - random.nextInt(reach);
        int z = look.blockZ() + random.nextInt(reach) - random.nextInt(reach);
        ClientLevel level = look.level();
        LevelChunk chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        if (chunk == null || y > chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15)) return;
        Block block = chunk.getBlockState(pos.set(x, y, z)).getBlock();
        if (ringBlock(block)) {
            if (look.rings()) rings(look, result);
            return;
        }
        Dust.Source source = dust ? Dust.source(block) : null;
        if (source == null) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.gives(source, biome)) return;

        Air air = look.air();
        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        // Fewer grains start far downwind of the player: they would only fly away from them.
        double speed = air.speed() + 0.0001;
        double downwind = ((cx - look.player().x) * air.windX() + (cz - look.player().z) * air.windZ()) / speed;

        float storm = air.storm(), thunder = air.thunder();
        double ground = source.ground() * storm * look.groundGrains() * weight(downwind, 30 * speed);
        groundGrains(look, result, source, ground, cx, cy, cz);
        double flying = source.storm() * (0.03 + 0.6 * storm + 0.35 * thunder) * look.stormGrains() * weight(downwind, 60 * speed);
        stormGrains(look, result, flying, cx, cy, cz);
        tumbleweed(look, result, source, biome, cx, cy, cz);
        windSounds(look, result, cx, cy, cz);
    }

    private void groundGrains(SpawnWork.Look look, SpawnWork.Result result, Dust.Source source, double chance,
                              double cx, double cy, double cz) {
        ClientLevel level = look.level();
        Air air = look.air();
        float thunder = air.thunder();
        if (chance > 0 && random.nextDouble() < chance && free(level, 3, 8)) {
            int count = Mth.floor(1 + 1.5 * thunder + random.nextDouble());
            double swirl = air.swirl(cx, cz);
            double flowX = air.flowX(swirl), flowZ = air.flowZ(swirl);
            float shade = air.shade(cx, cy, cz);
            int light = Compat.light(level, probe.set(pos.getX(), pos.getY() + 1, pos.getZ()));
            for (int i = 0; i < count; i++) {
                double sx = cx + between(-0.5, 0.5), sy = cy + 0.56, sz = cz + between(-0.5, 0.5);
                if (!look.allows(random, sx, sy, sz)) continue;
                double up = random.nextDouble() < 0.45 ? between(0.11, 0.176) : between(0.033, 0.098);
                result.starts.add(new SpawnWork.Start(SpawnWork.Kind.GROUND, sx, sy, sz,
                    flowX * between(0.5, 0.9), up, flowZ * between(0.5, 0.9),
                    tint(source.red(), shade), tint(source.green(), shade), tint(source.blue(), shade), light, 0));
            }
        }
    }

    private void stormGrains(SpawnWork.Look look, SpawnWork.Result result, double chance,
                             double cx, double cy, double cz) {
        ClientLevel level = look.level();
        Air air = look.air();
        if (chance > 0 && random.nextDouble() < chance && free(level, 3, 8)) {
            double sx = cx + between(-0.5, 0.5), sy = cy + between(1.5, 13), sz = cz + between(-0.5, 0.5);
            probe.set(Mth.floor(sx), Mth.floor(sy), Mth.floor(sz));
            if (look.allows(random, sx, sy, sz) && level.canSeeSky(probe)) {
                double swirl = air.swirl(cx, cz);
                float shade = air.shade(sx, sy, sz);
                float[] colour = Dust.inTheAir(level.getBiome(probe));
                result.starts.add(new SpawnWork.Start(SpawnWork.Kind.STORM, sx, sy, sz,
                    air.flowX(swirl) * between(0.75, 1), between(-0.004, 0.004), air.flowZ(swirl) * between(0.75, 1),
                    tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
                    Compat.light(level, probe), (float) between(55, 100) * air.calm()));
            }
        }
    }

    private void tumbleweed(SpawnWork.Look look, SpawnWork.Result result, Dust.Source source, Holder<Biome> biome,
                            double cx, double cy, double cz) {
        ClientLevel level = look.level();
        float thunder = look.air().thunder();
        // Tumbleweeds: in a thunderstorm, on sand and red sand of deserts and badlands, never two close together.
        if (source.tumbleweeds() && look.bushes() && !Dust.savanna(biome) && random.nextDouble() < 0.0012 * thunder
                && free(level, 1, 8)) {
            double sx = cx + between(-0.3, 0.3), sy = cy + 0.6, sz = cz + between(-0.3, 0.3);
            if (look.allows(random, sx, sy, sz)) {
                result.starts.add(new SpawnWork.Start(SpawnWork.Kind.TUMBLEWEED, sx, sy, sz, 0, 0, 0, 1, 1, 1, 0, 0));
            }
        }
    }

    private void windSounds(SpawnWork.Look look, SpawnWork.Result result, double cx, double cy, double cz) {
        ClientLevel level = look.level();
        float storm = look.air().storm(), thunder = look.air().thunder();
        // The wind: soft in rain, strong in thunder; dry grass rustles now and then in clear weather.
        if (look.windSounds() && storm >= 0.7f && thunder <= 0.5f && random.nextFloat() < 0.02f && free(level, 2, 2)) {
            sound(result, cx, cy + between(1, 4), cz, SOFT, SoundSource.WEATHER, 0.7f);
        }
        if (look.windSounds() && thunder > 0.5f && random.nextFloat() < 0.02f && free(level, 2, 2)) {
            sound(result, cx, cy + between(1, 4), cz, STRONG, SoundSource.WEATHER, 0.3f);
        }
        SoundEvent rustle = Compat.dryGrass();
        if (storm < 0.05f && rustle != null && random.nextFloat() < 0.0008f && free(level, 2, 2)) {
            sound(result, cx, cy + 1, cz, rustle, SoundSource.AMBIENT, 1f);
        }
    }

    private void sound(SpawnWork.Result result, double x, double y, double z, SoundEvent event, SoundSource source, float volume) {
        result.sounds.add(new SpawnWork.Sound(x + between(-0.5, 0.5), y, z + between(-0.5, 0.5), event, source, volume));
    }

    /**
     * Rain rings: where it rains (not snows) on still water under open sky, two rings near the block, more often
     * the harder it rains. A ring lives 9 to 14 ticks.
     */
    private void rings(SpawnWork.Look look, SpawnWork.Result result) {
        ClientLevel level = look.level();
        if (random.nextFloat() >= look.air().storm() || !level.getFluidState(pos).isSourceOfType(Fluids.WATER)) return;
        if (!free(level, 1, 1)) return;
        for (int i = 0; i < 2; i++) {
            double x = pos.getX() + 0.5 + between(-1, 1), y = pos.getY() + 0.905, z = pos.getZ() + 0.5 + between(-1, 1);
            probe.set(Mth.floor(x), pos.getY(), Mth.floor(z));
            Holder<Biome> biome = rainSurface(level, probe);
            if (biome == null || !look.allows(random, x, y, z)) continue;
            Water.RainColour colour = Water.rain(biome);
            SpawnWork.write(result.rings, look, x, y, z, 0, 0, 0, (float) between(9, 14), colour.red(), colour.green(), colour.blue(), 0,
                Compat.light(level, probe), 1, 0);
        }
    }

    // No rings on waterlogged blocks, which can cover or cut the ring. Water.replacesDrop decides about the game's drops there.
    private static boolean ringBlock(Block block) {
        return block == Blocks.WATER || block == Blocks.SEAGRASS || block == Blocks.TALL_SEAGRASS
            || block == Blocks.KELP || block == Blocks.KELP_PLANT;
    }

    /**
     * The randomized destination may be across a roof, a biome boundary or the snow line. Both ends
     * must be exposed water or aquatic plants.
     * Since 26.4 flowing water is the same fluid, so the water has to be a source.
     */
    static Holder<Biome> rainSurface(ClientLevel level, BlockPos water) {
        if (!ringBlock(level.getBlockState(water).getBlock()) || !level.getFluidState(water).isSourceOfType(Fluids.WATER)) return null;
        BlockPos above = water.above();
        if (!level.isEmptyBlock(above) || !level.canSeeSky(above)) return null;
        Holder<Biome> biome = level.getBiome(above);
        return Precipitation.rainsAt(biome.value(), above, level) ? biome : null;
    }

    /** Open sky above the block and free air in the blocks from..to above it. */
    private boolean free(ClientLevel level, int from, int to) {
        probe.set(pos.getX(), pos.getY() + 1, pos.getZ());
        if (!level.canSeeSky(probe)) return false;
        for (int up = from; up <= to; up++) {
            probe.setY(pos.getY() + up);
            if (!level.isEmptyBlock(probe)) return false;
        }
        return true;
    }

    private static double weight(double downwind, double drift) {
        return Math.clamp((30 - drift - downwind) / 8, 0, 1) * (1 + drift / 40);
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
