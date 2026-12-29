package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/**
 * The first free height of every column in the 8 x 8 chunks around the camera, taken from the game's own height
 * maps. Used twice: the dust in the air is hidden under roofs with it (on the graphics card), and a grain that flies
 * well above it need not look for a fence below its way.
 *
 * <p>One thread at a time updates it; any thread may ask {@link #clear} of the shared map. A column is one int, its
 * place and its height together, so another thread sees either the old column or the new one, never half of each.
 */
final class Heights {
    /** Blocks along a side, a power of two: a column's slot is its place modulo this. */
    static final int SIZE = 128;
    static final int COLUMN_COUNT = SIZE * SIZE;
    /** Chunks along a side, and the ints of the packed map that one row of chunks fills. */
    static final int CHUNKS = SIZE / 16, BAND = SIZE * 16 / 4;
    /** Answers of {@link #top}: the chunk is not there; the column is not in the map. */
    static final int MISSING = Integer.MIN_VALUE, UNKNOWN = Integer.MAX_VALUE;
    /** A chunk is compared with what was read from it every so many ticks. */
    private static final int LOOK_TICKS = 8;
    /** What a column's twelve bits for the height hold: the height plus this, and all ones for a missing chunk. */
    private static final int HEIGHT_OFFSET = 2048, HEIGHT_BITS = 12, NO_CHUNK = 4095;

    /** The map in use, for the grains. Null while there is no dust. */
    private static volatile Heights shared;
    // Publication of the map alone cannot publish subsequent updates to its individual columns.
    private static final VarHandle COLUMN = MethodHandles.arrayElementVarHandle(int[].class);

    private final int[] columns = new int[COLUMN_COUNT];
    /** For each slot of a chunk: which chunk was read and its height map as it was then. */
    private final int[] chunkX = new int[CHUNKS * CHUNKS], chunkZ = new int[CHUNKS * CHUNKS];
    private final long[][] seen = new long[CHUNKS * CHUNKS][];
    /** One byte a column for the shader: how far the first free height lies above base, 0 to 255. */
    private final int[] packed = new int[COLUMN_COUNT / 4];
    private int base = Integer.MIN_VALUE;
    private int changed, minX, minZ;

    Heights() {
        Arrays.fill(chunkX, Integer.MIN_VALUE);
        Arrays.fill(columns, column(0, 0, MISSING) ^ 1 << 31);   // the place of no column that lies here
    }

    /**
     * Brings the map up to date for a camera at this block. A chunk that has just come into reach is read at once,
     * the others are compared with their last reading every eight ticks; only what differs is read again.
     */
    void update(ClientLevel level, int cameraX, int cameraY, int cameraZ, long tick) {
        // Steps of 32 blocks, so that walking up a hill does not change every byte. The map then reaches from at
        // least 96 blocks below the camera to at least 128 above it.
        int wanted = Math.floorDiv(cameraY, 32) * 32 - 96;
        if (wanted != base) {
            base = wanted;
            for (int slot = 0; slot < COLUMN_COUNT; slot++) pack(slot, height(columns[slot]));
            changed = 255;
        }
        int firstX = cameraX + 8 - SIZE / 2 >> 4, firstZ = cameraZ + 8 - SIZE / 2 >> 4;
        minX = firstX << 4;
        minZ = firstZ << 4;
        for (int cz = firstZ; cz < firstZ + CHUNKS; cz++) {
            for (int cx = firstX; cx < firstX + CHUNKS; cx++) {
                int slot = (cx & CHUNKS - 1) + CHUNKS * (cz & CHUNKS - 1);
                boolean here = chunkX[slot] == cx && chunkZ[slot] == cz;
                if (here && (slot + tick & LOOK_TICKS - 1) != 0) continue;
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                long[] now = chunk == null ? null : chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING).getRawData();
                if (here && Arrays.equals(now, seen[slot])) continue;
                // Copied before the columns are read: a change in between is found at the next look.
                long[] snapshot = now == null ? null : now.clone();
                // If a concurrent chunk change interrupts the read, retry this slot next time.
                chunkX[slot] = Integer.MIN_VALUE;
                read(chunk, cx << 4, cz << 4);
                changed |= 1 << (cz & CHUNKS - 1);
                seen[slot] = snapshot;
                chunkX[slot] = cx;
                chunkZ[slot] = cz;
            }
        }
    }

    private void read(LevelChunk chunk, int minX, int minZ) {
        for (int z = minZ; z < minZ + 16; z++) {
            for (int x = minX; x < minX + 16; x++) {
                set(x, z, chunk == null ? MISSING : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1);
            }
        }
    }

    void set(int x, int z, int height) {
        int slot = slot(x, z);
        COLUMN.setRelease(columns, slot, column(x, z, height));
        pack(slot, height);
    }

    private void pack(int slot, int height) {
        int above = height == MISSING ? 0 : Math.clamp((long) height - base, 0, 255), shift = (slot & 3) * 8;
        packed[slot >> 2] = packed[slot >> 2] & ~(255 << shift) | above << shift;
    }

    static int slot(int x, int z) {
        return (x & SIZE - 1) + SIZE * (z & SIZE - 1);
    }

    /** Ten bits each for which 128 blocks along x and z, twelve for the height. */
    private static int column(int x, int z, int height) {
        return (x >> 7 & 1023) << 22 | (z >> 7 & 1023) << HEIGHT_BITS
            | (height == MISSING ? NO_CHUNK : Math.clamp(height + HEIGHT_OFFSET, 0, NO_CHUNK - 1));
    }

    private static int height(int column) {
        int bits = column & NO_CHUNK;
        return bits == NO_CHUNK ? MISSING : bits - HEIGHT_OFFSET;
    }

    /** The first free height of a column. MISSING where its chunk is not there, UNKNOWN outside the map. */
    int top(int x, int z) {
        int column = (int) COLUMN.getAcquire(columns, slot(x, z));
        return (column ^ column(x, z, MISSING)) >>> HEIGHT_BITS == 0 ? height(column) : UNKNOWN;
    }

    /** Makes this the map that the grains ask, or takes the shared map away (null). */
    static void share(Heights heights) {
        shared = heights;
    }

    /**
     * True when everything between these blocks lies at least so far above the first free height of its column. False
     * also where the map does not know.
     */
    static boolean clear(int minX, int maxX, int minZ, int maxZ, double bottom, double above) {
        Heights map = shared;
        if (map == null) return false;
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                int top = map.top(x, z);
                if (top == UNKNOWN || top == MISSING || bottom < top + above) return false;
            }
        }
        return true;
    }

    int base() {
        return base;
    }

    /** The first column of the map; it reaches 128 blocks from there along x and z. */
    int minX() {
        return minX;
    }

    int minZ() {
        return minZ;
    }

    int[] packedSnapshot() {
        return packed.clone();
    }

    /** Which rows of chunks (bits 0 to 7, by slot) changed in the packed map since this was last asked. */
    int pending() {
        return changed;
    }

    int takeChanged() {
        int bands = changed;
        changed = 0;
        return bands;
    }
}
