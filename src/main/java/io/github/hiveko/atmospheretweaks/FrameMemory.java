package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.commands.CommandEncoder;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/** Blocks of values for the shaders that are written anew on every frame, in the game's own memory for that. */
final class FrameMemory {
    private final TransientMemory memory;
    private final int align = RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment();

    FrameMemory(CommandEncoder encoder) {
        memory = encoder.transientMemory();
    }

    /** A block of this many bytes, filled in the graphics card's byte order. Not inside a render pass. */
    GpuBufferSlice write(long bytes, Consumer<ByteBuffer> fill) {
        try (var block = memory.allocateGpuMapped(bytes, align, GpuBuffer.USAGE_UNIFORM)) {
            fill.accept(block.data().order(ByteOrder.nativeOrder()));
            return block.slice();
        }
    }
}
