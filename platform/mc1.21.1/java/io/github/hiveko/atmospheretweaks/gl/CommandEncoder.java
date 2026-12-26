package io.github.hiveko.atmospheretweaks.gl;

import com.mojang.blaze3d.platform.NativeImage;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;

import java.nio.ByteBuffer;

/** Sends data to the graphics card. The driver keeps the order with the draws that still read it. */
public final class CommandEncoder {
    static final CommandEncoder INSTANCE = new CommandEncoder();

    private CommandEncoder() {}

    public void writeToBuffer(GpuBufferSlice to, ByteBuffer data) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, to.buffer().id);
        GL15C.glBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, to.offset(), data);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
    }

    public void writeToTexture(GpuTexture texture, NativeImage image) {
        texture.write(image);
    }
}
