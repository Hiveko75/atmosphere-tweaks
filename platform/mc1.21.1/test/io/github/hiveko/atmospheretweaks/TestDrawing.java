package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import io.github.hiveko.atmospheretweaks.gl.FrameValues;
import io.github.hiveko.atmospheretweaks.gl.RenderPipeline;
import io.github.hiveko.atmospheretweaks.gl.RenderPass;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * Draws with the mod's own OpenGL code for 1.21.1 in a window of the kind the game opens, on a computer without a screen
 * under xvfb-run with a software driver: every shader compiles, both ways to hand over the spawns give the same picture,
 * nothing raises an OpenGL error, and what the game keeps track of is as it was. With a folder in -Dpictures the pictures
 * are written there. Also compiles every shader of the game whose fog function the mod adds to.
 */
public final class TestDrawing {
    private static final Pattern SODIUM_IMPORT = Pattern.compile("#import <sodium:([\\w/.]+)>");

    private static final Pattern GAME_IMPORT = Pattern.compile("#moj_import <\\w+\\.glsl>");

    private static final int SIZE = 512;
    private static TextureTarget target;
    private static final Matrix4f PROJECTION = new Matrix4f().perspective((float) Math.toRadians(70), 1, 0.05f, 1024);

    public static void main(String[] args) throws Exception {
        TestWorld.Level level = TestWorld.create(Biomes.DESERT, TestWorld::desert);
        window();
        game(level);
        failedUpload();
        shaders();
        gameShaders();
        particles();
        sky(level);
        halo();
        colours(level);
        blend();
        System.out.println("Everything the mod draws in 1.21.1 was drawn without an OpenGL error");
    }

