package io.github.hiveko.atmospheretweaks;

import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Checks of the haze that need no running game. Run with assertions on; --shaders also uses the game's shader compiler. */
public final class TestHaze {
    private static void switches() {
        SpawnStore store = new SpawnStore();
        SpawnStore.Batch batch = new SpawnStore.Batch();
        batch.data[batch.next() + 11] = Haze.Kind.NETHER_WASTES.number;
        batch.data[batch.next() + 11] = Haze.Kind.THE_END.number;
        store.deep.first = store.deep.limit - 1;
        store.deep.next = store.deep.first;
        store.deep.add(batch, 0);
        store.haze.add(batch, 0);
        store.mist.add(batch, 0);
        store.retainHaze(new SpawnWork.HazeKinds(false, true, true));
        assert store.deep.count() == 1 && store.deep.data[(store.deep.limit - 1) * SpawnStore.RECORD + 11] == Haze.Kind.THE_END.number;
        assert store.version == 1 && store.haze.count() == 2 && store.mist.count() == 2;
        store.retainHaze(new SpawnWork.HazeKinds(false, true, false));
        assert store.deep.count() == 1 && store.haze.count() == 0 && store.mist.count() == 0;
        store.retainHaze(new SpawnWork.HazeKinds(true, false, false));
        assert store.deep.count() == 0;

        HazeSettings.Look look = new HazeSettings.Look();
        look.strength = 1;
        look.nightStrength = 1;
        look.nightColor = 0xffffff;
        look.weatherNightDarkening = 0.5f;
        look.thunderNightColor = 0xff0000;
        for (float thunder : new float[]{0, 0.5f, 1}) {
            HazeState state = new HazeState();
            state.ring(look, 0, 0, 0, 0, 1, -1, 0, 1, thunder);
            assert state.r == 0.5f + thunder * 0.5f && state.g == 0.5f - thunder * 0.5f && state.b == state.g;
        }
    }

