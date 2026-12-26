package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Checks of the sandstorm's work in a piece of real desert ({@link TestWorld}), without a running game. */
public final class TestStorm {
    private static TestWorld.Level world;

    public static void main(String[] args) throws Exception {
        world = TestWorld.create(Biomes.DESERT, TestWorld::desert);
        heights();
        collisions();
        flight();
        starts();
        water();
        air();
        store();
        sending();
        background();
        mainStage();
        System.out.println("Storm checks passed");
    }

    static final SpawnWork.HazeKinds NO_HAZE = new SpawnWork.HazeKinds(false, false, false);

    static SpawnWork.Look look(TestWorld.Level level, Air air, long tick, Vec3 at, Vec3 motion, boolean dust, boolean rings) {
        return look(level, air, tick, at, motion, dust, NO_HAZE, rings, ParticleStatus.ALL);
    }

    static SpawnWork.Look look(TestWorld.Level level, Air air, long tick, Vec3 at, Vec3 motion, boolean dust, SpawnWork.HazeKinds haze,
                               boolean rings, ParticleStatus amount) {
        return new SpawnWork.Look(level, air, tick, dust, haze, rings, 1, 1, 1, at, (int) Math.floor(at.x), (int) Math.floor(at.y),
            (int) Math.floor(at.z), motion, true, at.add(0, 1.6, 0), 0, 64, 0, amount, true, true);
    }

    /** The shared height map against the game's, standing still, walking, after a block was placed, and beyond its edge. */
    private static void heights() {
        Heights heights = new Heights();
        int cx = -37, cz = 21;
        for (int step = 0; step < 40; step++, cx += 3, cz -= 2) {
            heights.update(world, cx, 70, cz, step);
            byte[] bytes = bytes(heights);
            for (int dz = -56; dz <= 56; dz += 7) {
                for (int dx = -56; dx <= 56; dx++) {
                    int x = cx + dx, z = cz + dz, top = world.top(x, z);
                    if (top == -1000) continue;
                    assert heights.top(x, z) == top : x + " " + z;
                    assert (bytes[Heights.slot(x, z)] & 255) + heights.base() == top : "packed " + x + " " + z;
                }
            }
        }
        assert heights.base() == -32 && heights.takeChanged() != 0 && heights.takeChanged() == 0;
        // Nothing is read again while nothing changes; a block that is placed is found within eight ticks.
        for (long tick = 100; tick < 108; tick++) heights.update(world, cx, 70, cz, tick);
        assert heights.takeChanged() == 0;
        world.set(cx + 5, 90, cz + 5, Blocks.STONE.defaultBlockState());
        int ticks = 0;
        while (heights.top(cx + 5, cz + 5) != 91) {
            assert ticks < 8;
            heights.update(world, cx, 70, cz, 200 + ticks++);
        }
        assert Integer.bitCount(heights.takeChanged()) == 1 : "one row of chunks is sent again";
        world.set(cx + 5, 90, cz + 5, Blocks.AIR.defaultBlockState());
        assert heights.top(cx + 200, cz) == Heights.UNKNOWN;
        assert cx - heights.minX() >= 56 && heights.minX() + 128 - cx > 56 && (heights.minX() & 15) == 0;
        assert cz - heights.minZ() >= 56 && heights.minZ() + 128 - cz > 56 && (heights.minZ() & 15) == 0;

        Heights.share(null);
        assert !Heights.clear(0, 0, 0, 0, 200, 1.5) : "no map, no answer";
        heights.update(world, 0, 70, 0, 300);
        for (long tick = 301; tick < 309; tick++) heights.update(world, 0, 70, 0, tick);
        Heights.share(heights);
        int top = world.top(3, 3);
        assert Heights.clear(3, 3, 3, 3, top + 1.5, 1.5) && !Heights.clear(3, 3, 3, 3, top + 1.49, 1.5);
        assert !Heights.clear(500, 500, 3, 3, 300, 1.5) : "outside the map";
        // Places 128 blocks apart share a slot, but never an answer.
        assert !Heights.clear(3 + 128, 3 + 128, 3, 3, 300, 1.5);
        System.out.println("Heights: as the game's; a change is found within 8 ticks");
    }

