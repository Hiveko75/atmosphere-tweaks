package io.github.hiveko.atmospheretweaks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/** Atmospherics 2.6.6 encodes cloud data for its own vertex shader. Our replacement would bypass it. */
final class AtmosphericsCompat {
    private AtmosphericsCompat() {}

    static boolean sharesCloudRenderer(String minecraft) {
        return switch (minecraft) {
            case "1.21.11", "26.1.2", "26.2" -> true;
            default -> false;
        };
    }

    // Keep Fabric lookup out of the standalone cloud tests. On 26.3+ Atmospherics draws its own clouds.
    private static final class Live {
        static final boolean present = AtmosphereTweaks.atmosphericsInstalled()
            && FabricLoader.getInstance().getModContainer("minecraft")
                .map(game -> sharesCloudRenderer(game.getMetadata().getVersion().getFriendlyString())).orElse(false);
        static Reader reader;
        static boolean unavailable;
    }

    /** Client tick only. Cache the accessors, never the config or its cloud settings (presets can replace both). */
    static boolean cloudsEnabled() {
        if (!Live.present || Live.unavailable) return false;
        try {
            if (Live.reader == null) Live.reader = new Reader(Class.forName("com.beash.atmospherics.AtmosphericsClient"));
            return Live.reader.enabled();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Live.unavailable = true;
            AtmosphereTweaks.LOG.warn("Could not read Atmospherics cloud settings; keeping Atmosphere Tweaks cloud preferences", e);
            return false;
        }
    }

    static final class Reader {
        private final Method config;
        private final Field clouds, enabled;

        Reader(Class<?> client) throws ReflectiveOperationException {
            config = client.getMethod("getConfig");
            clouds = config.getReturnType().getField("clouds");
            enabled = clouds.getType().getField("enabled");
        }

        boolean enabled() throws ReflectiveOperationException {
            Object current = config.invoke(null);
            Object options = current == null ? null : clouds.get(current);
            return options != null && enabled.getBoolean(options);
        }
    }
}
