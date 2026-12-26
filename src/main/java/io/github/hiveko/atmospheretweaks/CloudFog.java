package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

/**
 * The fog colour in the clouds from noon to midnight: the one the morning has with the sun at the same height (asked
 * for by Hiveko, 26 December 2026; the resource pack does not do this).
 *
 * <p>About half of a cloud's colour is the fog colour, and the sun's light is added on top. The fog colours of evening
 * and morning are not a mirror: the red fog comes in while the evening sun is still up, but in the morning it is gone
 * before the sun is as high, and towards the rising sun the game mixes a bright orange (the pack's) into the fog where
 * the evening has the game's own darker one. So the same light looked weaker on the clouds of the evening. Only the
 * clouds get this colour; the sky, the fog and the haze ring keep theirs.
 */
final class CloudFog {
    private CloudFog() {}

    /** For a tick of the evening the one of the morning with the sun at the same height; every other tick stays. */
    static double morning(double time) {
        return time > 6000 && time < 18000 ? (36000 - time) % 24000 : time;
    }

    /** What the clouds' fog colour has more (or less) than the fog colour of this frame; all zero in the morning. */
    static Vector3f shift(Minecraft client, ClientLevel level, float partial) {
        CameraRenderState state = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        // Under water, in lava and in powder snow the fog has a colour of another kind.
        if (state.fogType != FogType.NONE && state.fogType != FogType.ATMOSPHERIC) return new Vector3f();
        Camera camera = client.gameRenderer.mainCamera();
        float night = camera.entity() instanceof LivingEntity seeing && seeing.hasEffect(MobEffects.NIGHT_VISION)
            && !seeing.hasEffect(MobEffects.DARKNESS) ? GameRenderer.nightVisionScale(seeing, partial) : 0;
        return shift(camera, state.fogData.color, night, client.options.getEffectiveRenderDistance(), level, partial);
    }

    /** The same for a camera; drawn: the fog colour of this frame, as the game's shaders get it; night: see below. */
    static Vector3f shift(Camera camera, Vector4fc drawn, float night, int distance, ClientLevel level, float partial) {
        var probe = camera.attributeProbe();
        // As AtmosphericFogEnvironment.getBaseColor works out the fog colour (read in 26.4.1). Asking for the two
        // colours also makes sure that Sky has this tick's.
        Vector3fc fog = probe.getValue(EnvironmentAttributes.FOG_COLOR, partial);
        Vector4fc glow = probe.getValue(EnvironmentAttributes.SUNRISE_SUNSET_COLOR, partial);
        double[] fogs = Sky.eveningFog(), glows = Sky.eveningGlow();
        if (fogs == null || glows == null) return new Vector3f();
        float towards = 0;
        if (distance >= 4) {
            float side = Mth.sin(probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial) * 0.017453292f) > 0 ? -1 : 1;
            towards = (camera.isPanoramicMode() ? camera.panoramicForwards() : camera.forwardVector()).dot(side, 0, 0);
        }
        float share = Math.min(probe.getValue(EnvironmentAttributes.SKY_FOG_END_DISTANCE, partial) / 16f, distance);
        share = 1 - (float) Math.pow(Mth.clampedLerp(share / 32f, 0.25f, 1f), 0.25);
        return shift(drawn, night, fog, glow, fogs, glows, probe.getValue(EnvironmentAttributes.SKY_COLOR, partial),
            towards, share, level.getRainLevel(partial), level.getThunderLevel(partial));
    }

    /**
     * @param drawn   the fog colour of this frame, as the game's shaders get it
     * @param night   how much of night vision is in it, 0 to 1
     * @param fog     the biomes' fog colour in it
     * @param glow    the sunrise and sunset colour, which the game mixes in towards the sun
     * @param fogs    the fog colour of this tick (first three) and the one the clouds should have (last three)
     * @param glows   the same for the glow, four numbers each
     * @param sky     the sky colour, before the rain darkens it
     * @param towards how much the camera looks towards the sun's side, -1 to 1
     * @param share   how much of the sky colour is in the fog colour
     */
    static Vector3f shift(Vector4fc drawn, float night, Vector3fc fog, Vector4fc glow, double[] fogs, double[] glows,
                          Vector3fc sky, float towards, float share, float rain, float thunder) {
        towards = Math.max(towards, 0);
        float[] plain = new float[3];
        int strongest = 0;
        for (int i = 0; i < 3; i++) {
            float dark = (1 - rain * (i == 2 ? 0.4f : 0.5f)) * (1 - thunder * 0.5f);
            plain[i] = Mth.lerp(share, Mth.lerp(towards * glow.w(), fog.get(i), glow.get(i)), sky.get(i) * dark);
            if (plain[i] > plain[strongest]) strongest = i;
        }
        float[] wanted = new float[3];
        for (int i = 0; i < 3; i++) {
            double now = Mth.lerp(towards * glows[3], fogs[i], glows[i]);
            double then = Mth.lerp(towards * glows[7], fogs[3 + i], glows[4 + i]);
            // Near the bottom of the world, with a boss's dark sky and with night vision the game then makes the
            // colour darker or brighter; the difference goes the same way. A part of the colour that is next to
            // nothing does not show how much, so it goes by the strongest one.
            int by = plain[i] > 0.02f ? i : strongest;
            float scale = plain[by] > 0.002f ? drawn.get(by) / plain[by] : 1;
            wanted[i] = Math.max(drawn.get(i) + (float) (then - now) * (1 - share) * scale, 0);
        }
        float factor = nightVision(night, Math.max(drawn.x(), Math.max(drawn.y(), drawn.z())), Math.max(wanted[0], Math.max(wanted[1], wanted[2])));
        return new Vector3f(wanted[0] * factor - drawn.x(), wanted[1] * factor - drawn.y(), wanted[2] * factor - drawn.z());
    }

    /**
     * Night vision multiplies a colour by 1 - night + night / its strongest part. This is the factor the new colour
     * should have had, divided by the old colour's, which is in it. The game leaves a colour alone that has a part of
     * exactly 0; its strongest part is then below what night vision would have made of it.
     *
     * @param drawn  the strongest part of the old colour, with night vision
     * @param wanted the strongest part of the new one, with the old one's factor
     */
    private static float nightVision(float night, float drawn, float wanted) {
        if (night <= 0 || drawn < night - 0.005f || wanted < 0.002f) return 1;
        if (night > 0.999f) return 1 / wanted;
        float before = Math.max((drawn - night) / (1 - night), 0.002f); // the old colour's strongest part without it
        float had = drawn / before;
        return (1 - night + night * had / wanted) / had;
    }
}
