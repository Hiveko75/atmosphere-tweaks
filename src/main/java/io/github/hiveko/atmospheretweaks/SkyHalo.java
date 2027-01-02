package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

import java.util.function.Predicate;

/**
 * The sun and moon halo ({@code sun_moon_halo}): a wide, soft light around the sun, and a similar but much fainter one
 * around the moon. It is drawn over the finished world, before the hand, so the sky and the clouds in front of it
 * brighten together. The light depends on the angle between a pixel and the sun, so it looks the same at every screen
 * size and field of view. (From Presentation Tweaks' test build 33; Hiveko chose the sun's look and the move, 2 January
 * 2027.)
 *
 * <p>It fades when blocks cover the sun ({@link SkyCover}), when it rains and while the sun sets. The moon's follows its
 * phase and waits for the night. None in a dimension without this sky, with the camera in a liquid, with Blindness or
 * Darkness, with a shader pack, and while the lens flare of the mod Atmospherics is on. Render thread only.
 */
final class SkyHalo {
    /** The shader's block: two directions and two lights of four floats each. */
    static final int BYTES = 64;

    /** The light right at the sun by day and while it is low, and at a full moon. Full light is 1. */
    private static final Vector3f DAY = new Vector3f(1.00f, 0.82f, 0.50f);
    private static final Vector3f LOW = new Vector3f(1.00f, 0.56f, 0.26f);
    private static final Vector3f MOON = new Vector3f(0.070f, 0.090f, 0.120f);
    /** Below this a halo cannot be seen in any picture. */
    private static final float NOTHING = 0.001f;

    private static final SkyCover SUN_COVER = new SkyCover(), MOON_COVER = new SkyCover();
    private static long lastTime;
    /** Atmospherics draws its lens flare; asked once a tick. */
    private static boolean otherFlare;
    /** Drawing failed: no halo until a setting changes or the resources are loaded again. */
    private static boolean failed;

    /** One frame's halo in the camera's own space: where the two bodies stand and their light. */
    record Light(Vector3f sun, Vector3f sunLight, Vector3f moon, Vector3f moonLight) {}

    private static final class PipelineHolder {
        static final RenderPipeline INSTANCE = Pipelines.skyHalo();
    }

    private SkyHalo() {}

    static RenderPipeline pipeline() {
        return PipelineHolder.INSTANCE;
    }

    static void tick() {
        otherFlare = AtmosphereTweaks.settings().sunMoonHalo && AtmosphericsCompat.lensFlareOn();
    }

    static void tryAgain() {
        failed = false;
    }

    static void worldChanged() {
        SUN_COVER.forget();
        MOON_COVER.forget();
    }

    /** Whether this frame may have a halo at all. */
    static boolean wanted() {
        return AtmosphereTweaks.settings().sunMoonHalo && !otherFlare && !failed && !EndVeilRenderer.shaderPackInUse();
    }

    /** The world is drawn and its projection still set. */
    static void draw() {
        if (!wanted()) return;
        try {
            Minecraft client = Minecraft.getInstance();
            HaloSky sky = client.level == null || blinded(client) ? null : Compat.haloSky(client.level);
            if (sky == null) return;
            ClientLevel level = client.level;
            float reach = Math.min(Math.max(client.options.getEffectiveRenderDistance() * 16f, 64f), 512f);
            Light light = light(sky, seconds(), to -> open(level, sky.eye(), to, reach));
            if (light != null) draw(light);
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            AtmosphereTweaks.LOG.error("Drawing the sun and moon halo failed. It is off until a setting changes or the resource packs are loaded again", e);
        }
    }

    private static float seconds() {
        long now = System.nanoTime();
        float seconds = Math.min(Math.max((now - lastTime) / 1e9f, 0f), 0.25f);
        lastTime = now;
        return seconds;
    }

    /** This frame's light, or null when there is none to draw. */
    static Light light(HaloSky sky, float seconds, Predicate<Vector3f> open) {
        Vector3f sun = direction(sky.sunAngle()), moon = direction(sky.moonAngle());
        // As strong as the sun and the moon are drawn, also with "sun and moon in the rain".
        float clear = clamp(SunInRain.strength(sky.clear(), sun.y, moon.y));
        float sunLight = sunLight(sun.y, clear), moonLight = moonLight(moon.y, sun.y, clear, litPart(sky.moonPhase()));
        // A halo that is not there needs no look at the blocks.
        if (sunLight > 0) sunLight *= SUN_COVER.look(sun, seconds, open);
        if (moonLight > 0) moonLight *= MOON_COVER.look(moon, seconds, open);
        if (sunLight < NOTHING && moonLight < NOTHING) return null;
        Vector3f colour = sunColour(sun.y).mul(sunLight);
        return new Light(sky.view().transformDirection(sun), colour, sky.view().transformDirection(moon), new Vector3f(MOON).mul(moonLight));
    }

    static void draw(Light light) {
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice values = new FrameMemory(encoder).write(BYTES, bytes -> {
            for (Vector3f v : new Vector3f[]{light.sun, light.sunLight, light.moon, light.moonLight}) {
                bytes.putFloat(v.x).putFloat(v.y).putFloat(v.z).putFloat(0);
            }
        });
        try (RenderPass pass = Compat.pass(encoder, "Atmosphere Tweaks halo", Compat.target())) {
            Compat.use(pass, pipeline());
            // The game's own, with the bobbing of the view and the tilt of a hit in it, so the halo stays on the sun.
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("SkyHalo", values);
            Compat.squares(pass, 1);
        }
    }

    /** Where in the world's sky the game draws a body that has turned this far: from the east over the top to the west. */
    static Vector3f direction(float angle) {
        return new Vector3f((float) -Math.sin(angle), (float) Math.cos(angle), 0);
    }

    /** How strong the sun's halo is, 0 to 1, by the sun's height (-1 to 1) and the weather. It goes down with the sun. */
    static float sunLight(float height, float clear) {
        return step(-0.08f, 0.08f, height) * clear;
    }

    /** The sun's light turns from orange near the horizon to a warm white higher up. */
    static Vector3f sunColour(float height) {
        return new Vector3f(LOW).lerp(DAY, step(0.05f, 0.45f, height));
    }

    /** The same for the moon, whose light also waits for the sun to be gone. */
    static float moonLight(float height, float sunHeight, float clear, float lit) {
        return step(-0.08f, 0.08f, height) * (1 - step(-0.15f, 0.10f, sunHeight)) * clear * lit;
    }

    /** The lit part of the moon for the game's eight phases, 0 the full moon and 4 the new moon. */
    static float litPart(int phase) {
        return Math.abs(Math.floorMod(phase, 8) - 4) / 4f;
    }

    private static float step(float from, float to, float value) {
        float t = clamp((value - from) / (to - from));
        return t * t * (3 - 2 * t);
    }

    private static float clamp(float value) {
        return Math.min(Math.max(value, 0f), 1f);
    }

    /** With these effects the game draws no sky. */
    private static boolean blinded(Minecraft client) {
        return client.getCameraEntity() instanceof LivingEntity living
            && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
    }

    /** Whether no block the eye cannot look through is in the way. Glass lets the light through. */
    private static boolean open(ClientLevel level, Vec3 eye, Vector3f to, float reach) {
        Vec3 end = eye.add(to.x * reach, to.y * reach, to.z * reach);
        return level.clip(new ClipContext(eye, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
            CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }
}
