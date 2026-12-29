package io.github.hiveko.atmospheretweaks.api;

import java.util.function.Predicate;

import org.slf4j.LoggerFactory;

/**
 * For other mods: parts of Atmosphere Tweaks that are left out for the moment, for example while a shader pack
 * draws its own haze or its own ripples on water. The mod asks on every tick; a part that is left out is gone at
 * once and comes back as soon as the answer changes.
 *
 * <p>The names are those of the Atmosphere resource pack's particles: {@link #NETHER_HAZE}, {@link #END_HAZE},
 * {@link #OVERWORLD_HAZE} (the haze and the low mist of the Overworld together) and {@link #RAIN_RING}. Leaving
 * out the rain rings brings the game's own rain drops on water back.
 */
public final class Parts {
    public static final String NETHER_HAZE = "nether_haze";
    public static final String END_HAZE = "end_haze";
    public static final String OVERWORLD_HAZE = "overworld_haze";
    public static final String RAIN_RING = "rain_ring";

    private static final class Rule {
        final Predicate<String> predicate;
        volatile boolean failed;

        Rule(Predicate<String> test) {
            this.predicate = test;
        }
    }

    private static volatile Rule leftOut;

    private Parts() {}

    /**
     * Sets the question "is this part left out now?". It is asked a few times per tick, on the client thread and
     * on the thread that makes the game's particles, so it has to be quick and safe from any thread. One mod can
     * set it; a second call replaces the first. Null takes it away.
     */
    public static void leftOutWhen(Predicate<String> test) {
        leftOut = test == null ? null : new Rule(test);
    }

    /**
     * True in the versions of the mod that draw the haze, the rain rings and the dust after an Iris shader pack's last
     * pass (Minecraft 26.1.2 and newer), so that they show on its picture. False where a shader pack's picture covers
     * them; there it saves work to leave them all out while one is on.
     */
    public static boolean shownWithShaderPacks() {
        return io.github.hiveko.atmospheretweaks.AtmosphereTweaks.drawsAfterShaderPack();
    }

    /** True while the part is left out. A question that throws is not asked again. */
    public static boolean leftOut(String part) {
        Rule rule = leftOut;
        if (rule == null || rule.failed) return false;
        try {
            return rule.predicate.test(part);
        } catch (RuntimeException | LinkageError e) {
            rule.failed = true;
            LoggerFactory.getLogger("Atmosphere Tweaks").warn("Another mod's rule for leaving parts out failed; ignoring that rule", e);
            return false;
        }
    }
}