    private static byte[] bytes(Heights heights) {
        byte[] bytes = new byte[Heights.COLUMNS];
        for (int slot = 0; slot < bytes.length; slot++) bytes[slot] = (byte) (heights.packed()[slot >> 2] >> (slot & 3) * 8);
        return bytes;
    }

    /** A grain whose place and size can be set. */
    private static final class Probe extends Grain {
        Probe(float size) {
            super(world, 0, 0, 0, 1, 1, 1, null, 0, OnGround.LIMIT, 2);
            setSize(size, size);
        }

        void put(double x, double bottom, double z) {
            this.x = x;
            y = bottom + 0.035f;
            this.z = z;
        }

        @Override protected void steer(Air air) {}
    }

    /** A grain's own collisions give what the game's give: near the ground, at walls, corners, slabs, fences, cactus. */
    private static void collisions() {
        // The height map of the place, as the search shares it: high above the ground it spares looks for fences.
        Heights heights = new Heights();
        heights.update(world, 0, 70, 0, 0);
        Heights.share(heights);
        Random random = new Random(7);
        int hits = 0, free = 0, inside = 0, cases = 400_000;
        for (int i = 0; i < cases; i++) {
            Probe grain = new Probe(random.nextBoolean() ? 0.2f : 0.06f);
            double x = random.nextDouble() * 120 - 60, z = random.nextDouble() * 120 - 60;
            int ground = TestWorld.ground((int) Math.floor(x), (int) Math.floor(z)) + 1;
            double bottom = switch (random.nextInt(4)) {
                case 0 -> ground;   // lying on the ground
                case 1 -> ground + random.nextDouble() * 0.3;
                case 2 -> ground + random.nextDouble() * 4;
                default -> ground + random.nextDouble() * 14;
            };
            grain.put(x, bottom, z);
            double speed = random.nextInt(3) == 0 ? 0.9 : 0.3;
            double xa = (random.nextDouble() * 2 - 1) * speed, ya = -random.nextDouble() * 0.35 + 0.1, za = (random.nextDouble() * 2 - 1) * speed;
            AABB box = grain.getBoundingBox();
            // Some start partly inside a block, as a grain can that starts close to a wall.
            if (inside(box)) inside++;
            Vec3 game = Entity.collideBoundingBox(CollisionContext.positionContext(bottom + 0.035f), new Vec3(xa, ya, za), box, world, List.of());
            Vec3 own = grain.collide(xa, ya, za);
            if (own == null) own = new Vec3(xa, ya, za);
            assert own.distanceTo(game) < 1.1e-7 : "case " + i + " at " + box + " by " + xa + " " + ya + " " + za + ": " + own + ", the game " + game;
            // Which axes were stopped decides what the grain does next.
            assert (own.x != xa) == (game.x != xa) || Math.abs(game.x - xa) < 1e-7 : i;
            assert (own.z != za) == (game.z != za) || Math.abs(game.z - za) < 1e-7 : i;
            if (game.x != xa || game.y != ya || game.z != za) hits++; else free++;
        }
        assert hits > 50_000 && free > 50_000 && inside > 5_000 : hits + " " + free + " " + inside;
        Heights.share(null);
        System.out.println("Collisions: " + hits + " hits and " + free + " free ways equal the game's, " + inside + " of them from inside a block");
    }

    private static boolean inside(AABB box) {
        return world.getBlockCollisionsFromContext(CollisionContext.empty(), box.deflate(1e-6)).iterator().hasNext();
    }

