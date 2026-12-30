package io.github.hiveko.atmospheretweaks;

import org.joml.Vector4f;

/** The two fog multipliers Minecraft interpolates while a boss darkens the sky. */
record BossDarkening(float red, float greenBlue) {
    private static final BossDarkening CLEAR = new BossDarkening(1f, 1f);
    private static final BossDarkening FULL = new BossDarkening(0.7f, 0.6f);

    static BossDarkening at(float amount) {
        if (amount <= 0f) return CLEAR;
        if (amount >= 1f) return FULL;
        return new BossDarkening(1f - 0.3f * amount, 1f - 0.4f * amount);
    }

    /**
     * Night vision brightens the fog after the boss darkens it. For a colour with peak p, the game
     * multiplies by 1 - n + n / p. The two peaks below already include the same brightness multiplier.
     * Their reciprocals give the ratio of brightness without and with the boss, even at full vision.
     * The game skips this step if any channel is zero.
     */
    BossDarkening withNightVision(Vector4f fog, float night) {
        if (night <= 0 || fog.x <= 0 || fog.y <= 0 || fog.z <= 0) return this;
        float other = Math.max(fog.y, fog.z);
        float drawn = Math.max(fog.x, other);
        float restored = Math.max(fog.x / red, other / greenBlue);
        // A peak below the vision strength means the supplied fog skipped vanilla brightening.
        if (drawn < night - 1e-6f) return this;
        float ratio = Math.max(greenBlue, 1 - night / drawn + night / restored);
        return new BossDarkening(red / ratio, greenBlue / ratio);
    }

    /** Keep the biome fade independent of the boss fade. Packs without a day colour use the game's
     * already darkened fog. Remove its boss factors before smoothing, then apply them once at draw time.
     * The original fog stays untouched for horizonColor(). */
    void update(HazeState state, HazeSettings.Look look, float day, Vector4f fog, float seconds,
                HazeSettings.Tint violet, float ticks, float rain, float thunder) {
        state.ring(look, day, fog.x / red, fog.y / greenBlue, fog.z / greenBlue, seconds,
                violet == null ? -1 : violet.color, violet == null ? 0f : violet.at(ticks),
                violet == null ? Float.NaN : violet.top, violet == null ? Float.NaN : violet.topAway, rain, thunder);
    }

    float[] ringColour(HazeState state, Vector4f sunset) {
        float[] colour = state.mixedWith(sunset.x, sunset.y, sunset.z, sunset.w);
        colour[0] = Math.min(1f, colour[0] * red);
        colour[1] *= greenBlue;
        colour[2] *= greenBlue;
        return colour;
    }

    Vector4f twilight(int colour, float alpha) {
        return new Vector4f(Math.min(1f, ((colour >> 16) & 255) / 255f * red),
                ((colour >> 8) & 255) / 255f * greenBlue, (colour & 255) / 255f * greenBlue, alpha);
    }
}
