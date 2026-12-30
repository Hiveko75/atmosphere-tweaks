package io.github.hiveko.atmospheretweaks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Checks of the sky, fog and cloud formulas that need no running game. The expected values were worked out by
 * tools/make_sky_table.py straight from the resource pack's formulas, with Python's own arithmetic.
 */
public final class TestSky {
    public static void main(String[] args) throws Exception {
        JsonObject file = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/sky.json"))).getAsJsonObject();
        List<Sky.Program> programs = Sky.programs(file);
        JsonArray cases = JsonParser.parseString(Files.readString(Path.of("src/test/resources/sky_expected.json"))).getAsJsonArray();
        assert cases.size() >= 1000 : cases.size();
        double[] v = new double[4], out = new double[4];
        boolean[] seen = new boolean[programs.size()];
        for (JsonElement element : cases) {
            JsonArray one = element.getAsJsonArray();
            int program = one.get(0).getAsInt();
            seen[program] = true;
            fill(one.get(3), v);
            programs.get(program).run(one.get(1).getAsDouble(), one.get(2).getAsDouble(), v, out);
            double[] expected = new double[4];
            int parts = fill(one.get(4), expected);
            for (int i = 0; i < parts; i++) {
                assert Math.abs(out[i] - expected[i]) < 1e-9 : "formula " + program + " at " + one.get(1) + ", rain " + one.get(2)
                    + ", part " + i + ": " + out[i] + " instead of " + expected[i];
            }
        }
        int covered = 0;
        for (boolean one : seen) if (one) covered++;
        System.out.println(cases.size() + " values of " + covered + " formulas equal the pack's");

        Map<String, Sky.Table> tables = Sky.read(file);
        assert tables.keySet().equals(java.util.Set.of("sky", "sky_plain_clouds", "cloud_rain"));
        Sky.Program[] plains = tables.get("sky").biomes.get("minecraft:plains");
        for (int i = 0; i < Sky.VALUES; i++) assert plains[i] != null : Sky.NAMES[i];
        Sky.Program[] nether = tables.get("sky").biomes.get("minecraft:nether_wastes");
        assert nether[Sky.FOG] != null && nether[Sky.FOG_START] != null && nether[Sky.FOG_END] != null
            && nether[Sky.SKY] == null && nether[Sky.CLOUDS] == null && nether[Sky.STARS] == null;
        assert tables.get("sky").biomes.size() == 68 && tables.get("sky_plain_clouds").biomes.size() == 68;
        for (var biome : tables.get("cloud_rain").biomes.values()) {
            for (int i = 0; i < Sky.VALUES; i++) assert (biome[i] != null) == (i == Sky.CLOUDS);
        }

        // Outside the Overworld a biome of the Overworld counts for nothing (no time of day in the End and the
        // Nether); the End's and the Nether's own biomes count everywhere, and so does every biome in the Overworld.
        Sky.Program[] end = tables.get("sky").biomes.get("minecraft:the_end");
        assert end[Sky.FOG] != null && end[Sky.SKY] == null && end[Sky.CLOUDS] == null;
        assert Sky.rowIn(plains, true) == plains && Sky.rowIn(end, true) == end && Sky.rowIn(nether, true) == nether;
        assert Sky.rowIn(end, false) == end && Sky.rowIn(nether, false) == nether;
        for (Sky.Program program : Sky.rowIn(plains, false)) assert program == null;
        for (Sky.Program program : Sky.rowIn(null, true)) assert program == null;
        for (String name : new String[]{"the_end", "end_highlands", "end_midlands", "end_barrens", "small_end_islands"}) {
            Sky.Program[] row = tables.get("sky").biomes.get("minecraft:" + name);
            // The End's fog is the pack's and the same at every time of day and in every weather.
            for (double time : new double[]{0, 6000, 12000, 13000, 18000, 23000}) {
                row[Sky.FOG].run(time, time == 13000 ? 1 : 0, v, out);
                assert Sky.pack(out, 0) == 0x2C202B : name + " at " + time + ": " + Integer.toHexString(Sky.pack(out, 0));
                row[Sky.FOG_START].run(time, 0, v, out);
                assert out[0] == -50 : out[0];
                row[Sky.FOG_END].run(time, 0, v, out);
                assert out[0] == 350 : out[0];
            }
        }

        // Plains at noon in clear weather: the pack's day colours and distances, and the rain number 64 in the cloud colour.
        plains[Sky.SKY].run(6000, 0, v, out);
        assert Sky.pack(out, 0) == 0x65ABFC : Integer.toHexString(Sky.pack(out, 0));
        plains[Sky.FOG].run(6000, 0, v, out);
        assert Sky.pack(out, 0) == 0x9CC9FF;
        plains[Sky.FOG_START].run(6000, 0, v, out);
        assert out[0] == 130;
        plains[Sky.FOG_END].run(6000, 0, v, out);
        assert out[0] == 800;
        plains[Sky.CLOUDS].run(6000, 0, v, out);
        assert Sky.pack(out, out[3]) == 0x40FFFFFF : Integer.toHexString(Sky.pack(out, out[3]));
        plains[Sky.CLOUDS].run(6000, 1, v, out);
        assert Sky.pack(out, out[3]) >>> 24 == 200 : "full thunder is 200";
        // Midnight: the night sky, and without the cloud shaders the plain table keeps the clouds' opacity fixed.
        plains[Sky.SKY].run(18000, 0, v, out);
        assert Sky.pack(out, 0) == 0x010010;
        tables.get("sky_plain_clouds").biomes.get("minecraft:plains")[Sky.CLOUDS].run(6000, 0.5, v, out);
        assert Sky.pack(out, out[3]) >>> 24 == 206;

        // The clouds of the desert, the badlands and the eroded badlands are as faint in rain and thunder as in clear
        // weather (the number stays 19), at any time of day, while the light on them still reads the rain from the pack's
        // formula. Every other biome has one number for both; the wooded badlands have the ordinary clouds of the plains.
        double[] game = {1, 1, 1, 204 / 255.0};
        var faint = java.util.Set.of("minecraft:desert", "minecraft:badlands", "minecraft:eroded_badlands");
        for (String name : new String[]{"sky", "cloud_rain"}) {
            var rows = tables.get(name).biomes;
            for (var row : rows.entrySet()) {
                assert (row.getValue()[Sky.LIGHT] == row.getValue()[Sky.CLOUDS]) == !faint.contains(row.getKey()) : row.getKey();
            }
            double[] light = new double[4], wooded = new double[4];
            for (int step = 0; step <= 20; step++) {
                double rain = step / 20.0, t = Math.clamp((rain - 0.15) / 0.35, 0, 1);
                double pack = 19 + 45 * Math.min(rain / 0.3, 1) + 136 * rain * t * t * (3 - 2 * t);
                for (double time : new double[]{0, 6000, 12500, 18000}) {
                    for (String biome : faint) {
                        rows.get(biome)[Sky.CLOUDS].run(time, rain, game, out);
                        assert Math.round(out[3] * 255) == 19 : name + " " + biome + " rain " + rain + ": " + out[3] * 255;
                        rows.get(biome)[Sky.LIGHT].run(time, rain, game, light);
                        assert Math.abs(light[3] * 255 - pack) < 1e-6 : name + " " + biome + " rain " + rain + ": " + light[3] * 255;
                    }
                    rows.get("minecraft:wooded_badlands")[Sky.CLOUDS].run(time, rain, game, wooded);
                    assert Math.abs(wooded[3] * 255 - (64 + 136 * rain)) < 1e-6 : name + " wooded badlands, rain " + rain;
                }
            }
        }
        for (var row : tables.get("sky_plain_clouds").biomes.values()) assert row[Sky.LIGHT] == row[Sky.CLOUDS];

        // Which table the settings pick.
        Sky.use(tables);
        Sky.choose(true, true, true);
        assert Sky.chosen() == tables.get("sky");
        Sky.choose(true, false, false);
        assert Sky.chosen() == tables.get("sky_plain_clouds");
        Sky.choose(false, true, true);
        assert Sky.chosen() == tables.get("cloud_rain");
        Sky.choose(false, true, false);
        assert Sky.chosen() == null && !Sky.active();
        Sky.choose(false, false, true);
        assert Sky.chosen() == null;

        cloudNumbers();

        // The mod's own haze ring file is read by the ring's reader, and gives a ring by day and at night.
        HazeSettings ring = new HazeSettings();
        try (var reader = Files.newBufferedReader(Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/haze.json"))) {
            ring.add(reader, "test");
        }
        assert !ring.isEmpty() && ring.biomeCount() >= 50 : ring.biomeCount();
        assert ring.look("minecraft:plains") != null && ring.violet != null && ring.twilight != null;
        HazeState state = new HazeState();
        state.ring(ring.look("minecraft:plains"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 0f, ring.violet.top, 0f, 0f);
        assert state.strength > 0.003f && state.strength <= 1f : state.strength;
        float[] angles = state.ringAngles();
        assert angles.length == 3 && angles[0] < angles[1] && angles[1] < angles[2];
        // Dusk and dawn since 26 December 2026: the red ring and the orange side start 500 ticks earlier at sunset
        // and end 500 ticks later at sunrise, and the red ring's top rises to 65 degrees, but goes to 10 opposite the sun.
        assert ring.violet.top == 65f && ring.violet.topAway == 10f : ring.violet.top + " " + ring.violet.topAway;
        assert ring.violet.at(11500f) == 0f && ring.violet.at(11750f) == 0.5f && ring.violet.at(12000f) == 1f;
        assert ring.violet.at(13000f) == 1f && ring.violet.at(13500f) == 0f;
        assert ring.violet.at(22000f) == 0f && ring.violet.at(22500f) == 1f && ring.violet.at(23500f) == 1f;
        assert ring.violet.at(23750f) == 0.5f && ring.violet.at(23999f) < 0.001f && ring.violet.at(0f) == 0f;
        assert ring.twilight.at(11300f) == 0f && ring.twilight.at(11550f) == 0.5f && ring.twilight.at(11800f) == 1f;
        assert ring.twilight.at(13300f) == 0f && ring.twilight.at(23100f) == 0f && ring.twilight.at(23600f) == 1f;
        assert ring.twilight.at(600f) == 1f && ring.twilight.at(850f) == 0.5f && ring.twilight.at(1100f) == 0f;
        HazeState dusk = new HazeState();
        dusk.ring(ring.look("minecraft:plains"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, 0f, 0f);
        assert dusk.ringAngles()[2] == 65f : dusk.ringAngles()[2];
        HazeState desert = new HazeState();
        desert.ring(ring.look("minecraft:desert"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, 0f, 0f);
        assert desert.ringAngles()[2] == 65f : desert.ringAngles()[2];
        // The height opposite the sun: 10 degrees in the full red dusk in both, whether the biome's ring is lower or higher by
        // day; half way there at half the red; one height all the way round by day and for a file without "top_away".
        for (String biome : new String[]{"minecraft:plains", "minecraft:desert"}) {
            HazeSettings.Look look = ring.look(biome);
            float[] away = new float[3];
            float[] sun = new float[3];
            float[] red = {0f, 0.5f / 1.35f, 1f};
            for (int i = 0; i < 3; i++) {
                HazeState at = new HazeState();
                at.ring(look, 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, red[i], ring.violet.top, ring.violet.topAway, 0f, 0f);
                away[i] = at.topAwayAngle();
                assert Math.abs(at.red - Math.min(1f, red[i] * 1.35f)) < 1e-6f : at.red;
                sun[i] = at.ringAngles()[2];
            }
            assert away[0] == look.top && sun[0] == look.top : biome;
            assert Math.abs(away[1] - (look.top + 10f) / 2f) < 1e-4f && Math.abs(sun[1] - (look.top + 65f) / 2f) < 1e-4f : biome + " " + away[1];
            assert away[2] == 10f && sun[2] == 65f : biome + " " + away[2];
            HazeState even = new HazeState();
            even.ring(look, 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, Float.NaN, 0f, 0f);
            assert even.topAwayAngle() == 65f : even.topAwayAngle();
            // In rain there is no red, so nothing rises or sinks.
            HazeState wet = new HazeState();
            wet.ring(look, 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, ring.violet.topAway, 1f, 0f);
            assert wet.red == 0f && wet.topAwayAngle() == look.top && wet.ringAngles()[2] == look.top : biome;
        }
        // After sunset the ring turns back from the red, and takes the fog's sunset glow by the same share: nothing before the
        // red goes, all of it once the red is gone, nothing for the sunrise.
        for (float ticks : new float[]{0f, 6000f, 11500f, 11600f, 12000f, 12500f, 13000f, 13100f, 18500f, 21900f, 22100f, 23750f, 23999f}) {
            assert ring.violet.sunsetOver(ticks) == 0f : ticks + " " + ring.violet.sunsetOver(ticks);
        }
        for (float ticks : new float[]{13500f, 14000f, 18499f}) assert ring.violet.sunsetOver(ticks) == 1f : ticks;
        assert Math.abs(ring.violet.sunsetOver(13250f) - (1f - 0.5f * 1.35f)) < 1e-6f : ring.violet.sunsetOver(13250f);
        for (int ticks = 13001; ticks <= 13500; ticks++) {
            float step = ring.violet.sunsetOver(ticks) - ring.violet.sunsetOver(ticks - 1);
            assert step >= 0f && step < 0.005f : ticks + " " + step;
        }
        HazeSettings.Tint midnight = new HazeSettings.Tint();
        assert midnight.sunsetOver(13500f) == 0f : "no colour, no sunset";
        midnight.color = 0xD55246;
        assert midnight.sunsetOver(13500f) == 0f : "no window, no sunset";
        midnight.sunsetStart = 24000;
        assert midnight.sunsetOver(100f) == 0f : "a window from 24000 to 0 has no length";
        midnight.sunsetStart = 23000;
        midnight.sunsetEnd = 1000;
        assert midnight.sunsetOver(23100f) == 0f && midnight.sunsetOver(0f) == 0f && midnight.sunsetOver(1000f) == 1f && midnight.sunsetOver(7000f) == 0f;
        float[] plain = state.mixedWith(1f, 0f, 0.5f, 0f), all = state.mixedWith(1f, 0f, 0.5f, 1f);
        assert plain[0] == state.r && plain[1] == state.g && plain[2] == state.b;
        assert Math.abs(all[0] - 1f) < 1e-6f && Math.abs(all[1]) < 1e-6f && Math.abs(all[2] - 0.5f) < 1e-6f;
        // The sun sets in the west (-x) and rises in the east, in all of the hours in which the ring is red or orange.
        for (float ticks = 11300f; ticks <= 13500f; ticks += 50f) assert SkyBand.sunSide(ticks) == -1f : ticks;
        for (float ticks = 22000f; ticks <= 25100f; ticks += 50f) assert SkyBand.sunSide(ticks % 24000f) == 1f : ticks;
        // The orange: all of it towards the sun, 42 % to the sides, none opposite, and it never grows on the way.
        assert HazeRing.sunShare(1f) == 1f && Math.abs(HazeRing.sunShare(0f) - 0.4204f) < 1e-3f && HazeRing.sunShare(-1f) == 0f;
        for (int degrees = 1; degrees <= 180; degrees++) {
            assert HazeRing.sunShare((float) Math.cos(Math.toRadians(degrees))) <= HazeRing.sunShare((float) Math.cos(Math.toRadians(degrees - 1)));
        }
        assert angles[2] < 12f : "plains by day without the tint stays low: " + angles[2];
        // No clouds where the game has none: a fully transparent cloud colour is left alone (the End, the Nether).
        assert Sky.noClouds(GameSide.colour(1f, 1f, 1f, 0f)) && Sky.noClouds(GameSide.colour(0f, 0f, 0f, 0f));
        assert !Sky.noClouds(GameSide.colour(1f, 1f, 1f, 1f)) && !Sky.noClouds(GameSide.colour(1f, 1f, 1f, 0.01f));
        assert !Sky.noClouds(Float.valueOf(0f)) && !Sky.noClouds(GameSide.colour(0f, 0f, 0f, 1f));
        ringMesh();
        ringPipeline(args);

        double[] colour = new double[4];
        Sky.unpack(0x80FF9B00, colour);
        assert Sky.pack(colour, colour[3]) == 0x80FF9B00;
        biomeCells();
        fade();
        band(args);
        hooks();
        stars();
        System.out.println("Sky checks passed");
    }

    /** Both numbers for the clouds with light, beside Atmospherics: the clouds' own stays faint in rain, the light's does not. */
    private static void cloudNumbers() throws Exception {
        var place = new net.minecraft.world.phys.Vec3(0.5, 64, 0.5);
        for (boolean desert : new boolean[]{true, false}) {
            TestWorld.Level level = TestWorld.create(desert ? net.minecraft.world.level.biome.Biomes.DESERT : net.minecraft.world.level.biome.Biomes.PLAINS,
                (x, y, z) -> net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            level.type = GameSide.vanilla().lookupOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE)
                .getOrThrow(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD).value();
            for (float rain : new float[]{0f, 1f}) {
                Sky.choose(false, true, true);
                Sky.forget();
                assert Sky.cloudNumber() == 0 && Sky.lightNumber() == 0;
                level.setRainLevel(rain);
                Object given = Sky.apply(level, Sky.CLOUDS, GameSide.colour(1f, 1f, 1f, 0.8f), place, true);
                int alpha = Compat.argb(given) >>> 24;
                assert Sky.cloudNumber() == alpha : Sky.cloudNumber() + " " + alpha;
                assert alpha == (desert ? 19 : rain > 0 ? 132 : 64) : desert + " " + rain + " " + alpha;
                assert Sky.lightNumber() == (rain > 0 ? 132 : alpha) : desert + " " + rain + " " + Sky.lightNumber();
                // No clouds in this place: nothing is handed over from before.
                Sky.apply(level, Sky.CLOUDS, GameSide.colour(1f, 1f, 1f, 0f), place, true);
                assert Sky.cloudNumber() == 0 && Sky.lightNumber() == 0;
            }
        }
        Sky.choose(false, false, false);
    }

    private static int fill(JsonElement value, double[] out) {
        if (value.isJsonArray()) {
            for (int i = 0; i < 4; i++) out[i] = value.getAsJsonArray().get(i).getAsDouble();
            return 4;
        }
        out[0] = value.getAsDouble();
        return 1;
    }

    /**
     * A band of the ring as one list of triangles: the same order and turning sense as the fans of four corners it was
     * drawn with until 26 December 2026.
     */
    private static void ringMesh() {
        assert HazeRing.PIECES == 576;
        assert HazeRing.BAND_VERTICES == 3456;
        int[] list = HazeRing.triangleList();
        assert list.length == 3456;
        for (int piece = 0; piece < HazeRing.PIECES; piece++) {
            int first = piece * 4;
            // Vulkan's triangle fan over the vertices first .. first + 3: triangle i is (i + 1, i + 2, 0).
            for (int i = 0; i < 2; i++) {
                int at = piece * 6 + i * 3;
                assert list[at] == first + i + 1 && list[at + 1] == first + i + 2 && list[at + 2] == first
                    : "piece " + piece + ", triangle " + i;
            }
        }
        for (boolean up : new boolean[]{true, false}) {
            for (boolean oneSide : new boolean[]{true, false}) {
                float[] corners = HazeRing.corners(up, oneSide);
                assert corners.length == 576 * 4 * 4;
                double area = 0;
                for (int piece = 0; piece < HazeRing.PIECES; piece++) {
                    int at = piece * 16;
                    // Corners 0 and 1 lie on the piece's inner edge, 2 and 3 on its outer edge, on the unit cylinder.
                    for (int c = 0; c < 4; c++) {
                        float x = corners[at + c * 4], y = corners[at + c * 4 + 1], z = corners[at + c * 4 + 2];
                        float opacity = corners[at + c * 4 + 3];
                        assert Math.abs(x * x + z * z - 1.0) < 1e-6 && opacity >= 0f && opacity <= 1f;
                        assert up ? y >= 0f && y <= 1f : y <= 0f && y >= -1f;
                        if (!oneSide) assert opacity == (float) smooth(Math.abs(y)) : opacity + " at " + y;
                        else assert opacity == (float) smooth(Math.abs(y)) * HazeRing.sunShare(x) : opacity + " at " + x;
                    }
                    assert corners[at + 1] == corners[at + 5] && corners[at + 9] == corners[at + 13];
                    assert corners[at] == corners[at + 12] && corners[at + 4] == corners[at + 8];
                    area += Math.abs(corners[at + 9] - corners[at + 1]);
                }
                // 48 pieces around in each of 12 rows that together are 1 high.
                assert Math.abs(area - 48.0) < 1e-4 : area;
            }
        }
        // Seen from the middle, both bands turn the same way (so both face the camera, or neither).
        assert turn(HazeRing.corners(true, false)) == turn(HazeRing.corners(false, false));
        System.out.println("The haze ring's bands: 4 lists of 1152 triangles");
    }

    private static double smooth(double u) {
        float f = (float) u;
        return f * f * (3f - 2f * f);
    }

    /** The sign of the first triangle's normal along the line from the middle to it; all pieces of a band share it. */
    private static int turn(float[] corners) {
        int[] list = HazeRing.triangleList();
        int sign = 0;
        for (int t = 0; t < list.length; t += 3) {
            double[][] p = new double[3][3];
            for (int k = 0; k < 3; k++) for (int d = 0; d < 3; d++) p[k][d] = corners[list[t + k] * 4 + d];
            double ux = p[1][0] - p[0][0], uy = p[1][1] - p[0][1], uz = p[1][2] - p[0][2];
            double vx = p[2][0] - p[0][0], vy = p[2][1] - p[0][1], vz = p[2][2] - p[0][2];
            double nx = uy * vz - uz * vy, nz = ux * vy - uy * vx;
            double cx = (p[0][0] + p[1][0] + p[2][0]) / 3, cz = (p[0][2] + p[1][2] + p[2][2]) / 3;
            int one = (int) Math.signum(nx * cx + nz * cz);
            assert one != 0 && (sign == 0 || one == sign) : "triangle " + t / 3;
            sign = one;
        }
        return sign;
    }

    /**
     * The ring's pipeline is the game's for the sunrise glow in everything but the kind of primitive, the vertex shader and
     * the name;
     * with --shaders the game's shader compiler also has to accept it.
     */
    private static void ringPipeline(String[] args) throws Exception {
        var game = GameSide.sunset();
        var ring = HazeRing.pipeline();
        var theirs = GameSide.parts(game);
        var ours = GameSide.parts(ring);
        assert theirs.get("primitive").equals("TRIANGLE_FAN") && ours.get("primitive").equals("TRIANGLES") : theirs + " " + ours;
        assert ours.get("name").equals("atmosphere-tweaks:pipeline/haze_ring") && ours.get("vertex").equals("atmosphere-tweaks:core/haze_ring") : ours;
        assert GameSide.differences(theirs, ours).equals(java.util.Set.of("name", "vertex", "primitive")) : theirs + "\n" + ours;
        if (java.util.Arrays.asList(args).contains("--shaders")) {
            for (boolean zeroToOne : new boolean[]{false, true}) {
                GameSide.compile(ring, Path.of("src/main/resources"), zeroToOne,
                    java.util.Set.of("DynamicTransforms", "Projection"));
            }
        }
        System.out.println("The haze ring's pipeline equals the game's sunrise pipeline but for the vertex shader and triangles in place of fans");
    }

    /**
     * The blocks the mod asks for a biome when it blends between biomes lie around the place itself. (Until
     * 26 December 2026 they lay around four times the place's coordinates.) And the two facts of the game the
     * lookup rests on, read from its classes.
     */
    private static void biomeCells() throws Exception {
        double[][] places = {{-774.3, 121.0, 429.6}, {943.5, 57.2, -352.5}, {0.4, 64.0, 0.4}, {-2069.0, 65.0, 347.0}, {12345.9, 200.5, -54321.1}};
        for (double[] p : places) {
            double[] sum = new double[4];
            int[] count = {0};
            Sky.cells(new net.minecraft.world.phys.Vec3(p[0], p[1], p[2]), (x, y, z, weight) -> {
                assert weight >= 0;
                // Six grid cells of four blocks each way, around the place: never further than 14 blocks along an axis.
                assert Math.abs(x - p[0]) <= 14 && Math.abs(y - p[1]) <= 14 && Math.abs(z - p[2]) <= 14
                    : "a biome is asked " + x + " " + y + " " + z + " for the place " + p[0] + " " + p[1] + " " + p[2];
                // The middle block of a grid cell.
                assert Math.floorMod(x, 4) == 2 && Math.floorMod(y, 4) == 2 && Math.floorMod(z, 4) == 2;
                sum[0] += weight * x;
                sum[1] += weight * y;
                sum[2] += weight * z;
                sum[3] += weight;
                count[0]++;
            });
            assert count[0] == 216 : count[0];
            assert sum[3] > 0;
            // The weights are centred on the place: their middle lies within half a block of it.
            for (int i = 0; i < 3; i++) assert Math.abs(sum[i] / sum[3] - p[i]) < 0.5 : "axis " + i + ": " + sum[i] / sum[3] + " for " + p[i];
        }
        System.out.println("The blend between biomes looks at 216 blocks within 14 blocks of the place, centred on it");

        // The game's own blend divides the place by four before it asks the sampler, and asks each cell's middle block.
        boolean[] quarter = {false};
        int[] toBlock = {0}, plusTwo = {0};
        try (var in = TestSky.class.getClassLoader().getResourceAsStream("net/minecraft/world/attribute/SpatialAttributeInterpolator.class")) {
            assert in != null;
            new org.objectweb.asm.ClassReader(in).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    boolean sample = name.equals("sampleBiomes"), cell = name.startsWith("lambda$sampleBiomes$");
                    if (!sample && !cell) return null;
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        private boolean afterToBlock;

                        @Override public void visitLdcInsn(Object value) {
                            if (sample && Double.valueOf(0.25).equals(value)) quarter[0] = true;
                        }

                        @Override public void visitMethodInsn(int opcode, String owner, String called, String d, boolean itf) {
                            afterToBlock = cell && owner.equals("net/minecraft/core/QuartPos") && called.equals("toBlock");
                            if (afterToBlock) toBlock[0]++;
                        }

                        @Override public void visitInsn(int opcode) {
                            if (afterToBlock && opcode == org.objectweb.asm.Opcodes.ICONST_2) plusTwo[0]++;
                            if (opcode != org.objectweb.asm.Opcodes.ICONST_2) afterToBlock = false;
                        }
                    };
                }
            }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        }
        assert !GameSide.READS_HOOKS || quarter[0] && toBlock[0] == 3 && plusTwo[0] == 3 : quarter[0] + " " + toBlock[0] + " " + plusTwo[0];

        // The client world answers yes for every chunk, so the mod asks the chunk source.
        java.util.List<Integer> body = new java.util.ArrayList<>();
        try (var in = TestSky.class.getClassLoader().getResourceAsStream("net/minecraft/client/multiplayer/ClientLevel.class")) {
            assert in != null;
            new org.objectweb.asm.ClassReader(in).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!name.equals("hasChunk") || !descriptor.equals("(II)Z")) return null;
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override public void visitInsn(int opcode) {
                            body.add(opcode);
                        }

                        @Override public void visitMethodInsn(int opcode, String owner, String called, String d, boolean itf) {
                            body.add(-1);
                        }
                    };
                }
            }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        }
        assert body.equals(java.util.List.of(org.objectweb.asm.Opcodes.ICONST_1, org.objectweb.asm.Opcodes.IRETURN))
            : "ClientLevel.hasChunk is no longer a plain yes: " + body;
        assert net.minecraft.world.level.chunk.ChunkSource.class.getMethod("hasChunk", int.class, int.class) != null;
        System.out.println("The game divides the place by four for its biome blend; the client world's own hasChunk says yes to every chunk");
    }

    /** A value on its way to a new one: 63 % after 0.65 seconds however many steps it takes, and it arrives. */
    private static void fade() {
        long second = 1_000_000_000L;
        for (int steps : new int[]{1, 7, 13, 60}) {
            Sky.Fade fade = new Sky.Fade();
            double[] value = {100, 0, 0, 1};
            assert !fade.follow(value, 5 * second, 0.01) && value[0] == 100 : "the first value shows at once";
            for (int i = 1; i <= steps; i++) {
                value = new double[]{200, 0, 0, 1};
                assert fade.follow(value, 5 * second + Math.round(Sky.FADE_SECONDS * second * i / steps), 0.01);
            }
            assert Math.abs(value[0] - (100 + 100 * (1 - Math.exp(-1)))) < 1e-4 : steps + " steps: " + value[0];
            // Never past the target, always nearer, and there within ten seconds.
            double last = value[0];
            boolean moving = true;
            int ticks = 0;
            for (; moving && ticks < 200; ticks++) {
                value = new double[]{200, 0, 0, 1};
                moving = fade.follow(value, 5 * second + Math.round(Sky.FADE_SECONDS * second) + (ticks + 1) * second / 20, 0.01);
                assert value[0] > last && value[0] <= 200 : last + " to " + value[0];
                last = value[0];
            }
            assert !moving && value[0] == 200 : value[0];
            // A target that creeps (the time of day) is followed without a visible gap.
            for (int i = 0; i < 100; i++) {
                value = new double[]{200 + i * 0.002, 0, 0, 1};
                fade.follow(value, 30 * second + i * second / 20, 0.01);
                assert Math.abs(value[0] - (200 + i * 0.002)) <= 0.03 : i + ": " + value[0];
            }
            fade.forget();
            value = new double[]{-50, 0, 0, 0};
            assert !fade.follow(value, 40 * second, 0.01) && value[0] == -50;
        }
        System.out.println("The fade over time: 63 % after " + Sky.FADE_SECONDS + " s, whatever the number of steps");
    }

    /**
     * The horizon band's pipeline is the game's for the sky disc in everything but the shaders and the name; with
     * --shaders the game's shader compiler also has to accept it. The pictures are compared by tools/compare_sky_band.py.
     */
    private static void band(String[] args) throws Exception {
        var game = GameSide.skyDisc();
        var own = SkyBand.pipeline();
        var theirs = GameSide.parts(game);
        var ours = GameSide.parts(own);
        assert theirs.get("vertex").equals("minecraft:core/sky") && theirs.get("fragment").equals("minecraft:core/sky") : theirs;
        assert ours.get("vertex").equals("atmosphere-tweaks:core/sky_band") && ours.get("fragment").equals("atmosphere-tweaks:core/sky_band") : ours;
        assert GameSide.differences(theirs, ours).equals(java.util.Set.of("name", "vertex", "fragment")) : theirs + "\n" + ours;
        // Switched off, or not switched on yet: the game's.
        assert SkyBand.select(game) == game && SkyBand.selectOrVanilla(game) == game && SkyBand.offset() == null;
        assert SkyBand.transform("DynamicTransforms", game, own, false) == game;
        assert SkyBand.transform("DynamicTransforms", game, null, true) == game;
        assert SkyBand.transform("Other", game, own, true) == game;
        assert SkyBand.transform("DynamicTransforms", game, own, true) == own;
        if (java.util.Arrays.asList(args).contains("--shaders")) {
            for (boolean zeroToOne : new boolean[]{false, true}) {
                GameSide.compile(own, Path.of("src/main/resources"), zeroToOne, java.util.Set.of("DynamicTransforms", "Projection", "Fog"));
            }
        }
        // The hours of the red band, by hand from the pack's atmosphere_horizon.glsl.
        for (float t : new float[]{0, 6000, 11999, 12000, 13500, 13501, 18000, 22000, 23500, 23999}) assert SkyBand.redTime(t) == 0 : t;
        for (float t : new float[]{12375, 12700, 13125, 22375, 22700, 23125}) assert SkyBand.redTime(t) == 1 : t;
        assert Math.abs(SkyBand.redTime(12187.5f) - 0.675f) < 1e-6 && Math.abs(SkyBand.redTime(23312.5f) - 0.675f) < 1e-6;
        System.out.println("The horizon band's pipeline equals the game's sky disc pipeline but for its shaders");
    }

    /** What the hooks in SkyRendererMixin hold on to, counted in the game's class. */
    private static void hooks() throws Exception {
        Map<String, Integer> found = new java.util.TreeMap<>();
        try (var in = TestSky.class.getClassLoader().getResourceAsStream("net/minecraft/client/renderer/SkyRenderer.class")) {
            assert in != null;
            new org.objectweb.asm.ClassReader(in).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                    if (!method.equals("renderSkyDisc") && !method.equals("renderStars")) return null;
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode, String owner, String name, String d, boolean itf) {
                            found.merge(method + " L" + owner + ";" + name + d, 1, Integer::sum);
                        }

                        @Override public void visitFieldInsn(int opcode, String owner, String name, String d) {
                            if (opcode == org.objectweb.asm.Opcodes.GETFIELD) found.merge(method + " L" + owner + ";" + name + ":" + d, 1, Integer::sum);
                        }
                    };
                }
            }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        }
        // The hooks' own targets, read from the compiled mixin: method, target, and how often it must be there.
        var checked = new java.util.HashSet<String>();
        try (var in = TestSky.class.getClassLoader().getResourceAsStream("io/github/hiveko/atmospheretweaks/mixin/SkyRendererMixin.class")) {
            assert in != null;
            new org.objectweb.asm.ClassReader(in).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access, String handler, String descriptor, String signature, String[] exceptions) {
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override public org.objectweb.asm.AnnotationVisitor visitAnnotation(String type, boolean visible) {
                            String[] method = {null}, target = {null};
                            return new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                @Override public org.objectweb.asm.AnnotationVisitor visitArray(String name) {
                                    var outer = this;
                                    return new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                        @Override public void visit(String n, Object value) {
                                            if (name.equals("method")) method[0] = (String) value;
                                        }

                                        @Override public org.objectweb.asm.AnnotationVisitor visitAnnotation(String n, String d) {
                                            return outer.visitAnnotation(n, d);
                                        }
                                    };
                                }

                                @Override public org.objectweb.asm.AnnotationVisitor visitAnnotation(String n, String d) {
                                    return new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                        @Override public void visit(String name, Object value) {
                                            if (name.equals("target")) target[0] = (String) value;
                                        }
                                    };
                                }

                                @Override public void visitEnd() {
                                    if (!"renderSkyDisc".equals(method[0]) && !"renderStars".equals(method[0])) return;
                                    Integer times = found.get(method[0] + " " + target[0]);
                                    int expected = target[0].contains("starIndexCount") ? 2 : 1;
                                    assert times != null && times == expected : handler + ": " + method[0] + " " + target[0] + " is there " + times + " times";
                                    if (!checked.add(handler)) throw new AssertionError("Repeated hook " + handler);
                                }
                            };
                        }
                    };
                }
            }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        }
        assert checked.equals(java.util.Set.of("atmosphereTweaks$skyBandValues", "atmosphereTweaks$skyBand",
            "atmosphereTweaks$bindBand", "atmosphereTweaks$stars", "atmosphereTweaks$starIndices")) : checked;
        System.out.println("The five hooks on the sky disc and the stars find their places in the game's class");
    }

    /**
     * The star field: with the game's number of rolls and size it is, byte for byte, the one the game builds itself
     * (its own method, run with a stand-in for the graphics card). With the pack's numbers the game's stars are all
     * there at 70 % of their size, and the rest come after them.
     */
    private static void stars() throws Exception {
        java.nio.ByteBuffer[] game = {null};
        int gameIndices;
        try (var card = GameSide.standIn(data -> game[0] = java.nio.ByteBuffer.allocate(data.remaining()).put(data.duplicate()).flip())) {
            Object renderer = TestWorld.blank(net.minecraft.client.renderer.SkyRenderer.class);
            var build = net.minecraft.client.renderer.SkyRenderer.class.getDeclaredMethod("buildStars");
            build.setAccessible(true);
            build.invoke(renderer);
            var count = net.minecraft.client.renderer.SkyRenderer.class.getDeclaredField("starIndexCount");
            count.setAccessible(true);
            gameIndices = count.getInt(renderer);
        }
        assert game[0] != null && gameIndices > 0;
        java.nio.ByteBuffer same = field(1500, 1f), own = field(StarField.ROLLS, StarField.SIZE);
        assert same.equals(game[0]) : "the game's star field is built another way than the mod's";
        int stars = own.remaining() / 48, gameStars = game[0].remaining() / 48;
        assert gameIndices == gameStars * 6 : gameIndices + " indices for " + gameStars + " stars";
        assert stars > 1.9 * gameStars && stars < 2.1 * gameStars : stars + " and " + gameStars;
        java.nio.FloatBuffer a = game[0].order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(), b = own.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
        for (int star = 0; star < stars; star++) {
            double[] middle = new double[3];
            double size = size(b, star, middle);
            assert size > 2 * 0.15 * 0.7 - 1e-4 && size < 2 * 0.25 * 0.7 + 1e-4 : size;
            assert Math.abs(Math.sqrt(middle[0] * middle[0] + middle[1] * middle[1] + middle[2] * middle[2]) - 100) < 1e-3;
            if (star >= gameStars) continue;
            double[] there = new double[3];
            assert Math.abs(size(a, star, there) * 0.7 - size) < 1e-4;
            for (int i = 0; i < 3; i++) assert Math.abs(there[i] - middle[i]) < 1e-4;
        }
        System.out.println("Stars: " + stars + " (the game: " + gameStars + ", all of them kept), each at 70 % of its size; the way they are built is the game's");
    }

    private static java.nio.ByteBuffer field(int rolls, float size) {
        try (var bytes = com.mojang.blaze3d.vertex.ByteBufferBuilder.exactlySized(rolls * 48); var mesh = StarField.mesh(bytes, rolls, size)) {
            java.nio.ByteBuffer data = mesh.vertexBuffer();
            assert mesh.drawState().indexCount() == data.remaining() / 48 * 6;
            return java.nio.ByteBuffer.allocate(data.remaining()).put(data.duplicate()).flip();
        }
    }

    /** The length of a star's side; its middle goes to middle. */
    private static double size(java.nio.FloatBuffer vertices, int star, double[] middle) {
        double length = 0;
        for (int i = 0; i < 3; i++) {
            for (int corner = 0; corner < 4; corner++) middle[i] += vertices.get(star * 12 + corner * 3 + i) / 4.0;
            double side = vertices.get(star * 12 + 3 + i) - vertices.get(star * 12 + i);
            length += side * side;
        }
        return Math.sqrt(length);
    }
}
