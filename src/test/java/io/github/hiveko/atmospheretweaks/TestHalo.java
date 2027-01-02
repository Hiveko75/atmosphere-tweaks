package io.github.hiveko.atmospheretweaks;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.function.Predicate;

/** Checks of the sun and moon halo that need no running game; what it draws is checked in TestHaze and TestDrawing. */
public final class TestHalo {
    private static final float QUARTER = (float) Math.PI / 2, HALF = (float) Math.PI;
    private static final Predicate<Vector3f> FREE = to -> true, COVERED = to -> false;

    public static void main(String[] args) {
        places();
        rays();
        strengths();
        cover();
        frames();
        System.out.println("Halo checks passed");
    }

    private static void near(double value, double expected, double apart, String what) {
        assert Math.abs(value - expected) <= apart : what + ": " + value + " instead of " + expected;
    }

    /** The game's own order: a quarter to the west, then the body's angle, then its picture straight up. */
    private static void places() {
        for (float angle = -7; angle < 7; angle += 0.1f) {
            Vector3f drawn = new Matrix4f().rotateY(-QUARTER).rotateX(angle).transformDirection(new Vector3f(0, 1, 0));
            near(drawn.distance(SkyHalo.direction(angle)), 0, 1e-5, "angle " + angle);
        }
    }

    private static Vector3f row(Matrix4f m, int index) {
        Vector4f row = m.getRow(index, new Vector4f());
        return new Vector3f(row.x, row.y, row.z);
    }

    /** sky_halo.vsh, line by line. */
    private static Vector3f ray(Matrix4f projection, float x, float y) {
        Vector3f w = row(projection, 3);
        Vector3f across = row(projection, 0).sub(new Vector3f(w).mul(x)).cross(row(projection, 1).sub(new Vector3f(w).mul(y)));
        return w.dot(across) < 0 ? across.negate() : across;
    }

    /** The shader's direction for a place in the picture is the one the game's projection puts there, in every form the versions use. */
    private static void rays() {
        for (int form = 0; form < 8; form++) {
            boolean zeroToOne = (form & 1) != 0, reversed = (form & 2) != 0, sway = (form & 4) != 0;
            Matrix4f projection = new Matrix4f().setPerspective(1.2f, 16f / 9, reversed ? 800 : 0.05f, reversed ? 0.05f : 800, zeroToOne);
            if (sway) projection.translate(0.1f, -0.05f, 0).rotateZ(0.1f).rotateX(0.05f).scale(1, 1.3f, 1);
            Vector3f[] corners = {ray(projection, -1, -1), ray(projection, 1, -1), ray(projection, -1, 1), ray(projection, 1, 1)};
            for (Vector3f far : new Vector3f[]{new Vector3f(0, 0, -1), new Vector3f(0.5f, 0.2f, -1), new Vector3f(-0.7f, -0.3f, -1)}) {
                Vector4f clip = projection.transform(new Vector4f(far, 0));
                float x = clip.x / clip.w, y = clip.y / clip.w;
                near(ray(projection, x, y).normalize().distance(new Vector3f(far).normalize()), 0, 1e-4, "form " + form);
                // What the graphics card makes of the four corners in between.
                Vector3f low = new Vector3f(corners[0]).lerp(corners[1], (x + 1) / 2), high = new Vector3f(corners[2]).lerp(corners[3], (x + 1) / 2);
                near(low.lerp(high, (y + 1) / 2).normalize().distance(new Vector3f(far).normalize()), 0, 1e-4, "between, form " + form);
            }
        }
    }

    private static void strengths() {
        near(SkyHalo.sunLight(1, 1), 1, 0, "noon");
        near(SkyHalo.sunLight(1, 0), 0, 0, "rain");
        near(SkyHalo.sunLight(-0.1f, 1), 0, 0, "below the horizon");
        near(SkyHalo.sunLight(0, 1), 0.5, 1e-5, "on the horizon");
        near(SkyHalo.moonLight(1, -1, 1, 1), 1, 0, "midnight");
        near(SkyHalo.moonLight(1, 0.2f, 1, 1), 0, 0, "moon by day");
        near(SkyHalo.moonLight(1, -1, 1, 0), 0, 0, "new moon");
        float[] phases = {1, 0.75f, 0.5f, 0.25f, 0, 0.25f, 0.5f, 0.75f};
        for (int phase = 0; phase < 8; phase++) near(SkyHalo.litPart(phase), phases[phase], 0, "phase " + phase);
        Vector3f low = SkyHalo.sunColour(0), high = SkyHalo.sunColour(1);
        assert low.x == 1 && high.x == 1 && low.y < high.y && low.z < high.z : low + " " + high;
    }

