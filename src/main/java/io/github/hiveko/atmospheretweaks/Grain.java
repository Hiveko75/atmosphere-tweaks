package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleLimit;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * A dust grain that collides with blocks. It is an ordinary particle of the game: the game's particle engine ticks,
 * fogs and draws it. It overrides none of the drawing methods, so AsyncParticles draws it on the graphics card and
 * ticks it on its own threads. The grain only reads the world and the wind of the current tick, and changes nothing
 * but itself.
 *
 * <p>Up to 3,280 grains are ticked 20 times a second, so a tick does as little as it can: a grain looks only at the
 * blocks its way touches, its box is worked out from its place when it is needed, and its light is looked up once a
 * tick and not once for every picture.
 */
abstract class Grain extends Quad {
    /** Half the edge of the square: one pixel of a block texture. */
    static final float SIZE = 0.03125f;
    /** The square is drawn this far above the bottom of its box, so a grain on the ground does not sink into it. */
    private static final float LIFT = 0.035f;
    /** What the game takes off the sideways speed of a particle on the ground, each tick. */
    private static final float GROUND_DRAG = 0.7f;
    /**
     * A fence reaches half a block above its own block, so the blocks below a grain's way count as well. So far above
     * a column's first free height no fence can be there: the height map counts all of them.
     */
    private static final double CLEAR = 1.5;
    /** The game's allowance in its collisions, and how near counts as touching a block. */
    private static final double SLACK = 1.0e-7, TOUCHING = 1.0e-9;
    /** The most blocks along an axis that are looked at one by one: each has a bit of a 64-bit number. */
    private static final int CELLS = 4;

    private final Optional<ParticleLimit> limit;
    private final int interval;
    /** The game's light value at the grain's place, looked up once a tick. */
    private int light;

    Grain(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
          TextureAtlasSprite sprite, int light, Optional<ParticleLimit> limit, int interval) {
        super(level, x, y, z, sprite);
        // A speed of exactly 0 along x or z means "stopped by a block" (see blocked), so a grain never starts with one.
        this.xd = xd == 0 ? 0.000001 : xd;
        this.yd = yd;
        this.zd = zd == 0 ? 0.000001 : zd;
        this.limit = limit;
        this.interval = interval;
        this.quadSize = SIZE;
        this.alpha = 0;
        this.gravity = 0;
        this.y += LIFT;
        this.yo = this.y;
        this.light = light;
    }

    /** The game sets the speed along an axis to exactly 0 when a block stops the grain on that axis. */
    protected final boolean blocked() {
        return xd == 0 || zd == 0;
    }

    /** New speed and opacity. Called every few ticks; may remove the grain. */
    protected abstract void steer(Air air);

