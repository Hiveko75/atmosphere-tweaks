package io.github.hiveko.atmospheretweaks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeLayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.GaussianSampler;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sky, fog and cloud colours, fog distances and star brightness per biome, by time of day and weather: the
 * resource pack's formulas, one per biome and value, read from assets/atmosphere-tweaks/atmosphere/sky.json (made by
 * tools/make_sky_table.py from the pack's biome files). The mod adds one last layer per value to the game's own
 * environment attributes and blends between biomes as the game does with its own values. On top of that, what the
 * camera sees follows a new value over a moment ({@link Fade}).
 */
public final class Sky {
    private static final Identifier TABLE = Identifier.parse("atmosphere-tweaks:atmosphere/sky.json");
    // Whether the table is used is the setting "Sky, fog and colours" (Settings.skyAndFog); the table itself is
    // always there.

    /** The values, in the order of the table file. */
    static final int SKY = 0, FOG = 1, FOG_START = 2, FOG_END = 3, STARS = 4, SUNRISE = 5, CLOUDS = 6, VALUES = 7;
    /**
     * One more place in a biome's row: the cloud colour whose alpha the light on the clouds reads the rain from. It is
     * the one the clouds have, except in the desert, the badlands and the eroded badlands: there the clouds stay faint
     * in rain and the light goes out in it all the same ("cloud_light" in the table file).
     */
    static final int LIGHT = VALUES;
    /** Two more values on their way over time: the evening's fog colour and glow for the clouds ({@link CloudFog}). */
    private static final int CLOUD_FOG = VALUES + 1, CLOUD_GLOW = VALUES + 2;
    static final String[] NAMES = {"sky_color", "fog_color", "fog_start_distance", "fog_end_distance", "star_brightness",
        "sunrise_sunset_color", "cloud_color"};

    private static final int CONST = 0, COLOUR = 1, V = 2, TIME = 3, RAIN = 4, ADD = 5, SUB = 6, MUL = 7, DIV = 8, MOD = 9,
        NEG = 10, MIN = 11, MAX = 12, CLAMP = 13, LERP = 14, LERP_COLOUR = 15, SMOOTHSTEP = 16, WITH_ALPHA = 17,
        ALPHA = 18, TIMES_COLOUR = 19;
    private static final Map<String, Integer> OPS = Map.ofEntries(Map.entry("v", V), Map.entry("time", TIME),
        Map.entry("rain", RAIN), Map.entry("+", ADD), Map.entry("-", SUB), Map.entry("*", MUL), Map.entry("/", DIV),
        Map.entry("%", MOD), Map.entry("neg", NEG), Map.entry("min", MIN), Map.entry("max", MAX),
        Map.entry("clamp", CLAMP), Map.entry("lerp", LERP), Map.entry("lerpColor", LERP_COLOUR),
        Map.entry("smoothstep", SMOOTHSTEP), Map.entry("withAlpha", WITH_ALPHA), Map.entry("alpha", ALPHA),
        Map.entry("timesColor", TIMES_COLOUR));

    /**
     * One formula as steps: operands first, then the operation. A number sits in the first of an entry's four
     * places; a colour fills all four (red, green, blue, alpha, each from 0 to 1; a colour written as #RRGGBB has
     * alpha 0 until a step sets it).
     */
    static final class Program {
        private final int[] ops;
        private final double[] numbers;
        private final int depth;

