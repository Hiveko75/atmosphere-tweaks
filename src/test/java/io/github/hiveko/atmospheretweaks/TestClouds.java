package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.google.gson.JsonParser;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

/** Checks of the cloud pipelines that need no running game; --shaders also uses the game's shader compiler. */
public final class TestClouds {
    // Same public fields and getter as Atmospherics 2.6.6. No Fabric client or optional mod needed.
    public static final class Client {
        static Config current;
        // skipcq: JAVA-S1049, JAVA-W1060
        public static Config getConfig() { return current; }
    }

    public static final class Config {
        public Options clouds;
    }

    public static final class Options {
        public boolean enabled;
    }

    private static void atmospherics() throws ReflectiveOperationException {
        for (String game : new String[]{"1.21.11", "26.1.2", "26.2"}) {
            assert AtmosphericsCompat.sharesCloudRenderer(game) : game;
        }
        for (String game : new String[]{"1.21.1", "26.3", "26.4", "26.4.1"}) {
            assert !AtmosphericsCompat.sharesCloudRenderer(game) : game;
        }
        var reader = new AtmosphericsCompat.Reader(Client.class);
        Client.current = null;
        assert !reader.enabled();
        Client.current = new Config();
        assert !reader.enabled();
        Client.current.clouds = new Options();
        assert !reader.enabled();
        Client.current.clouds.enabled = true;
        assert reader.enabled();
        Client.current.clouds.enabled = false;
        assert !reader.enabled();
        Client.current.clouds.enabled = true;
        Client.current.clouds = new Options();
        assert !reader.enabled();
        Client.current.clouds.enabled = true;
        Client.current = new Config();
        assert !reader.enabled();
    }

    /** Everything but the shaders, the name and the mod's own block of values is the game's. */
    private static void same(RenderPipeline vanilla, RenderPipeline own, boolean lit) {
        var theirs = GameSide.parts(vanilla);
        var ours = GameSide.parts(own);
        String shader = "atmosphere-tweaks:core/clouds_" + (lit ? "lit" : "soft");
        assert ours.get("name").toString().startsWith("atmosphere-tweaks:pipeline/") && ours.get("vertex").equals(shader) && ours.get("fragment").equals(shader) : ours;
        assert GameSide.differences(theirs, ours).equals(Set.of("name", "vertex", "fragment", "values")) : theirs + "\n" + ours;
        Set<Object> more = new java.util.HashSet<>((Set<?>) ours.get("values"));
        assert more.containsAll((Set<?>) theirs.get("values")) : theirs + "\n" + ours;
        more.removeAll((Set<?>) theirs.get("values"));
        assert more.size() == 1 && more.iterator().next().toString().contains("AtmosphereSky") : more;
    }

    public static void main(String[] args) throws Exception {
        atmospherics();
        for (boolean cull : new boolean[]{false, true}) {
            RenderPipeline vanilla = GameSide.clouds(cull);
            for (boolean lit : new boolean[]{false, true}) {
                RenderPipeline own = CloudPipelines.choose(GameSide.clouds(cull), lit, cull);
                assert own != vanilla && own.isCull() == cull;
                same(vanilla, own, lit);
            }
        }
        if (Arrays.asList(args).contains("--shaders")) {
            // The passes of 26.3's Improved Transparency: the same defines and targets as the game's, the mod's shaders.
            for (RenderPipeline vanilla : GameSide.transparentClouds()) {
                for (boolean lit : new boolean[]{false, true}) {
                    RenderPipeline own = CloudPipelines.choose(vanilla, lit, vanilla.isCull());
                    assert own != vanilla;
                    same(vanilla, own, lit);
                    assert own == CloudPipelines.choose(vanilla, lit, vanilla.isCull());
                    for (boolean zeroToOne : new boolean[]{false, true}) GameSide.compile(own, Path.of("src/main/resources"), zeroToOne, Set.of("CloudInfo", "CloudFaces"));
                }
            }
            Path resources = Path.of("src/main/resources");
            for (boolean zeroToOne : new boolean[]{false, true}) {
                for (boolean cull : new boolean[]{false, true}) {
                    for (boolean lit : new boolean[]{false, true}) GameSide.compile(CloudPipelines.choose(GameSide.clouds(cull), lit, cull), resources, zeroToOne, Set.of("CloudInfo", "CloudFaces", "Fog", "AtmosphereSky"));
                }
            }
        }
        eveningFog();
        System.out.println("Cloud checks passed");
    }

