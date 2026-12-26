package vf.atmosphere;

/**
 * The spawns of the dust in the air and the height map as the graphics card gets them. A spawn is written down once,
 * when it starts, and never again: the shader works out from the time how old it is. So a tick only adds its new
 * spawns, and only those go to the graphics card. Client thread only.
 */
final class DustStore {
    /** Floats per spawn: place and time of birth, speed and lifetime, colour and seed, light (block and sky). */
    static final int RECORD = 16;
    /** Where in a record the time of birth and the lifetime are. */
    static final int BORN = 3, LIFE = 7;
    /** The most spawns of each kind. */
    static final int OPEN_LIMIT = 5400, SHELTERED_LIMIT = 3000;
    /** How far the camera may be from the block that places are relative to, before another block is taken. */
    static final int REACH = 512;

    /** Spawns of one kind, numbered from 0 on. When full, the oldest gives way. */
    static final class Ring {
        final int limit;
        final float[] data;
        /** The number of the next spawn, and of the first that is not known to be over. */
        long next, first;

        Ring(int limit) {
            this.limit = limit;
            data = new float[limit * RECORD];
        }

        void add(float[] records, int count, float now) {
            for (int i = 0; i < count; i++) {
                int at = (int) (next++ % limit) * RECORD;
                System.arraycopy(records, i * RECORD, data, at, RECORD);
                data[at + BORN] = now;
            }
            first = Math.max(first, next - limit);
        }

        /** Leaves the spawns behind that are over, up to the first that is not. Later ones the shader leaves out. */
        void retire(float now) {
            while (first < next) {
                int at = (int) (first % limit) * RECORD;
                if (now - data[at + BORN] < data[at + LIFE]) return;
                first++;
            }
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

    /** What the drawing needs to know about one tick: the time, and which spawns are to be drawn. */
    record Packet(DustStore store, float now, long open, int openCount, long sheltered, int shelteredCount) {
        boolean isEmpty() {
            return openCount == 0 && shelteredCount == 0;
        }
    }

    final Ring open = new Ring(OPEN_LIMIT), sheltered = new Ring(SHELTERED_LIMIT);
    /** The block that places are relative to. Times count from epoch. */
    int x, y, z;
    private long epoch;
    /** Counts up when places became relative to another block: then every spawn has to be sent again. */
    int version;
    final int[] heights = new int[Heights.COLUMNS / 4];
    int heightBase;
    /** Rows of chunks of the height map that the graphics card does not have yet; the drawing takes them away. */
    int newBands;

    /** Keeps the reference block near the camera, so that places stay exact to a fraction of a pixel. */
    void follow(int cameraX, int cameraY, int cameraZ, long tick) {
        if (Math.abs(cameraX - x) <= REACH && Math.abs(cameraY - y) <= REACH && Math.abs(cameraZ - z) <= REACH) return;
        float time = tick - epoch;
        open.shift(x - cameraX, y - cameraY, z - cameraZ, time);
        sheltered.shift(x - cameraX, y - cameraY, z - cameraZ, time);
        x = cameraX;
        y = cameraY;
        z = cameraZ;
        epoch = tick;
        version++;
    }

    float time(long tick) {
        return tick - epoch;
    }

    void heights(int[] packed, int bands, int base) {
        for (int band = 0; band < Heights.CHUNKS; band++) {
            if ((bands >> band & 1) != 0) System.arraycopy(packed, band * Heights.BAND, heights, band * Heights.BAND, Heights.BAND);
        }
        newBands |= bands;
        heightBase = base;
    }

    Packet packet(long tick) {
        float now = time(tick);
        open.retire(now);
        sheltered.retire(now);
        return new Packet(this, now, open.first, open.count(), sheltered.first, sheltered.count());
    }
}
