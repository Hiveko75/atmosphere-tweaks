package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.gl.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import org.lwjgl.opengl.GL20C;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fog in the air, with the distances of "Sky, fog and colours". From 1.21.6 on the game has two fogs: one in the air, whose
 * distances the mod sets, and one that hides the edge of the view. 1.21.1 has only the second. So its fog function,
 * which nearly all of its shaders share, and Sodium's terrain shader get the first one added in front; three numbers of
 * the mod's say from where to where it goes and whether there is any. Without them the shaders draw what they drew
 * before. A shader pack of Iris has shaders of its own, which are left alone.
 */
public final class AirFog {
    private static final String VALUES = "AtmosphereAirFog";
    private static final Pattern GAME = Pattern.compile("vec4 linear_fog\\(vec4 (\\w+), float (\\w+), float (\\w+), float (\\w+), vec4 (\\w+)\\) *\\{");
    private static final Pattern SODIUM_COLOUR = Pattern.compile("(?m)^([ \\t]*)color *\\*= *v_Color *;.*$");

    private static final Int2IntOpenHashMap places = new Int2IntOpenHashMap();
    private static float from, to;
    private static boolean on, paused;

    static {
        places.defaultReturnValue(Integer.MIN_VALUE);
    }

    private AirFog() {}

    static void set(boolean wanted, float start, float end) {
        on = wanted;
        from = start;
        to = end;
        RenderSystem.airFog(on, from, to);
    }

    /** The clouds have no fog of the air in the newer versions either. */
    public static void pause(boolean wanted) {
        paused = wanted;
    }

    /** This program is about to be deleted; its number can be given to another one. */
    public static void forget(int program) {
        places.remove(program);
    }

    /** Called while this program is in use, after the game or Sodium has set its own values. */
    public static void upload(int program) {
        int place = places.get(program);
        if (place == Integer.MIN_VALUE) places.put(program, place = GL20C.glGetUniformLocation(program, VALUES));
        if (place >= 0) GL20C.glUniform3f(place, from, to, on && !paused ? 1 : 0);
    }

    /** The same for a program of Sodium's, a few times a frame. Its place is asked for anew, as nothing says when it goes. */
    public static void uploadToCurrent() {
        int program = GL20C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        if (program == 0) return;
        int place = GL20C.glGetUniformLocation(program, VALUES);
        if (place >= 0) GL20C.glUniform3f(place, from, to, on && !paused ? 1 : 0);
    }

    /** The parts of a shader of the game's, in which its fog function is given the fog of the air as well. */
    public static List<String> game(List<String> parts) {
        for (int i = 0; i < parts.size(); i++) {
            String changed = game(parts.get(i));
            if (changed != null) {
                List<String> all = new java.util.ArrayList<>(parts);
                all.set(i, changed);
                return all;
            }
        }
        return parts;
    }

    static String game(String text) {
        Matcher fog = GAME.matcher(text);
        if (text.contains(VALUES) || !fog.find()) return null;
        String colour = fog.group(1), distance = fog.group(2), fogColour = fog.group(5);
        return text.substring(0, fog.start())
            + "uniform vec3 " + VALUES + "; // Atmosphere Tweaks: the fog in the air, from, to, and 1 while there is any\n"
            + text.substring(fog.start(), fog.end())
            + "\n    " + mixed(colour, distance, fogColour) + text.substring(fog.end());
    }

    /** Sodium's terrain shader with the fog of the air on the colour of the block, before its own fog. */
    public static String sodium(String text) {
        if (text == null || text.contains(VALUES) || !text.contains("u_BlockTex") || !text.contains("u_FogColor") || !text.contains("v_FragDistance")) return text;
        Matcher colour = SODIUM_COLOUR.matcher(text);
        int main = text.indexOf("void main()");
        if (main < 0 || !colour.find(main)) return text;
        return text.substring(0, main)
            + "uniform vec3 " + VALUES + "; // Atmosphere Tweaks: the fog in the air, from, to, and 1 while there is any\n"
            + text.substring(main, colour.end())
            + "\n#ifdef USE_FOG\n" + colour.group(1) + mixed("color", "v_FragDistance", "u_FogColor") + "\n#endif"
            + text.substring(colour.end());
    }

    private static String mixed(String colour, String distance, String fogColour) {
        return "if (" + VALUES + ".z > 0.5) " + colour + ".rgb = mix(" + colour + ".rgb, " + fogColour + ".rgb, clamp((" + distance + " - "
            + VALUES + ".x) / (" + VALUES + ".y - " + VALUES + ".x), 0.0, 1.0) * " + fogColour + ".a);";
    }
}
