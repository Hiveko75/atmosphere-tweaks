package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.gl.GpuBufferSlice;
import io.github.hiveko.atmospheretweaks.gl.RenderPass;
import io.github.hiveko.atmospheretweaks.gl.RenderPipeline;
import io.github.hiveko.atmospheretweaks.gl.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Hands the values of {@link Sky} to the places where 1.21.1 works out its colours, and draws the parts of the sky that
 * the mod has its own shaders for. The newer versions keep these values in one place, where the mod adds a layer of its
 * own (SkyLayers); here each has its own way. What the newer versions do with the values afterwards is done here as well,
 * so that the same numbers give the same colours.
 */
public final class SkyColours {
    /** Whether the fog colour of the frame being set up is the mod's. */
    private static boolean ownFog;
    private static VertexBuffer cube;

    private SkyColours() {}

    private static ClientLevel level() {
        return Minecraft.getInstance().level;
    }

    private static Vec3 place() {
        return Compat.camera().getPosition();
    }

    private static int pack(Vec3 colour, int alpha) {
        return Sky.pack(new double[]{colour.x, colour.y, colour.z}, alpha / 255.0);
    }

    /** The mod's colour for this value at the camera, or the game's own object where the mod has none. */
    private static Vec3 colour(int value, Vec3 game, int alpha) {
        ClientLevel level = level();
        if (level == null || !Sky.active()) return game;
        Integer base = pack(game, alpha), own = Sky.apply(level, value, base, place(), true);
        return own == base ? game : new Vec3((own >> 16 & 255) / 255.0, (own >> 8 & 255) / 255.0, (own & 255) / 255.0);
    }

    public static Vec3 sky(Vec3 game) {
        return colour(Sky.SKY, game, 255);
    }

    /** The colour of the clouds. How opaque they are is fixed in 1.21.1. */
    public static Vec3 clouds(Vec3 game) {
        ClientLevel level = level();
        // Dimensions without clouds have no height for them.
        return level == null || Float.isNaN(level.effects().getCloudHeight()) ? game : colour(Sky.CLOUDS, game, 204);
    }

    /**
     * The sky colour's part in the fog. The game darkens the finished fog colour in rain and thunder; the mod's fog
     * colours are those of the weather already, so where they are used only this part is darkened, as the newer versions do.
     */
    public static Vec3 skyInFog(Vec3 sky, float partial) {
        ClientLevel level = level();
        ownFog = level != null && Sky.covers(level, Sky.FOG, place());
        if (!ownFog) return sky;
        double rain = level.getRainLevel(partial), dark = 1 - 0.5 * level.getThunderLevel(partial);
        return new Vec3(sky.x * (1 - 0.5 * rain) * dark, sky.y * (1 - 0.5 * rain) * dark, sky.z * (1 - 0.4 * rain) * dark);
    }

    public static Vec3 fog(Vec3 game) {
        return colour(Sky.FOG, game, 255);
    }

    /** How much rain or thunder darkens the finished fog colour. */
    public static float darkening(float game) {
        return ownFog ? 0 : game;
    }

    /** The colour towards the rising and the setting sun, with its strength as the fourth part; null for none. */
    public static float[] sunrise(float[] game) {
        ClientLevel level = level();
        if (level == null || !Sky.active()) return game;
        double[] parts = game == null ? new double[4] : new double[]{game[0], game[1], game[2], game[3]};
        Integer base = Sky.pack(parts, parts[3]), own = Sky.apply(level, Sky.SUNRISE, base, place(), true);
        if (own == base) return game;
        Sky.unpack(own, parts);
        return parts[3] <= 0 ? null : new float[]{(float) parts[0], (float) parts[1], (float) parts[2], (float) parts[3]};
    }

    /** What is left of the sun and the moon in rain; the game multiplies the stars with the same number. */
    private static float left(float rain, float partial) {
        ClientLevel level = level();
        if (level == null) return 1 - rain;
        // The moon stands opposite the sun.
        float sunHeight = (float) Math.cos(level.getTimeOfDay(partial) * Math.PI * 2.0);
        return SunInRain.strength(1 - rain, sunHeight, -sunHeight);
    }

    /** The rain level for the sun and the moon. */
    public static float rainOnSun(float rain, float partial) {
        return 1 - left(rain, partial);
    }

