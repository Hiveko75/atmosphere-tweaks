package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.gl.CommandEncoder;
import io.github.hiveko.atmospheretweaks.gl.FrameValues;
import io.github.hiveko.atmospheretweaks.gl.GpuBufferSlice;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Blocks of values for the shaders that are written anew on every frame. */
final class FrameMemory {
    FrameMemory(CommandEncoder encoder) {}

    GpuBufferSlice write(long bytes, Consumer<ByteBuffer> fill) {
        return FrameValues.write(bytes, fill);
    }
}
