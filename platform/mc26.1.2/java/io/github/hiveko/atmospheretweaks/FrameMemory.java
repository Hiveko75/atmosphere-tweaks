package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoder;
import net.minecraft.client.renderer.DynamicUniformStorage;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Blocks of values for the shaders that are written anew on every frame. 26.1.2 has no common memory for that, so the
 * mod keeps the kind of store the game has for its own values, one for each size of block.
 */
final class FrameMemory {
    private static final Map<Long, DynamicUniformStorage<Block>> STORES = new HashMap<>();

    FrameMemory(CommandEncoder encoder) {}

    /** What was written may be written over once the graphics card is done with it. Called once a frame. */
    static void nextFrame() {
        STORES.values().forEach(DynamicUniformStorage::endFrame);
    }

    /** A block of this many bytes, filled in the graphics card's byte order. Not inside a render pass. */
    GpuBufferSlice write(long bytes, Consumer<ByteBuffer> fill) {
        return STORES.computeIfAbsent(bytes, size -> new DynamicUniformStorage<>("Atmosphere Tweaks " + size, (int) (long) size, 4))
            .writeUniform(new Block(fill));
    }

    /** Not a record: the store leaves out a block that equals the one before, and each of these is another one. */
    private static final class Block implements DynamicUniformStorage.DynamicUniform {
        private final Consumer<ByteBuffer> fill;

        Block(Consumer<ByteBuffer> fill) {
            this.fill = fill;
        }

        @Override
        public void write(ByteBuffer bytes) {
            fill.accept(bytes.order(ByteOrder.nativeOrder()));
        }
    }
}