        Program(JsonArray steps) {
            ops = new int[steps.size()];
            List<Double> pool = new ArrayList<>();
            int height = 0, highest = 0;
            for (int i = 0; i < ops.length; i++) {
                var step = steps.get(i).getAsJsonPrimitive();
                if (step.isNumber()) {
                    ops[i] = CONST;
                    pool.add(step.getAsDouble());
                } else if (step.getAsString().startsWith("#")) {
                    int rgb = Integer.parseInt(step.getAsString().substring(1), 16);
                    ops[i] = COLOUR;
                    pool.add((rgb >> 16 & 255) / 255.0);
                    pool.add((rgb >> 8 & 255) / 255.0);
                    pool.add((rgb & 255) / 255.0);
                } else {
                    Integer op = OPS.get(step.getAsString());
                    if (op == null) throw new IllegalArgumentException("unknown step " + step);
                    ops[i] = op;
                }
                height += switch (ops[i]) {
                    case CONST, COLOUR, V, TIME, RAIN -> 1;
                    case NEG, ALPHA -> 0;
                    case CLAMP, LERP, LERP_COLOUR, SMOOTHSTEP -> -2;
                    default -> -1;
                };
                if (height < 1) throw new IllegalArgumentException("a step without its operands at " + i);
                highest = Math.max(highest, height);
            }
            if (height != 1) throw new IllegalArgumentException("steps leave " + height + " values");
            numbers = new double[pool.size()];
            for (int i = 0; i < numbers.length; i++) numbers[i] = pool.get(i);
            depth = highest;
        }

        /**
         * Works the formula out. time: ticks into the day, 0 to 23999. rain: half the rain level plus half the
         * thunder level. v: the value the game had (a number in v[0], or a colour). The result goes to out.
         */
        void run(double time, double rain, double[] v, double[] out) {
            double[] s = new double[depth * 4];
            int top = -4, n = 0;
            for (int op : ops) {
                switch (op) {
                    case CONST -> s[top += 4] = numbers[n++];
                    case COLOUR -> {
                        top += 4;
                        s[top] = numbers[n++];
                        s[top + 1] = numbers[n++];
                        s[top + 2] = numbers[n++];
                        s[top + 3] = 0;
                    }
                    case V -> {
                        top += 4;
                        System.arraycopy(v, 0, s, top, 4);
                    }
                    case TIME -> s[top += 4] = time;
                    case RAIN -> s[top += 4] = rain;
                    case NEG -> s[top] = -s[top];
                    case ALPHA -> s[top] = s[top + 3];
                    case ADD -> s[top -= 4] += s[top + 4];
                    case SUB -> s[top -= 4] -= s[top + 4];
                    case MUL -> s[top -= 4] *= s[top + 4];
                    case DIV -> s[top -= 4] /= s[top + 4];
                    case MOD -> {
                        top -= 4;
                        s[top] = s[top] - s[top + 4] * Math.floor(s[top] / s[top + 4]);
                    }
                    case MIN -> {
                        top -= 4;
                        s[top] = Math.min(s[top], s[top + 4]);
                    }
                    case MAX -> {
                        top -= 4;
                        s[top] = Math.max(s[top], s[top + 4]);
                    }
                    case WITH_ALPHA -> {
                        top -= 4;
                        s[top + 3] = s[top + 4];
                    }
                    case TIMES_COLOUR -> {
                        top -= 4;
                        for (int i = 0; i < 4; i++) s[top + i] *= s[top + 4 + i];
                    }
                    case CLAMP -> {
                        top -= 8;
                        s[top] = Math.max(s[top + 4], Math.min(s[top + 8], s[top]));
                    }
                    case LERP -> {
                        top -= 8;
                        s[top] = s[top] + (s[top + 4] - s[top]) * s[top + 8];
                    }
                    case LERP_COLOUR -> {
                        top -= 8;
                        double t = Math.clamp(s[top + 8], 0, 1);
                        for (int i = 0; i < 4; i++) s[top + i] += (s[top + 4 + i] - s[top + i]) * t;
                    }
                    case SMOOTHSTEP -> {
                        top -= 8;
                        double t = Math.clamp((s[top + 8] - s[top]) / (s[top + 4] - s[top]), 0, 1);
                        s[top] = t * t * (3 - 2 * t);
                    }
                    default -> throw new IllegalStateException();
                }
            }
            System.arraycopy(s, 0, out, 0, 4);
        }
    }

    /** For each biome with formulas: one program per value, or null where the game's value stays. */
    static final class Table {
        final Map<String, Program[]> biomes = new HashMap<>();
    }

    private static Map<String, Table> tables = Map.of();
    private static volatile Table active;
    private static final IdentityHashMap<Biome, Program[]> known = new IdentityHashMap<>();
    private static final Program[] NONE = new Program[VALUES + 1];
    /** The rain number for the light on the clouds, 1 to 255 as in clouds_lit.vsh, or 0 while there is none. */
    private static volatile int lightNumber;
    /** What the camera sees of the fog colour and of the glow, each followed by what the clouds should have of it. */
    private static volatile double[] eveningFog, eveningGlow;

