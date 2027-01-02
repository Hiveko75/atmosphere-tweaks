package io.github.hiveko.atmospheretweaks.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;

import java.util.function.Supplier;

/**
 * Draws with the mod's own shaders into what the game is drawing into. The program, the blending, the depth and the
 * culling are the game's again when it is closed: in the sky as the game's sky code has them, otherwise as after its
 * particles.
 */
public final class RenderPass implements AutoCloseable {
    private static int emptyArray, ownArray;
    private static RenderPipeline lastSquares;

    /** Lets the GL regression check distinguish a real resident draw from a silent fallback. */
    public static RenderPipeline takeLastSquares() {
        // skipcq: JAVA-W1060
        RenderPipeline drawn = lastSquares;
        lastSquares = null;
        return drawn;
    }

    private final boolean sky;
    private RenderPipeline pipeline;

    public RenderPass(boolean sky) {
        this.sky = sky;
    }

    public void pushDebugGroup(Supplier<String> name) {}

    public void popDebugGroup() {}

    public void setPipeline(RenderPipeline wanted) {
        pipeline = wanted.ready();
        GlStateManager._glUseProgram(pipeline.program);
        switch (pipeline.blend) {
            case NONE -> com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            case TRANSLUCENT -> {
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.blendFuncSeparate(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA);
            }
            case LIGHTNING -> {
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.blendFunc(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE);
            }
            case SCREEN -> {
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.blendFuncSeparate(GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_COLOR, GL11C.GL_ZERO, GL11C.GL_ONE);
            }
        }
        if (pipeline.depthTest) {
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.depthFunc(GL11C.GL_LEQUAL);
        } else {
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
        }
        com.mojang.blaze3d.systems.RenderSystem.depthMask(false);
        com.mojang.blaze3d.systems.RenderSystem.disableCull();
    }

    /** A block of values. One the shader does not have is left out, as the game leaves it out. */
    public void setUniform(String name, GpuBufferSlice values) {
        Integer place = pipeline.blocks.get(name);
        if (place != null) GL30C.glBindBufferRange(GL31C.GL_UNIFORM_BUFFER, place, values.buffer().id, values.offset(), values.length());
    }

    /** A buffer the shader reads as texels. */
    public void setUniform(String name, GpuBuffer texels) {
        Raw.bind(GL31C.GL_TEXTURE_BUFFER, texels.texels());
        GL20C.glUniform1i(pipeline.sampler(name), Raw.UNIT);
    }

    public void bindTexture(String name, GpuTextureView picture, GpuSampler sampler) {
        int unit = name.charAt(name.length() - 1) - '0';
        com.mojang.blaze3d.systems.RenderSystem.activeTexture(GL13C.GL_TEXTURE0 + unit);
        com.mojang.blaze3d.systems.RenderSystem.bindTexture(picture.id);
        GL20C.glUniform1i(pipeline.sampler(name), unit);
    }

    /** That many squares, whose corners the vertex shader works out. */
    public void squares(int count) {
        if (emptyArray == 0) emptyArray = GL30C.glGenVertexArrays();
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(emptyArray);
        GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLE_STRIP, 0, 4, count);
        lastSquares = pipeline;
        GlStateManager._glBindVertexArray(0);
    }

    /** A list of triangles in the pipeline's vertex format. */
    public void triangles(GpuBuffer vertices, int count) {
        if (ownArray == 0) ownArray = GL30C.glGenVertexArrays();
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(ownArray);
        GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, vertices.id);
        pipeline.format.setupBufferState();
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, count);
        pipeline.format.clearBufferState();
        GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
    }

    /** A mesh of the game's, as it is. */
    public void mesh(VertexBuffer mesh) {
        mesh.bind();
        mesh.draw();
        VertexBuffer.unbind();
    }

    @Override
    public void close() {
        GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, 0);
        Raw.bind(GL31C.GL_TEXTURE_BUFFER, 0);
        com.mojang.blaze3d.systems.RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
        GlStateManager._glUseProgram(0);
        com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
        com.mojang.blaze3d.systems.RenderSystem.enableCull();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.depthMask(!sky);
        if (sky) com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        else com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }
}
