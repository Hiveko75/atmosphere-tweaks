package io.github.hiveko.atmospheretweaks;

import java.util.Arrays;
import java.util.Locale;

/**
 * Four legs of 15 seconds at 20 ticks per second: dust off, on, on, off. The first 3 seconds of each leg are left
 * out. Frame times are the intervals between the game's world render calls, so they include the whole game. The
 * tick time is this mod's own work on the client thread, the background time that of its search for places where
 * dust starts, on another thread. The grains that collide are ticked by the game's particle engine and show only in
 * the frame times.
 */
final class Benchmark {
    static final int LEG_TICKS = 300, WARM = 60;
    static final boolean[] DUST_BY_LEG = {false, true, true, false};
    private final Sample[] samples = {new Sample(), new Sample(), new Sample(), new Sample()};
    private int tick;

    int leg() {
        return tick / LEG_TICKS;
    }

    boolean dust() {
        return DUST_BY_LEG[leg()];
    }

    boolean done() {
        return tick >= LEG_TICKS * DUST_BY_LEG.length;
    }

    /** Counts one client tick; returns the sample that the frames of this tick belong to, or null while warming up. */
    Sample record(long nanos, long background, int spawns) {
        Sample s = tick % LEG_TICKS < WARM ? null : samples[leg()];
        if (s != null) s.recordTick(tick % LEG_TICKS - WARM, nanos, background, spawns);
        tick++;
        return s;
    }

    /** The world is held by /tick freeze: the test waits, and the time until it goes on is no frame time. */
    void hold() {
        if (!done()) samples[leg()].hold();
    }

    String[] results() {
        String[] result = new String[DUST_BY_LEG.length];
        for (int i = 0; i < result.length; i++) result[i] = samples[i].summary(i);
        return result;
    }

    static final class Sample {
        final long[] ticks = new long[LEG_TICKS - WARM], background = new long[LEG_TICKS - WARM];
        private long[] frames = new long[16384];
        private long previous, spawns;
        private int n;

        private void recordTick(int index, long nanos, long work, int count) {
            ticks[index] = nanos;
            background[index] = work;
            spawns += count;
        }

        synchronized void frame(long now) {
            if (previous != 0) {
                if (n == frames.length) frames = Arrays.copyOf(frames, n * 2);
                frames[n++] = now - previous;
            }
            previous = now;
        }

        synchronized void hold() {
            previous = 0;
        }

        private static double percentile(long[] sorted, double q) {
            return sorted[(int) Math.ceil(q * sorted.length) - 1] / 1e6;
        }

        synchronized String summary(int i) {
            String name = "Atmosphere Tweaks test " + (i + 1) + ", dust " + (DUST_BY_LEG[i] ? "on" : "off");
            if (n < 2) return name + ": no frames";
            long[] f = Arrays.copyOf(frames, n);
            long[] t = ticks.clone(), b = background.clone();
            Arrays.sort(f);
            Arrays.sort(t);
            Arrays.sort(b);
            return String.format(Locale.ROOT,
                "%s | frame p50/95/99 %.2f/%.2f/%.2f ms | own tick work p50/95 %.3f/%.3f ms | background p50/95 %.3f/%.3f ms | %d spawns in the air | %d frames",
                name, percentile(f, .5), percentile(f, .95), percentile(f, .99), percentile(t, .5), percentile(t, .95), percentile(b, .5), percentile(b, .95), spawns / ticks.length, n);
        }
    }
}