    /** Whole flights in a storm: grains end on the ground or at walls, never inside a block, and all of them end. */
    private static void flight() throws Exception {
        Field removed = Particle.class.getDeclaredField("removed");
        removed.setAccessible(true);
        Random random = new Random(3);
        int landed = 0;
        for (int i = 0; i < 3000; i++) {
            double x = random.nextDouble() * 80 - 40, z = random.nextDouble() * 80 - 40;
            double y = world.top((int) Math.floor(x), (int) Math.floor(z)) + 0.1 + random.nextDouble() * 6;
            Grain grain = i % 2 == 0
                ? new Grain.OnGround(world, x, y, z, -0.3, 0.15, 0.02, null, 1, 1, 1, 15 << 20)
                : new Grain.InStorm(world, x, y, z, -0.5, 0, 0.05, null, 1, 1, 1, 15 << 20, 80);
            if (inside(grain.getBoundingBox())) continue;
            int ticks = 0;
            while (!removed.getBoolean(grain)) {
                grain.tick();
                assert ++ticks <= 302;
                assert !inside(grain.getBoundingBox()) : "inside a block at " + grain.getBoundingBox();
            }
            if (ticks > 20) landed++;
        }
        assert landed > 2000 : landed;
        System.out.println("3000 flights: none enters a block, all end");
    }

    /**
     * How often grains start, against the resource pack's rule worked out block by block for all blocks a look can
     * reach: the chance that one of the 667 looks within 16 and 667 within 32 blocks falls on the block, times the
     * chances of the block. Found: 40,000 ticks of the search.
     */
    private static void starts() {
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        double[] expected = new double[4], found = new double[4];
        double expectedStorm = 0, speed = air.speed() + 0.0001;
        int covered = 0;
        for (int dz = -31; dz <= 31; dz++) {
            for (int dx = -31; dx <= 31; dx++) {
                for (int dy = -31; dy <= 31; dy++) {
                    int x = 3 + dx, y = 69 + dy, z = -8 + dz;
                    BlockPos pos = new BlockPos(x, y, z);
                    Dust.Source source = Dust.source(world.getBlockState(pos).getBlock());
                    if (source == null || !free(pos, 3, 8)) continue;
                    if (y < world.top(x, z) - 1) covered++;
                    double hits = 667 * share(dx, 16) * share(dy, 16) * share(dz, 16) + 667 * share(dx, 32) * share(dy, 32) * share(dz, 32);
                    double downwind = ((x + 0.5 - at.x) * air.windX() + (z + 0.5 - at.z) * air.windZ()) / speed;
                    double ground = hits * Math.min(1, source.ground() * weight(downwind, 30 * speed)) * 2.5;
                    // The game makes no particle more than 32 blocks from the camera.
                    if (at.add(0, 1.6, 0).distanceToSqr(x + 0.5, y + 1.06, z + 0.5) <= 1024) expected[quarter(x + 0.5, z + 0.5, at)] += ground;
                    expectedStorm += hits * Math.min(1, source.storm() * 0.98 * weight(downwind, 60 * speed));
                }
            }
        }
        assert covered > 0 : "sand under a fence or glass counts too";
        GroundEmitter emitter = new GroundEmitter();
        int ticks = 40_000, sounds = 0, bushes = 0;
        double storm = 0;
        for (int tick = 0; tick < ticks; tick++) {
            SpawnWork.Result result = new SpawnWork.Result();
            SpawnWork.Look look = look(world, air, tick, at, Vec3.ZERO, true, false);
            result.near = emitter.dustNear(look);
            assert result.near;
            emitter.tick(look, result);
            for (SpawnWork.Start start : result.starts) {
                assert LightCoordsUtil.sky(start.light()) == 15 || start.kind() == SpawnWork.Kind.TUMBLEWEED;
                switch (start.kind()) {
                    case GROUND -> found[quarter(Math.floor(start.x()) + 0.5, Math.floor(start.z()) + 0.5, at)]++;
                    case STORM -> storm++;
                    case TUMBLEWEED -> bushes++;
                }
            }
            sounds += result.sounds.size();
        }
        double all = 0;
        for (int i = 0; i < 4; i++) {
            found[i] /= ticks;
            all += found[i];
            assert Math.abs(found[i] / expected[i] - 1) < 0.03 : "quarter " + i + ": " + found[i] + " a tick, " + expected[i] + " expected";
        }
        storm /= ticks;
        // A storm grain starts up to 13 blocks higher and half a block aside: a few land beyond 32 blocks or under a roof.
        assert storm / expectedStorm > 0.9 && storm / expectedStorm < 1.01 : storm + " " + expectedStorm;
        assert sounds > 0 && bushes > 0;
        System.out.printf("Starts a tick in thunder: %.1f ground grains (%.1f by the pack's rule), %.1f storm grains (%.1f)%n",
            all, Arrays.stream(expected).sum(), storm, expectedStorm);
    }