    private static void cover() {
        Vector3f body = SkyHalo.direction(0.7f);
        for (int i = 0; i < SkyCover.PLACES; i++) {
            Vector3f place = SkyCover.place(body, i);
            near(place.length(), 1, 1e-5, "place " + i);
            near(place.distance(body), i == 0 ? 0 : 0.06, 1e-3, "place " + i);
        }
        SkyCover cover = new SkyCover();
        float shown = 0;
        for (int i = 0; i < 100; i++) {
            float next = cover.look(body, 0.016f, FREE);
            assert next >= shown && next - shown < 0.16f : shown + " " + next;
            shown = next;
        }
        near(shown, 1, 1e-3, "free");
        // One side is covered: four of five places stay free.
        for (int i = 0; i < 200; i++) shown = cover.look(body, 0.016f, to -> to.z < 0.03f);
        near(shown, 0.8, 1e-2, "one side");
        for (int i = 0; i < 200; i++) shown = cover.look(body, 0.016f, COVERED);
        near(shown, 0, 1e-3, "covered");
        for (int i = 0; i < 50; i++) cover.look(body, 0.016f, FREE);
        cover.forget();
        near(cover.look(body, 0, FREE), 0, 0, "another world");
    }

    private static SkyHalo.Light settled(HaloSky sky, Predicate<Vector3f> open) {
        SkyHalo.Light light = null;
        for (int i = 0; i < 40; i++) light = SkyHalo.light(sky, 0.1f, open);
        return light;
    }

    private static void same(Vector3f value, float x, float y, float z, String what) {
        assert value.distance(new Vector3f(x, y, z)) < 1e-3 : what + ": " + value;
    }

    private static void frames() {
        SkyHalo.worldChanged();
        HaloSky noon = new HaloSky(0, HALF, 1, 0, new Matrix4f(), Vec3.ZERO);
        SkyHalo.Light light = settled(noon, FREE);
        same(light.sun(), 0, 1, 0, "sun at noon");
        same(light.sunLight(), 1, 0.82f, 0.5f, "light at noon");
        same(light.moonLight(), 0, 0, 0, "moon at noon");
        assert settled(noon, COVERED) == null : "under a roof";

        HaloSky midnight = new HaloSky(HALF, 0, 1, 0, new Matrix4f(), Vec3.ZERO);
        light = settled(midnight, FREE);
        same(light.moon(), 0, 1, 0, "moon at midnight");
        same(light.moonLight(), 0.07f, 0.09f, 0.12f, "light at midnight");
        same(light.sunLight(), 0, 0, 0, "sun at midnight");
        assert settled(new HaloSky(HALF, 0, 1, 4, new Matrix4f(), Vec3.ZERO), FREE) == null : "new moon";

        // The sun rises in the east: in the middle of the picture for a camera that looks there.
        HaloSky morning = new HaloSky(-QUARTER, QUARTER, 1, 0, new Matrix4f().rotateY(QUARTER), Vec3.ZERO);
        light = settled(morning, FREE);
        same(light.sun(), 0, 0, -1, "sunrise");
        same(light.sunLight(), 0.5f, 0.28f, 0.13f, "light at sunrise");

        boolean before = AtmosphereTweaks.settings().sunInRain;
        AtmosphereTweaks.settings().sunInRain = false;
        try {
            assert settled(new HaloSky(0, HALF, 0, 0, new Matrix4f(), Vec3.ZERO), FREE) == null : "full rain";
        } finally {
            AtmosphereTweaks.settings().sunInRain = before;
        }
    }
}