    /**
     * The clouds' fog colour in the evening is the game's fog colour of the morning with the sun at the same height.
     * The mod's values go through the game's own AtmosphericFogEnvironment for both moments, with the camera turned the
     * same way towards the sun, and the evening's result plus the mod's shift has to be the morning's result. Then the
     * same after the steps the game takes afterwards (FogRenderer.computeFogColor, read in 26.4.1): darker near the
     * bottom of the world and under a boss, brighter with night vision.
     */
    private static void eveningFog() throws Exception {
        assert CloudFog.morning(12600) == 23400 && CloudFog.morning(12000) == 0 && CloudFog.morning(11000) == 1000;
        for (double time = 0; time < 24000; time += 100) {
            double morning = CloudFog.morning(time);
            assert time > 6000 && time < 18000 ? (morning + time) % 24000 == 12000 : morning == time : time + " " + morning;
        }
        Path file = Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/sky.json");
        Map<String, Sky.Table> tables = Sky.read(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        TestWorld.Level level = TestWorld.create(Biomes.PLAINS, (x, y, z) -> Blocks.AIR.defaultBlockState());
        level.type = GameSide.vanilla().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        Vec3 place = new Vec3(8, 70, 8);
        var game = new AtmosphericFogEnvironment();
        Object vanillaGlow = GameSide.colour(0.88f, 0.44f, 0.2f, 0.9f), white = GameSide.colour(1, 1, 1);
        float[] nights = {0.3f, 0.8f, 1};
        int cases = 0, moved = 0;
        double worst = 0, worstNight = 0, mostSky = 0, most = 0;
        for (var biome : tables.get("sky").biomes.entrySet()) {
            if (biome.getValue()[Sky.SKY] == null) continue; // the Nether, the End and the void
            Sky.Table one = new Sky.Table();
            one.biomes.put("minecraft:plains", biome.getValue());
            for (float rain : new float[]{0, 0.3f, 1}) {
                for (float thunder : new float[]{0, 1}) {
                    level.setRainLevel(rain);
                    level.setThunderLevel(thunder);
                    for (int time = 0; time < 24000; time += time >= 11000 && time < 15000 ? 50 : 500) {
                        for (float[] look : new float[][]{{-1, 0, 16}, {-0.6f, 0.8f, 32}, {1, 0, 12}, {-1, 0, 2}}) {
                            Vector3fc[] fog = new Vector3fc[2];
                            Vector3f shift = null;
                            Vector3f[] night = new Vector3f[nights.length];
                            Object skyBefore = null;
                            for (int moment = 0; moment < 2; moment++) {
                                Sky.use(Map.of("sky", one));
                                Sky.choose(true, true, true);
                                level.clock = moment == 0 ? time : (long) CloudFog.morning(time);
                                boolean west = level.clock >= 6000 && level.clock < 18000;
                                Object sky = Sky.apply(level, Sky.SKY, white, place, true);
                                Camera camera = camera(Map.of(EnvironmentAttributes.FOG_COLOR, Sky.apply(level, Sky.FOG, white, place, true),
                                    EnvironmentAttributes.SUNRISE_SUNSET_COLOR, Sky.apply(level, Sky.SUNRISE, vanillaGlow, place, true),
                                    EnvironmentAttributes.SKY_COLOR, sky, EnvironmentAttributes.SKY_FOG_END_DISTANCE, 512f,
                                    EnvironmentAttributes.SUN_ANGLE, west ? 85f : 275f), new Vector3f(west ? look[0] : -look[0], look[1], 0));
                                fog[moment] = GameSide.baseColour(game, level, camera, (int) look[2]);
                                if (moment == 0) {
                                    shift = CloudFog.shift(camera, new Vector4f(fog[0], 1), 0, (int) look[2], level, 1);
                                    for (int i = 0; i < nights.length; i++) {
                                        night[i] = CloudFog.shift(camera, new Vector4f(bright(fog[0], nights[i]), 1), nights[i], (int) look[2], level, 1);
                                    }
                                    if (level.clock <= 6000 || level.clock >= 18000) {
                                        assert shift.length() < 1e-4 : biome.getKey() + " " + time + ": " + shift;
                                        for (Vector3f still : night) assert still.length() < 1e-3 : biome.getKey() + " " + time + ": " + still;
                                        // A colour that the game's night vision leaves alone, because a part of it is 0.
                                        Vector3f black = CloudFog.shift(camera, new Vector4f(0, 0.05f, 0.02f, 1), 1, (int) look[2], level, 1);
                                        assert black.length() < 1e-4 : black;
                                    }
                                    for (float dark : new float[]{0.3f, 0.7f}) {
                                        Vector3f scaled = CloudFog.shift(camera, new Vector4f(new Vector3f(fog[0]).mul(dark), 1), 0, (int) look[2], level, 1);
                                        assert scaled.distance(new Vector3f(shift).mul(dark)) < 1e-3 : "darker: " + scaled + " " + shift;
                                    }
                                }
                                if (moment == 1) mostSky = Math.max(mostSky, difference(GameSide.vector(sky), GameSide.vector(skyBefore)));
                                skyBefore = sky;
                            }
                            Vector3f got = new Vector3f(fog[0]).add(shift);
                            worst = Math.max(worst, difference(got, fog[1]));
                            most = Math.max(most, shift.length());
                            if (shift.length() > 0.02) moved++;
                            for (int i = 0; i < nights.length; i++) {
                                // A nearly black colour is brightened many times over, and its rounding with it.
                                float size = Math.max(bright(fog[0], nights[i]).length() / fog[0].length(), bright(fog[1], nights[i]).length() / fog[1].length());
                                worstNight = Math.max(worstNight, difference(bright(fog[0], nights[i]).add(night[i]), bright(fog[1], nights[i])) / size);
                            }
                            cases++;
                        }
                    }
                }
            }
        }
        Sky.use(Map.of());
        Sky.choose(false, false, false);
        System.out.printf("Evening fog for the clouds: %d cases, %d of them changed (by up to %.2f); against the morning's fog at most %.2f of 255 off, with night vision %.2f before its brightening; the sky colours of evening and morning differ by %.2f%n",
            cases, moved, most, worst * 255, worstNight * 255, mostSky * 255);
        assert worst * 255 < GameSide.ROUNDING && worstNight * 255 < GameSide.ROUNDING && mostSky == 0 : worst * 255 + " " + worstNight * 255 + " " + mostSky;
    }

    /** What night vision makes of a colour: brighter, at full strength until its strongest part is full. */
    private static Vector3f bright(Vector3fc colour, float night) {
        return new Vector3f(colour).mul(1 - night + night / Math.max(colour.x(), Math.max(colour.y(), colour.z())));
    }

    private static double difference(Vector3fc a, Vector3fc b) {
        return Math.max(Math.abs(a.x() - b.x()), Math.max(Math.abs(a.y() - b.y()), Math.abs(a.z() - b.z())));
    }

    /** A camera that sees these values and looks this way. */
    private static Camera camera(Map<EnvironmentAttribute<?>, Object> values, Vector3f forwards) throws ReflectiveOperationException {
        EnvironmentAttributeProbe probe = new EnvironmentAttributeProbe();
        var probes = EnvironmentAttributeProbe.class.getDeclaredField("valueProbes");
        probes.setAccessible(true);
        for (var value : values.entrySet()) {
            probe.getValue(value.getKey(), 1);
            @SuppressWarnings("unchecked") Object cached = ((Map<Object, Object>) probes.get(probe)).get(value.getKey());
            for (String name : new String[]{"lastValue", "newValue"}) {
                var field = cached.getClass().getDeclaredField(name);
                field.setAccessible(true);
                field.set(cached, value.getValue());
            }
        }
        Camera camera = TestWorld.blank(Camera.class);
        for (var part : Map.of("attributeProbe", probe, "forwards", forwards).entrySet()) {
            var field = Camera.class.getDeclaredField(part.getKey());
            field.setAccessible(true);
            field.set(camera, part.getValue());
        }
        return camera;
    }
}