    /** A failed first upload must not leave a bound or orphaned vertex array. */
    private static void failedUpload() {
        int[] array = {0};
        IllegalStateException failure = new IllegalStateException("simulated upload failure");
        try {
            Stars.upload(buffer -> {
                array[0] = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
                throw failure;
            });
            throw new AssertionError("upload failure was swallowed");
        } catch (IllegalStateException expected) {
            assert expected == failure;
        }
        assert array[0] != 0 && !GL30C.glIsVertexArray(array[0]);
        assert GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING) == 0;
    }

    /** The window hints of the game (Window.<init>, read in 1.21.1): OpenGL 3.2, core, forward compatible. */
    private static void window() {
        if (!GLFW.glfwInit()) throw new AssertionError("no window system; run under xvfb-run");
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, 0);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, 1);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        long window = GLFW.glfwCreateWindow(SIZE, SIZE, "test", 0, 0);
        assert window != 0;
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        RenderSystem.initRenderThread();
        System.out.println(GL11C.glGetString(GL11C.GL_VERSION) + ", " + GL11C.glGetString(GL11C.GL_RENDERER));
    }

    private static void set(Class<?> type, Object on, String name, Object value) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(on, value);
    }

    /** Light 0 to 15 of blocks to the right, of the sky downwards. */
    static class Light extends LightTexture {
        int id;

        private Light() {
            super(null, null);
        }

        @Override public void turnOnLightLayer() { RenderSystem.setShaderTexture(2, id); }
        @Override public void turnOffLightLayer() { RenderSystem.setShaderTexture(2, 0); }
    }

    private static final Camera CAMERA = TestWorld.blank(Camera.class);

    private static void game(TestWorld.Level level) throws Exception {
        target = new TextureTarget(SIZE, SIZE, true, false);
        Light light = TestWorld.blank(Light.class);
        light.id = GL11C.glGenTextures();
        GlStateManager._bindTexture(light.id);
        ByteBuffer pixels = MemoryUtil.memAlloc(16 * 16 * 4);
        for (int i = 0; i < 256; i++) {
            int bright = 40 + 13 * Math.max(i & 15, i >> 4);
            pixels.putInt(i * 4, 0xFF000000 | bright << 16 | bright << 8 | bright);
        }
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, 16, 16, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
        GlStateManager._bindTexture(0);
        Minecraft game = TestWorld.blank(Minecraft.class);
        GameRenderer renderer = TestWorld.blank(GameRenderer.class);
        set(GameRenderer.class, renderer, "lightTexture", light);
        set(GameRenderer.class, renderer, "mainCamera", CAMERA);
        set(Camera.class, CAMERA, "position", new Vec3(0.5, 72, 0.5));
        set(Minecraft.class, game, "gameRenderer", renderer);
        set(Minecraft.class, game, "mainRenderTarget", target);
        set(Minecraft.class, game, "level", level);
        set(Minecraft.class, game, "timer", new net.minecraft.client.DeltaTracker.Timer(20, 0, x -> x));
        level.type = GameSide.vanilla().lookupOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE)
            .getOrThrow(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD).value();
        set(net.minecraft.client.multiplayer.ClientLevel.class, level, "effects", new net.minecraft.client.renderer.DimensionSpecialEffects.OverworldEffects());
        set(Minecraft.class, null, "instance", game);
        RenderPipeline.swapLoader(TestDrawing::shaderText);
    }

    private static String shaderText(ResourceLocation id) {
        String text = GameSide.read(Path.of("src/main/resources"), "assets/" + id.getNamespace() + "/shaders/" + id.getPath());
        assert text != null : id;
        return text;
    }

    private static final ResourceManager FILES = (ResourceManager) java.lang.reflect.Proxy.newProxyInstance(TestDrawing.class.getClassLoader(),
        new Class<?>[]{ResourceManager.class}, (self, method, values) -> {
            if (method.isDefault()) return java.lang.reflect.InvocationHandler.invokeDefault(self, method, values);
            if (!method.getName().equals("getResource")) throw new UnsupportedOperationException(method.getName());
            ResourceLocation id = (ResourceLocation) values[0];
            Path file = TestResources.resolve(Path.of("src/main/resources"), "assets/" + id.getNamespace() + "/" + id.getPath(), "1.21.1");
            return Files.isRegularFile(file) ? Optional.of(new Resource(null, () -> Files.newInputStream(file))) : Optional.empty();
        });

    private static void noError(String where) {
        int error = GL11C.glGetError();
        assert error == 0 : where + ": OpenGL error " + Integer.toHexString(error);
    }

    /** Every pipeline of the mod compiles and links with this driver; the texts are written out as well. */
    private static void shaders() throws Exception {
        // An unsuccessful fragment compile must not poison the next resource load.
        var files = RenderPipeline.swapLoader(id -> {
            if (id.getPath().endsWith(".fsh")) return "#version 330\n#error intentional";
            return shaderText(id);
        });
        try {
            DustRenderer.PIPELINE.ready();
            throw new AssertionError("invalid fragment shader accepted");
        } catch (IllegalStateException expected) {
            noError("failed fragment shader cleanup");
        } finally {
            RenderPipeline.swapLoader(files);
            RenderPipeline.forgetAll();
        }
        var all = List.of(DustRenderer.PIPELINE, DustRenderer.RESIDENT_PIPELINE, HazeRenderer.RENDERER.pipeline, HazeRenderer.RENDERER.residentPipeline,
            RainRingRenderer.RENDERER.pipeline, RainRingRenderer.RENDERER.residentPipeline, SkyBand.pipeline(), HazeRing.pipeline(),
            EndVeilRenderer.pipeline(), EndVeilRenderer.starTexturePipeline(), SkyHalo.pipeline());
        for (RenderPipeline pipeline : all) {
            GameSide.compile(pipeline, Path.of("src/main/resources"), false, java.util.Set.of("Projection"));
            pipeline.ready();
        }
        noError("compiling");
        System.out.println(all.size() + " pipelines of the mod compile and link");
    }

    /** The game's own shaders with the fog of the air in them, and Sodium's terrain shader where its jar is at hand. */
    private static void gameShaders() throws Exception {
        String fog = GameSide.read(Path.of("none"), "assets/minecraft/shaders/include/fog.glsl");
        String more = AirFog.game(fog);
        assert more != null && more.contains("AtmosphereAirFog") && AirFog.game(more) == null : more;
        int count = 0;
        for (String name : List.of("rendertype_solid", "rendertype_cutout", "rendertype_translucent", "rendertype_entity_solid", "particle", "position",
                "position_tex_color", "rendertype_clouds", "rendertype_lines", "rendertype_entity_translucent", "rendertype_text")) {
            String text = GameSide.read(Path.of("none"), "assets/minecraft/shaders/core/" + name + ".fsh");
            assert text != null : name;
            boolean uses = text.contains("#moj_import <fog.glsl>");
            text = text.replace("#moj_import <fog.glsl>", more.replaceFirst("#version \\d+", ""));
            text = GAME_IMPORT.matcher(text).replaceAll("");
            compile(GL20C.GL_FRAGMENT_SHADER, text, name);
            if (uses) count++;
        }
        System.out.println(count + " of the game's shaders compile with the fog of the air");
        String terrain = GameSide.read(Path.of("none"), "assets/sodium/shaders/blocks/block_layer_opaque.fsh");
        if (terrain != null) {
            String own = AirFog.sodium(terrain);
            assert own.contains("AtmosphereAirFog") && AirFog.sodium(own).equals(own) : own;
            for (String define : new String[]{"#define USE_FOG\n", "", "#define USE_FOG\n#define USE_FRAGMENT_DISCARD\n"}) {
                String text = SODIUM_IMPORT.matcher(own).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(
                    GameSide.read(Path.of("none"), "assets/sodium/shaders/" + m.group(1)).replaceFirst("#version .*", "")));
                text = text.replaceFirst("#version .*", "");
                compile(GL20C.GL_FRAGMENT_SHADER, "#version 330 core\n#define MAX_TEXTURE_LOD_BIAS 4\n" + define + text, "Sodium's terrain");
            }
            System.out.println("Sodium's terrain shader compiles with the fog of the air");
        }
    }

    private static void compile(int kind, String text, String name) {
        int shader = GL20C.glCreateShader(kind);
        GL20C.glShaderSource(shader, text.strip());
        GL20C.glCompileShader(shader);
        assert GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 1 : name + ": " + GL20C.glGetShaderInfoLog(shader) + "\n" + text;
        GL20C.glDeleteShader(shader);
    }

    private static void begin(float r, float g, float b) {
        FrameValues.nextFrame();
        target.setClearColor(r, g, b, 1);
        target.clear(false);
        target.bindWrite(true);
        // As the game has it after its particles.
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
    }

    private static byte[] picture(String name) throws Exception {
        noError(name);
        target.bindRead();
        ByteBuffer pixels = MemoryUtil.memAlloc(SIZE * SIZE * 4);
        GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
        byte[] out = new byte[SIZE * SIZE * 4];
        pixels.get(0, out);
        MemoryUtil.memFree(pixels);
        target.unbindRead();
        String folder = System.getProperty("pictures");
        if (folder != null && name != null) {
            Files.createDirectories(Path.of(folder));
            var image = new java.awt.image.BufferedImage(SIZE, SIZE, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int i = 0; i < SIZE * SIZE; i++) image.setRGB(i % SIZE, SIZE - 1 - i / SIZE, (out[4 * i] & 255) << 16 | (out[4 * i + 1] & 255) << 8 | out[4 * i + 2] & 255);
            javax.imageio.ImageIO.write(image, "png", Path.of(folder, name.replace(' ', '_') + ".png").toFile());
        }
        return out;
    }

    private static int changed(byte[] picture) {
        int count = 0;
        for (int i = 4; i < picture.length; i += 4) if (picture[i] != picture[0] || picture[i + 1] != picture[1] || picture[i + 2] != picture[2]) count++;
        return count;
    }

    /** What the game expects after its particles, asked of the driver itself. */
    private static void asBefore(String where, boolean sky) {
        assert GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST) && GL11C.glIsEnabled(GL11C.GL_CULL_FACE) && GL11C.glIsEnabled(GL11C.GL_BLEND) == sky : where;
        assert GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK) != sky && GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC) == GL11C.GL_LEQUAL : where;
        assert GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM) == 0 && GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING) == 0 : where;
        assert GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE) == GL13C.GL_TEXTURE0 && GlStateManager._getActiveTexture() == GL13C.GL_TEXTURE0 : where;
        assert GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING) == target.frameBufferId : where;
        noError(where);
    }

    private static void fill(SpawnStore.Batch batch, int count, Random random, boolean ground, float... rest) {
        for (int i = 0; i < count; i++) {
            int at = batch.next();
            batch.data[at] = random.nextFloat() * 30 - 15;
            batch.data[at + 1] = ground ? -3 : random.nextFloat() * 10 - 4;
            batch.data[at + 2] = random.nextFloat() * 30 - 32;
            for (int k = 0; k < rest.length; k++) if (!Float.isNaN(rest[k])) batch.data[at + 4 + k] = rest[k];
        }
    }

    private static void particles() throws Exception {
        Random random = new Random(5);
        HazeRenderer.RENDERER.reload(FILES);
        RainRingRenderer.RENDERER.reload(FILES);
        assert HazeRenderer.RENDERER.ready() && RainRingRenderer.RENDERER.ready();
        noError("the pictures");
        RenderSystem.setShaderFogColor(0.7f, 0.6f, 0.4f, 1);
        RenderSystem.setShaderFogStart(100);
        RenderSystem.setShaderFogEnd(120);
        io.github.hiveko.atmospheretweaks.gl.RenderSystem.frame(PROJECTION);
        byte[][][] seen = new byte[2][3][];
        for (boolean resident : new boolean[]{true, false}) {
            random.setSeed(5);
            AtmosphereTweaks.settings().residentBuffers = resident;
            SpawnStore store = new SpawnStore();
            store.follow(40, 200, 40, 1000);
            float born = store.time(1000);
            SpawnStore.Batch dust = new SpawnStore.Batch(), haze = new SpawnStore.Batch(), rings = new SpawnStore.Batch();
            // speed 3, life; colour 3, seed; light 2
            fill(dust, 900, random, false, 0, 0, 0, 100, 1, 0.85f, 0.6f, 7, 240, 240);
            fill(haze, 60, random, false, 0, 0, 0, 3, 0.9f, 0.3f, 0.4f, 0, 240, 240, 1, 120);
            fill(rings, 300, random, true, 0, 0, 0, 12, 0.7f, 0.7f, 0.8f, 0, 240, 240);
            store.open.add(dust, born);
            store.deep.add(haze, born);
            store.rings.add(rings, born);
            SpawnStore.Packet packet = store.packet(1006);
            Scene scene = new Scene(null, new Matrix4f(), new Vec3(store.x + 0.5, store.y, store.z + 0.5), 0.5f);
            Runnable[] draws = {() -> DustRenderer.draw(scene, packet), () -> HazeRenderer.draw(scene, packet), () -> RainRingRenderer.draw(scene, packet)};
            String[] names = {"dust", "haze", "rain rings"};
            for (int i = 0; i < 3; i++) {
                begin(0.2f, 0.3f, 0.5f);
                RenderPass.takeLastSquares();
                draws[i].run();
                RenderPipeline expected = switch (i) {
                    case 0 -> resident ? DustRenderer.RESIDENT_PIPELINE : DustRenderer.PIPELINE;
                    case 1 -> resident ? HazeRenderer.RENDERER.residentPipeline : HazeRenderer.RENDERER.pipeline;
                    default -> resident ? RainRingRenderer.RENDERER.residentPipeline : RainRingRenderer.RENDERER.pipeline;
                };
                assert RenderPass.takeLastSquares() == expected : names[i] + ": wrong buffer path";
                asBefore(names[i], false);
                seen[resident ? 0 : 1][i] = picture(resident ? names[i] : names[i] + " per frame");
            }
        }
        String[] names = {"dust", "haze", "rain rings"};
        for (int i = 0; i < 3; i++) {
            int drawn = changed(seen[0][i]);
            assert drawn > 300 : names[i] + ": only " + drawn + " pixels";
            assert java.util.Arrays.equals(seen[0][i], seen[1][i]) : names[i] + ": the two ways differ";
            System.out.println(names[i] + ": " + drawn + " pixels, the same from the buffer that stays and written anew");
        }
        DustRenderer.BUFFER.close();
        noError("closing");
    }

    private static void sky(TestWorld.Level level) throws Exception {
        level.clock = 12500;
        SkyBand.set(true);
        RenderSystem.setShaderFogColor(0.75f, 0.35f, 0.2f, 1);
        RenderSystem.setShaderColor(0.3f, 0.4f, 0.7f, 1);
        VertexBuffer disc = disc();
        // Looking west, a little up.
        Matrix4f view = new Matrix4f().rotateX((float) Math.toRadians(-20)).rotateY((float) Math.toRadians(-90));
        begin(0, 0, 0);
        RenderSystem.depthMask(false);
        boolean drawn = SkyColours.disc(disc, view);
        assert drawn : "the sky disc was left to the game";
        asBefore("sky disc", true);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        byte[] band = picture("sky band");
        assert changed(band) > SIZE * SIZE / 4;
        // Low in the sky the fog colour, high up the sky colour.
        int low = at(band, 256, 256 - 110), high = at(band, 256, 500);
        assert near(low, 0.75, 0.35, 0.2, 40) : Integer.toHexString(low);
        assert near(high, 0.3, 0.4, 0.7, 3) : Integer.toHexString(high);

        // The haze ring over that sky, with the settings file of the mod.
        HazeSettings ring = new HazeSettings();
        try (var in = Files.newBufferedReader(Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/haze.json"))) {
            ring.add(in, "the mod");
        }
        set(HazeRing.class, null, "settings", ring);
        set(HazeRing.class, null, "packsCheckedAt", Long.MAX_VALUE / 2);
        begin(0, 0, 0);
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(0.3f, 0.4f, 0.7f, 1);
        assert SkyColours.disc(disc, view);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        for (int i = 0; i < 3; i++) {
            // The ring comes in over the first frames.
            Compat.ring(view, PROJECTION, 0);
            Thread.sleep(1100);
        }
        begin(0, 0, 0);
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(0.3f, 0.4f, 0.7f, 1);
        assert SkyColours.disc(disc, view);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        Compat.ring(view, PROJECTION, 0);
        asBefore("haze ring", true);
        byte[] ringed = picture("haze ring");
        int more = 0;
        for (int i = 0; i < ringed.length; i++) if (Math.abs((ringed[i] & 255) - (band[i] & 255)) > 8) more++;
        assert more > 20000 : "the haze ring changed only " + more + " values";

        EndVeilRenderer.reload(FILES);
        begin(0, 0, 0);
        assert SkyColours.endSky(view) : "the End sky was left to the game";
        asBefore("End Veil", true);
        byte[] end = picture("end veil");
        assert changed(end) > SIZE * SIZE / 2;
        AtmosphereTweaks.settings().endVeilStarTables = true;
        begin(0, 0, 0);
        assert SkyColours.endSky(view);
        assert java.util.Arrays.equals(end, picture("end veil from tables")) : "the two ways to hand over the stars differ";
        AtmosphereTweaks.settings().endVeilStarTables = false;
        System.out.println("The sky disc with its band and End Veil are drawn; the stars are the same from the picture and the tables");
    }

    /** The halo at noon, at sunset and at night, over a sky of one colour: brightest at the body, nothing 45 degrees away. */
    private static void halo() throws Exception {
        io.github.hiveko.atmospheretweaks.gl.RenderSystem.frame(PROJECTION);
        // A third of the way up in the middle of the picture.
        Vector3f up = new Vector3f(0, (float) Math.tan(Math.toRadians(35)) / 3, -1).normalize(), behind = new Vector3f(0, 0, 1), none = new Vector3f();
        float[][] skies = {{0.47f, 0.65f, 1}, {0.60f, 0.42f, 0.35f}, {0.01f, 0.012f, 0.03f}};
        Vector3f[] lights = {SkyHalo.sunColour(1), SkyHalo.sunColour(0).mul(0.5f), new Vector3f(0.07f, 0.09f, 0.12f)};
        String[] names = {"halo at noon", "halo at sunset", "halo of the moon"};
        for (int i = 0; i < 3; i++) {
            float[] sky = skies[i];
            begin(sky[0], sky[1], sky[2]);
            byte[] before = picture(null);
            SkyHalo.draw(i < 2 ? new SkyHalo.Light(up, lights[i], behind, none) : new SkyHalo.Light(behind, none, up, lights[i]));
            asBefore(names[i], false);
            byte[] seen = picture(names[i]);
            int middle = at(seen, SIZE / 2, SIZE * 2 / 3), edge = at(seen, SIZE / 2, 0);
            double[] full = new double[3];
            for (int c = 0; c < 3; c++) full[c] = sky[c] * (1 - lights[i].get(c)) + lights[i].get(c);
            assert near(middle, full[0], full[1], full[2], 3) : names[i] + ": " + Integer.toHexString(middle);
            assert edge == at(before, SIZE / 2, 0) : names[i] + " far away: " + Integer.toHexString(edge);
            for (int b = 0; b < seen.length; b++) assert (seen[b] & 255) + 1 >= (before[b] & 255) : "darker at " + b;
            for (int b = 3; b < seen.length; b += 4) assert seen[b] == before[b] : "the alpha changed";
        }
        System.out.println("The halo of the sun and the moon is drawn where they stand");
    }

    private static float field(String name) throws ReflectiveOperationException {
        Field field = AirFog.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getFloat(null);
    }

    /** What the hooks hand to the game in a desert: the table's own numbers, at four times of day, dry and in a storm. */
    private static void colours(TestWorld.Level level) throws Exception {
        java.util.Map<String, Sky.Table> tables;
        try (var in = Files.newBufferedReader(Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/sky.json"))) {
            tables = Sky.read(com.google.gson.JsonParser.parseReader(in).getAsJsonObject());
        }
        Sky.Program[] desert = tables.get("sky_plain_clouds").biomes.get("minecraft:desert");
        double[] v = new double[4], own = new double[4];
        for (int time : new int[]{1000, 6000, 12500, 18000}) {
            for (float rain : new float[]{0, 1}) {
                level.clock = time;
                level.setRainLevel(rain);
                level.setThunderLevel(rain);
                Sky.use(tables);
                Sky.choose(true, false, false);
                double wet = 0.5 * level.getRainLevel(1) + 0.5 * level.getThunderLevel(1);
                desert[Sky.SKY].run(time, wet, v, own);
                Vec3 packed = SkyColours.sky(new Vec3(0.1, 0.2, 0.3));
                same(packed, own);
                // The input rounds to the same RGB, but a real replacement must still take effect.
                Vec3 precise = packed.add(packed.x < 0.5 ? 0.0001 : -0.0001, 0, 0);
                assert SkyColours.sky(precise).equals(packed);
                desert[Sky.CLOUDS].run(time, wet, v, own);
                same(SkyColours.clouds(new Vec3(0.1, 0.2, 0.3)), own);
                desert[Sky.FOG].run(time, wet, v, own);
                Vec3 sky = SkyColours.skyInFog(new Vec3(1, 1, 1), 1);
                double dark = 1 - 0.5 * level.getThunderLevel(1);
                assert Math.abs(sky.x - (1 - 0.5 * level.getRainLevel(1)) * dark) < 1e-6 && Math.abs(sky.z - (1 - 0.4 * level.getRainLevel(1)) * dark) < 1e-6 : sky;
                same(SkyColours.fog(new Vec3(0.1, 0.2, 0.3)), own);
                assert SkyColours.darkening(0.7f) == 0;
                double[] brightness = {0.4 * (1 - level.getRainLevel(1)), 0, 0, 0};
                desert[Sky.STARS].run(time, wet, brightness, own);
                float left = 1 - level.getRainLevel(1);
                assert left > 0 ? Math.abs(SkyColours.stars(0.4f, 1) * left - own[0]) < 0.004 : SkyColours.stars(0.4f, 1) == 0 : time + " " + rain;
                SkyColours.fogDistances(CAMERA, FogRenderer.FogMode.FOG_TERRAIN);
                desert[Sky.FOG_START].run(time, wet, v, own);
                assert Math.abs(field("from") - own[0]) < 0.02 : field("from") + " " + own[0];
                desert[Sky.FOG_END].run(time, wet, v, own);
                assert Math.abs(field("to") - own[0]) < 0.02 : field("to") + " " + own[0];
                System.out.println("desert, time " + time + (rain > 0 ? ", thunderstorm" : ", dry") + ": fog in the air from " + field("from") + " to " + field("to"));
                SkyColours.fogDistances(CAMERA, FogRenderer.FogMode.FOG_SKY);
                assert field("to") == 0;
                assert !SkyColours.thick(true) && !SkyColours.thick(false);
            }
        }
        level.setRainLevel(0);
        level.setThunderLevel(0);
        sunsetGlow(level);
        Sky.choose(false, false, false);
        Vec3 game = new Vec3(0.1, 0.2, 0.3);
        assert SkyColours.sky(game) == game && SkyColours.fog(game) == game && SkyColours.clouds(game) == game && SkyColours.skyInFog(game, 1) == game;
        assert SkyColours.darkening(0.7f) == 0.7f && SkyColours.thick(true) && SkyColours.sunrise(null) == null && SkyColours.stars(0.4f, 1) == 0.4f;
        System.out.println("The hooks hand over the table's numbers; with the setting off everything is the game's");
    }

    /** The haze ring's sunset glow: the colour the hook hands to the game's fog, by how far the camera looks towards the sun. */
    private static void sunsetGlow(TestWorld.Level level) throws Exception {
        Vector3f before = CAMERA.getLookVector(), look = new Vector3f();
        set(Camera.class, CAMERA, "forwards", look);
        try {
            level.clock = 13400;
            float sun = level.getSunAngle(1);
            float[] glow = SkyColours.sunrise(level.effects().getSunriseColor(level.getTimeOfDay(1), 1)).clone();
            assert glow[3] > 0.3f : glow[3];
            for (float towards : new float[]{1, 0.6f, 0, -1}) {
                look.set(-towards, 0, (float) Math.sqrt(1 - towards * towards));
                org.joml.Vector4f got = SunsetGlow.of(CAMERA, level, sun, 32, 1);
                assert Math.abs(got.w - Math.max(0, towards) * glow[3]) < 1e-6f : towards + " " + got;
                assert towards <= 0 || got.x == glow[0] && got.y == glow[1] && got.z == glow[2] : got;
                assert SunsetGlow.of(CAMERA, level, sun, 3, 1).w == 0;
            }
            // The ring as it is drawn: redder towards the sun, the desert's night colour away from it, and that colour all round later on.
            HazeSettings ring = new HazeSettings();
            try (var in = Files.newBufferedReader(Path.of("src/main/resources/assets/atmosphere-tweaks/atmosphere/haze.json"))) {
                ring.add(in, "test");
            }
            set(HazeRing.class, null, "settings", ring);
            set(HazeRing.class, null, "packsCheckedAt", Long.MAX_VALUE / 2);
            var options = TestWorld.blank(net.minecraft.client.Options.class);
            set(net.minecraft.client.Options.class, options, "renderDistance", new net.minecraft.client.OptionInstance<>("test",
                net.minecraft.client.OptionInstance.noTooltip(), (name, value) -> name, new net.minecraft.client.OptionInstance.IntRange(2, 32), 12, value -> {}));
            set(Minecraft.class, Minecraft.getInstance(), "options", options);
            float[][] seen = new float[4][];
            for (int i = 0; i < 4; i++) {
                level.clock = i < 2 ? 13600 : i == 2 ? 6000 : 18000;
                look.set(i == 1 ? 1 : -1, 0, 0);
                HazeRing.worldChanged();
                Sky.forget();
                begin(0, 0, 0);
                Compat.ring(new Matrix4f(), PROJECTION, 0);
                seen[i] = HazeRing.horizonColor();
                assert seen[i] != null : "no ring at " + level.clock;
                if (i == 0) bossHorizon(seen[i]);
            }
            assert seen[0][0] > seen[1][0] + 0.1f : "evening: " + java.util.Arrays.deepToString(seen);
            assert seen[2][0] > 0.9f && seen[2][2] > 0.5f : "noon: " + java.util.Arrays.deepToString(seen);
            for (int i = 0; i < 3; i++) assert Math.abs(seen[3][i] - seen[1][i]) < 0.01f : "midnight: " + java.util.Arrays.deepToString(seen);
            System.out.println("Horizon of the ring at 13600 towards the sun and away from it, at noon and at midnight: " + java.util.Arrays.deepToString(seen));
            // A resource pack's red in the morning: the sunrise has the same glow in the fog, but the ring takes none of it.
            ring.violet.sunsetStart = 22000;
            ring.violet.sunsetEnd = 23400;
            // Leave no active sunrise tint to mask a missing evening-only check.
            ring.violet.sunriseStart = 0;
            ring.violet.sunriseEnd = 0;
            level.clock = 23500;
            assert ring.violet.sunsetOver(23500) == 1;
            for (int i = 0; i < 2; i++) {
                look.set(i == 0 ? 1 : -1, 0, 0);
                HazeRing.worldChanged();
                Sky.forget();
                float inTheFog = SunsetGlow.of(CAMERA, level, level.getSunAngle(1), 12, 1).w;
                assert i == 0 ? inTheFog > 0.2f : inTheFog == 0 : inTheFog;
                begin(0, 0, 0);
                Compat.ring(new Matrix4f(), PROJECTION, 0);
                seen[i] = HazeRing.horizonColor();
                assert seen[i] != null : "no morning ring facing " + look;
            }
            assert java.util.Arrays.equals(seen[0], seen[1]) : "morning: " + java.util.Arrays.deepToString(seen);
            look.set(-1, 0, 0);
            level.clock = 18000;
            assert SunsetGlow.of(CAMERA, level, level.getSunAngle(1), 32, 1).w == 0;
        } finally {
            set(Camera.class, CAMERA, "forwards", before);
        }
    }

    /** The sunset as drawn over fog that the game has already dimmed. */
    private static void bossHorizon(float[] clear) throws ReflectiveOperationException {
        GameRenderer renderer = Minecraft.getInstance().gameRenderer;
        float[] fog = RenderSystem.getShaderFogColor().clone();
        try {
            set(GameRenderer.class, renderer, "darkenWorldAmountO", 1f);
            set(GameRenderer.class, renderer, "darkenWorldAmount", 1f);
            RenderSystem.setShaderFogColor(fog[0] * 0.7f, fog[1] * 0.6f, fog[2] * 0.6f, fog[3]);
            HazeRing.worldChanged();
            Sky.forget();
            begin(0, 0, 0);
            Compat.ring(new Matrix4f(), PROJECTION, 0);
            float[] dark = HazeRing.horizonColor();
            assert dark != null;
            for (int i = 0; i < 3; i++) {
                assert Math.abs(dark[i] - clear[i] * (i == 0 ? 0.7f : 0.6f)) < 1e-5f : java.util.Arrays.toString(dark);
            }
        } finally {
            RenderSystem.setShaderFogColor(fog[0], fog[1], fog[2], fog[3]);
            set(GameRenderer.class, renderer, "darkenWorldAmountO", 0f);
            set(GameRenderer.class, renderer, "darkenWorldAmount", 0f);
        }
    }

    private static void same(Vec3 seen, double[] own) {
        assert Math.abs(seen.x - own[0]) < 0.003 && Math.abs(seen.y - own[1]) < 0.003 && Math.abs(seen.z - own[2]) < 0.003 : seen + " " + java.util.Arrays.toString(own);
    }

    /** The blend between biomes looks at the same places with the same shares as the game's (CubicSampler). */
    private static void blend() {
        Random random = new Random(3);
        for (int i = 0; i < 500; i++) {
            Vec3 at = new Vec3(random.nextDouble() * 2000 - 1000, random.nextDouble() * 200 - 60, random.nextDouble() * 2000 - 1000);
            net.minecraft.util.CubicSampler.Vec3Fetcher places = (x, y, z) -> new Vec3(Math.sin(x * 1.3 + z), Math.cos(y * 0.7 + x), Math.sin(z * 2.1 - y));
            // As the game asks it (ClientLevel.getSkyColor).
            Vec3 game = net.minecraft.util.CubicSampler.gaussianSampleVec3(at.subtract(2, 2, 2).scale(0.25), places);
            double[] sum = new double[4];
            Compat.cells(at, (x, y, z, weight) -> {
                Vec3 value = places.fetch(x >> 2, y >> 2, z >> 2);
                sum[0] += value.x * weight;
                sum[1] += value.y * weight;
                sum[2] += value.z * weight;
                sum[3] += weight;
            });
            assert new Vec3(sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3]).distanceTo(game) < 1e-9 : at + " " + game;
        }
        System.out.println("500 places: the blend between biomes is the game's");
    }

    private static int at(byte[] picture, int x, int y) {
        int i = (y * SIZE + x) * 4;
        return (picture[i] & 255) << 16 | (picture[i + 1] & 255) << 8 | picture[i + 2] & 255;
    }

    private static boolean near(int rgb, double r, double g, double b, int steps) {
        return Math.abs((rgb >> 16) - r * 255) <= steps && Math.abs((rgb >> 8 & 255) - g * 255) <= steps && Math.abs((rgb & 255) - b * 255) <= steps;
    }

    /** The game's sky disc (LevelRenderer.buildSkyDisc, read in 1.21.1): a fan 16 above the camera, 512 wide. */
    private static VertexBuffer disc() {
        var builder = new com.mojang.blaze3d.vertex.BufferBuilder(new com.mojang.blaze3d.vertex.ByteBufferBuilder(1024),
            com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
        builder.addVertex(0, 16, 0);
        for (int i = -180; i <= 180; i += 45) builder.addVertex(512 * (float) Math.cos(i * 0.017453292f), 16, 512 * (float) Math.sin(i * 0.017453292f));
        return Stars.upload(buffer -> buffer.upload(builder.buildOrThrow()));
    }
}
