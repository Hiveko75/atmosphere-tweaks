package vf.atmosphere;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/**
 * Starts the dust in the air around the player. These grains never touch a block, so nothing is simulated: a spawn is
 * written down once (place, speed, lifetime, colour, light) and the vertex shader works out where its grains are.
 * Two kinds. Open grains fly under open sky and are hidden wherever they come under a roof. Sheltered grains start
 * under open sky on a path that leads under cover, and fly on until a block is in their way.
 * Runs in {@link StormWork}'s search, not on the client thread.
 */
final class AirDust {
    private final Heights heights;
    private final RandomSource random = RandomSource.createThreadLocalInstance();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

    AirDust(Heights heights) {
        this.heights = heights;
    }

    /** This tick's new dust. */
    void tick(StormWork.Look look, StormWork.Result result) {
        ClientLevel level = look.level();
        float amount = look.floatingDust();
        if (amount <= 0 || heights.top(level, look.blockX(), look.blockZ()) == Heights.MISSING
            || !Dust.blowsIn(level.getBiome(pos.set(look.blockX(), look.blockY(), look.blockZ())))) return;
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

    private void open(StormWork.Look look, StormWork.Result result, double x, double y, double z) {
        ClientLevel level = look.level();
        Air air = look.air();
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (level.isOutsideBuildHeight(pos)) return;
        // Under a roof the shader would hide the grains at once, so they are not started.
        int top = heights.top(level, pos.getX(), pos.getZ());
        if (top == Heights.MISSING || pos.getY() < top) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome)) return;
        double swirl = air.swirl(x, z), low = nearGround(top);
        float[] colour = Dust.inTheAir(biome);
        float shade = air.shade(x, y, z);
        int at = result.openCount++ * DustStore.RECORD;
        if (at == result.open.length) result.open = Arrays.copyOf(result.open, at * 2);
        write(result.open, at, look, x, y, z,
            air.flowX(swirl) * low * between(0.8, 1.15),
            between(-0.004, 0.003) * (1 + 2 * air.storm()),
            air.flowZ(swirl) * low * between(0.8, 1.15),
            between(50, 110) * air.calm(), colour, shade, LightCoordsUtil.getLightCoords(level, pos));
    }

    private void sheltered(StormWork.Look look, StormWork.Result result, double x, double y, double z) {
        ClientLevel level = look.level();
        Air air = look.air();
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (level.isOutsideBuildHeight(pos)) return;
        int top = heights.top(level, pos.getX(), pos.getZ());
        if (top == Heights.MISSING || pos.getY() < top) return;
        double swirl = air.swirl(x, z);
        double pace = nearGround(top) * (0.95 + 0.2 * Air.noise(x * 1.7, z * 1.7));
        double vx = air.flowX(swirl) * pace, vz = air.flowZ(swirl) * pace;
        double life = between(50, 110) * air.calm();
        // Follow the path for up to eight blocks, in eight steps: does it lead under cover, and where does it end?
        double reach = Math.min(life, 8 / (Math.sqrt(vx * vx + vz * vz) + 0.00001));
        double step = reach / 8;
        // Most paths stay above everything: the height map alone tells, without a look at a block or its light.
        boolean low = false;
        for (int i = 1; i <= 8 && !low; i++) {
            along(vx, vz, i * step);
            top = heights.top(level, probe.getX(), probe.getZ());
            if (top == Heights.MISSING) break;
            low = probe.getY() < top;
        }
        if (!low) return;   // open sky all the way: the open grains show it
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome) || !level.isEmptyBlock(pos)) return;
        for (int up = 1; up <= 8; up++) {
            if (!level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + up, pos.getZ()))) return;
        }
        boolean cover = false;
        double end = reach;
        for (int i = 1; i <= 8; i++) {
            along(vx, vz, i * step);
            if (heights.top(level, probe.getX(), probe.getZ()) == Heights.MISSING) break;
            if (!cover && !level.canSeeSky(probe)) cover = true;
            if (end == reach) {
                BlockState state = level.getBlockState(probe);
                if (!state.isAir() && !state.is(BlockTags.REPLACEABLE)) end = (i - 0.5) * step;
            }
            if (cover && end != reach) break;
        }
        if (!cover) return;
        int at = result.shelteredCount++ * DustStore.RECORD;
        if (at == result.sheltered.length) result.sheltered = Arrays.copyOf(result.sheltered, at * 2);
        write(result.sheltered, at, look, x, y, z, vx, -0.003, vz, end, Dust.inTheAir(biome), air.shade(x, y, z),
            LightCoordsUtil.getLightCoords(level, pos));
    }

    /** Sets probe to the block a sheltered grain has reached after t ticks. */
    private void along(double vx, double vz, double t) {
        probe.set(pos.getX() + Mth.floor(vx * t + 0.5), pos.getY() + Mth.floor(0.5 - 0.003 * t - 0.00005 * t * t),
            pos.getZ() + Mth.floor(vz * t + 0.5));
    }

    private void write(float[] out, int at, StormWork.Look look, double x, double y, double z, double vx, double vy, double vz,
                       double life, float[] colour, float shade, int light) {
        out[at] = (float) (x - look.storeX());
        out[at + 1] = (float) (y - look.storeY());
        out[at + 2] = (float) (z - look.storeZ());
        out[at + DustStore.BORN] = 0;   // the store writes the tick in
        out[at + 4] = (float) vx;
        out[at + 5] = (float) vy;
        out[at + 6] = (float) vz;
        out[at + DustStore.LIFE] = (float) life;
        out[at + 8] = tint(colour[0], shade);
        out[at + 9] = tint(colour[1], shade);
        out[at + 10] = tint(colour[2], shade);
        out[at + 11] = random.nextFloat() * 100f;   // the seed that scatters the spawn's grains
        out[at + 12] = 0;
        // The game's light value: block light in the low half, sky light in the high half, each 0 to 240.
        out[at + 13] = light & 0xFFFF;
        out[at + 14] = light >>> 16 & 0xFFFF;
        out[at + 15] = 0;
    }

    /** Dust is slower just above the ground: full speed only with two blocks of air below. */
    private double nearGround(int top) {
        return pos.getY() - 2 >= top ? 1 : 0.65;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