    /**
     * One tick in the order of the resource pack's grains: the game's own step first (move, friction, the drag of
     * the ground), then the rules every few ticks, then "gone once it has come to rest".
     */
    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        move(xd, yd, zd);
        xd *= friction;
        yd *= friction;
        zd *= friction;
        if (onGround) {
            xd *= GROUND_DRAG;
            zd *= GROUND_DRAG;
        }
        light = lookUpLight();
        if (age % interval == 0) {
            steer(AtmosphereTweaks.air());
            if (removed) return;
        }
        if (x == xo && y == yo && z == zo) remove();
    }

    /**
     * The game's own move for a particle, without its rule that a particle never moves again once the ground has
     * stopped its fall. A grain that has landed keeps going along the ground with the wind, as the pack's grains do;
     * a wall still sets its speed on that axis to exactly 0.
     */
    @Override
    public void move(double xa, double ya, double za) {
        double wantedX = xa, wantedY = ya, wantedZ = za;
        if (hasPhysics && (xa != 0 || ya != 0 || za != 0)) {
            Vec3 free = collide(xa, ya, za);
            if (free != null) {
                xa = free.x;
                ya = free.y;
                za = free.z;
            }
        }
        x += xa;
        y += ya;
        z += za;
        onGround = wantedY != ya && wantedY < 0;
        if (wantedX != xa) xd = 0;
        if (wantedZ != za) zd = 0;
    }

    /**
     * How far the grain gets of the way it wants to go, with the blocks around it; null when nothing is in its way.
     * Gives what the game's own Entity.collideBoundingBox gives (checked in TestStorm), which looks at the blocks
     * around the grain's as well, 19 at least. Here those are looked at only where the grain can touch them: the
     * blocks its box passes, and the ones below, because of fences.
     */
    Vec3 collide(double xa, double ya, double za) {
        double half = bbWidth / 2f, bottom = y - LIFT;
        double minX = x - half, minZ = z - half, maxX = x + half, maxZ = z + half, top = bottom + bbHeight;
        int x0 = Mth.floor(minX + Math.min(xa, 0) - SLACK), x1 = Mth.floor(maxX + Math.max(xa, 0) + SLACK);
        int z0 = Mth.floor(minZ + Math.min(za, 0) - SLACK), z1 = Mth.floor(maxZ + Math.max(za, 0) + SLACK);
        boolean high = Heights.clear(x0, x1, z0, z1, bottom + Math.min(ya, 0), CLEAR);
        int y0 = Mth.floor(bottom + Math.min(ya, 0) - SLACK), y1 = Mth.floor(top + Math.max(ya, 0) + SLACK);
        if (x1 - x0 >= CELLS || y1 - y0 >= CELLS || z1 - z0 >= CELLS) return byTheGame(xa, ya, za);

        // One bit for every full block that the box passes. Any other shape is left to the game.
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long full = 0;
        for (int bz = z0; bz <= z1; bz++) {
            for (int bx = x0; bx <= x1; bx++) {
                if (!high && level.getBlockState(pos.set(bx, y0 - 1, bz)).hasLargeCollisionShape()) return byTheGame(xa, ya, za);
                for (int by = y0; by <= y1; by++) {
                    BlockState state = level.getBlockState(pos.set(bx, by, bz));
                    if (state.isAir()) continue;
                    if (state.isCollisionShapeFullBlock(level, pos)) full |= 1L << cell(bx - x0, by - y0, bz - z0);
                    else if (!state.getCollisionShape(level, pos).isEmpty()) return byTheGame(xa, ya, za);
                }
            }
        }
        if (full == 0) return null;

        // As the game does it: up and down first, then the longer way of the other two, then the last.
        double gotY = vertical(full, pos.set(x0, y0, z0), ya, bottom, top);
        bottom += gotY;
        top += gotY;
        // Reuse the scan cursor as the mask origin. No temporary boxes or collections per grain.
        double gotX, gotZ;
        if (Math.abs(xa) < Math.abs(za)) {
            gotZ = horizontal(full, pos, za, false, 0, bottom, top);
            gotX = horizontal(full, pos, xa, true, gotZ, bottom, top);
        } else {
            gotX = horizontal(full, pos, xa, true, 0, bottom, top);
            gotZ = horizontal(full, pos, za, false, gotX, bottom, top);
        }
        return new Vec3(gotX, gotY, gotZ);
    }

    private double vertical(long full, BlockPos origin, double gotY, double bottom, double top) {
        double half = bbWidth / 2f;
        double minX = x - half, minZ = z - half, maxX = x + half, maxZ = z + half;
        for (long left = full; left != 0 && gotY != 0; left &= left - 1) {
            int cell = Long.numberOfTrailingZeros(left);
            if (beside(minX, maxX, origin.getX() + (cell & 3)) && beside(minZ, maxZ, origin.getZ() + (cell >> 4))) gotY = until(gotY, bottom, top, origin.getY() + (cell >> 2 & 3));
        }
        return gotY;
    }

    private double horizontal(long full, BlockPos origin, double distance, boolean alongX, double moved,
                              double bottom, double top) {
        double half = bbWidth / 2f;
        double along = alongX ? x : z, across = alongX ? z : x;
        double low = across - half + moved, high = across + half + moved;
        for (long left = full; left != 0 && distance != 0; left &= left - 1) {
            int cell = Long.numberOfTrailingZeros(left);
            int bx = origin.getX() + (cell & 3), bz = origin.getZ() + (cell >> 4);
            if (beside(low, high, alongX ? bz : bx) && beside(bottom, top, origin.getY() + (cell >> 2 & 3))) {
                distance = until(distance, along - half, along + half, alongX ? bx : bz);
            }
        }
        return distance;
    }

    private static int cell(int x, int y, int z) {
        return x | y << 2 | z << 4;
    }

    /** Is the box, along this axis, level with the block that starts at this number? */
    private static boolean beside(double min, double max, int block) {
        return min + SLACK < block + 1 && max - SLACK >= block;
    }

    /** How much of a way along an axis is left when a full block starting at this number is in line with the box. */
    private static double until(double way, double min, double max, int block) {
        if (Math.abs(way) < SLACK) return 0;
        // A grain that touches the block has no way left at all, not the last digit's error of its place: a grain
        // that does not move any more is gone (see tick).
        if (way > 0) {
            double gap = block - max;
            if (Math.abs(gap) < TOUCHING) gap = 0;
            return max - SLACK < block && gap >= -SLACK ? Math.min(way, gap) : way;
        }
        double gap = block + 1 - min;
        if (Math.abs(gap) < TOUCHING) gap = 0;
        return min + SLACK >= block + 1 && gap <= SLACK ? Math.max(way, gap) : way;
    }

    /** The game's own answer, for shapes that are not full blocks. */
    private Vec3 byTheGame(double xa, double ya, double za) {
        return Compat.collide(new Vec3(xa, ya, za), getBoundingBox(), level, y);
    }

    /** The grain's box around its place now. The one the game keeps for a particle is not kept up to date. */
    @Override
    public AABB getBoundingBox() {
        double half = bbWidth / 2f, bottom = y - LIFT;
        return new AABB(x - half, bottom, z - half, x + half, bottom + bbHeight, z + half);
    }

    /** The light at the grain's place. Its own method because the checks run without a world. */
    int lookUpLight() {
        return Compat.light(level, BlockPos.containing(x, y, z));
    }

    @Override
    protected int getLightCoords(float partial) {
        return light;
    }

    /** True when nothing is between the grain and the sky: its light is the sky's full light. */
    final boolean seesSky() {
        return LightCoordsUtil.sky(light) == 15;
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

    @Override
    public Optional<ParticleLimit> getParticleLimit() {
        return limit;
    }

    /** Hops off the ground in the colour of its block, falls back and drifts on along the ground until it fades. */
    static class OnGround extends Grain {
        static final Optional<ParticleLimit> LIMIT = Optional.of(new ParticleLimit(1600));

        OnGround(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
                 TextureAtlasSprite sprite, float red, float green, float blue, int light) {
            super(level, x, y, z, xd, yd, zd, sprite, light, LIMIT, 2);
            lifetime = 25 + random.nextInt(36);
            friction = 0.98f;
            setColor(red, green, blue);
        }

        @Override
        protected void steer(Air air) {
            if (blocked()) {
                alpha = Math.max(alpha - 0.3f, 0f);
                if (alpha < 0.05f) {
                    remove();
                    return;
                }
            } else {
                float done = (float) age / lifetime;
                alpha = Math.clamp(done / 0.15f, 0f, 1f) * Math.clamp((1f - done) / 0.3f, 0f, 1f) * 0.95f;
                xd = toward(xd, air.windX() * 0.7, 0.25);
                zd = toward(zd, air.windZ() * 0.7, 0.25);
            }
            // Blown under a roof: gone within a few ticks.
            if (!seesSky() && random.nextFloat() < 0.125f) {
                remove();
                return;
            }
            yd -= 0.02;
        }
    }

    /** Flies with the wind well above the ground. A wall stops it; it then slides down and fades. */
    static class InStorm extends Grain {
        static final Optional<ParticleLimit> LIMIT = Optional.of(new ParticleLimit(1680));
        /** Ticks to fly; once a wall has stopped the grain, minus the age at which that happened, minus 1. */
        private float flight;

        InStorm(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
                TextureAtlasSprite sprite, float red, float green, float blue, int light, float flight) {
            super(level, x, y, z, xd, yd, zd, sprite, light, LIMIT, 4);
            this.flight = flight;
            lifetime = 300;
            friction = 1f;
            setSize(0.06f, 0.06f);
            setColor(red, green, blue);
        }

        @Override
        protected void steer(Air air) {
            if (blocked()) {
                boolean sliding = flight < 0;
                int since = sliding ? age + (int) flight + 1 : 0;
                if (sliding) {
                    alpha *= Math.clamp((24 - since) / 8f, 0f, 1f);
                    if (alpha <= 0f || since >= 24) {
                        remove();
                        return;
                    }
                } else {
                    flight = -age - 1;
                }
                xd = Math.abs(xd) < 0.002 ? 0 : xd * 0.41;
                zd = Math.abs(zd) < 0.002 ? 0 : zd * 0.41;
                yd = -Math.min(0.3, 0.01 * since + 0.03);
                return;
            }
            float end = Math.max(flight, 55f);
            if (age > 1 && (age > end || xd * xd + zd * zd < 0.0001)) {
                remove();
                return;
            }
            alpha = Math.clamp(age / 8f, 0f, 1f) * Math.clamp((end - age) / 15f, 0f, 1f) * 0.9f;
            double swirl = air.swirl(x, z), cos = Math.cos(swirl), sin = Math.sin(swirl);
            xd = toward(xd, (air.windX() * cos - air.windZ() * sin) * 0.85, 0.76);
            zd = toward(zd, (air.windX() * sin + air.windZ() * cos) * 0.85, 0.76);
            yd = yd * 0.656 + Mth.lerp(random.nextDouble(), -0.0069, 0.0052);
        }
    }

    /** Moves a speed part of the way to a target. Never returns exactly 0, which would read as "blocked". */
    private static double toward(double speed, double target, double share) {
        double result = speed + (target - speed) * share;
        return result == 0 ? 0.000001 : result;
    }
}
