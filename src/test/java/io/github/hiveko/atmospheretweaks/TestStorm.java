package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.api.Parts;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Random;

/** Checks of the sandstorm's work in a piece of real desert ({@link TestWorld}), without a running game. */
public final class TestStorm {
    private static TestWorld.Level world;

    public static void main(String[] args) throws Exception {
        blankFixtures();
        world = TestWorld.create(Biomes.DESERT, TestWorld::desert);
        benchmark();
        worldChange();
        overlappingTints();
        weatherColours();
        BossColours.check();
        bossInterpolation();
        cameraVision();
        bushContacts();
        controls();
        callbacks();
        heights();
        sharedColumns();
        collisions();
        flight();
        starts();
        water();
        air();
        store();
        Sending.check(world);
        background();
        mainStage();
        disconnect();
        System.out.println("Storm checks passed");
    }

    private static final class Fixture {
        int value = 42;
    }

    private static void blankFixtures() {
        assert new Fixture().value == 42;
        var first = TestWorld.blank(Fixture.class);
        var second = TestWorld.blank(Fixture.class);
        assert first.value == 0 : "fixture ran its initializer";
        first.value = 7;
        assert first != second && second.value == 0 : "shared state between fixtures";
    }

    /** The particle reader must see writes after the map was shared, without another share call. */
    private static void sharedColumns() throws Exception {
        Heights map = new Heights();
        map.set(0, 0, 20);
        int[] upload = map.packedSnapshot();
        int old = upload[0];
        upload[0] ^= 255;
        assert map.packedSnapshot()[0] == old;
        Heights.share(map);
        try {
            assert Heights.clear(0, 0, 0, 0, 50, 0);
            var seen = new java.util.concurrent.atomic.AtomicInteger();
            long start = System.nanoTime();
            // The acknowledgement runs from reader to writer. Only the column carries the update back.
            var reader = java.util.concurrent.CompletableFuture.runAsync(() -> {
                for (int n = 1; n <= 1024; n++) {
                    boolean clear = (n & 1) == 0;
                    while (Heights.clear(0, 0, 0, 0, 50, 0) != clear) spin(start);
                    seen.set(n);
                }
            });
            for (int n = 1; n <= 1024; n++) {
                map.set(0, 0, (n & 1) == 0 ? 20 : 80);
                while (seen.get() < n) spin(start);
            }
            reader.get(10, java.util.concurrent.TimeUnit.SECONDS);
            map.set(Heights.SIZE, 0, 20);
            assert !Heights.clear(0, 0, 0, 0, 50, 0) : "reused slot must reject the old coordinate";
            assert Heights.clear(Heights.SIZE, Heights.SIZE, 0, 0, 50, 0);
        } finally {
            Heights.share(null);
        }
        assert !Heights.clear(Heights.SIZE, Heights.SIZE, 0, 0, 50, 0);
    }

    private static void spin(long start) {
        if (System.nanoTime() - start > 10_000_000_000L) throw new AssertionError("stale particle height");
        Thread.onSpinWait();
    }

    private static void benchmark() {
        Benchmark run = new Benchmark();
        long now = 1;
        for (int leg = 0; leg < 4; leg++) {
            for (int tick = 0; tick < 300; tick++) {
                assert !run.done() && run.leg() == leg;
                assert run.dust() == (leg == 1 || leg == 2);
                Benchmark.Sample sample = run.record(1000, 2000, 3);
                assert (sample == null) == (tick < 60);
                if (sample != null) {
                    if (tick == 150) {
                        run.hold();
                        now += 1_000_000_000;
                    }
                    sample.frame(now);
                    now += 10_000_000;
                }
            }
        }
        assert run.done();
        run.hold();
        for (String line : run.results()) {
            assert line.contains("10.00/10.00/10.00 ms") && line.contains("3 spawns in the air | 238 frames") : line;
        }
    }

