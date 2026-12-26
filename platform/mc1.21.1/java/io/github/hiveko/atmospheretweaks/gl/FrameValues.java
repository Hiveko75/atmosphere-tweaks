package io.github.hiveko.atmospheretweaks.gl;

import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Small blocks of values for the shaders, written anew on every frame; their memory is used again on the next. */
public final class FrameValues {
    private static final Map<Long, FrameValues> STORES = new HashMap<>();

    private final List<GpuBuffer> buffers = new ArrayList<>();
    private int used;

    private FrameValues() {}

    /** Called once a frame, before anything is written for it. */
    public static void nextFrame() {
        STORES.values().forEach(store -> store.used = 0);
    }

    public static GpuBufferSlice write(long bytes, Consumer<ByteBuffer> fill) {
        FrameValues store = STORES.computeIfAbsent(bytes, size -> new FrameValues());
        if (store.used == store.buffers.size()) store.buffers.add(new GpuBuffer(GL15C.glGenBuffers(), bytes));
        GpuBuffer buffer = store.buffers.get(store.used++);
        ByteBuffer data = MemoryUtil.memCalloc((int) bytes);
        try {
            fill.accept(data);
            data.clear();
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffer.id);
            // New data for the whole buffer: the driver hands out fresh memory while the last frame still reads the old.
            GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, data, GL15C.GL_STREAM_DRAW);
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(data);
        }
        return new GpuBufferSlice(buffer, 0, bytes);
    }
}