    /** The chance that nextInt(reach) - nextInt(reach) is d. */
    private static double share(int d, int reach) {
        return Math.max(0, reach - Math.abs(d)) / (double) (reach * reach);
    }

    private static double weight(double downwind, double drift) {
        return Math.clamp((30 - drift - downwind) / 8, 0, 1) * (1 + drift / 40);
    }

    private static int quarter(double x, double z, Vec3 at) {
        return (x < at.x ? 0 : 1) + (z < at.z ? 0 : 2);
    }

    /** What the old search asked of a block: open sky above it and free air in the blocks from..to above. */
    private static boolean free(BlockPos pos, int from, int to) {
        if (!world.canSeeSky(pos.above())) return false;
        for (int up = from; up <= to; up++) if (!world.isEmptyBlock(pos.above(up))) return false;
        return true;
    }

    /** Rain on a sea: rings, as many as by the old rule, all just above the water. No dust. */
    private static void water() throws Exception {
        TestWorld.Level sea = TestWorld.create(Biomes.OCEAN, (x, y, z) -> y < 63 ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState());
        GroundEmitter emitter = new GroundEmitter();
        Air rain = Air.at(5000, 1, 0);
        Vec3 at = new Vec3(0.5, 64, 0.5);
        double expected = 2 * 667 * (share(62 - 64, 16) + share(62 - 64, 32));
        int rings = 0, ticks = 4000;
        for (int tick = 0; tick < ticks; tick++) {
            SpawnWork.Result result = new SpawnWork.Result();
            SpawnWork.Look look = look(sea, rain, tick, at, Vec3.ZERO, true, true);
            result.near = emitter.dustNear(look);
            assert !result.near;
            emitter.tick(look, result);
            assert result.starts.isEmpty() : "rings are no particles of the game";
            rings += result.rings.count;
            for (int i = 0; i < result.rings.count; i++) {
                float[] r = result.rings.data;
                int o = i * SpawnStore.RECORD;
                assert 64 + r[o + 1] == 62.905f && r[o + 4] == 0 && r[o + 5] == 0 && r[o + 6] == 0;
                assert r[o + 7] >= 9 && r[o + 7] <= 14 && r[o + 8] == 0.692f && r[o + 9] == 0.713f && r[o + 10] == 0.8f;
                assert Math.hypot(r[o], r[o + 2]) <= 33;
            }
        }
        // Rings beyond 32 blocks are left out; that is a small part.
        double part = rings / (double) ticks / expected;
        assert part > 0.8 && part <= 1.01 : part;
        System.out.printf("Rain rings a tick on a sea: %.1f of %.1f within 32 blocks%n", rings / (double) ticks, expected);
    }

    /** The dust in the air: as many spawns as the numbers say, all above the ground, sheltered ones only near cover. */
    private static void air() {
        AirDust dust = new AirDust();
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        int open = 0, sheltered = 0, ticks = 3000;
        for (int tick = 0; tick < ticks; tick++) {
            SpawnWork.Result result = new SpawnWork.Result();
            dust.tick(look(world, air, tick, at, Vec3.ZERO, true, false), result);
            open += result.open.count;
            sheltered += result.sheltered.count;
            for (int i = 0; i < result.open.count; i++) {
                float[] r = result.open.data;
                int o = i * SpawnStore.RECORD, x = (int) Math.floor(r[o]), z = (int) Math.floor(r[o + 2]);
                assert world.canSeeSky(new BlockPos(x, 64 + (int) Math.floor(r[o + 1]), z)) : "an open grain starts under open sky, a glass roof included";
                assert r[o + 7] >= 50 && r[o + 7] <= 110 && r[o + 13] == 240;
            }
            for (int i = 0; i < result.sheltered.count; i++) {
                float[] r = result.sheltered.data;
                int o = i * SpawnStore.RECORD;
                // Somewhere within eight blocks of its way there is no open sky.
                boolean cover = false;
                double pace = Math.hypot(r[o + 4], r[o + 6]);
                int bx = (int) Math.floor(r[o]), bz = (int) Math.floor(r[o + 2]), by = 64 + (int) Math.floor(r[o + 1]);
                for (double t = 0; t <= 8.1 / pace; t += 0.05 / pace) {
                    cover |= by - 1 < world.top(bx + (int) Math.floor(r[o + 4] * t + 0.5), bz + (int) Math.floor(r[o + 6] * t + 0.5));
                }
                assert cover;
            }
        }
        // (2 + 45 + 35) x 0.75 tries a tick, of which those above the ground become spawns.
        assert open / (double) ticks > 20 && open / (double) ticks < 61.5 : open / (double) ticks;
        assert sheltered > 0;
        System.out.printf("Dust in the air a tick: %.1f open spawns, %.2f sheltered%n", open / (double) ticks, sheltered / (double) ticks);
    }