    /** A disconnect is a real world transition, even with no player or particle atlas. */
    private static void disconnect() throws Exception {
        var client = TestWorld.blank(net.minecraft.client.Minecraft.class);
        var mod = new AtmosphereTweaks();
        Class<AtmosphereTweaks> type = AtmosphereTweaks.class;
        Field level = field(type, "world"), store = field(type, "store");
        Object previous = store.get(mod);
        level.set(mod, world);
        field(type, "benchmark").set(mod, new Benchmark());
        field(type, "packDraws").setBoolean(mod, true);
        field(type, "atmosphericsClouds").setBoolean(mod, true);
        var tick = type.getDeclaredMethod("tick", net.minecraft.client.Minecraft.class);
        tick.setAccessible(true);
        Settings settings = AtmosphereTweaks.settings();
        boolean sky = settings.skyAndFog;
        try {
            settings.skyAndFog = false;  // no OpenGL context
            tick.invoke(mod, client);
            assert level.get(mod) == null && field(type, "benchmark").get(mod) == null;
            assert !field(type, "packDraws").getBoolean(mod);
            assert !field(type, "atmosphericsClouds").getBoolean(mod);
            assert !field(type, "packsLoaded").getBoolean(null);
            Object cleared = store.get(mod);
            assert cleared != previous;
            tick.invoke(mod, client);
            assert store.get(mod) == cleared;
        } finally {
            settings.skyAndFog = sky;
        }
    }

    private static void cameraVision() throws ReflectiveOperationException {
        var camera = TestWorld.blank(Camera.class);
        assert CloudFog.nightVision(camera, 0) == 0;
        var player = TestWorld.blank(LocalPlayer.class);
        field(Camera.class, "entity").set(camera, player);
        var effects = new HashMap<Holder<MobEffect>, MobEffectInstance>();
        field(LivingEntity.class, "activeEffects").set(player, effects);
        assert CloudFog.nightVision(camera, 0) == 0;
        effects.put(MobEffects.NIGHT_VISION, new MobEffectInstance(MobEffects.NIGHT_VISION, 300));
        assert CloudFog.nightVision(camera, 0) == 1;
        effects.put(MobEffects.DARKNESS, new MobEffectInstance(MobEffects.DARKNESS, 100));
        assert CloudFog.nightVision(camera, 0) == 0;
    }

    /** The renderer interpolates between the previous and current tick, including after the boss leaves. */
    private static void bossInterpolation() throws ReflectiveOperationException {
        var renderer = TestWorld.blank(net.minecraft.client.renderer.GameRenderer.class);
        Class<?> type = net.minecraft.client.renderer.GameRenderer.class;
        Field current;
        try {
            current = field(type, "bossOverlayWorldDarkening");
        } catch (NoSuchFieldException older) {
            current = field(type, "darkenWorldAmount");
        }
        current.setFloat(renderer, 1);
        assert Compat.bossDarkening(renderer, 0) == 0;
        assert Compat.bossDarkening(renderer, 0.5f) == 0.5f;
        assert Compat.bossDarkening(renderer, 1) == 1;
        field(type, current.getName() + "O").setFloat(renderer, 1);
        current.setFloat(renderer, 0);
        assert Compat.bossDarkening(renderer, 0.25f) == 0.75f;
    }

    private static void weatherColours() {
        var settings = new HazeSettings();
        settings.add(new java.io.StringReader("{\"night\":[-10,25001]}"), "limits");
        assert settings.nightStart == 0 && settings.nightEnd == 24000;
        settings.add(new java.io.StringReader("{\"night\":[1,{}]}"), "invalid override");
        assert settings.nightStart == 0 && settings.nightEnd == 24000;
        var look = new HazeSettings.Look();
        look.strength = 1;
        look.nightStrength = 1;
        look.rainNightColor = 0xff0000;
        look.thunderNightColor = 0x0000ff;
        var state = new HazeState();
        state.ring(look, 0, 0, 0, 0, 0, 0x00ff00, 1, 20, 10, 1, 0.25f);
        assert state.r == 0.75f && state.g == 0 && state.b == 0.25f;
        assert state.red == 0 : "rain hides twilight";
        state.reset();
        state.ring(look, 1, 1, 0, 0.5f, 0, -1, 0, 20, 10, 0, 0);
        assert state.r == 1 && state.g == 0.25f && state.b == 0.625f;
    }

