package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * The sunset and sunrise colour that the game mixes into its fog while the camera looks towards the sun, and how much
 * of it: as AtmosphericFogEnvironment.getBaseColor does it (read in 26.4.1).
 */
final class SunsetGlow {
    private SunsetGlow() {}

    /** The colour, and its share (0 to 1) in the last place; no share where the fog is not that of the air. */
    static Vector4f now(Minecraft client, float sunAngle, float partial) {
        if (!Compat.fogOfTheAir()) return new Vector4f(0);
        return of(Compat.camera(), sunAngle, client.options.getEffectiveRenderDistance(), partial);
    }

    /** sunAngle: in radians, 0 at noon; distance: the render distance in chunks. */
    static Vector4f of(Camera camera, float sunAngle, int distance, float partial) {
        if (distance < 4) return new Vector4f(0);
        float towards = Compat.looking(camera).dot(Mth.sin(sunAngle) > 0 ? -1 : 1, 0, 0);
        if (towards <= 0) return new Vector4f(0);
        Vector4fc glow = Compat.colour(camera.attributeProbe(), EnvironmentAttributes.SUNRISE_SUNSET_COLOR, partial);
        return new Vector4f(glow.x(), glow.y(), glow.z(), Math.min(1, towards) * glow.w());
    }
}