    // The last look at the biomes around a place: all values of one frame are asked for at the same place.
    private static Level sampledLevel;
    private static Vec3 sampledAt;
    private static long sampledTick = Long.MIN_VALUE;
    private static boolean sampledBlended;
    private static Table sampledTable;
    private static Program[][] sources = new Program[8][];
    private static double[] weights = new double[8];
    private static int sourceCount;
    /** Whether every chunk of that look had arrived. */
    private static boolean sampledWhole;

    /**
     * Seconds after which a value that the camera sees has gone 63 % of the way to its new one (95 % after three
     * times that). Polytone fades its values over time as well, by a setting of its own whose length is not known
     * here; this is the length Vanilla Finest's settings for the mod Atmospherics use for the same change
     * (transitionColorTau and transitionDistanceTau, 0.649).
     */
    static final double FADE_SECONDS = 0.65;

    /** A value on its way to the one it should have: a number, or a colour's four parts. */
    static final class Fade {
        private final double[] now = new double[4];
        private boolean started;
        private long at;

        void forget() {
            started = false;
        }

        /**
         * Moves towards the target and writes the place reached into it. The first target is taken at once. Where
         * the rest of the way is too small to see ({@code close}), the target itself is reached.
         *
         * @return true while the value is still on its way
         */
        boolean follow(double[] target, long nanos, double close) {
            double share = started ? 1 - Math.exp(-Math.max(0, nanos - at) / 1.0e9 / FADE_SECONDS) : 1;
            started = true;
            at = nanos;
            boolean moving = false;
            for (int i = 0; i < 4; i++) {
                double left = (target[i] - now[i]) * (1 - share);
                if (Math.abs(left) > close) moving = true;
                now[i] = target[i] - left;
            }
            if (!moving) System.arraycopy(target, 0, now, 0, 4);
            else System.arraycopy(now, 0, target, 0, 4);
            return moving;
        }
    }

    private static final Fade[] fades = new Fade[VALUES + 3];
    /** Only while "Sky, fog and colours" is on; without it the colours are the game's and change as the game does it. */
    private static volatile boolean fading;
    private static Level fadeLevel;

    static {
        for (int i = 0; i < fades.length; i++) fades[i] = new Fade();
    }

    private Sky() {}

    /** Reads the table file again. Without it the game's own values stay. */
    static void reload(ResourceManager resources) {
        try (Reader in = resources.getResourceOrThrow(TABLE).openAsReader()) {
            tables = read(JsonParser.parseReader(in).getAsJsonObject());
        } catch (Exception e) {
            tables = Map.of();
            AtmosphereTweaks.LOG.warn("The sky table {} could not be read: the game's own sky, fog and cloud colours stay", TABLE, e);
        }
        forget();
    }

    static Map<String, Table> read(JsonObject file) {
        JsonArray names = file.getAsJsonArray("attributes");
        if (names.size() != VALUES) throw new IllegalArgumentException("the table has " + names.size() + " values");
        for (int i = 0; i < VALUES; i++) {
            if (!NAMES[i].equals(names.get(i).getAsString())) throw new IllegalArgumentException("value " + i + " is " + names.get(i));
        }
        List<Program> programs = programs(file);
        Map<String, Table> out = new HashMap<>();
        for (var entry : file.getAsJsonObject("tables").entrySet()) {
            Table table = new Table();
            for (var biome : entry.getValue().getAsJsonObject().entrySet()) {
                Program[] row = new Program[VALUES + 1];
                for (int i = 0; i < VALUES; i++) {
                    JsonElement index = biome.getValue().getAsJsonObject().get(NAMES[i]);
                    if (index != null) row[i] = programs.get(index.getAsInt());
                }
                JsonElement light = biome.getValue().getAsJsonObject().get("cloud_light");
                row[LIGHT] = light != null ? programs.get(light.getAsInt()) : row[CLOUDS];
                table.biomes.put(biome.getKey(), row);
            }
            out.put(entry.getKey(), table);
        }
        return out;
    }