    private static void bushContacts() throws ReflectiveOperationException {
        var bush = TestWorld.blank(Tumbleweed.class);
        var type = Tumbleweed.class;
        var velocity = type.getDeclaredMethod("contactVelocity", double.class, float.class, float.class);
        velocity.setAccessible(true);
        var age = field(Particle.class, "age");
        var grounded = field(type, "grounded");
        var climb = field(type, "climb");
        var vertical = field(type, "sentY");
        vertical.setDouble(bush, -0.08);
        age.setInt(bush, 1);
        double first = (double) velocity.invoke(bush, 0.2, 1f, 1f);
        assert first == -0.09 : "no collision on the first tick";
        age.setInt(bush, 2);
        double bounce = (double) velocity.invoke(bush, 0.2, 1f, 1f);
        assert Math.abs(bounce - (0.028 - 0.04392 + 0.0014 * Math.sin(0.16))) < 1e-10;
        assert !grounded.getBoolean(bush);
        grounded.setBoolean(bush, true);
        field(type, "sentX").setDouble(bush, 0.1);
        field(type, "sentZ").setDouble(bush, -0.1);
        velocity.invoke(bush, 0.2, 1f, 1f);
        assert climb.getInt(bush) == 12 && grounded.getBoolean(bush);
        vertical.setDouble(bush, 0.082);
        velocity.invoke(bush, 0.2, 1f, 1f);
        assert climb.getInt(bush) == 0 && grounded.getBoolean(bush) : "ceiling ends a climb";
    }

    /** A pack may keep the ring red with its sunrise window while the sunset window fades. */
    private static void overlappingTints() {
        HazeSettings ring = new HazeSettings();
        ring.add(new java.io.StringReader("""
                {"violet":{"color":"#D55246","sunset":[11500,13500],"sunrise":[12000,14000]}}
                """), "overlapping tints");
        HazeSettings.Tint tint = ring.violet;
        assert tint.at(13250) == 1f && tint.sunsetOver(13250) == 0f;
        assert tint.sunsetOver(13500) == 0f;
        assert Math.abs(tint.sunsetOver(13750) - 0.325f) < 1e-6f;
        assert tint.sunsetOver(14000) == 1f;
        assert tint.sunsetOver(18500) == 0f;
        // With separate windows the same fade happens 500 ticks earlier.
        tint.sunriseStart = 22000;
        tint.sunriseEnd = 24000;
        assert Math.abs(tint.sunsetOver(13250) - 0.325f) < 1e-6f;
        assert tint.sunsetOver(13500) == 1f;
    }

