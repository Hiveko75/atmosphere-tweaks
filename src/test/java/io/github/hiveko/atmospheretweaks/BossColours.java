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
