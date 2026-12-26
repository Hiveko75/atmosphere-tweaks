package vf.atmosphere;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.LightCoordsUtil;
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
 * Runs in {@link StormWork}'s search, not on the client thread.
 *
 * <p>The game looks at 667 random blocks within 16 and 667 within 32 blocks of the player for its own block effects,
 * and the numbers here are chances per such look. But only the top block of a column can give off dust or carry a
 * ring, and a look falls on it by chance, once in 16 or 32 times at best. So the search picks columns only, takes the
 * top block's height from the game's height map, and lets it count as often as a look would have fallen on it. That
 * is about 63 columns a tick in place of 1,334 blocks, with the same chance for every block.
 */
final class GroundEmitter {
    static final Identifier SOFT_WIND = Identifier.parse("vf_atmosphere:sandstorm.soft_wind");
    static final Identifier STRONG_WIND = Identifier.parse("vf_atmosphere:sandstorm.strong_wind");
    private static final SoundEvent SOFT = SoundEvent.createVariableRangeEvent(SOFT_WIND);
    private static final SoundEvent STRONG = SoundEvent.createVariableRangeEvent(STRONG_WIND);
    private static final int TRIES = 667;
    /** How far a look can land from the player. */
    private static final int REACH = 32;

    private final Heights heights;
    private final RandomSource random = RandomSource.createThreadLocalInstance();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private boolean near;
    private long nextLook;

    GroundEmitter(Heights heights) {
        this.heights = heights;
    }

    /** Is a biome where dust blows near? Looked up once a second. */
    boolean dustNear(StormWork.Look look) {
        if (look.tick() >= nextLook) {
            near = dustBiomeNear(look.level(), look.blockX(), look.blockY(), look.blockZ());
            nextLook = look.tick() + StormWork.REST_TICKS;
        }
        return near;
    }