    private static void worldChange() throws Exception {
        var colours = new Sky.Evening(1, 2, 3, 4, 5, 6, 7, 8);
        for (int i = 0; i < 3; i++) {
            assert colours.channel(i) == i + 1;
            assert colours.cloudChannel(i) == i + 5;
        }
        assert colours.alpha() == 4 && colours.cloudAlpha() == 8;
        field(Sky.class, "eveningFog").set(null, colours);
        field(Sky.class, "eveningGlow").set(null, colours);
        Field sample = field(Sky.class, "sampledLevel"), fade = field(Sky.class, "fadeLevel");
        Field last = field(HazeRing.class, "lastLevel"), drawn = field(HazeRing.class, "ringDrawnAt");
        sample.set(null, world);
        fade.set(null, world);
        Field table = field(Sky.class, "sampledTable");
        Field count = field(Sky.class, "sourceCount");
        table.set(null, new Sky.Table());
        count.setInt(null, 1);
        Sky.Program[][] sources = (Sky.Program[][]) field(Sky.class, "sources").get(null);
        sources[0] = new Sky.Program[0];
        last.set(null, world);
        drawn.setLong(null, System.nanoTime());
        assert HazeRing.horizonColor().length == 3;
        assert HazeRing.glow(null, 1).w == 0 : "no sunset colour in the ring without a time for it";
        // Times from a resource pack that would let the ring take the sunrise's glow. Nothing may ask for that glow: there is no game here.
        Field settings = field(HazeRing.class, "settings"), ticks = field(HazeRing.class, "dayTicks");
        Object own = settings.get(null);
        float hour = ticks.getFloat(null);
        HazeSettings morning = new HazeSettings();
        morning.violet = new HazeSettings.Tint();
        morning.violet.color = 0xD55246;
        morning.violet.sunsetStart = 23000;
        morning.violet.sunsetEnd = 1000;
        settings.set(null, morning);
        ticks.setFloat(null, 1000);
        assert morning.violet.sunsetOver(1000) == 1;
        for (double angle : new double[]{0, -0.1, -1.3, 1.6 * Math.PI, 1.01 * Math.PI}) assert HazeRing.glow(null, (float) angle).w == 0 : angle;
        settings.set(null, own);
        ticks.setFloat(null, hour);
        HazeRing.settingsChanged();
        assert HazeRing.horizonColor() == null;
        drawn.setLong(null, System.nanoTime());
        Sky.forget();
        assert Sky.eveningFog() == null && Sky.eveningGlow() == null;
        assert table.get(null) == null && count.getInt(null) == 0 && sources[0] == null;
        HazeRing.worldChanged();
        assert sample.get(null) == null && fade.get(null) == null && last.get(null) == null;
        assert HazeRing.horizonColor() == null;
        if (BlackRain.AVAILABLE) {
            Field time = field(BlackRain.class, "cellsTime");
            Field size = field(BlackRain.class, "cellsSize");
            size.setInt(null, 5);
            time.setLong(null, world.getGameTime());
            BlackRain.worldChanged();
            assert time.getLong(null) == Long.MIN_VALUE;
            assert size.getInt(null) == 0;
        }
        var rolling = (java.util.List<?>) field(Tumbleweed.class, "ROLLING").get(null);
        rolling.add(null);
        Tumbleweed.worldChanged();
        assert rolling.isEmpty();
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void controls() {
        for (int saved = 0; saved <= 100; saved += 5) {
            for (int direction : new int[]{-1, 1}) {
                double next = Math.max(0, Math.min(1, saved / 100.0 + direction / 302.0));
                assert SettingsScreen.percent(next, saved, true) == Math.max(0, Math.min(100, saved + direction * 5));
                assert SettingsScreen.percent(next, saved, false) == saved;
            }
        }
        assert SettingsScreen.percent(0.526, 0, false) == 55;
    }

    private static void callbacks() {
        Parts.leftOutWhen(part -> {
            Parts.leftOutWhen(Parts.END_HAZE::equals);
            throw new IllegalStateException("old rule failed after replacement");
        });
        try {
            assert !Parts.leftOut(Parts.NETHER_HAZE);
            assert Parts.leftOut(Parts.END_HAZE);
            assert !Parts.leftOut(Parts.NETHER_HAZE);
        } finally {
            Parts.leftOutWhen(null);
        }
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
        byte[] bytes = new byte[Heights.COLUMN_COUNT];
        int[] packed = heights.packedSnapshot();
        for (int slot = 0; slot < bytes.length; slot++) bytes[slot] = (byte) (packed[slot >> 2] >> (slot & 3) * 8);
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
            Vec3 game = Compat.collide(new Vec3(xa, ya, za), box, world, bottom + 0.035f);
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
        return world.getBlockCollisions(null, box.deflate(1e-6)).iterator().hasNext();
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
        int stormCount = 0;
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
                    case STORM -> stormCount++;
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
        double storm = (double) stormCount / ticks;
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
        BlockPos water = new BlockPos(0, 62, 0);
        assert GroundEmitter.rainSurface(sea, water) != null;
        sea.set(1, 66, 0, Blocks.STONE.defaultBlockState());
        assert GroundEmitter.rainSurface(sea, water.east()) == null;
        sea.set(1, 66, 0, Blocks.AIR.defaultBlockState());
        sea.set(1, 63, 0, Blocks.GLASS.defaultBlockState());
        assert GroundEmitter.rainSurface(sea, water.east()) == null;
        sea.set(1, 63, 0, Blocks.AIR.defaultBlockState());
        assert GroundEmitter.rainSurface(sea, water.east()) != null;
        assert !Precipitation.rainsAt(sea.getBiome(water).value(), new BlockPos(0, 1000, 0), sea);
        ringEdges();
        waterPlants();
        drops();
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

    // The emitter checks a double before storing a float. An exact edge can belong to either column.
    private static boolean insideOddColumn(float x) {
        double column = Math.floor(x);
        return x != column && ((int) column & 1) != 0;
    }

    private static void ringEdges() {
        for (float edge : new float[]{-9, 9}) {
            double water = Math.nextDown((double) edge);
            assert (float) water == edge;
            assert !insideOddColumn((float) water);
            assert !insideOddColumn(Math.nextDown(edge));
            assert insideOddColumn(Math.nextUp(edge));
            assert insideOddColumn(Math.nextDown(edge + 1));
            assert !insideOddColumn(edge + 1);
        }
    }

    /** Rings start and land only on open still water and water plants. */
    private static void waterPlants() throws Exception {
        var slab = Blocks.OAK_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
        var flowing = Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3);
        var dry = Blocks.STONE.defaultBlockState();
        // Rows of water one block deep between rows of something else.
        for (var other : java.util.List.of(Blocks.SEAGRASS.defaultBlockState(), Blocks.KELP.defaultBlockState(), slab, flowing, dry)) {
            TestWorld.Level shallow = TestWorld.create(Biomes.OCEAN, (x, y, z) -> y < 62 ? dry : y > 62 ? Blocks.AIR.defaultBlockState()
                : (x & 1) == 0 ? Blocks.WATER.defaultBlockState() : other);
            boolean still = other != flowing && other != dry && other != slab;
            BlockPos at = new BlockPos(1, 62, 0);
            assert (GroundEmitter.rainSurface(shallow, at) != null) == still : other;
            GroundEmitter emitter = new GroundEmitter();
            int beside = 0, all = 0;
            for (int tick = 0; tick < 200; tick++) {
                SpawnWork.Result result = new SpawnWork.Result();
                emitter.tick(look(shallow, Air.at(5000, 1, 0), tick, new Vec3(0.5, 64, 0.5), Vec3.ZERO, true, true), result);
                for (int i = 0; i < result.rings.count; i++) {
                    all++;
                    if (insideOddColumn(result.rings.data[i * SpawnStore.RECORD])) beside++;
                }
            }
            // Plants can also start rings. A large planted area must not depend on nearby open water.
            assert all > 0 && (still ? beside > all / 3 : beside == 0) : other + ": " + beside + " of " + all;
        }
        TestWorld.Level plants = TestWorld.create(Biomes.OCEAN, (x, y, z) -> y < 62 ? dry : y > 62 ? Blocks.AIR.defaultBlockState()
            : Blocks.SEAGRASS.defaultBlockState());
        SpawnWork.Result planted = new SpawnWork.Result();
        new GroundEmitter().tick(look(plants, Air.at(5000, 1, 0), 0, new Vec3(0.5, 64, 0.5), Vec3.ZERO, true, true), planted);
        assert planted.rings.count > 0;
        // Nor does a ring start from flowing water.
        TestWorld.Level stream = TestWorld.create(Biomes.OCEAN, (x, y, z) -> y < 62 ? dry : y > 62 ? Blocks.AIR.defaultBlockState() : flowing);
        GroundEmitter emitter = new GroundEmitter();
        for (int tick = 0; tick < 200; tick++) {
            SpawnWork.Result result = new SpawnWork.Result();
            emitter.tick(look(stream, Air.at(5000, 1, 0), tick, new Vec3(0.5, 64, 0.5), Vec3.ZERO, true, true), result);
            assert result.rings.count == 0;
        }
    }

    /** With rings on, the game's drops are left out where the water is on top, and stay on stairs and on what sticks out. */
    private static void drops() throws Exception {
        var logged = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
        var slab = Blocks.OAK_SLAB.defaultBlockState().setValue(logged, true);
        var type = net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE;
        var stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(logged, true);
        var half = net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF;
        var flowing = Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3);
        for (var water : java.util.List.of(Blocks.WATER.defaultBlockState(), flowing, Blocks.SEAGRASS.defaultBlockState(),
                slab.setValue(type, net.minecraft.world.level.block.state.properties.SlabType.BOTTOM))) dropsOn(water, true);
        for (var block : java.util.List.of(slab.setValue(type, net.minecraft.world.level.block.state.properties.SlabType.TOP),
                stairs.setValue(half, net.minecraft.world.level.block.state.properties.Half.BOTTOM),
                stairs.setValue(half, net.minecraft.world.level.block.state.properties.Half.TOP), Blocks.STONE.defaultBlockState())) dropsOn(block, false);
    }