    /** The store: numbering, the oldest giving way, spawns that are over, the reference block, and the runs to send. */
    private static void store() {
        SpawnStore store = new SpawnStore();
        store.follow(1000, 64, -2001, 10);
        assert store.x == 1000 && store.version == 1 && store.time(10) == 0;
        store.open.add(one(0.5f, 20), store.time(10));
        assert store.packet(29).open().count() == 1 && store.packet(30).open().count() == 0 : "gone when its life is over";
        // A long life behind a short one keeps its number; the short one in between is left to the shader.
        store.open.add(one(0.5f, 100), store.time(30));
        store.open.add(one(0.5f, 5), store.time(30));
        assert store.packet(60).open().count() == 2 && store.packet(60).open().first() == 1;
        // Far away: places and times count from the new block and tick, and stay what they were.
        store.follow(1600, 70, -2001, 60);
        assert store.version == 2 && store.time(60) == 0;
        assert store.open.data[SpawnStore.RECORD] == 0.5f - 600 && store.open.data[SpawnStore.RECORD + 1] == -6;
        assert store.open.data[SpawnStore.RECORD + SpawnStore.BORN] == -30 : "30 ticks old";
        // The world held by /tick freeze: the count of ticks stands, so every tick draws the same.
        SpawnStore.Packet held = store.packet(80);
        for (int i = 0; i < 1000; i++) assert store.packet(80).equals(held) && held.open().count() == 2 : "held";
        assert store.packet(81).now() == held.now() + 1 && store.packet(81).open().count() == 2 : "goes on where it stood";
        assert store.packet(129).open().count() == 2 && store.packet(130).open().count() == 0;
        // The test of frame times waits too: 7 and 9 ms count, the 50 seconds in between do not.
        Benchmark waits = new Benchmark();
        for (int i = 0; i < Benchmark.WARM; i++) assert waits.record(1, 1, 0) == null;
        Benchmark.Sample sample = waits.record(1, 1, 0);
        sample.frame(1_000_000L);
        sample.frame(8_000_000L);
        waits.hold();
        sample.frame(50_000_000_000L);
        sample.frame(50_009_000_000L);
        assert waits.record(1, 1, 0) == sample && waits.results()[0].contains("7.00/9.00/9.00 ms") && waits.results()[0].endsWith("| 2 frames") : waits.results()[0];
        store.follow(1600 + SpawnStore.REACH, 70, -2001, 200);
        assert store.version == 2 : "near enough";
        // A puff's lifetime is the last number of its record. A kind that is switched off is gone at once.
        SpawnStore.Batch puff = new SpawnStore.Batch();
        puff.data[puff.next() + 15] = 120;
        store.deep.add(puff, store.time(200));
        assert store.packet(319).deep().count() == 1 && store.packet(319).hasHaze() && !store.packet(319).hasDust() && store.packet(320).isEmpty();
        store.deep.add(puff, store.time(320));
        store.deep.clear();
        assert store.packet(321).isEmpty() && store.deep.next == 2;

        SpawnStore.Ring ring = new SpawnStore.Ring(10, 7);
        SpawnStore.Batch many = new SpawnStore.Batch();
        for (int i = 0; i < 7; i++) many.data[many.next() + 7] = 1000;
        ring.add(many, 0);
        assert Arrays.equals(SpawnBuffer.runs(ring, 0, ring.next), new SpawnBuffer.Run[]{new SpawnBuffer.Run(0, 7)});
        ring.add(many, 1);
        assert ring.first == 4 && ring.count() == 10 : "the oldest give way";
        assert Arrays.equals(SpawnBuffer.runs(ring, 7, 14), new SpawnBuffer.Run[]{new SpawnBuffer.Run(7, 3), new SpawnBuffer.Run(0, 4)});
        assert SpawnBuffer.runs(ring, 14, 14).length == 0;

        int[] packed = new int[Heights.COLUMNS / 4];
        Arrays.fill(packed, 7);
        store.heights(packed, 1 << 2 | 1 << 7, -32, -48, 80);
        for (int i = 0; i < packed.length; i++) assert store.heights[i] == (i / Heights.BAND == 2 || i / Heights.BAND == 7 ? 7 : 0) : i;
        assert store.newBands == (1 << 2 | 1 << 7) && store.heightBase == -32 && store.heightX == -48 && store.heightZ == 80;
        // A batch grows as needed.
        SpawnStore.Batch large = new SpawnStore.Batch();
        for (int i = 0; i < 200; i++) {
            int at = large.next();
            large.data[at] = i;
        }
        for (int i = 0; i < 200; i++) assert large.data[i * SpawnStore.RECORD] == i;
    }

