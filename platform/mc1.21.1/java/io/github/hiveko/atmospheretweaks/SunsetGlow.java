package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;

/**
 * The sunset and sunrise colour that the game mixes into its fog while the camera looks towards the sun, and how much
 * of it: as FogRenderer.setupColor does it in 1.21.1, with the mod's colour ({@link SkyColours#sunrise}).
 */
final class SunsetGlow {
    private SunsetGlow() {}

    /** The colour, and its share (0 to 1) in the last place; no share where the fog is not that of the air. */
    static Vector4f now(Minecraft client, float sunAngle, float partial) {
        Camera camera = Compat.camera();
        if (client.level == null || camera.getFluidInCamera() != FogType.NONE) return new Vector4f(0);
        return of(camera, client.level, sunAngle, client.options.getEffectiveRenderDistance(), partial);
    }

    /** sunAngle: in radians, 0 at noon; distance: the render distance in chunks. */
    static Vector4f of(Camera camera, ClientLevel level, float sunAngle, int distance, float partial) {
        if (distance < 4) return new Vector4f(0);
        float towards = camera.getLookVector().x() * (Mth.sin(sunAngle) > 0 ? -1 : 1);
        if (towards <= 0) return new Vector4f(0);
        // Null while the sun is too far below the horizon.
        float[] glow = SkyColours.sunrise(level.effects().getSunriseColor(level.getTimeOfDay(partial), partial));
        return glow == null ? new Vector4f(0) : new Vector4f(glow[0], glow[1], glow[2], Math.min(1, towards) * glow[3]);
    }
}