    static List<Program> programs(JsonObject file) {
        List<Program> programs = new ArrayList<>();
        for (JsonElement steps : file.getAsJsonArray("programs")) programs.add(new Program(steps.getAsJsonArray()));
        return programs;
    }

    /** For the checks: the tables as read from a file. */
    static void use(Map<String, Table> read) {
        tables = read;
        active = null;
        forget();
    }

    static Table chosen() {
        return active;
    }

    /**
     * Picks the table for the settings. sky: "Sky, fog and colours" is on. clouds: the mod's cloud shaders are in
     * use and read the rain number from the cloud colour. light: the light on the clouds is on.
     */
    static void choose(boolean sky, boolean clouds, boolean light) {
        Table next = sky ? tables.get(clouds ? "sky" : "sky_plain_clouds") : light && clouds ? tables.get("cloud_rain") : null;
        fading = sky;
        if (next != active) {
            active = next;
            forget();
        }
    }

    static boolean active() {
        return active != null;
    }

    private static synchronized void forget() {
        known.clear();
        sampledLevel = null;
        sampledAt = null;
        lightNumber = 0;
        eveningFog = eveningGlow = null;
        // A setting or a resource pack changed: the new values show at once.
        for (Fade fade : fades) fade.forget();
    }

    /** Called by the mixin when the game has put together a client world's own layers. */
    public static void addLayers(EnvironmentAttributeSystem.Builder builder, Level level) {
        add(builder, level, EnvironmentAttributes.SKY_COLOR, SKY);
        add(builder, level, EnvironmentAttributes.FOG_COLOR, FOG);
        add(builder, level, EnvironmentAttributes.FOG_START_DISTANCE, FOG_START);
        add(builder, level, EnvironmentAttributes.FOG_END_DISTANCE, FOG_END);
        add(builder, level, EnvironmentAttributes.STAR_BRIGHTNESS, STARS);
        add(builder, level, EnvironmentAttributes.SUNRISE_SUNSET_COLOR, SUNRISE);
        add(builder, level, EnvironmentAttributes.CLOUD_COLOR, CLOUDS);
    }

    private static <T> void add(EnvironmentAttributeSystem.Builder builder, Level level, EnvironmentAttribute<T> attribute, int value) {
        if (!attribute.isPositional()) {
            AtmosphereTweaks.LOG.warn("The game's value {} does not depend on the place; the mod leaves it alone", NAMES[value]);
            return;
        }
        EnvironmentAttributeLayer.Positional<T> layer = (base, place, interpolator) -> apply(level, value, base, place, interpolator != null);
        builder.addPositionalLayer(attribute, layer);
    }