    private static void dropsOn(net.minecraft.world.level.block.state.BlockState block, boolean hidden) throws Exception {
        var dry = Blocks.STONE.defaultBlockState();
        TestWorld.Level level = TestWorld.create(Biomes.OCEAN, (x, y, z) -> y < 62 ? dry : y > 62 ? Blocks.AIR.defaultBlockState() : block);
        BlockPos at = new BlockPos(0, 62, 0);
        // Four places on the block, at the height the game gives a drop there.
        for (int i = 0; i < 4; i++) {
            double x = 0.25 + 0.5 * (i & 1), z = 0.25 + 0.5 * (i >> 1);
            double top = Math.max(block.getCollisionShape(level, at).max(net.minecraft.core.Direction.Axis.Y, x, z), block.getFluidState().getHeight(level, at));
            BlockPos drop = BlockPos.containing(x, 62 + top, z);
            assert Water.replacesDrop(level, drop, true) == hidden : block + " at " + x + ", " + top + ", " + z;
            assert !Water.replacesDrop(level, drop, false) : block;
        }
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
                // A place kept as a float can round over the edge of its block, so grains right at an edge say nothing.
                boolean edge = false;
                for (int axis = 0; axis < 3; axis++) edge |= Math.abs(r[o + axis] - Math.rint(r[o + axis])) < 1e-5;
                assert edge || world.canSeeSky(new BlockPos(x, 64 + (int) Math.floor(r[o + 1]), z)) : "an open grain starts under open sky, a glass roof included";
                assert r[o + 7] > 49.99 && r[o + 7] < 110.01 && r[o + 13] == 240;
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

        int[] packed = new int[Heights.COLUMN_COUNT / 4];
        Arrays.fill(packed, 7);
        store.updateHeights(packed, 1 << 2 | 1 << 7, -32, -48, 80);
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

    /** The search beside the client thread: one at a time, results once, rests, failures, another world. */
    private static void background() {
        ArrayDeque<Runnable> waiting = new ArrayDeque<>();
        SpawnWork work = new SpawnWork(waiting::add);
        Air air = Air.at(5000, 1, 1);
        Vec3 at = new Vec3(3.5, 69, -7.5);
        assert work.take() == null && work.free(0, false);
        // Fail after computing the height map, then reject a completed search across an off/on cycle.
        work.start(look(world, null, 0, at, Vec3.ZERO, true, false));
        waiting.remove().run();
        assert work.take() == null;
        work.start(look(world, air, 0, at, Vec3.ZERO, true, false));
        waiting.remove().run();
        assert work.take().bands == 255 : "failed search lost terrain";
        work.reset();
        work.start(look(world, air, 0, at, Vec3.ZERO, true, false));
        work.checkSettings(false, NO_HAZE, false, 1, 1, 1);
        work.checkSettings(true, NO_HAZE, false, 1, 1, 1);
        waiting.remove().run();
        assert work.take() == null : "obsolete dust, sounds and tumbleweeds";
        // Unchanged terrain must still be delivered by the next search.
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
        // Reject queued work after a density change or a partial haze switch, even with dust still on.
        work.start(look(world, air, 2, at, Vec3.ZERO, true, false));
        work.checkSettings(true, NO_HAZE, false, 1, 0.5f, 1);
        waiting.remove().run();
        assert work.take() == null;
        work.start(look(world, air, 3, at, Vec3.ZERO, true, false));
        work.checkSettings(true, new SpawnWork.HazeKinds(false, true, false), false, 1, 1, 1);
        waiting.remove().run();
        assert work.take() == null;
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
        var methods = node.methods.stream().filter(m -> m.name.equals(GameSide.MAIN_STAGE)).toList();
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
        assert returns >= 1 && (!GameSide.READS_HOOKS || returns == 1 && classic > 0 && improved > classic && end > improved);
    }
}
