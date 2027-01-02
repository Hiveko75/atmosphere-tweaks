package com.beash.atmospherics;

/** Only on the test classpath. Exercise the optional mod's public configuration contract. */
public final class AtmosphericsClient {
    private static boolean enabled = false;
    private static boolean broken = false;

    private AtmosphericsClient() {}

    public static void clouds(boolean on) {
        enabled = on;
    }

    public static void failReads(boolean fail) {
        broken = fail;
    }

    public static Config getConfig() {
        if (broken) throw new IllegalStateException("configuration unavailable");
        return new Config(enabled);
    }

    public static final class Config {
        public final Options clouds = new Options();

        private Config(boolean enabled) {
            clouds.enabled = enabled;
        }
    }

    public static final class Options {
        public boolean enabled;
    }
}
