package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/** Fog helpers for the sky on 1.21.1, which has no soft clouds. */
final class CloudFog {
    private CloudFog() {}

    static float nightVision(Camera camera, float partial) {
        return camera.getEntity() instanceof LivingEntity seeing && seeing.hasEffect(MobEffects.NIGHT_VISION)
            && !seeing.hasEffect(MobEffects.DARKNESS) ? GameRenderer.getNightVisionScale(seeing, partial) : 0;
    }

    /** For a tick of the evening the one of the morning with the sun at the same height; every other tick stays. */
    static double morning(double time) {
        return time > 6000 && time < 18000 ? (36000 - time) % 24000 : time;
    }
}
