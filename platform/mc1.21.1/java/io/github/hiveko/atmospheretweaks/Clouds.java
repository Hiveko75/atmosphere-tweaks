package io.github.hiveko.atmospheretweaks;

/**
 * 1.21.1 draws its clouds in another way (one mesh with a picture), and Sodium in yet another, so the soft clouds and the
 * light on them are not in this version. The colour of the clouds is ({@link SkyColours}).
 */
final class Clouds {
    static final boolean AVAILABLE = false;

    private Clouds() {}

    static void set(boolean softClouds, boolean cloudLight) {}

    static boolean inUse() {
        return false;
    }
}