    private static SpawnStore.Batch one(float x, float life) {
        SpawnStore.Batch batch = new SpawnStore.Batch();
        int at = batch.next();
        batch.data[at] = x;
        batch.data[at + 7] = life;
        return batch;
    }

    /** A buffer that only remembers what was sent to it. */
    private static final class Card implements com.mojang.renderpearl.api.buffers.GpuBuffer {
        final java.nio.ByteBuffer bytes;
        final int usage;
        boolean closed;

        Card(int usage, long size) {
            this.usage = usage;
            bytes = java.nio.ByteBuffer.allocate((int) size).order(java.nio.ByteOrder.nativeOrder());
        }

        @Override public long size() { return bytes.capacity(); }
        @Override public int usage() { return usage; }
        @Override public boolean isClosed() { return closed; }
        @Override public void close() { closed = true; }
        @Override public com.mojang.renderpearl.api.buffers.GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * What goes to the graphics card: after every drawing the buffer holds what the store holds, over 400 ticks of a
     * storm with walking, a flight that changes the reference block, and pictures left out; and how much is sent.
     */
    private static void sending() throws Exception {
        List<Card> cards = new ArrayList<>();
        long[] sent = {0, 0};
        var device = (com.mojang.renderpearl.api.device.GpuDevice) java.lang.reflect.Proxy.newProxyInstance(TestStorm.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.device.GpuDevice.class}, (proxy, method, a) -> {
                if (!method.getName().equals("createBuffer")) throw new UnsupportedOperationException(method.getName());
                cards.add(new Card((int) a[1], (long) a[2]));
                return cards.getLast();
            });
        var encoder = (com.mojang.renderpearl.api.commands.CommandEncoder) java.lang.reflect.Proxy.newProxyInstance(TestStorm.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.commands.CommandEncoder.class}, (proxy, method, a) -> {
                if (!method.getName().equals("writeToBuffer")) throw new UnsupportedOperationException(method.getName());
                var slice = (com.mojang.renderpearl.api.buffers.GpuBufferSlice) a[0];
                var data = (java.nio.ByteBuffer) a[1];
                Card card = (Card) slice.buffer();
                assert data.isDirect() && data.remaining() == slice.length() && slice.offset() % 16 == 0;
                assert (card.usage & com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST) != 0;
                sent[0] += data.remaining();
                sent[1]++;
                card.bytes.put((int) slice.offset(), data, data.position(), data.remaining());
                return null;
            });
        Field field = com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE");
        field.setAccessible(true);
        Object before = field.get(null);
        field.set(null, device);
        try {
            SpawnStore store = new SpawnStore();
            SpawnWork work = new SpawnWork(Runnable::run);
            Air air = Air.at(5000, 1, 1);
            long steady = 0, writes = 0;
            for (int tick = 0; tick < 400; tick++) {
                double x = tick < 300 ? 3.5 - tick * 0.1 : -26.5 - (tick - 300) * 8;   // walking, then very fast
                Vec3 at = new Vec3(x, 69, -7.5);
                SpawnWork.Result result = work.take();
                if (result != null) {
                    assert result.tick == tick - 1;
                    float born = store.time(result.tick);
                    store.open.add(result.open, born);
                    store.sheltered.add(result.sheltered, born);
                    store.heights(result.heights, result.bands, result.heightBase, result.heightX, result.heightZ);
                }
                // Puffs and rings, as many as fill their rings within the test.
                for (SpawnStore.Ring ring : new SpawnStore.Ring[]{store.deep, store.haze, store.mist, store.rings}) {
                    SpawnStore.Batch batch = new SpawnStore.Batch();
                    for (int i = 0; i < 40; i++) {
                        int o = batch.next();
                        for (int k = 0; k < SpawnStore.RECORD; k++) batch.data[o + k] = tick * 40 + i + k / 16f;
                        batch.data[o + ring.life] = 120;
                    }
                    ring.add(batch, store.time(tick));
                }
                store.follow((int) Math.floor(at.x), 70, -8, tick);
                work.start(new SpawnWork.Look(world, air, tick, true, NO_HAZE, false, 1, 1, 1, at, (int) Math.floor(at.x), 69, -8,
                    Vec3.ZERO, true, at.add(0, 1.6, 0), store.x, store.y, store.z, ParticleStatus.ALL, true, true));
                if (tick % 7 == 3) continue;   // a tick without a picture
                sent[0] = sent[1] = 0;
                DustRenderer.send(encoder, store);
                if (tick > 150 && tick < 300) {
                    steady += sent[0];
                    writes += sent[1];
                }
                HazeRenderer.DRAW.buffer.send(encoder, store, store.deep, store.haze, store.mist);
                RainRingRenderer.DRAW.buffer.send(encoder, store, store.rings);
                same(DustRenderer.BUFFER, 0, store.open);
                same(DustRenderer.BUFFER, 1, store.sheltered);
                same(HazeRenderer.DRAW.buffer, 0, store.deep);
                same(HazeRenderer.DRAW.buffer, 1, store.haze);
                same(HazeRenderer.DRAW.buffer, 2, store.mist);
                same(RainRingRenderer.DRAW.buffer, 0, store.rings);
                for (int i = 0; i < store.heights.length; i++) {
                    assert ((Card) DustRenderer.BUFFER.data()).bytes.getInt(DustRenderer.HEIGHTS_BASE * 16 + i * 4) == store.heights[i] : tick + ": height " + i;
                }
                long again = sent[0];
                DustRenderer.send(encoder, store);
                HazeRenderer.DRAW.buffer.send(encoder, store, store.deep, store.haze, store.mist);
                RainRingRenderer.DRAW.buffer.send(encoder, store, store.rings);
                assert sent[0] == again : "a second picture of the same tick sends nothing";
            }
            assert store.version > 0 : "the flight changed the reference block";
            assert cards.size() == 3 && DustRenderer.BUFFER.data().size() == DustRenderer.BUFFER.texels * 16L;
            System.out.printf("Sent to the graphics card a tick: %.1f KB in %.1f pieces (everything: %.0f KB)%n",
                steady / 149.0 / 1024, writes / 149.0, DustRenderer.BUFFER.data().size() / 1024.0);
            DustRenderer.BUFFER.close();
            HazeRenderer.DRAW.buffer.close();
            RainRingRenderer.DRAW.buffer.close();
            for (Card card : cards) assert card.closed;
        } finally {
            field.set(null, before);
        }
    }

    private static void same(SpawnBuffer buffer, int kind, SpawnStore.Ring ring) {
        Card card = (Card) buffer.data();
        int base = buffer.base(kind);
        for (long i = ring.first; i < ring.next; i++) {
            int at = (int) (i % ring.limit) * SpawnStore.RECORD;
            for (int k = 0; k < SpawnStore.RECORD; k++) {
                assert card.bytes.getInt(base * 16 + (at + k) * 4) == Float.floatToRawIntBits(ring.data[at + k]) : i + " " + k;
            }
        }
    }

    /** The search beside the client thread: one at a time, results once, rests, failures, another world. */
    private static void background() {
        ArrayDeque<Runnable> waiting = new ArrayDeque<>();
        SpawnWork work = new SpawnWork(waiting::add);
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        assert work.take() == null && work.free(0, false);
        work.start(look(world, air, 0, at, Vec3.ZERO, true, false));
        assert !work.free(1, true) && work.take() == null : "still running";
        waiting.remove().run();
        SpawnWork.Result result = work.take();
        assert result != null && result.near && result.open.count > 0 && !result.starts.isEmpty() && result.bands == 255 && result.nanos > 0;
        assert work.take() == null && work.free(1, false);
        // The next tick has nothing new in the height map to send.
        work.start(look(world, air, 1, at, Vec3.ZERO, true, false));
        waiting.remove().run();
        result = work.take();
        assert result.bands == 0 && result.heights == null && result.open.count > 0;
        // Another world while a search runs: its result never arrives.
        work.start(look(world, air, 2, at, Vec3.ZERO, true, false));
        work.reset();
        waiting.remove().run();
        assert work.take() == null && work.free(3, false);
        // A world that fails: the search goes on, and moves to the client thread after 40 in a row. There a failure
        // is caught as well.
        for (int i = 0; i < 40; i++) {
            work.start(look(null, air, i, at, Vec3.ZERO, true, false));
            waiting.remove().run();
            assert work.take() == null;
        }
        work.start(look(world, air, 50, at, Vec3.ZERO, true, false));
        assert waiting.isEmpty() && work.take() != null;
        work.reset();
        work.start(look(null, air, 51, at, Vec3.ZERO, true, false));
        assert waiting.isEmpty() && work.take() == null;
        work.reset();

        // Far from any desert the search rests for a second, unless rain falls on water.
        try {
            TestWorld.Level plains = TestWorld.create(Biomes.PLAINS, TestWorld::desert);
            work = new SpawnWork(Runnable::run);
            work.start(look(plains, air, 100, at, Vec3.ZERO, true, false));
            result = work.take();
            assert !result.near && result.starts.isEmpty() && result.open.count == 0 && result.bands == 0;
            assert !work.free(101, false) && !work.free(119, false) && work.free(120, false) && work.free(101, true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        System.out.println("The background search: one at a time, results once, rests away from deserts, survives failures");
    }

    /**
     * Where the mod draws: the end of the method the mixin names, which the game leaves in one place only, after both
     * ways of drawing what is see-through.
     */
    private static void mainStage() throws Exception {
        var node = new org.objectweb.asm.tree.ClassNode();
        try (var in = net.minecraft.client.renderer.LevelRenderer.class.getResourceAsStream("LevelRenderer.class")) {
            new org.objectweb.asm.ClassReader(in).accept(node, 0);
        }
        var methods = node.methods.stream().filter(m -> m.name.equals("lambda$addMainPass$0")).toList();
        assert methods.size() == 1 && (methods.getFirst().access & org.objectweb.asm.Opcodes.ACC_STATIC) == 0;
        int returns = 0, classic = -1, improved = -1, end = -1, at = 0;
        for (var insn : methods.getFirst().instructions) {
            at++;
            if (insn.getOpcode() == org.objectweb.asm.Opcodes.RETURN) {
                returns++;
                end = at;
            }
            if (insn instanceof org.objectweb.asm.tree.MethodInsnNode call) {
                if (call.name.equals("executeClassicTransparency")) classic = at;
                if (call.name.equals("executeOit")) improved = at;
            }
        }
        assert returns == 1 && classic > 0 && improved > classic && end > improved;
    }
}
