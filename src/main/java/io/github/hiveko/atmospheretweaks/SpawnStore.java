package io.github.hiveko.atmospheretweaks;

import java.util.Arrays;

/**
 * Everything the mod draws on the graphics card itself: the dust in the air, the haze and the rain rings, and the
 * height map that hides dust under roofs. These are the kinds that the Atmosphere resource pack makes with
 * Polytone's GPU particles. A spawn is written down once, when it starts, and never again: the shaders work out from
 * the time how old it is, where it is and how strong. So a tick only adds its new spawns, and only those go to the
 * graphics card ({@link SpawnBuffer}). Client thread only.
 */
final class SpawnStore {
    /**
     * Floats per spawn: place and time of birth; speed and one more number (dust and rings: lifetime, haze: size);
     * colour and one more (dust: seed, haze: biome number); light and shape (see {@link Batch}).
     */
    static final int RECORD = 16;
    /** Where in a record the time of birth is. */
    static final int BORN = 3;
    /** The most spawns of each kind, the resource pack's limits. */
    static final int OPEN_LIMIT = 5400, SHELTERED_LIMIT = 3000, DEEP_LIMIT = 4000, HAZE_LIMIT = 2000, MIST_LIMIT = 3000,
        RING_LIMIT = 3000;
    /** How far the camera may be from the block that places are relative to, before another block is taken. */
    static final int REACH = 512;

    /** New spawns of one kind on their way from the search to the store. */
    static final class Batch {
        float[] data = new float[64 * RECORD];
        int count;

        /** Room for one more record; returns where it starts. */
        int next() {
            int at = count++ * RECORD;
            if (at == data.length) data = Arrays.copyOf(data, at * 2);
            return at;
        }
    }

    /** Spawns of one kind, numbered from 0 on. When full, the oldest gives way. */
    static final class Ring {
        final int limit;
        final float[] data;
        /** Where in this kind's records the lifetime is. */
        final int life;
        /** The number of the next spawn, and of the first that is not known to be over. */
        long next, first;

        Ring(int limit, int life) {
            this.limit = limit;
            this.life = life;
            data = new float[limit * RECORD];
        }

        void add(Batch batch, float born) {
            for (int i = 0; i < batch.count; i++) {
                int at = (int) (next++ % limit) * RECORD;
                System.arraycopy(batch.data, i * RECORD, data, at, RECORD);
                data[at + BORN] = born;
            }
            first = Math.max(first, next - limit);
        }

        /** Leaves the spawns behind that are over, up to the first that is not. Later ones the shader leaves out. */
        void retire(float now) {
            while (first < next) {
                int at = (int) (first % limit) * RECORD;
                if (now - data[at + BORN] < data[at + life]) return;
                first++;
            }
        }

        /** Drops all spawns. The numbers go on, so nothing has to be sent again. */
        void clear() {
            first = next;
        }

        int count() {
            return (int) (next - first);
        }

        private void shift(float dx, float dy, float dz, float time) {
            for (long i = first; i < next; i++) {
                int at = (int) (i % limit) * RECORD;
                data[at] += dx;
                data[at + 1] += dy;
                data[at + 2] += dz;
                data[at + BORN] -= time;
            }
        }
    }

    /** Which spawns of a ring are to be drawn. */
    record Span(Ring ring, long first, int count) {
        static Span of(Ring ring, float now) {
            ring.retire(now);
            // skipcq: JAVA-W1035
            return new Span(ring, ring.first, ring.count());
        }
    }

    /** What the drawing needs to know about one tick: the time, and which spawns there are. */
    record Packet(SpawnStore store, float now, Span open, Span sheltered, Span deep, Span haze, Span mist, Span rings) {
        boolean hasDust() {
            return open.count + sheltered.count > 0;
        }

        boolean hasHaze() {
            return deep.count + haze.count + mist.count > 0;
        }

        boolean hasRings() {
            return rings.count > 0;
        }

        boolean isEmpty() {
            return !hasDust() && !hasHaze() && !hasRings();
        }
    }

    /** Dust in the air under open sky, and dust on a way that leads under cover. */
    final Ring open = new Ring(OPEN_LIMIT, 7), sheltered = new Ring(SHELTERED_LIMIT, 7);
    /** Haze of the Nether and the End in one ring, the Overworld's light haze, its mists. */
    final Ring deep = new Ring(DEEP_LIMIT, 15), haze = new Ring(HAZE_LIMIT, 15), mist = new Ring(MIST_LIMIT, 15);
    /** Rain rings on water. */
    final Ring rings = new Ring(RING_LIMIT, 7);
    private final Ring[] all = {open, sheltered, deep, haze, mist, rings};

    private SpawnWork.HazeKinds previousHaze;

    /** Deep puffs share one GPU ring. Compact it only on a transition, keeping the other biome's puffs. */
    void retainHaze(SpawnWork.HazeKinds kinds) {
        if (kinds.equals(previousHaze)) return;
        previousHaze = kinds;
        if (!kinds.overworld()) {
            haze.clear();
            mist.clear();
        }
        if (!kinds.nether() && !kinds.end()) {
            deep.clear();
        } else if (kinds.nether() != kinds.end() && deep.count() > 0) {
            long write = deep.first;
            for (long read = deep.first; read < deep.next; read++) {
                int at = (int) (read % deep.limit) * RECORD;
                if ((deep.data[at + 11] == Haze.Kind.THE_END.number) != kinds.end()) continue;
                if (write != read) System.arraycopy(deep.data, at, deep.data, (int) (write % deep.limit) * RECORD, RECORD);
                write++;
            }
            if (write != deep.next) {
                deep.next = write;
                version++; // Compacted slots need one fresh upload.
            }
        }
    }

    /** The block that places are relative to. Times count from epoch. */
    int x, y, z;
    private long epoch;
    /** Counts up when places became relative to another block: then every spawn has to be sent again. */
    int version;

    final int[] heights = new int[Heights.COLUMN_COUNT / 4];
    /** The height that value 0 of the height map stands for, and the map's first column. */
    int heightBase, heightX, heightZ;
    /** Rows of chunks of the height map that the graphics card does not have yet; the drawing takes them away. */
    int newBands;

    /** Keeps the reference block near the camera, so that places stay exact to a fraction of a pixel. */
    void follow(int cameraX, int cameraY, int cameraZ, long tick) {
        if (Math.abs(cameraX - x) <= REACH && Math.abs(cameraY - y) <= REACH && Math.abs(cameraZ - z) <= REACH) return;
        float time = tick - epoch;
        for (Ring ring : all) ring.shift(x - cameraX, y - cameraY, z - cameraZ, time);
        x = cameraX;
        y = cameraY;
        z = cameraZ;
        epoch = tick;
        version++;
    }

    float time(long tick) {
        return tick - epoch;
    }

    /** Takes over the rows of chunks that changed in the height map, and where the map lies now. */
    void updateHeights(int[] packed, int bands, int base, int minX, int minZ) {
        for (int band = 0; band < Heights.CHUNKS; band++) {
            if ((bands >> band & 1) != 0) System.arraycopy(packed, band * Heights.BAND, heights, band * Heights.BAND, Heights.BAND);
        }
        newBands |= bands;
        heightBase = base;
        heightX = minX;
        heightZ = minZ;
    }

    Packet packet(long tick) {
        float now = time(tick);
        return new Packet(this, now, Span.of(open, now), Span.of(sheltered, now), Span.of(deep, now), Span.of(haze, now),
            Span.of(mist, now), Span.of(rings, now));
    }
}
