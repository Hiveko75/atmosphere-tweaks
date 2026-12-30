package io.github.hiveko.atmospheretweaks;

import java.util.Arrays;
import org.joml.Vector4f;

/** Shared by all six TestStorm suites, including the 1.21.1 port without TestSky. */
final class BossColours {
    private BossColours() {}

    static void check() {
        HazeSettings.Look look = new HazeSettings().look("minecraft:plains");
        look.strength = look.nightStrength = 0.8f;
        look.dayColor = 0xA04082;
        look.nightColor = 0x352345;
        look.rainColor = 0x789ABB;
        look.thunderColor = 0x435E7A;
        HazeSettings.Tint violet = new HazeSettings.Tint();
        violet.color = 0xD55246;
        violet.sunsetStart = 11500;
        violet.sunsetEnd = 13500;
        violet.sunriseStart = 22000;
        violet.sunriseEnd = 24000;
        violet.top = 65;
        violet.topAway = 10;
        scene(look, violet, 6000, 1, 0, 0, 0);
        scene(look, violet, 18000, 0, 0, 0, 0);
        scene(look, violet, 23000, 0, 0, 0, 0);
        scene(look, violet, 13250, 0.2f, 0, 0, 0.25f);
        scene(look, violet, 13775, 0, 0, 0, 0.6f);
        scene(look, violet, 12500, 0.5f, 1, 0.7f, 0);
        // A pack with no day colour borrows the fog, including during weather and biome fades.
        look.dayColor = -1;
        scene(look, null, 6000, 1, 0, 0, 0);
        scene(look, violet, 13250, 0.5f, 0.3f, 0, 0.1f);
        twilight();
        nightVision(look);
    }

    private static void nightVision(HazeSettings.Look look) {
        BossDarkening full = BossDarkening.at(1);
        assert full.withNightVision(new Vector4f(0, 0.8f, 1, 1), 1).equals(full);
        assert full.withNightVision(new Vector4f(0.1f, 0.1f, 0.1f, 1), 1).equals(full);
        for (float night : new float[]{0, 0.35f, 0.85f, 0.99999f, 1}) {
            for (int day : new int[]{0xD5E8FF, -1}) {
                look.dayColor = day;
                visionFade(look, new Vector4f(0.61f, 0.73f, 0.88f, 1), night);
                visionFade(look, new Vector4f(0.93f, 0.28f, 0.1f, 1), night);
                // The brightest channel switches from green to red during this fade.
                visionFade(look, new Vector4f(0.57f, 0.62f, 0.45f, 1), night);
            }
        }
    }

    /** Apply the two vanilla steps forward, independently of the ring's inverse calculation. */
    private static Vector4f fog(Vector4f plain, float amount, float night) {
        float r = plain.x * (1 - 0.3f * amount);
        float g = plain.y * (1 - 0.4f * amount);
        float b = plain.z * (1 - 0.4f * amount);
        float scale = 1 - night + night / Math.max(r, Math.max(g, b));
        return new Vector4f(r * scale, g * scale, b * scale, 1);
    }

    private static void visionFade(HazeSettings.Look look, Vector4f plain, float night) {
        Vector4f clear = fog(plain, 0, night);
        HazeState state = new HazeState(), reference = new HazeState();
        BossDarkening.at(0).update(reference, look, 1, clear, 0, null, 6000, 0, 0);
        Vector4f sunset = new Vector4f(1, 0.45f, 0.1f, 0.3f);
        float[] base = BossDarkening.at(0).ringColour(reference, sunset);
        for (int tick = 0; tick <= 200; tick++) {
            float amount = tick <= 20 ? tick / 20f : Math.min(1f, (200 - tick) / 80f);
            Vector4f drawn = fog(plain, amount, night);
            BossDarkening boss = BossDarkening.at(amount).withNightVision(drawn, night);
            boss.update(state, look, 1, drawn, 0.05f, null, 6000, 0, 0);
            assert Math.abs(state.r - reference.r) < 2e-6f;
            assert Math.abs(state.g - reference.g) < 2e-6f;
            assert Math.abs(state.b - reference.b) < 2e-6f;
            float[] ring = boss.ringColour(state, sunset);
            Vector4f tint = boss.twilight(0xFFFFFF, 0.4f);
            assert tint.w == 0.4f;
            for (int i = 0; i < 3; i++) {
                float factor = drawn.get(i) / clear.get(i);
                assert Math.abs(ring[i] - Math.min(1, base[i] * factor)) < 2e-6f;
                assert Math.abs(tint.get(i) - Math.min(1, factor)) < 2e-6f;
            }
        }
    }

    private static void scene(HazeSettings.Look look, HazeSettings.Tint violet, float ticks,
                              float day, float rain, float thunder, float share) {
        HazeState reference = new HazeState(), state = new HazeState();
        Vector4f sunset = new Vector4f(0.9f, 0.25f, 0.2f, share);
        for (float amount : new float[]{0, 0.5f, 1, 0.5f, 0}) {
            float red = 1 - amount * 0.3f, other = 1 - amount * 0.4f;
            Vector4f fog = new Vector4f(0.5f * red, 0.25f * other, 0.75f * other, 1);
            Vector4f before = new Vector4f(fog);
            reference.ring(look, day, 0.5f, 0.25f, 0.75f, 0.05f,
                    violet == null ? -1 : violet.color, violet == null ? 0 : violet.at(ticks),
                    violet == null ? Float.NaN : 65, violet == null ? Float.NaN : 10, rain, thunder);
            BossDarkening boss = BossDarkening.at(amount);
            boss.update(state, look, day, fog, 0.05f, violet, ticks, rain, thunder);
            float[] expected = reference.mixedWith(sunset.x, sunset.y, sunset.z, sunset.w);
            float[] shown = boss.ringColour(state, sunset);
            if (amount == 0) assert Arrays.equals(expected, shown);
            assert Math.abs(shown[0] - expected[0] * red) < 1e-6f;
            assert Math.abs(shown[1] - expected[1] * other) < 1e-6f;
            assert Math.abs(shown[2] - expected[2] * other) < 1e-6f;
            assert fog.equals(before) && state.strength == reference.strength && state.red == reference.red;
            assert Arrays.equals(state.ringAngles(), reference.ringAngles()) && state.topAwayAngle() == reference.topAwayAngle();
        }
    }

    private static void twilight() {
        Vector4f clear = BossDarkening.at(0).twilight(0xFF8040, 0.35f);
        Vector4f half = BossDarkening.at(0.5f).twilight(0xFF8040, 0.35f);
        Vector4f full = BossDarkening.at(1).twilight(0xFF8040, 0.35f);
        assert clear.equals(new Vector4f(1, 128 / 255f, 64 / 255f, 0.35f));
        assert half.equals(new Vector4f(0.85f, clear.y * 0.8f, clear.z * 0.8f, clear.w));
        assert full.equals(new Vector4f(0.7f, clear.y * 0.6f, clear.z * 0.6f, clear.w));
    }
}
