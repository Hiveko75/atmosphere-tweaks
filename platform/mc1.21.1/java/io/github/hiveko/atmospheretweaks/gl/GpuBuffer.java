package io.github.hiveko.atmospheretweaks.gl;

import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL30C;

/** Memory on the graphics card. */
public final class GpuBuffer implements AutoCloseable {
    public static final int USAGE_COPY_DST = 8, USAGE_VERTEX = 32, USAGE_UNIFORM = 128, USAGE_UNIFORM_TEXEL_BUFFER = 256;

    final int id;
    final long size;
    private int texels;
    private boolean closed;

    GpuBuffer(int id, long size) {
        this.id = id;
        this.size = size;
    }

    public GpuBufferSlice slice(long offset, long length) {
        return new GpuBufferSlice(this, offset, length);
    }

    /** The texture through which a shader reads this buffer: a texel is four 32-bit numbers. */
    int texels() {
        if (texels == 0) {
            texels = Raw.texture(GL31C.GL_TEXTURE_BUFFER, id -> GL31C.glTexBuffer(GL31C.GL_TEXTURE_BUFFER, GL30C.GL_RGBA32UI, this.id));
        }
        return texels;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (texels != 0) Raw.deleteTexture(texels);
        GL15C.glDeleteBuffers(id);
    }
}
