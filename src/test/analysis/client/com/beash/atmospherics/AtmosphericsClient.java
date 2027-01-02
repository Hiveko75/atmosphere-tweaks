package com.beash.atmospherics;

/** Only on the test classpath. Exercise the optional mod's public configuration contract. */
public final class AtmosphericsClient {
    private static boolean enabled = false;
    private static boolean flare = false;
    private static boolean broken = false;

    private AtmosphericsClient() {}

    public static void clouds(boolean on) {
        enabled = on;
    }

    public static void lensFlare(boolean on) {
        flare = on;
    }

    public static void failReads(boolean fail) {
        broken = fail;
    }

    public static Config getConfig() {
        if (broken) throw new IllegalStateException("configuration unavailable");
        return new Config(enabled, flare);
    }

    public static final class Config {
        public final Options clouds = new Options();

        public final boolean celestialLensFlare;

        private Config(boolean enabled, boolean flare) {
            clouds.enabled = enabled;
            celestialLensFlare = flare;
        }
    }

    public static final class Options {
        public boolean enabled;
    }
}
