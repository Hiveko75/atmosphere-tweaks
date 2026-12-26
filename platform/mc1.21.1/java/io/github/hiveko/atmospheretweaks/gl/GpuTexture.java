package io.github.hiveko.atmospheretweaks.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.platform.NativeImage;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;

/** A picture on the graphics card: 8-bit colours, not smoothed, not repeated. */
public final class GpuTexture implements AutoCloseable {
    final int id;
    private boolean closed;

    GpuTexture(int width, int height) {
        id = TextureUtil.generateTextureId();
        TextureUtil.prepareImage(id, width, height);
        GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
    }

    void write(NativeImage image) {
        GlStateManager._bindTexture(id);
        image.upload(0, 0, 0, false);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        TextureUtil.releaseTextureId(id);
    }
}
