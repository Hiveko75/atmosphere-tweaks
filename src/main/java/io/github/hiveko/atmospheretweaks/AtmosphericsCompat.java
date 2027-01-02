package io.github.hiveko.atmospheretweaks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Two switches of the mod Atmospherics. Its clouds: 2.6.6 encodes cloud data for its own vertex shader, and our
 * replacement would bypass it. Its lens flare, new in 2.6.9, has a halo of its own, so ours gives way to it.
 */
final class AtmosphericsCompat {
    private static final String CLIENT = "com.beash.atmospherics.AtmosphericsClient";

    private AtmosphericsCompat() {}

    static boolean sharesCloudRenderer(String minecraft) {
        return switch (minecraft) {
            case "1.21.11", "26.1.2", "26.2" -> true;
            default -> false;
        };
    }

    // Keep Fabric lookup out of the standalone cloud tests. On 26.3+ Atmospherics draws its own clouds.
    private static final class Clouds {
        static final Switch LIVE = new Switch("cloud settings; keeping Atmosphere Tweaks cloud preferences",
            AtmosphereTweaks.atmosphericsInstalled() && FabricLoader.getInstance().getModContainer("minecraft")
                .map(game -> sharesCloudRenderer(game.getMetadata().getVersion().getFriendlyString())).orElse(false), "clouds", "enabled");
    }

    private static final class LensFlare {
        static final Switch LIVE = new Switch("lens flare setting; keeping the sun and moon halo",
            AtmosphereTweaks.atmosphericsInstalled() && has(CLIENT, "celestialLensFlare"), "celestialLensFlare");
    }

    /** Client tick only. */
    static boolean cloudsEnabled() {
        return Clouds.LIVE.on();
    }

    /** Client tick only. False with a version of Atmospherics that has no lens flare. */
    static boolean lensFlareOn() {
        return LensFlare.LIVE.on();
    }

    /** Whether the settings of that mod have this one. Anything else that is wrong is left for the reader to say. */
    static boolean has(String client, String setting) {
        try {
            Class.forName(client).getMethod("getConfig").getReturnType().getField(setting);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        } catch (ReflectiveOperationException | LinkageError e) {
            return true;
        }
    }

    /** One of the switches in the running game. After the first failure it counts as off. */
    private static final class Switch {
        private final String what;
        private Reader reader;

        Switch(String what, boolean present, String... path) {
            this.what = what;
            if (!present) return;
            try {
                reader = new Reader(Class.forName(CLIENT), path);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                warn(e);
            }
        }

        boolean on() {
            if (reader == null) return false;
            try {
                return reader.enabled();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                reader = null;
                warn(e);
                return false;
            }
        }

        private void warn(Throwable e) {
            AtmosphereTweaks.LOG.warn("Could not read Atmospherics {}", what, e);
        }
    }

    /** Keeps the accessors, never the config or what is in it (presets can replace both). path: field in field, the last one the switch. */
    static final class Reader {
        private final Method config;
        private final Field[] fields;

        Reader(Class<?> client, String... path) throws ReflectiveOperationException {
            config = client.getMethod("getConfig");
            fields = new Field[path.length];
            Class<?> in = config.getReturnType();
            for (int i = 0; i < path.length; i++) {
                fields[i] = in.getField(path[i]);
                in = fields[i].getType();
            }
        }

        boolean enabled() throws ReflectiveOperationException {
            Object current = config.invoke(null);
            for (int i = 0; current != null && i < fields.length - 1; i++) current = fields[i].get(current);
            return current != null && fields[fields.length - 1].getBoolean(current);
        }
    }
}