    public static void main(String[] args) throws Exception {
        switches();
        rates();
        start();
        resident();
        if (Arrays.asList(args).contains("--shaders")) {
            Path resources = Path.of("src/main/resources");
            for (boolean zeroToOne : new boolean[]{false, true}) {
                GameSide.compile(DustRenderer.PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler2", "DustView", "DustGrains", "DustHeights"));
                GameSide.compile(SkyHalo.pipeline(), resources, zeroToOne, Set.of("Projection", "SkyHalo"));
                // The pipelines that read their spawns from a buffer on the graphics card: no blocks of spawns.
                Set<String> dust = GameSide.compile(DustRenderer.RESIDENT_PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler2", "DustView", "DustData"));
                assert !dust.contains("DustGrains") && !dust.contains("DustHeights") : dust;
                for (var kind : java.util.Map.of("Haze", HazeRenderer.RENDERER, "Ring", RainRingRenderer.RENDERER).entrySet()) {
                    String block = kind.getKey();
                    GameSide.compile(kind.getValue().pipeline, resources, zeroToOne,
                        Set.of("Fog", "Sampler0", "Sampler2", block + "View", block + "Spawns"));
                    Set<String> names = GameSide.compile(kind.getValue().residentPipeline, resources, zeroToOne,
                        Set.of("Fog", "Sampler0", "Sampler2", block + "View", block + "Data"));
                    assert !names.contains(block + "Spawns") : names;
                }
            }
        }
        System.out.println("Haze checks passed");
    }

    /** The buffers that stay on the graphics card: where the kinds lie in them, and that every card can read them. */
    private static void resident() {
        assert SpawnBuffer.TEXEL_BYTES == 16 && SpawnBuffer.SPAWN_TEXELS == 4;
        assert DustRenderer.BUFFER.base(0) == 0 && DustRenderer.BUFFER.base(1) == 21600 && DustRenderer.HEIGHTS_BASE == 33600
            && DustRenderer.BUFFER.texels == 34624;
        SpawnBuffer haze = HazeRenderer.RENDERER.buffer, rings = RainRingRenderer.RENDERER.buffer;
        assert haze.base(0) == 0 && haze.base(1) == 16000 && haze.base(2) == 24000 && haze.texels == 36000;
        assert rings.base(0) == 0 && rings.texels == 12000;
        // Every graphics card the game runs on can read at least 65,536 texels from such a buffer.
        assert DustRenderer.BUFFER.texels <= 65536 && haze.texels <= 65536;
        // What is sent to them is checked in TestStorm.
    }

    private static void near(double value, double expected, String what) {
        assert Math.abs(value - expected) < 1e-4 : what + ": " + value + " instead of " + expected;
    }

    /** The chance of a puff per looked-at block, worked out by hand from the resource pack's emitter lines. */
    private static void rates() {
        Haze.Kind wastes = Haze.Kind.NETHER_WASTES;
        near(wastes.rate(0, 0, 60), 0.006 * 0.55, "nether wastes at the player");
        near(wastes.rate(1024, 0, 60), (0.006 + 1.115e-4 * 1024) * 0.55, "nether wastes 32 blocks away");
        near(wastes.rate(4096, 0, 60), 0.2037 * 0.55, "nether wastes far away: the cap");
        near(wastes.rate(4096, 1.0, 60), 0.15, "nether wastes in fast flight: never above the emitter's chance");
        near(wastes.rate(4096, 0.2, 60), 0.2037 * 1.24 * 0.55, "nether wastes at 0.2 blocks a tick");
        near(wastes.rate(4096, 0, 126), 0.2037 * 0.55 * 0.5, "above the Nether's roof: half");
        near(wastes.rate(4096, 0, 160), 0, "from height 160: none");
        near(Haze.Kind.SOUL_SAND_VALLEY.rate(4096, 0, 60), 0.0857 * 0.65, "soul sand valley, cap");
        near(Haze.Kind.WARPED_FOREST.rate(400, 0, 60), (0.006 + 7.5e-5 * 400) * 0.8, "warped forest 20 blocks away");
        near(Haze.Kind.THE_END.rate(0, 0, 60), 0.006 * 0.8, "the End at the player");
        near(Haze.Kind.THE_END.rate(4096, 0, 200), 0.18 * 0.8, "the End, cap, at any height");
        near(Haze.Kind.PALE_GARDEN.rate(0, 0, 70), 0.015, "pale garden at the player");
        near(Haze.Kind.PALE_GARDEN.rate(4096, 1.0, 70), 0.75, "pale garden in fast flight");
        near(Haze.Kind.MANGROVE_SWAMP.rate(4096, 0, 70), 0.24, "mangrove swamp, cap");
        near(Haze.Kind.SWAMP.rate(4096, 0, 70), 0.04, "swamp, cap");
        near(Haze.Kind.ICE_CAVES.rate(100, 0, 0), 0.002 + 0.00003 * 100, "ice caves 10 blocks away");
        near(Haze.Kind.SULFUR_CAVES.rate(4096, 1.0, 0), 0.1, "sulfur caves in fast flight");
        // A puff is the haze of the biome it stands in, when that is of the same family as the one it started from.
        assert Haze.placed(Haze.Kind.WARPED_FOREST, Haze.Kind.CRIMSON_FOREST) == Haze.Kind.CRIMSON_FOREST;
        assert Haze.placed(Haze.Kind.SOUL_SAND_VALLEY, Haze.Kind.NETHER_WASTES) == Haze.Kind.NETHER_WASTES;
        assert Haze.placed(Haze.Kind.NETHER_WASTES, Haze.Kind.NETHER_WASTES) == Haze.Kind.NETHER_WASTES;
        assert Haze.placed(Haze.Kind.SWAMP, Haze.Kind.ICE_CAVES) == Haze.Kind.ICE_CAVES;
        assert Haze.placed(Haze.Kind.PALE_GARDEN, Haze.Kind.MANGROVE_SWAMP) == Haze.Kind.MANGROVE_SWAMP;
        assert Haze.placed(Haze.Kind.THE_END, Haze.Kind.THE_END) == Haze.Kind.THE_END;
        assert Haze.placed(Haze.Kind.SWAMP, null) == null : "no haze in a biome without haze";
        assert Haze.placed(Haze.Kind.SWAMP, Haze.Kind.MANGROVE_SWAMP) == null : "a light haze does not become a mist";
        assert Haze.placed(Haze.Kind.NETHER_WASTES, Haze.Kind.THE_END) == null;
        for (Haze.Kind kind : Haze.Kind.values()) {
            assert kind.number == kind.ordinal();
            assert kind.rate(1e9, 100, 0) <= kind.chance + 1e-12;
        }
        assert Haze.Kind.PALE_GARDEN.aspect() == 0.4f && Haze.Kind.SWAMP.aspect() == 1f;
        assert Haze.Kind.THE_END.lift() == 2.5 && Haze.Kind.MANGROVE_SWAMP.lift() == 0.5 && Haze.Kind.BASALT_DELTAS.lift() == 1.5;
        // The resource pack's three kinds of particle and their limits.
        SpawnWork.Result result = new SpawnWork.Result();
        assert Haze.Kind.THE_END.batch(result) == result.deep && Haze.Kind.NETHER_WASTES.batch(result) == result.deep;
        assert Haze.Kind.SWAMP.batch(result) == result.haze && Haze.Kind.PALE_GARDEN.batch(result) == result.mist;
        SpawnStore store = new SpawnStore();
        assert store.deep.limit == 4000 && store.haze.limit == 2000 && store.mist.limit == 3000 && store.rings.limit == 3000;
        SpawnWork.HazeKinds nether = new SpawnWork.HazeKinds(true, false, false);
        assert Haze.Kind.BASALT_DELTAS.on(nether) && !Haze.Kind.THE_END.on(nether) && !Haze.Kind.SWAMP.on(nether);
    }

    /** Puffs in a piece of world: how many start, where, and what is written down for the shader. */
    private static void start() throws Exception {
        TestWorld.Level swamp = TestWorld.create(Biomes.PALE_GARDEN, (x, y, z) -> y < 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        SpawnWork.HazeKinds overworld = new SpawnWork.HazeKinds(false, false, true);
        Vec3 at = new Vec3(0.5, 64, 0.5);
        double expected = 0;
        for (int reach : new int[]{16, 32}) {
            for (int dx = 1 - reach; dx < reach; dx++) {
                for (int dz = 1 - reach; dz < reach; dz++) {
                    // Puffs start one block above the ground, at the corner of the block.
                    if (at.add(0, 1.6, 0).distanceToSqr(dx, 65, dz) > 1024) continue;
                    expected += 667 * share(dx, reach) * share(0, reach) * share(dz, reach) * Haze.Kind.PALE_GARDEN.rate(dx * dx + dz * dz, 0, 64);
                }
            }
        }
        int ticks = 20_000;
        for (ParticleStatus amount : ParticleStatus.values()) {
            Haze haze = new Haze();
            long puffs = 0;
            for (int tick = 0; tick < ticks; tick++) {
                SpawnWork.Result result = new SpawnWork.Result();
                SpawnWork.Look look = TestStorm.look(swamp, Air.CALM_AIR, tick, at, Vec3.ZERO, false, overworld, false, amount);
                assert haze.near(look);
                haze.tick(look, result);
                assert result.deep.count == 0 && result.haze.count == 0 : "a mist and nothing else";
                puffs += result.mist.count;
                for (int i = 0; i < result.mist.count; i++) {
                    float[] r = result.mist.data;
                    int o = i * SpawnStore.RECORD;
                    assert 64 + r[o + 1] == 65 && r[o + 5] == 0 : "mist does not rise";
                    assert r[o + 4] >= 0.000033 && r[o + 4] <= 0.0015 && r[o + 6] >= 0.000033 && r[o + 6] <= 0.0015;
                    assert r[o + 7] == 3f && r[o + 8] == 0.8f && r[o + 11] == 6f && r[o + 13] == 240f && r[o + 14] == 0.4f && r[o + 15] == 120f;
                }
            }
            // The game's Particles setting: all, two in three, one in fifteen.
            double part = amount == ParticleStatus.ALL ? 1 : amount == ParticleStatus.DECREASED ? 2 / 3.0 : 1 / 15.0;
            assert Math.abs(puffs / (double) ticks / (expected * part) - 1) < 0.05 : amount + ": " + puffs / (double) ticks + " of " + expected * part;
            System.out.printf("Mist puffs a tick, particles %s: %.3f (%.3f by the rule)%n", amount, puffs / (double) ticks, expected * part);
        }
        // Other haze off: this biome is not even looked for.
        assert !new Haze().near(TestStorm.look(swamp, Air.CALM_AIR, 0, at, Vec3.ZERO, false, new SpawnWork.HazeKinds(true, true, false), false, ParticleStatus.ALL));

        // The End's puffs rise by the pack's two speeds together, and a moving player finds them ahead.
        TestWorld.Level end = TestWorld.create(Biomes.THE_END, (x, y, z) -> y < 64 ? Blocks.END_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        Haze haze = new Haze();
        SpawnWork.HazeKinds ends = new SpawnWork.HazeKinds(false, true, false);
        SpawnWork.Result result = new SpawnWork.Result();
        double mean = 0;
        for (int tick = 0; tick < 3000; tick++) {
            SpawnWork.Look look = TestStorm.look(end, Air.CALM_AIR, tick, at, new Vec3(0.5, 0, 0), false, ends, false, ParticleStatus.ALL);
            assert haze.near(look);
            haze.tick(look, result);
        }
        assert result.deep.count > 1000 && result.mist.count == 0;
        for (int i = 0; i < result.deep.count; i++) {
            float[] r = result.deep.data;
            int o = i * SpawnStore.RECORD;
            // from the end stone at the top or the one below it: two blocks above both is air
            assert (64 + r[o + 1] == 66 || 64 + r[o + 1] == 65) && r[o + 5] == 0.002f && r[o + 7] == 5.1f && r[o + 11] == 5f && r[o + 14] == 1f;
            mean += r[o] / result.deep.count;
        }
        // 10 to 25 ticks of the way ahead, less the far ones that land beyond 32 blocks.
        assert mean > 4 && mean < 8.75 : mean;
    }

    private static double share(int d, int reach) {
        return Math.max(0, reach - Math.abs(d)) / (double) (reach * reach);
    }
}