    /** Dust where a dust biome is near; rain rings follow their own setting. */
    void tick(StormWork.Look look, StormWork.Result result) {
        boolean dust = result.near;
        if (!dust && !look.rings()) return;
        looks(look, result, REACH / 2, dust);
        looks(look, result, REACH, dust);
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

    private void looks(StormWork.Look look, StormWork.Result result, int reach, boolean dust) {
        int columns = Mth.floor(TRIES / (double) reach + random.nextDouble());
        for (int i = 0; i < columns; i++) {
            int x = look.blockX() + random.nextInt(reach) - random.nextInt(reach);
            int z = look.blockZ() + random.nextInt(reach) - random.nextInt(reach);
            LevelChunk chunk = look.level().getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
            if (chunk == null) continue;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
            // A look falls on a block so many blocks above or below the player with (reach - away) in reach x reach.
            int away = Math.abs(y - look.blockY());
            if (away >= reach || random.nextInt(reach) < away) continue;
            pos.set(x, y, z);
            top(look, result, chunk.getBlockState(pos).getBlock(), dust);
        }
    }

    /** What the block at pos gives off: the top block of its column, so nothing solid is above it. */
    private void top(StormWork.Look look, StormWork.Result result, Block block, boolean dust) {
        ClientLevel level = look.level();
        if (block == Blocks.WATER) {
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

        double chance = source.ground() * storm * look.groundGrains() * weight(downwind, 30 * speed);
        if (chance > 0 && random.nextDouble() < chance) {
            int count = Mth.floor(1 + 1.5 * thunder + random.nextDouble());
            double swirl = air.swirl(cx, cz);
            double flowX = air.flowX(swirl), flowZ = air.flowZ(swirl);
            float shade = air.shade(cx, cy, cz);
            int light = LightCoordsUtil.getLightCoords(level, probe.set(pos.getX(), pos.getY() + 1, pos.getZ()));
            for (int i = 0; i < count; i++) {
                double x = cx + between(-0.5, 0.5), y = cy + 0.56, z = cz + between(-0.5, 0.5);
                if (!wanted(look.amount()) || look.eye().distanceToSqr(x, y, z) > 1024) continue;
                double up = random.nextDouble() < 0.45 ? between(0.11, 0.176) : between(0.033, 0.098);
                result.starts.add(new StormWork.Start(StormWork.Kind.GROUND, x, y, z,
                    flowX * between(0.5, 0.9), up, flowZ * between(0.5, 0.9),
                    tint(source.red(), shade), tint(source.green(), shade), tint(source.blue(), shade), light, 0));
            }
        }

        chance = source.storm() * (0.03 + 0.6 * storm + 0.35 * thunder) * look.stormGrains() * weight(downwind, 60 * speed);
        if (chance > 0 && random.nextDouble() < chance) {
            double x = cx + between(-0.5, 0.5), y = cy + between(1.5, 13), z = cz + between(-0.5, 0.5);
            probe.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
            if (wanted(look.amount()) && look.eye().distanceToSqr(x, y, z) <= 1024
                && probe.getY() >= heights.top(level, probe.getX(), probe.getZ())) {
                double swirl = air.swirl(cx, cz);
                float shade = air.shade(x, y, z);
                float[] colour = Dust.inTheAir(biome);
                result.starts.add(new StormWork.Start(StormWork.Kind.STORM, x, y, z,
                    air.flowX(swirl) * between(0.75, 1), between(-0.004, 0.004), air.flowZ(swirl) * between(0.75, 1),
                    tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
                    LightCoordsUtil.getLightCoords(level, probe), (float) between(55, 100) * air.calm()));
            }
        }

        // Tumbleweeds: in a thunderstorm, on sand and red sand of deserts and badlands, never two close together.
        if (source.tumbleweeds() && look.bushes() && !Dust.savanna(biome) && random.nextDouble() < 0.0012 * thunder) {
            double x = cx + between(-0.3, 0.3), y = cy + 0.6, z = cz + between(-0.3, 0.3);
            if (wanted(look.amount()) && look.eye().distanceToSqr(x, y, z) <= 1024) {
                result.starts.add(new StormWork.Start(StormWork.Kind.TUMBLEWEED, x, y, z, 0, 0, 0, 1, 1, 1, 0, 0));
            }
        }

        // The wind: soft in rain, strong in thunder; dry grass rustles now and then in clear weather.
        if (look.windSounds() && storm >= 0.7f && thunder <= 0.5f && random.nextFloat() < 0.02f) {
            sound(result, cx, cy + between(1, 4), cz, SOFT, SoundSource.WEATHER, 0.7f);
        }
        if (look.windSounds() && thunder > 0.5f && random.nextFloat() < 0.02f) {
            sound(result, cx, cy + between(1, 4), cz, STRONG, SoundSource.WEATHER, 0.3f);
        }
        if (storm < 0.05f && random.nextFloat() < 0.0008f) {
            sound(result, cx, cy + 1, cz, SoundEvents.DRY_GRASS, SoundSource.AMBIENT, 1f);
        }
    }

    private void sound(StormWork.Result result, double x, double y, double z, SoundEvent event, SoundSource source, float volume) {
        result.sounds.add(new StormWork.Sound(x + between(-0.5, 0.5), y, z + between(-0.5, 0.5), event, source, volume));
    }

    /**
     * Rain rings: where it rains (not snows) on still water under open sky, two rings near the block, more often
     * the harder it rains.
     */
    private void rings(StormWork.Look look, StormWork.Result result) {
        ClientLevel level = look.level();
        if (random.nextFloat() >= look.air().storm() || level.getFluidState(pos).getType() != Fluids.WATER) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!biome.value().hasPrecipitation() || biome.value().getBaseTemperature() < 0.15f
            || !level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + 1, pos.getZ()))) return;
        float[] colour = Water.rain(biome);
        for (int i = 0; i < 2; i++) {
            double x = pos.getX() + 0.5 + between(-1, 1), y = pos.getY() + 0.905, z = pos.getZ() + 0.5 + between(-1, 1);
            probe.set(Mth.floor(x), pos.getY(), Mth.floor(z));
            if (level.getFluidState(probe).getType() != Fluids.WATER || !wanted(look.amount())
                || look.eye().distanceToSqr(x, y, z) > 1024) continue;
            result.starts.add(new StormWork.Start(StormWork.Kind.RING, x, y, z, 0, 0, 0, colour[0], colour[1], colour[2], 0, 0));
        }
    }

    private static double weight(double downwind, double drift) {
        return Math.clamp((30 - drift - downwind) / 8, 0, 1) * (1 + drift / 40);
    }

    /**
     * The game's own rule for particles it calls "always visible", which is how the pack's grains are added:
     * with Particles on Minimal one in ten is treated as Decreased, and Decreased drops one in three.
     */
    private boolean wanted(ParticleStatus amount) {
        if (amount == ParticleStatus.MINIMAL && random.nextInt(10) == 0) amount = ParticleStatus.DECREASED;
        if (amount == ParticleStatus.DECREASED && random.nextInt(3) == 0) amount = ParticleStatus.MINIMAL;
        return amount != ParticleStatus.MINIMAL;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
