package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The haze ring: a soft band of colour around the horizon, per biome, from the resource packs'
 * the mod's own file ({@code assets/atmosphere-tweaks/atmosphere/haze.json}, used while "Sky, fog and colours" is on)
 * and from {@code assets/sky-fade/haze.json} of resource packs on top of it ({@link HazeSettings}).
 * It came from Presentation Tweaks' sky fade, which drew it until 25 December 2026.
 *
 * <p>The ring is part of the sky picture the game's Improved Fog fades the terrain into. It is drawn as the game
 * draws its sunrise glow (coloured triangles, blended, no depth), on a cylinder around the camera; the
 * vertex shader sets the band heights, so the meshes are made once. In the red dusk and dawn the ring stands high
 * towards the sun and low opposite it, and the orange turns into the red over the whole half circle in between. Not drawn while an Iris shader pack is
 * in use (the shader pack draws its own sky), and left to the mod Atmospherics while that is installed.
 *
 * <p>After sunset the red goes and the biome's night colour comes. The game's fog keeps its sunset glow longer than
 * that, on the side of the sun; until it is gone the ring has the same share of it ({@link SunsetGlow}). Without it the
 * ring stood as a purple stripe between the red fog above and below it (seen by Hiveko, 30 December 2026).
 *
 * <p>Each band is one list of triangles and one draw call: two calls a frame, four while the twilight tint is on.
 * Until 26 December 2026 every piece of a band was a triangle fan with a draw call of its own, through the game's
 * sunrise pipeline: 96 or 192 calls a frame, which cost about 12 ms a frame on a Mac (Vulkan over Metal, which has
 * no fans).
 */
public final class HazeRing {
    /** Enough of them that the curve of the top edge has no corners to see. */
    private static final int SEGMENTS = 48;
    /** Enough of them that the curve of the opacity has no corners to see either (3 until test build 22). */
    private static final int ROWS = 12;
    /** The four-cornered pieces of a band, and the corners of one in the order of its two triangles. */
    static final int PIECES = SEGMENTS * ROWS;
    /** As a triangle fan over the corners 0 1 2 3 gives them: 1 2 0 and 2 3 0. */
    static final int[] TRIANGLES = {1, 2, 0, 2, 3, 0};
    static final int BAND_VERTICES = PIECES * TRIANGLES.length;
    private static final float RADIUS = 50f;
    private static final long BIOME_MS = 250;
    private static final long PACKS_MS = 1000;

    private static final HazeState STATE = new HazeState();
    private static HazeSettings settings = new HazeSettings();
    private static int packsKey;
    private static long packsCheckedAt;

    private static float fogR = 0.7f, fogG = 0.8f, fogB = 1f;
    private static String biome;
    private static long biomeCheckedAt;
    /** Time of day in ticks, 0 to 24000 (0 = sunrise). */
    private static float dayTicks;
    private static float rain;
    private static float thunder;
    /** The ring's colour on this frame, with the sunset glow in it. */
    private static float[] shown = new float[3];
    private static Object lastLevel;
    private static long lastFrame;

    /** Band going up from its clear edge (y = 0) to its solid one (y = 1), and the same going down (to y = -1). */
    private static GpuBuffer bandUp;
    private static GpuBuffer bandDown;
    /** The same two bands, strongest towards +x, the sun, and fading to nothing opposite it (the twilight colour). */
    private static GpuBuffer sideUp;
    private static GpuBuffer sideDown;
    private static boolean failed;

    private HazeRing() {}

    /** Made on first use, so that the class can be loaded without a running game. */
    static RenderPipeline pipeline() {
        return PipelineHolder.INSTANCE;
    }

    private static final class PipelineHolder {
        private static final RenderPipeline INSTANCE = Pipelines.hazeRing();
    }

    /** The fog colour, the time, the weather and the biome of this frame. */
    private static void frame(Camera camera, ClientLevel level, Vector4f fogColor) {
        fogR = fogColor.x();
        fogG = fogColor.y();
        fogB = fogColor.z();
        dayTicks = (float) (Compat.time(level) % 24000L);
        rain = Math.max(0f, Math.min(1f, level.getRainLevel(1f)));
        thunder = Math.max(0f, Math.min(1f, level.getThunderLevel(1f)));
        // skipcq: JAVA-E1053
        if (level != lastLevel) {
            lastLevel = level;
            biome = null;
            biomeCheckedAt = 0;
            STATE.reset();
        }
        long now = System.currentTimeMillis();
        if (now - biomeCheckedAt >= BIOME_MS) {
            biomeCheckedAt = now;
            biome = level.getBiome(BlockPos.containing(Compat.place(camera))).unwrapKey()
                    .map(key -> key.identifier().toString()).orElse(null);
        }
    }

