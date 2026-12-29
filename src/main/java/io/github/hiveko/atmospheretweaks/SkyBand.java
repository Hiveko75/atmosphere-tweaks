package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/**
 * The band of fog colour at the horizon, part of "Sky, fog and colours": the sky has one flat colour, shaded into the
 * fog colour only in the lowest 10 degrees, and up to 28 degrees in the red dusk and dawn. The game's own shader
 * spreads the fog colour over the whole sky. The numbers are the resource pack's (its shaders/core/sky.*). Different
 * from the pack since 26 December 2026: behind the haze ring the red dusk's and dawn's band sinks away from the sun and
 * fades from the horizon up. With the ring off it is the pack's.
 *
 * <p>The game draws its sky disc as before, with this pipeline in place of its own. Not while an Iris shader pack is
 * in use, which draws its own sky.
 */
public final class SkyBand {
    private static final Identifier VANILLA_SHADER = Identifier.withDefaultNamespace("core/sky");
    private static boolean on, failed;

    private SkyBand() {}

    /** Made on first use, so that the class can be loaded without a running game. */
    static RenderPipeline pipeline() {
        return PipelineHolder.INSTANCE;
    }

    private static final class PipelineHolder {
        private static final RenderPipeline INSTANCE = Pipelines.skyBand();
    }

    /** The setting. Also lifts a failure, so that a resource reload or a changed setting tries again. */
    static void set(boolean wanted) {
        on = wanted;
        failed = false;
    }

    private static boolean active() {
        return on && !failed && !EndVeilRenderer.shaderPackInUse();
    }

    /**
     * What the game writes as this draw's model offset (nothing), with the red dusk's and dawn's share in x and, while
     * the haze ring is wanted, the sun's side in y. Null where the band is not drawn: then the game's own call stays as it is.
     */
    public static Vector3f offset() {
        if (!active()) return null;
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null) return null;
        float partial = Compat.partial();
        float ticks = Math.floorMod(Compat.time(level), 24000L) + partial;
        return new Vector3f(redTime(ticks), HazeRing.wanted() ? sunSide(ticks) : 0f, 0f);
    }

    /** The side the sun is on at a time of day in ticks: 1 for the east (+x), from midnight to noon, -1 for the west. */
    static float sunSide(float ticks) {
        return Math.cos(ticks / 24000.0 * Math.PI * 2.0) < 0.0 ? -1f : 1f;
    }

    /** The share of the red dusk or dawn at a time of day in ticks: the hours of the red fog colour in the sky table. */
    static float redTime(float ticks) {
        float dusk = rise(12000f, 12375f, ticks) * (1f - rise(13125f, 13500f, ticks));
        float dawn = rise(22000f, 22375f, ticks) * (1f - rise(23125f, 23500f, ticks));
        return Math.min(1f, Math.max(dusk, dawn) * 1.35f);
    }

    private static float rise(float from, float to, float at) {
        float t = Math.clamp((at - from) / (to - from), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Called where the game picks the pipeline for its sky disc. A pipeline another mod has put there stays. */
    public static RenderPipeline select(RenderPipeline vanilla) {
        return active() && Compat.uses(vanilla, VANILLA_SHADER) ? Compat.working(pipeline()) : vanilla;
    }

    /** The separate sky pass can fall back before the game binds its pipeline. */
    public static RenderPipeline selectOrVanilla(RenderPipeline vanilla) {
        try {
            return select(vanilla);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
            return vanilla;
        }
    }

    public static <T> T transform(String name, T game, T band, boolean selected) {
        return selected && band != null && "DynamicTransforms".equals(name) ? band : game;
    }

    public static void fail(Throwable e) {
        if (!failed) AtmosphereTweaks.LOG.warn("The band of fog colour at the horizon failed. The game's own sky is drawn until the settings change or resources reload", e);
        failed = true;
    }
}
