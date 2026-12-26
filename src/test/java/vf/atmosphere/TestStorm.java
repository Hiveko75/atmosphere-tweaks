package vf.atmosphere;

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
        System.out.println("Storm checks passed");
    }

    static StormWork.Look look(TestWorld.Level level, Air air, long tick, Vec3 at, Vec3 motion, boolean dust, boolean rings) {
        return new StormWork.Look(level, air, tick, dust, rings, 1, 1, 1, at, (int) Math.floor(at.x), (int) Math.floor(at.y),
            (int) Math.floor(at.z), motion, true, at.add(0, 1.6, 0), 0, 64, 0, ParticleStatus.ALL, true, true);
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
                    assert heights.top(world, x, z) == top : x + " " + z;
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
        while (heights.top(world, cx + 5, cz + 5) != 91) {
            assert ticks < 8;
            heights.update(world, cx, 70, cz, 200 + ticks++);
        }
        assert Integer.bitCount(heights.takeChanged()) == 1 : "one row of chunks is sent again";
        world.set(cx + 5, 90, cz + 5, Blocks.AIR.defaultBlockState());
        assert heights.top(world, 16 * TestWorld.RADIUS + 200, 0) == Heights.MISSING;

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
     * The search picks columns where the old one looked at blocks: every top block has to be hit as often as before.
     * Expected: for each column the chance that one of the game's 667 looks within 16 and 667 within 32 blocks falls
     * on it, times the chances of the block; found: 60,000 ticks of the search.
     */
    private static void starts() {
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        double[] expected = new double[4], found = new double[4];
        double expectedStorm = 0;
        double speed = air.speed() + 0.0001;
        for (int dz = -31; dz <= 31; dz++) {
            for (int dx = -31; dx <= 31; dx++) {
                int x = 3 + dx, z = -8 + dz, y = world.top(x, z) - 1;
                BlockPos pos = new BlockPos(x, y, z);
                Dust.Source source = Dust.source(world.getBlockState(pos).getBlock());
                if (source == null || !free(pos, 3, 8)) continue;
                double hits = 667 * share(dx, 16) * share(y - 69, 16) * share(dz, 16) + 667 * share(dx, 32) * share(y - 69, 32) * share(dz, 32);
                double downwind = ((x + 0.5 - at.x) * air.windX() + (z + 0.5 - at.z) * air.windZ()) / speed;
                double ground = hits * Math.min(1, source.ground() * weight(downwind, 30 * speed)) * 2.5;
                // The game makes no particle more than 32 blocks from the camera.
                if (at.add(0, 1.6, 0).distanceToSqr(x + 0.5, y + 1.06, z + 0.5) <= 1024) expected[quarter(x + 0.5, z + 0.5, at)] += ground;
                expectedStorm += hits * Math.min(1, source.storm() * 0.98 * weight(downwind, 60 * speed));
            }
        }
        GroundEmitter emitter = new GroundEmitter(new Heights());
        int ticks = 60_000, sounds = 0, bushes = 0;
        double storm = 0;
        for (int tick = 0; tick < ticks; tick++) {
            StormWork.Result result = new StormWork.Result();
            StormWork.Look look = look(world, air, tick, at, Vec3.ZERO, true, false);
            result.near = emitter.dustNear(look);
            assert result.near;
            emitter.tick(look, result);
            for (StormWork.Start start : result.starts) {
                assert LightCoordsUtil.sky(start.light()) == 15 || start.kind() == StormWork.Kind.TUMBLEWEED;
                switch (start.kind()) {
                    case GROUND -> found[quarter(Math.floor(start.x()) + 0.5, Math.floor(start.z()) + 0.5, at)]++;
                    case STORM -> storm++;
                    case TUMBLEWEED -> bushes++;
                    default -> throw new AssertionError();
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
        System.out.printf("Starts a tick in thunder: %.1f ground grains (%.1f by the old rule), %.1f storm grains (%.1f)%n",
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
        GroundEmitter emitter = new GroundEmitter(new Heights());
        Air rain = Air.at(5000, 1, 0);
        Vec3 at = new Vec3(0.5, 64, 0.5);
        double expected = 2 * 667 * (share(62 - 64, 16) + share(62 - 64, 32));
        int rings = 0, ticks = 4000;
        for (int tick = 0; tick < ticks; tick++) {
            StormWork.Result result = new StormWork.Result();
            StormWork.Look look = look(sea, rain, tick, at, Vec3.ZERO, true, true);
            result.near = emitter.dustNear(look);
            assert !result.near;
            emitter.tick(look, result);
            for (StormWork.Start start : result.starts) {
                assert start.kind() == StormWork.Kind.RING && start.y() == 62.905;
                rings++;
            }
        }
        // Rings beyond 32 blocks are left out, as before; that is a small part.
        double part = rings / (double) ticks / expected;
        assert part > 0.8 && part <= 1.01 : part;
        System.out.printf("Rain rings a tick on a sea: %.1f of %.1f within 32 blocks%n", rings / (double) ticks, expected);
    }

    /** The dust in the air: as many spawns as the numbers say, all above the ground, sheltered ones only near cover. */
    private static void air() {
        Heights heights = new Heights();
        AirDust dust = new AirDust(heights);
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        heights.update(world, 3, 70, -8, 0);
        int open = 0, sheltered = 0, ticks = 3000;
        for (int tick = 0; tick < ticks; tick++) {
            StormWork.Result result = new StormWork.Result();
            dust.tick(look(world, air, tick, at, Vec3.ZERO, true, false), result);
            open += result.openCount;
            sheltered += result.shelteredCount;
            for (int i = 0; i < result.openCount; i++) {
                float[] r = result.open;
                int o = i * DustStore.RECORD, x = (int) Math.floor(r[o]), z = (int) Math.floor(r[o + 2]);
                assert 64 + Math.floor(r[o + 1]) >= world.top(x, z) : "an open grain starts above everything";
                assert r[o + DustStore.LIFE] >= 50 && r[o + DustStore.LIFE] <= 110 && r[o + 14] == 240;
            }
            for (int i = 0; i < result.shelteredCount; i++) {
                float[] r = result.sheltered;
                int o = i * DustStore.RECORD;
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
        DustStore store = new DustStore();
        store.follow(1000, 64, -2001, 10);
        assert store.x == 1000 && store.version == 1 && store.time(10) == 0;
        float[] one = new float[DustStore.RECORD];
        one[0] = 0.5f;
        one[DustStore.LIFE] = 20;
        store.open.add(one, 1, store.time(10));
        assert store.packet(29).openCount() == 1 && store.packet(30).openCount() == 0 : "gone when its life is over";
        // A long life behind a short one keeps its number; the short one in between is left to the shader.
        one[DustStore.LIFE] = 100;
        store.open.add(one, 1, store.time(30));
        one[DustStore.LIFE] = 5;
        store.open.add(one, 1, store.time(30));
        assert store.packet(60).openCount() == 2 && store.packet(60).open() == 1;
        // Far away: places and times count from the new block and tick, and stay what they were.
        store.follow(1600, 70, -2001, 60);
        assert store.version == 2 && store.time(60) == 0;
        assert store.open.data[DustStore.RECORD] == 0.5f - 600 && store.open.data[DustStore.RECORD + 1] == -6;
        assert store.open.data[DustStore.RECORD + DustStore.BORN] == -30 : "30 ticks old";
        assert store.packet(129).openCount() == 2 && store.packet(130).openCount() == 0;
        store.follow(1600 + DustStore.REACH, 70, -2001, 200);
        assert store.version == 2 : "near enough";

        DustStore.Ring ring = new DustStore.Ring(10);
        float[] many = new float[7 * DustStore.RECORD];
        for (int i = 0; i < 7; i++) many[i * DustStore.RECORD + DustStore.LIFE] = 1000;
        ring.add(many, 7, 0);
        assert Arrays.equals(DustRenderer.runs(ring, 0, ring.next), new DustRenderer.Run[]{new DustRenderer.Run(0, 7)});
        ring.add(many, 7, 1);
        assert ring.first == 4 && ring.count() == 10 : "the oldest give way";
        assert Arrays.equals(DustRenderer.runs(ring, 7, 14), new DustRenderer.Run[]{new DustRenderer.Run(7, 3), new DustRenderer.Run(0, 4)});
        assert DustRenderer.runs(ring, 14, 14).length == 0;

        int[] packed = new int[Heights.COLUMNS / 4];
        Arrays.fill(packed, 7);
        store.heights(packed, 1 << 2 | 1 << 7, -32);
        for (int i = 0; i < packed.length; i++) assert store.heights[i] == (i / Heights.BAND == 2 || i / Heights.BAND == 7 ? 7 : 0) : i;
        assert store.newBands == (1 << 2 | 1 << 7) && store.heightBase == -32;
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
        Card[] card = {null};
        long[] sent = {0, 0};
        var device = (com.mojang.renderpearl.api.device.GpuDevice) java.lang.reflect.Proxy.newProxyInstance(TestStorm.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.device.GpuDevice.class}, (proxy, method, a) -> {
                if (!method.getName().equals("createBuffer")) throw new UnsupportedOperationException(method.getName());
                return card[0] = new Card((int) a[1], (long) a[2]);
            });
        var encoder = (com.mojang.renderpearl.api.commands.CommandEncoder) java.lang.reflect.Proxy.newProxyInstance(TestStorm.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.commands.CommandEncoder.class}, (proxy, method, a) -> {
                if (!method.getName().equals("writeToBuffer")) throw new UnsupportedOperationException(method.getName());
                var slice = (com.mojang.renderpearl.api.buffers.GpuBufferSlice) a[0];
                var data = (java.nio.ByteBuffer) a[1];
                assert slice.buffer() == card[0] && data.isDirect() && data.remaining() == slice.length() && slice.offset() % 16 == 0;
                assert (card[0].usage & com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST) != 0;
                sent[0] += data.remaining();
                sent[1]++;
                card[0].bytes.put((int) slice.offset(), data, data.position(), data.remaining());
                return null;
            });
        Field field = com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE");
        field.setAccessible(true);
        Object before = field.get(null);
        field.set(null, device);
        try {
            DustStore store = new DustStore();
            StormWork work = new StormWork(Runnable::run);
            Air air = Air.at(5000, 1, 1);
            long steady = 0, writes = 0;
            for (int tick = 0; tick < 400; tick++) {
                double x = tick < 300 ? 3.5 - tick * 0.1 : -26.5 - (tick - 300) * 8;   // walking, then very fast
                Vec3 at = new Vec3(x, 69, -7.5);
                StormWork.Result result = work.take();
                if (result != null) {
                    store.open.add(result.open, result.openCount, store.time(tick));
                    store.sheltered.add(result.sheltered, result.shelteredCount, store.time(tick));
                    if (result.bands != 0) store.heights(result.heights, result.bands, result.heightBase);
                }
                store.follow((int) Math.floor(at.x), 70, -8, tick);
                work.start(new StormWork.Look(world, air, tick, true, false, 1, 1, 1, at, (int) Math.floor(at.x), 69, -8,
                    Vec3.ZERO, true, at.add(0, 1.6, 0), store.x, store.y, store.z, ParticleStatus.ALL, true, true));
                DustStore.Packet packet = store.packet(tick);
                if (tick % 7 == 3) continue;   // a tick without a picture
                sent[0] = sent[1] = 0;
                DustRenderer.send(encoder, packet);
                if (tick > 150 && tick < 300) {
                    steady += sent[0];
                    writes += sent[1];
                }
                same(card[0], DustRenderer.OPEN_BASE, store.open);
                same(card[0], DustRenderer.SHELTERED_BASE, store.sheltered);
                for (int i = 0; i < store.heights.length; i++) {
                    assert card[0].bytes.getInt(DustRenderer.HEIGHTS_BASE * 16 + i * 4) == store.heights[i] : tick + ": height " + i;
                }
                long again = sent[0];
                DustRenderer.send(encoder, packet);
                assert sent[0] == again : "a second picture of the same tick sends nothing";
            }
            assert store.version > 0 : "the flight changed the reference block";
            assert card[0].size() == DustRenderer.TEXELS * 16L;
            System.out.printf("Sent to the graphics card a tick: %.1f KB in %.1f pieces (everything: %.0f KB)%n",
                steady / 149.0 / 1024, writes / 149.0, card[0].size() / 1024.0);
            DustRenderer.close();
            assert card[0].closed;
        } finally {
            field.set(null, before);
        }
    }

    private static void same(Card card, int base, DustStore.Ring ring) {
        for (long i = ring.first; i < ring.next; i++) {
            int at = (int) (i % ring.limit) * DustStore.RECORD;
            for (int k = 0; k < DustStore.RECORD; k++) {
                assert card.bytes.getInt(base * 16 + (at + k) * 4) == Float.floatToRawIntBits(ring.data[at + k]) : i + " " + k;
            }
        }
    }

    /** The search beside the client thread: one at a time, results once, rests, failures, another world. */
    private static void background() {
        ArrayDeque<Runnable> waiting = new ArrayDeque<>();
        StormWork work = new StormWork(waiting::add);
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        assert work.take() == null && work.free(0, false);
        work.start(look(world, air, 0, at, Vec3.ZERO, true, false));
        assert !work.free(1, true) && work.take() == null : "still running";
        waiting.remove().run();
        StormWork.Result result = work.take();
        assert result != null && result.near && result.openCount > 0 && !result.starts.isEmpty() && result.bands == 255 && result.nanos > 0;
        assert work.take() == null && work.free(1, false);
        // The next tick has nothing new in the height map to send.
        work.start(look(world, air, 1, at, Vec3.ZERO, true, false));
        waiting.remove().run();
        result = work.take();
        assert result.bands == 0 && result.heights == null && result.openCount > 0;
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
            work = new StormWork(Runnable::run);
            work.start(look(plains, air, 100, at, Vec3.ZERO, true, false));
            result = work.take();
            assert !result.near && result.starts.isEmpty() && result.openCount == 0 && result.bands == 0;
            assert !work.free(101, false) && !work.free(119, false) && work.free(120, false) && work.free(101, true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        System.out.println("The background search: one at a time, results once, rests away from deserts, survives failures");
    }
}