    /** Whether the mod draws the ring at all: switched on, not failed, and not left to another mod. */
    static boolean wanted() {
        // skipcq: JAVA-W1060
        return !failed && AtmosphereTweaks.settings().hazeRing && !AtmosphereTweaks.atmosphericsInstalled()
            && !AtmosphereTweaks.olderPresentationTweaks();
    }

    /**
     * Draws the haze ring into the sky pass. {@code sunAngle} in radians, 0 at noon; {@code fogColor} is the fog
     * colour the game hands to its own sky drawing.
     */
    public static void draw(RenderPass pass, float sunAngle, Vector4f fogColor) {
        List<Band> bands = plan(sunAngle, fogColor);
        if (!bands.isEmpty()) paint(pass, bands);
    }

    /** The same where each part of the sky has a pass of its own (26.2 and older): this one adds the ring's. */
    public static void draw(RenderTarget target, float sunAngle, Vector4f fogColor) {
        // The values are written before the pass is open; inside one those versions refuse it.
        List<Band> bands = plan(sunAngle, fogColor);
        if (bands.isEmpty()) return;
        try (RenderPass pass = Compat.pass(RenderSystem.getDevice().createCommandEncoder(), "Atmosphere Tweaks haze ring", target)) {
            paint(pass, bands);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /** A band to draw: its mesh and its values. */
    private record Band(GpuBuffer mesh, GpuBufferSlice values) {}

    private static void paint(RenderPass pass, List<Band> bands) {
        try {
            pass.pushDebugGroup(() -> "Atmosphere Tweaks haze ring");
            Compat.use(pass, pipeline());
            RenderSystem.bindDefaultUniforms(pass);
            for (Band band : bands) {
                pass.setUniform("DynamicTransforms", band.values);
                Compat.triangles(pass, band.mesh, BAND_VERTICES);
            }
            pass.popDebugGroup();
            ringDrawnAt = System.nanoTime();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void fail(RuntimeException e) {
        ringDrawnAt = 0;
        failed = true;
        AtmosphereTweaks.LOG.error("The haze ring could not be drawn; it is off until the game restarts", e);
    }

    /** What there is to draw on this frame; nothing while the ring is off or not to be seen. */
    private static List<Band> plan(float sunAngle, Vector4f fogColor) {
        ringDrawnAt = 0;
        List<Band> bands = new ArrayList<>(4);
        if (fogColor == null || !wanted() || EndVeilRenderer.shaderPackInUse()) return bands;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return bands;
        try {
            frame(Compat.camera(), client.level, fogColor);
            long now = System.nanoTime();
            // skipcq: JAVA-W1060
            float seconds = lastFrame == 0 ? 0f : (now - lastFrame) / 1.0e9f;
            lastFrame = now;

            reloadIfPacksChanged();
            float day = settings.nightStart >= 0
                    ? 1f - HazeSettings.window(dayTicks, settings.nightStart, settings.nightEnd)
                    : Math.max(0f, Math.min(1f, (float) Math.cos(sunAngle) * 2f + 0.5f));
            HazeSettings.Tint violet = settings.violet;
            STATE.ring(settings.isEmpty() ? null : settings.look(biome), day, fogR, fogG, fogB, seconds,
                    violet == null ? -1 : violet.color, violet == null ? 0f : violet.at(dayTicks),
                    violet == null ? Float.NaN : violet.top, violet == null ? Float.NaN : violet.topAway, rain, thunder);

            boolean drawRing = STATE.strength > 0.003f;
            if (!drawRing) return bands;
            Vector4f sunset = glow(client, sunAngle);
            shown = STATE.mixedWith(sunset.x, sunset.y, sunset.z, sunset.w);
            if (bandUp == null) build();

            // The meshes' +x is the sun's side: the east (+x) at sunrise, the west at sunset.
            Matrix4f base = Compat.modelView().scale(RADIUS);
            if (SkyBand.sunSide(dayTicks) < 0f) base.rotateY((float) Math.PI);
            float[] angles = STATE.ringAngles();
            float middle = tan(angles[1]);
            Vector3f below = new Vector3f(angles[0], angles[0], middle);
            Vector3f above = new Vector3f(angles[2], STATE.topAwayAngle(), middle);
            Vector4f color = new Vector4f(shown[0], shown[1], shown[2], STATE.strength);
            // skipcq: JAVA-W1060
            bands.add(band(bandUp, base, below, 0f, color));
            // skipcq: JAVA-W1060
            bands.add(band(bandDown, base, above, STATE.red, color));
            // Twilight: the ring turned towards the twilight colour, fully towards the sun and less and less away from it.
            HazeSettings.Tint twilight = settings.twilight;
            float glow = twilight == null ? 0f : twilight.at(dayTicks);
            if (glow > 0.01f) {
                float sunX = (float) Math.cos(dayTicks / 24000.0 * Math.PI * 2.0);
                float amount = Math.min(1f, glow * (1f - rain) * Math.abs(sunX) * 1.57f) * 0.85f;
                if (amount > 0.01f) {
                    Vector4f tint = new Vector4f(((twilight.color >> 16) & 255) / 255f,
                            ((twilight.color >> 8) & 255) / 255f, (twilight.color & 255) / 255f,
                            amount * Math.min(1f, STATE.strength));
                    // skipcq: JAVA-W1060
                    bands.add(band(sideUp, base, below, 0f, tint));
                    // skipcq: JAVA-W1060
                    bands.add(band(sideDown, base, above, STATE.red, tint));
                }
            }
        } catch (RuntimeException e) {
            fail(e);
            bands.clear();
        }
        return bands;
    }

    /**
     * The sunset glow for the ring, its share in the last place: what the fog has of it, from when the ring's red goes.
     * Before that, in rain and from midnight to noon the ring stays as it is, whatever times a resource pack gives the red:
     * the same glow comes back at sunrise.
     */
    static Vector4f glow(Minecraft client, float sunAngle) {
        boolean evening = Math.sin(sunAngle) > 0;
        float over = settings.violet == null || !evening ? 0f : settings.violet.sunsetOver(dayTicks) * (1f - rain);
        if (over <= 0f) return new Vector4f(0);
        Vector4f glow = SunsetGlow.now(client, sunAngle, Compat.partial());
        glow.w *= over;
        return glow;
    }

    private static long ringDrawnAt;

    /**
     * The colour at the horizon while a haze ring is being drawn: the ring over the game's fog colour, as
     * strong as the ring is. Null when there is no ring (off, strength 0, shader pack, not drawn lately).
     */
    public static float[] horizonColor() {
        // skipcq: JAVA-W1066
        if (ringDrawnAt == 0 || System.nanoTime() - ringDrawnAt > 1_000_000_000L) return null;
        float a = Math.min(1f, STATE.strength);
        return new float[] {fogR + (shown[0] - fogR) * a, fogG + (shown[1] - fogG) * a, fogB + (shown[2] - fogB) * a};
    }

    /**
     * One band, drawn in one call. {@code heights}: what the vertex shader reads from the model offset; {@code byAngle}:
     * how far the opacity fades by angle (0 to 1), handed over in the texture matrix, which this draw does not use otherwise.
     */
    private static Band band(GpuBuffer buffer, Matrix4f base, Vector3f heights, float byAngle, Vector4f color) {
        return new Band(buffer, RenderSystem.getDynamicUniforms().writeTransform(base, color, heights, new Matrix4f().m30(byAngle)));
    }

    private static float tan(float degrees) {
        return (float) Math.tan(Math.toRadians(degrees));
    }

    /** Opacity across a band: 0 at one edge, 1 at the other, flat at both ends. */
    private static float ease(float u) {
        return u * u * (3f - 2f * u);
    }

    /**
     * The share of the twilight colour in a direction: all of it towards the sun, 42 % to its sides, none opposite
     * ({@code alongSun}: the cosine of the angle to the sun along the ground). Until 26 December 2026 it ended at the
     * sides.
     */
    static float sunShare(float alongSun) {
        return (float) Math.pow(Math.max(0f, 0.5f + 0.5f * alongSun), 1.25);
    }

    private static void build() {
        bandUp = band(true, false);
        bandDown = band(false, false);
        sideUp = band(true, true);
        sideDown = band(false, true);
    }

    /**
     * The corners of a band on a cylinder of radius 1: four per piece, each as x, y, z and opacity. The corners are
     * ordered so that each piece faces the camera in the middle, as the game's sunrise fan does.
     */
    static float[] corners(boolean up, boolean oneSide) {
        float[] corners = new float[PIECES * 4 * 4];
        int at = 0;
        for (int row = 0; row < ROWS; row++) {
            float u0 = row / (float) ROWS;
            float u1 = (row + 1) / (float) ROWS;
            float e0 = ease(u0);
            float e1 = ease(u1);
            float y0 = up ? u0 : -u0;
            float y1 = up ? u1 : -u1;
            for (int i = 0; i < SEGMENTS; i++) {
                double a = (up ? i : i + 1) * (Math.PI * 2.0 / SEGMENTS);
                double b = (up ? i + 1 : i) * (Math.PI * 2.0 / SEGMENTS);
                float ax = (float) Math.cos(a), az = (float) Math.sin(a);
                float bx = (float) Math.cos(b), bz = (float) Math.sin(b);
                float wa = oneSide ? sunShare(ax) : 1f;
                float wb = oneSide ? sunShare(bx) : 1f;
                at = corner(corners, at, ax, y0, az, e0 * wa);
                at = corner(corners, at, bx, y0, bz, e0 * wb);
                at = corner(corners, at, bx, y1, bz, e1 * wb);
                at = corner(corners, at, ax, y1, az, e1 * wa);
            }
        }
        return corners;
    }

    private static int corner(float[] corners, int at, float x, float y, float z, float opacity) {
        corners[at] = x;
        corners[at + 1] = y;
        corners[at + 2] = z;
        corners[at + 3] = opacity;
        return at + 4;
    }

    /**
     * Where in {@link #corners} the vertices of a band's triangle list lie: for every piece its two triangles,
     * in the order and with the turning sense the fan over its four corners had.
     */
    static int[] triangleList() {
        int[] list = new int[BAND_VERTICES];
        for (int piece = 0; piece < PIECES; piece++) {
            for (int k = 0; k < TRIANGLES.length; k++) list[piece * TRIANGLES.length + k] = piece * 4 + TRIANGLES[k];
        }
        return list;
    }

    private static GpuBuffer band(boolean up, boolean oneSide) {
        float[] corners = corners(up, oneSide);
        try (ByteBufferBuilder bytes = Compat.bytes(BAND_VERTICES * DefaultVertexFormat.POSITION_COLOR.getVertexSize())) {
            BufferBuilder builder = Compat.triangles(bytes, DefaultVertexFormat.POSITION_COLOR);
            for (int corner : triangleList()) {
                int at = corner * 4;
                builder.addVertex(corners[at], corners[at + 1], corners[at + 2]).setColor(Compat.white(corners[at + 3]));
            }
            return upload(builder, (up ? "Atmosphere Tweaks haze band up" : "Atmosphere Tweaks haze band down") + (oneSide ? " (one side)" : ""));
        }
    }

    private static GpuBuffer upload(BufferBuilder builder, String name) {
        try (MeshData mesh = builder.buildOrThrow()) {
            return RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
        }
    }

    static void worldChanged() {
        lastLevel = null;
        lastFrame = ringDrawnAt = biomeCheckedAt = 0;
        biome = null;
        STATE.reset();
    }

    /** A setting changed: look at the haze files again on the next frame, not only at the next regular check. */
    static void settingsChanged() {
        ringDrawnAt = 0;
        packsCheckedAt = 0;
    }

    /** The mod's own ring. It lies under the mod's name, so no resource pack has to be switched on for it. */
    private static final Identifier OWN = Identifier.parse("atmosphere-tweaks:atmosphere/haze.json");

    /**
     * Reads the haze files again when the list of loaded resource packs is not the one it was read from, or when
     * "Sky, fog and colours" was switched. The mod's own file is the bottom one and only counts while that setting
     * is on; a resource pack's {@code assets/sky-fade/haze.json} is read on top of it either way.
     */
    private static void reloadIfPacksChanged() {
        long now = System.currentTimeMillis();
        if (now - packsCheckedAt < PACKS_MS) return;
        packsCheckedAt = now;
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        boolean own = AtmosphereTweaks.settings().skyAndFog;
        int key = resources.listPacks().mapToInt(System::identityHashCode).reduce(own ? 17 : 19, (a, b) -> a * 31 + b);
        if (key == packsKey) return;
        packsKey = key;
        HazeSettings read = new HazeSettings();
        List<Resource> files = new ArrayList<>();
        if (own) resources.getResource(OWN).ifPresent(files::add);
        files.addAll(resources.getResourceStack(Identifier.fromNamespaceAndPath("sky-fade", "haze.json")));
        for (Resource file : files) {
            try (BufferedReader reader = file.openAsReader()) {
                read.add(reader, file.sourcePackId());
            } catch (IOException e) {
                AtmosphereTweaks.LOG.warn("Haze ring: could not open haze.json from {} ({})", file.sourcePackId(), e.toString());
            }
        }
        settings = read;
        if (read.isEmpty()) {
            AtmosphereTweaks.LOG.info("Haze ring: \"Sky, fog and colours\" is off and no resource pack has assets/sky-fade/haze.json; no haze ring");
        } else {
            AtmosphereTweaks.LOG.info("Haze ring: haze ring settings for {} biomes from {} file(s)",
                    read.biomeCount(), files.size());
        }
    }
}
