package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * A buffer on the graphics card that holds one or more rings of spawns ({@link SpawnStore}) and stays there. A tick
 * sends only its new spawns; they go through the game's own copy command, which keeps the order with the frames that
 * still read the buffer. The shader reads it as a buffer of texels, each four 32-bit numbers ({@link #FORMAT}), the
 * same kind the game's terrain shader reads its vertices from. Render thread only.
 */
final class SpawnBuffer {
    /** What a texel is: four unsigned 32-bit numbers. Floats are stored bit for bit. */
    static final GpuFormat FORMAT = GpuFormat.RGBA32_UINT;
    static final int TEXEL_BYTES = 16;
    static final int SPAWN_TEXELS = SpawnStore.RECORD * Float.BYTES / TEXEL_BYTES;

    private final String name;
    /** The texel where each ring starts, and how many texels there are in all. */
    private final int[] bases;
    final int texels;
    /** What the buffer holds: which store, as of which reference block, and the spawns up to these numbers. */
    private GpuBuffer data;
    private SpawnStore held;
    private int heldVersion;
    private final long[] sent;

    /** Room for rings of these limits, one after the other, and for some more texels behind them. */
    SpawnBuffer(String name, int extraTexels, int... limits) {
        this.name = name;
        bases = new int[limits.length];
        sent = new long[limits.length];
        int at = 0;
        for (int i = 0; i < limits.length; i++) {
            bases[i] = at;
            at += limits[i] * SPAWN_TEXELS;
        }
        texels = at + extraTexels;
    }

    int base(int ring) {
        return bases[ring];
    }

    /** Can the graphics card read a buffer of this size in a shader? */
    boolean fits() {
        return RenderSystem.getDevice().getDeviceInfo().limits().maxTexelBufferElements() >= texels;
    }

    /**
     * Brings the buffer up to the store, whose rings are named in the order of the limits. Returns true when it
     * was filled anew: what lies behind the rings has to be written again as well then. Not inside a render pass.
     */
    boolean send(CommandEncoder encoder, SpawnStore store, SpawnStore.Ring... rings) {
        if (data == null) {
            data = RenderSystem.getDevice().createBuffer(() -> name,
                GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, (long) texels * TEXEL_BYTES);
            held = null;
        }
        boolean anew = held != store || heldVersion != store.version;
        if (anew) {
            held = store;
            heldVersion = store.version;
        }
        for (int i = 0; i < rings.length; i++) {
            SpawnStore.Ring ring = rings[i];
            for (Run run : runs(ring, anew ? ring.first : Math.max(sent[i], ring.first), ring.next)) {
                write(encoder, (long) (bases[i] + run.slot * SPAWN_TEXELS) * TEXEL_BYTES, run.count * SpawnStore.RECORD * Float.BYTES,
                    bytes -> bytes.asFloatBuffer().put(ring.data, run.slot * SpawnStore.RECORD, run.count * SpawnStore.RECORD));
            }
            sent[i] = ring.next;
        }
        return anew;
    }

    void write(CommandEncoder encoder, long offset, int length, Consumer<ByteBuffer> fill) {
        ByteBuffer bytes = MemoryUtil.memAlloc(length);
        try {
            fill.accept(bytes);
            encoder.writeToBuffer(data.slice(offset, length), bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    GpuBuffer data() {
        return data;
    }

    /** Gives the buffer back. The next packet makes a new one. */
    void close() {
        held = null;
        if (data != null) {
            data.close();
            data = null;
        }
    }

    /** Spawns that lie one after the other in a ring. */
    record Run(int slot, int count) {}

    /** The slots of the spawns from one number up to another: up to two runs, since a ring starts over at its end. */
    static Run[] runs(SpawnStore.Ring ring, long from, long to) {
        int count = (int) Math.max(0, to - from);
        if (count == 0) return new Run[0];
        int slot = (int) (from % ring.limit), first = Math.min(count, ring.limit - slot);
        return first == count ? new Run[]{new Run(slot, count)} : new Run[]{new Run(slot, first), new Run(0, count - first)};
    }
}
