package io.github.hiveko.atmospheretweaks.gl;

import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

/** Makes buffers and pictures. */
public final class GpuDevice {
    static final GpuDevice INSTANCE = new GpuDevice();

    private GpuDevice() {}

    public CommandEncoder createCommandEncoder() {
        return CommandEncoder.INSTANCE;
    }

    public GpuTexture createTexture(int width, int height) {
        return new GpuTexture(width, height);
    }

    public GpuTextureView createTextureView(GpuTexture texture) {
        return new GpuTextureView(texture.id);
    }

    public GpuBuffer createBuffer(Supplier<String> name, int usage, long size) {
        int id = GL15C.glGenBuffers();
        // A target of its own for copies, so that nothing the game has bound changes.
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, size, GL15C.GL_DYNAMIC_DRAW);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        return new GpuBuffer(id, size);
    }

    public GpuBuffer createBuffer(Supplier<String> name, int usage, ByteBuffer data) {
        int id = GL15C.glGenBuffers(), size = data.remaining();
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, data, GL15C.GL_STATIC_DRAW);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        return new GpuBuffer(id, size);
    }
}