    /** The brightness of the stars, so that it is right after the game has multiplied it with {@link #left}. */
    public static float stars(float game, float partial) {
        ClientLevel level = level();
        if (level == null) return game;
        float rain = level.getRainLevel(partial), left = left(rain, partial);
        Float base = game * (1 - rain), own = Sky.active() ? Sky.apply(level, Sky.STARS, base, place(), true) : base;
        return left > 0 ? own / left : 0;
    }

    /** Dimensions with thick fog, as the Nether: with the mod's distances they have the fog of the air and the ordinary edge. */
    public static boolean thick(boolean game) {
        ClientLevel level = level();
        return game && (level == null || EndVeilRenderer.shaderPackInUse() || !Sky.covers(level, Sky.FOG_END, place()));
    }

    /** The game has set up its fog: the fog of the air goes with it, in open air only and not in the sky itself. */
    public static void fogDistances(Camera camera, FogRenderer.FogMode mode) {
        ClientLevel level = level();
        boolean open = mode == FogRenderer.FogMode.FOG_TERRAIN && level != null && camera.getFluidInCamera() == FogType.NONE
            && !(camera.getEntity() instanceof LivingEntity seeing && (seeing.hasEffect(MobEffects.BLINDNESS) || seeing.hasEffect(MobEffects.DARKNESS)))
            && !EndVeilRenderer.shaderPackInUse() && Sky.covers(level, Sky.FOG_END, camera.getPosition());
        if (!open) {
            AirFog.set(false, 0, 0);
            return;
        }
        // Where a biome has no distances of the mod's: the ones the newer versions have in open air.
        float start = Sky.apply(level, Sky.FOG_START, (Float) 0f, camera.getPosition(), true);
        float end = Sky.apply(level, Sky.FOG_END, (Float) 1024f, camera.getPosition(), true);
        AirFog.set(true, start, Math.max(end, start + 0.01f));
    }

    /** The game has switched its fog off, as for the hand and the screens. */
    public static void noFog() {
        AirFog.set(false, 0, 0);
    }

    private static GpuBufferSlice transform(Matrix4fc pose, Vector3f offset) {
        float[] colour = com.mojang.blaze3d.systems.RenderSystem.getShaderColor();
        return RenderSystem.getDynamicUniforms().writeTransform(pose, new Vector4f(colour), offset, new Matrix4f());
    }

    /** Draws the sky disc with the band of fog colour at the horizon; false where the game's own is to be drawn. */
    public static boolean disc(VertexBuffer disc, Matrix4f pose) {
        Vector3f offset = SkyBand.offset();
        if (offset == null) return false;
        try (RenderPass pass = new RenderPass(true)) {
            RenderPipeline chosen = SkyBand.select(Pipelines.GAME_SKY);
            if (chosen == Pipelines.GAME_SKY) return false;
            pass.setPipeline(chosen);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transform(pose, offset));
            pass.mesh(disc);
            return true;
        } catch (RuntimeException | LinkageError e) {
            SkyBand.fail(e);
            return false;
        }
    }

    /** Draws End Veil in place of the game's End sky; false where the game's own is to be drawn. */
    public static boolean endSky(Matrix4f pose) {
        try {
            RenderPipeline chosen = EndVeilRenderer.select(Pipelines.GAME_END_SKY);
            if (chosen == Pipelines.GAME_END_SKY) return false;
            if (cube == null) cube = cube();
            try (RenderPass pass = new RenderPass(true)) {
                pass.setPipeline(chosen);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", transform(pose, new Vector3f()));
                if (EndVeilRenderer.starPicture() != null) pass.bindTexture("Sampler0", EndVeilRenderer.starPicture(), EndVeilRenderer.starSampler());
                pass.mesh(cube);
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            EndVeilRenderer.compilationFailed(e);
            return false;
        }
    }

    /** The six faces of the End sky, 100 blocks away. The shader only asks for the direction. */
    private static VertexBuffer cube() {
        try (var bytes = Compat.bytes(24 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int face = 0; face < 6; face++) {
                Matrix4f turn = new Matrix4f();
                if (face < 4) turn.rotateX((float) Math.PI / 2 * face);
                else turn.rotateZ((float) Math.PI / 2 * (face == 4 ? 1 : -1));
                float[][] corners = {{-100, -100}, {-100, 100}, {100, 100}, {100, -100}};
                for (float[] corner : corners) builder.addVertex(turn, corner[0], -100, corner[1]).setUv(0, 0).setColor(-1);
            }
            VertexBuffer made = new VertexBuffer(VertexBuffer.Usage.STATIC);
            made.bind();
            made.upload(builder.buildOrThrow());
            VertexBuffer.unbind();
            return made;
        }
    }
}
