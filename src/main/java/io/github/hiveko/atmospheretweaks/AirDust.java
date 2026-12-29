package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Starts the dust in the air around the player. These grains never touch a block, so nothing is simulated: a spawn is
 * written down once (place, speed, lifetime, colour, light) and the vertex shader works out where its grains are.
 * Two kinds. Open grains fly under open sky and are hidden wherever they come under a roof. Sheltered grains start
 * under open sky on a path that leads under cover, and fly on until a block is in their way.
 * Runs in {@link SpawnWork}'s search, not on the client thread.
 */
final class AirDust {
    private final RandomSource random = Compat.random();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

    /** This tick's new dust. */
    void tick(SpawnWork.Look look, SpawnWork.Result result) {
        ClientLevel level = look.level();
        float amount = look.floatingDust();
        if (amount <= 0 || !Dust.blowsIn(level.getBiome(pos.set(look.blockX(), look.blockY(), look.blockZ())))) return;
        Air air = look.air();
        double px = look.player().x, py = look.player().y, pz = look.player().z;
        double mx = look.motion().x, my = look.motion().y, mz = look.motion().z;
        double speed = Math.sqrt(mx * mx + my * my + mz * mz);
        double extra = Math.max(0, speed - 0.08);
        double fast = Math.max(1 + 0.9 * extra, 3.5 * extra);
        double rise = look.onGround() ? 0 : my;
        float storm = air.storm(), thunder = air.thunder();

        // Spawned ahead of a moving player and upwind, so the dust is there when the player arrives.
        double lead = Math.min(29, 36 / (speed + 0.01)), upwind = 40 * air.calm();
        int count = Mth.floor((2 + 45 * storm + 35 * thunder) * Math.min(4, fast) * amount * 0.75 + random.nextDouble());
        for (int i = 0; i < count; i++) {
            open(look, result, px + between(-28, 28) + mx * lead - air.windX() * upwind,
                py + between(-12, 12) + rise * lead, pz + between(-28, 28) + mz * lead - air.windZ() * upwind);
        }
        lead = Math.min(12, 20 / (speed + 0.01));
        upwind = Math.min(upwind, 4 / (air.speed() + 0.00001));
        count = Mth.floor((1 + 22 * storm + 17 * thunder) * Math.min(2, fast) * amount * 0.80 + random.nextDouble());
        for (int i = 0; i < count; i++) {
            sheltered(look, result, px + between(-28, 28) + mx * lead - air.windX() * upwind,
                py + between(-12, 12) + rise * lead, pz + between(-28, 28) + mz * lead - air.windZ() * upwind);
        }
    }

    private void open(SpawnWork.Look look, SpawnWork.Result result, double x, double y, double z) {
        ClientLevel level = look.level();
        Air air = look.air();
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (level.isOutsideBuildHeight(pos)) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome) || !level.canSeeSky(pos)) return;
        double swirl = air.swirl(x, z), low = nearGround(level);
        float[] colour = Dust.inTheAir(biome);
        float shade = air.shade(x, y, z);
        write(result.open, look, x, y, z,
            air.flowX(swirl) * low * between(0.8, 1.15),
            between(-0.004, 0.003) * (1 + 2 * air.storm()),
            air.flowZ(swirl) * low * between(0.8, 1.15),
            between(50, 110) * air.calm(), colour, shade);
    }

    private void sheltered(SpawnWork.Look look, SpawnWork.Result result, double x, double y, double z) {
        ClientLevel level = look.level();
        Air air = look.air();
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        Holder<Biome> biome = shelteredSource(level);
        if (biome == null) return;
        double swirl = air.swirl(x, z);
        double pace = nearGround(level) * (0.95 + 0.2 * Air.noise(x * 1.7, z * 1.7));
        double vx = air.flowX(swirl) * pace, vz = air.flowZ(swirl) * pace;
        double life = between(50, 110) * air.calm();
        // Follow the path for up to eight blocks, in eight steps: does it lead under cover, and where does it end?
        double reach = Math.min(life, 8 / (Math.sqrt(vx * vx + vz * vz) + 0.00001));
        double step = reach / 8;
        boolean cover = false;
        for (int i = 1; i <= 8 && !cover; i++) {
            along(vx, vz, i * step);
            cover = Sky.arrived(level, probe.getX() >> 4, probe.getZ() >> 4) && !level.canSeeSky(probe);
        }
        if (!cover) return;   // open sky all the way: the open grains show it
        double end = reach;
        for (int i = 1; i <= 8 && end == reach; i++) {
            along(vx, vz, i * step);
            BlockState state = level.getBlockState(probe);
            if (!state.isAir() && !state.is(BlockTags.REPLACEABLE)) end = (i - 0.5) * step;
        }
        write(result.sheltered, look, x, y, z, vx, -0.003, vz, end, Dust.inTheAir(biome), air.shade(x, y, z));
    }

    private Holder<Biome> shelteredSource(ClientLevel level) {
        if (level.isOutsideBuildHeight(pos)) return null;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome) || !level.isEmptyBlock(pos) || !level.canSeeSky(pos)) return null;
        for (int up = 1; up <= 8; up++) {
            if (!level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + up, pos.getZ()))) return null;
        }
        return biome;
    }

    /** Sets probe to the block a sheltered grain has reached after t ticks. */
    private void along(double vx, double vz, double t) {
        probe.set(pos.getX() + Mth.floor(vx * t + 0.5), pos.getY() + Mth.floor(0.5 - 0.003 * t - 0.00005 * t * t),
            pos.getZ() + Mth.floor(vz * t + 0.5));
    }

    private void write(SpawnStore.Batch batch, SpawnWork.Look look, double x, double y, double z, double vx, double vy,
                       double vz, double life, float[] colour, float shade) {
        // The number after the colour is the seed that scatters the spawn's grains.
        SpawnWork.write(batch, look, x, y, z, vx, vy, vz, (float) life, tint(colour[0], shade), tint(colour[1], shade),
            tint(colour[2], shade), random.nextFloat() * 100f, Compat.light(look.level(), pos), 1, 0);
    }

    /** Dust is slower just above the ground: full speed only with two blocks of air below. */
    private double nearGround(ClientLevel level) {
        return level.isEmptyBlock(probe.set(pos.getX(), pos.getY() - 1, pos.getZ()))
            && level.isEmptyBlock(probe.set(pos.getX(), pos.getY() - 2, pos.getZ())) ? 1 : 0.65;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