    @SuppressWarnings("unchecked")
    static synchronized <T> T apply(Level level, int value, T base, Vec3 place, boolean blended) {
        Table table = active;
        if (table == null || base == null) return base;
        if (value == CLOUDS && noClouds(base)) {
            if (blended) {
                fades[CLOUDS].forget();
                fades[LIGHT].forget();
                lightNumber = 0;
            }
            return base;
        }
        try {
            look(level, table, place, blended);
            boolean any = false;
            for (int i = 0; i < sourceCount; i++) any |= sources[i][value] != null;
            if (!any && !blended) return base;

            double[] v = new double[4], one = new double[4], sum = new double[4];
            if (base instanceof Float number) {
                v[0] = number;
            } else if (base instanceof Vector4fc) {
                unpack(ARGB.colorFromVector4f((Vector4fc) base), v);
            } else if (base instanceof Vector3fc) {
                unpack(ARGB.colorFromVector3f((Vector3fc) base), v);
            } else {
                return base;
            }
            double time = Math.floorMod(level.getDefaultClockTime(), 24000L);
            double rain = 0.5 * level.getRainLevel(1f) + 0.5 * level.getThunderLevel(1f);
            if (value == CLOUDS && blended) {
                mix(LIGHT, time, rain, v, one, sum);
                if (fading) fade(level, LIGHT, sum);
                lightNumber = channel(sum[3]);
            }
            double[] evening = null;
            if (blended && (value == FOG || value == SUNRISE)) {
                int parts = value == FOG ? 3 : 4;
                evening = new double[2 * parts];
                mix(value, CloudFog.morning(time), rain, v, one, sum);
                if (fading) fade(level, value == FOG ? CLOUD_FOG : CLOUD_GLOW, sum);
                System.arraycopy(sum, 0, evening, parts, parts);
            }
            mix(value, time, rain, v, one, sum);
            // Only what the camera sees is blended (it is the one that hands over the game's biome blend).
            boolean moving = blended && fading && fade(level, value, sum);
            if (evening != null) {
                System.arraycopy(sum, 0, evening, 0, evening.length / 2);
                if (value == FOG) eveningFog = evening;
                else eveningGlow = evening;
            }
            if (!any && !moving) return base;
            if (base instanceof Float) return (T) Float.valueOf((float) sum[0]);
            // A colour of the sky or the fog has no alpha of its own.
            if (base instanceof Vector4fc) return (T) ARGB.vector4fFromARGB32(pack(sum, sum[3]));
            return (T) ARGB.vector3fFromRGB24(pack(sum, 0) & 0xFFFFFF);
        } catch (RuntimeException e) {
            active = null;
            lightNumber = 0;
            eveningFog = eveningGlow = null;
            AtmosphereTweaks.LOG.error("Working out the sky and fog colours failed. The game's own values are used until the settings change", e);
            return base;
        }
    }

    /** Works out a value in every biome around the place and puts them together by their weights. */
    private static void mix(int value, double time, double rain, double[] v, double[] one, double[] sum) {
        java.util.Arrays.fill(sum, 0);
        double total = 0;
        for (int i = 0; i < sourceCount; i++) {
            Program program = sources[i][value];
            if (program == null) System.arraycopy(v, 0, one, 0, 4);
            else program.run(time, rain, v, one);
            for (int c = 0; c < 4; c++) sum[c] += one[c] * weights[i];
            total += weights[i];
        }
        for (int c = 0; c < 4; c++) sum[c] /= total;
    }

    /** See {@link #lightNumber}. */
    static int lightNumber() {
        return lightNumber;
    }

    /** The fog colour of this tick (three numbers) and the one for the clouds; null while there is none. */
    static double[] eveningFog() {
        return eveningFog;
    }

    /** The sunrise and sunset colour of this tick (four numbers) and the one for the clouds; null while there is none. */
    static double[] eveningGlow() {
        return eveningGlow;
    }

    /** Lets a value follow its target over time; false when it is there. A world's first values show at once. */
    private static boolean fade(Level level, int value, double[] target) {
        if (level != fadeLevel) {
            fadeLevel = level;
            for (Fade fade : fades) fade.forget();
        }
        // While the first chunks are still on their way there is nothing to start from.
        if (!fades[value].started && !sampledWhole) return false;
        // Too small to see: a hundredth of a block of fog distance, a quarter of a step of an 8-bit colour.
        double close = value == FOG_START || value == FOG_END ? 0.01 : 0.25 / 255;
        return fades[value].follow(target, System.nanoTime(), close);
    }

    /**
     * True where the game has no clouds: it draws them only while the cloud colour is not fully transparent
     * (LevelExtractor, read in 26.4.1), and outside the Overworld it is. There the mod leaves the cloud colour
     * alone, whatever biome lies at the place. Without this, an Overworld biome in the End or the Nether (a map
     * whose builder painted biomes there) got the mod's cloud colour and with it clouds.
     */
    static boolean noClouds(Object base) {
        return base instanceof Vector4fc colour && ARGB.alpha(ARGB.colorFromVector4f(colour)) == 0;
    }

    static void unpack(int argb, double[] out) {
        out[0] = (argb >> 16 & 255) / 255.0;
        out[1] = (argb >> 8 & 255) / 255.0;
        out[2] = (argb & 255) / 255.0;
        out[3] = (argb >>> 24) / 255.0;
    }

    static int pack(double[] colour, double alpha) {
        return channel(alpha) << 24 | channel(colour[0]) << 16 | channel(colour[1]) << 8 | channel(colour[2]);
    }

