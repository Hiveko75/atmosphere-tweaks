package com.beash.atmospherics;

/** Only on the test classpath. Exercise the optional mod's public configuration contract. */
public final class AtmosphericsClient {
    public static final Config current = new Config();
    public static boolean broken;

    public static Config getConfig() {
        if (broken) throw new IllegalStateException("configuration unavailable");
        return current;
    }

    public static final class Config {
        public Options clouds = new Options();
    }

    public static final class Options {
        public boolean enabled;
    }
}
