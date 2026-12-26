package io.github.hiveko.atmospheretweaks.gl;

/** What a shader is handed to read a picture. */
public final class GpuTextureView implements AutoCloseable {
    final int id;

    public GpuTextureView(int texture) {
        id = texture;
    }

    @Override
    public void close() {}
}