    private static int channel(double value) {
        return (int) Math.round(Math.clamp(value, 0, 1) * 255);
    }

    /** Which biomes lie around the place, and how much each counts: the game's own blend between biomes. */
    private static void look(Level level, Table table, Vec3 place, boolean blended) {
        long tick = level.getGameTime();
        if (level == sampledLevel && table == sampledTable && tick == sampledTick && blended == sampledBlended && place.equals(sampledAt)) return;
        sampledLevel = level;
        sampledTable = table;
        sampledTick = tick;
        sampledBlended = blended;
        sampledAt = place;
        sourceCount = 0;
        sampledWhole = true;
        boolean overworldSky = level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (!blended) {
            at.set((int) Math.floor(place.x), (int) Math.floor(place.y), (int) Math.floor(place.z));
            count(table, level, at, overworldSky, 1);
            return;
        }
        cells(place, (x, y, z, weight) -> {
            at.set(x, y, z);
            count(table, level, at, overworldSky, weight);
        });
    }

    /** A block the blend between biomes looks at, and how much it counts. */
    interface Cell {
        void accept(int x, int y, int z, double weight);
    }

    /**
     * The blocks the game looks at when it blends a value between the biomes around a place, as
     * SpatialAttributeInterpolator.sampleBiomes does it (read in 26.4.1): biomes lie on a grid of four blocks, so
     * the place is first divided by four, the sampler then names grid cells around it, and each cell is asked at
     * its middle block (four times its number, plus two).
     *
     * <p>Until 26 December 2026 the place went to the sampler undivided. The cells it named were then taken for
     * grid cells all the same and multiplied by four, so the mod asked for the biomes at four times the player's
     * coordinates. Away from the world's middle no chunk is loaded there, the game answers plains for such a
     * place, and the mod drew the sky, fog and clouds of plains in every biome.
     */
    static void cells(Vec3 place, Cell cell) {
        GaussianSampler.sample(place.scale(0.25), (x, y, z, weight) ->
            cell.accept(QuartPos.toBlock(x) + 2, QuartPos.toBlock(y) + 2, QuartPos.toBlock(z) + 2, weight));
    }

    /**
     * True when the chunk has arrived. Asked of the chunk source: the client world's own hasChunk answers yes
     * for every chunk (ClientLevel.hasChunk, read in 26.4.1), so it cannot tell.
     */
    static boolean arrived(Level level, int chunkX, int chunkZ) {
        return level.getChunkSource().hasChunk(chunkX, chunkZ);
    }

    /**
     * The row a biome's values are taken from in a dimension: its own, except that a biome of the Overworld (one
     * with a sky colour) counts for nothing in a dimension without the Overworld's sky. Its colours follow the
     * time of day, and the End and the Nether have none. Such a biome can lie there because a map's builder
     * painted it, and the game names plains for every chunk that has not arrived yet.
     */
    static Program[] rowIn(Program[] row, boolean overworldSky) {
        return row == null || (!overworldSky && row[SKY] != null) ? NONE : row;
    }

    private static void count(Table table, Level level, BlockPos at, boolean overworldSky, double weight) {
        Program[] row;
        // A chunk that has not arrived yet has no biome of its own (the game says plains): the game's values stay.
        if (!arrived(level, at.getX() >> 4, at.getZ() >> 4)) {
            row = NONE;
            sampledWhole = false;
        } else {
            Holder<Biome> biome = level.getBiome(at);
            row = known.get(biome.value());
            if (row == null) {
                row = biome.unwrapKey().map(key -> table.biomes.get(key.identifier().toString())).orElse(NONE);
                known.put(biome.value(), row);
            }
            row = rowIn(row, overworldSky);
        }
        for (int i = 0; i < sourceCount; i++) {
            if (sources[i] == row) {
                weights[i] += weight;
                return;
            }
        }
        if (sourceCount == sources.length) {
            sources = java.util.Arrays.copyOf(sources, sourceCount * 2);
            weights = java.util.Arrays.copyOf(weights, sourceCount * 2);
        }
        sources[sourceCount] = row;
        weights[sourceCount++] = weight;
    }
}
