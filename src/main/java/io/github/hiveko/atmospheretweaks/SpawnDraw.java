package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws spawns with a picture, one instance for one spawn: the haze puffs and the rain rings. After the game's main
 * pass, depth-tested against the world, not written to depth, lit with the game's light map and faded into the
 * game's fog. The picture is not smoothed, as with the resource pack.
 *
 * <p>The spawns stay on the graphics card ({@link SpawnBuffer}); a frame writes the small block with the camera and
 * the time and draws each kind in one call. The older way is kept: everything written anew on every frame, in uniform
 * blocks of 16 KiB with 256 spawns and one draw call each. It is used when the graphics card cannot read a buffer of
 * that size in a shader, when the new way has failed once, and with {@code gpu_upload=frame} in the settings file.
 * Both ways draw the same picture.
 */
final class SpawnDraw {
    /** The define that makes a shader read its spawns from the buffer that stays on the graphics card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    /** Bytes of a uniform block of spawns, and how many spawns one holds. */
    static final long BLOCK = 16384;
    static final int SPAWNS = (int) BLOCK / (SpawnStore.RECORD * Float.BYTES);
    /** Bytes of the block with the camera, the time and the ring. */
    static final long VIEW_BYTES = 176;

    private final String name, blockName;
    private final Identifier pictureId;
    final RenderPipeline pipeline, residentPipeline;
    final SpawnBuffer buffer;
    private boolean residentFailed;
    private GpuTexture texture;
    private GpuTextureView picture;

    /** name: for messages. shader: the two shader files' name, also the pipeline's. block: how its uniforms start. */
    SpawnDraw(String name, String shader, String block, String picture, BlendFunction blend, int... limits) {
        this.name = name;
        blockName = block;
        pictureId = Identifier.parse(picture);
        pipeline = builder(shader, shader, blend)
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform(block + "View", UniformType.UNIFORM_BUFFER)
                .withUniform(block + "Spawns", UniformType.UNIFORM_BUFFER)
                .build())
            .build();
        residentPipeline = builder(shader + "_resident", shader, blend)
            .withShaderDefine(RESIDENT_DEFINE)
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform(block + "View", UniformType.UNIFORM_BUFFER)
                .withUniform(block + "Data", UniformType.TEXEL_BUFFER, SpawnBuffer.FORMAT)
                .build())
            .build();
        buffer = new SpawnBuffer("Atmosphere Tweaks " + name, 0, limits);
    }

    private static RenderPipeline.Builder builder(String pipeline, String shader, BlendFunction blend) {
        return RenderPipeline.builder()
            .withLocation(Identifier.parse("atmosphere-tweaks:pipeline/" + pipeline))
            .withVertexShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withFragmentShader(Identifier.parse("atmosphere-tweaks:core/" + shader))
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(blend))
            .withCull(false);
    }

    /** Reads the picture again. Without it this kind is not drawn and not started. */
    void reload(ResourceManager resources) {
        closePicture();
        try (InputStream in = resources.getResourceOrThrow(pictureId).open(); NativeImage image = NativeImage.read(in)) {
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "Atmosphere Tweaks " + name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
            picture = device.createTextureView(texture);
            image.writeToGpuTexture(device.createCommandEncoder(), texture);
        } catch (Exception | LinkageError e) {
            closePicture();
            AtmosphereTweaks.LOG.warn("The picture {} could not be loaded: no {}", pictureId, name, e);
        }
    }

    private void closePicture() {
        if (picture != null) picture.close();
        if (texture != null) texture.close();
        picture = null;
        texture = null;
    }

    boolean ready() {
        return picture != null;
    }

    /** The kinds to draw, in the order of the buffer's rings. */
    void draw(LevelTerrainRenderContext ctx, SpawnStore.Packet packet, SpawnStore.Span... spans) {
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (picture == null || !ctx.gameRenderer().mainRenderTarget().hasDepth() || fog == null) return;
        if (!residentFailed && AtmosphereTweaks.settings().residentBuffers && buffer.fits()) {
            try {
                draw(ctx, packet, spans, fog, true);
                return;
            } catch (RuntimeException | LinkageError e) {
                residentFailed = true;
                buffer.close();
                AtmosphereTweaks.LOG.warn("The {} could not be kept on the graphics card; it is uploaded on every frame from now on", name, e);
            }
        }
        draw(ctx, packet, spans, fog, false);
    }

    private record Call(GpuBufferSlice view, GpuBufferSlice spawns, int count) {}

    private void draw(LevelTerrainRenderContext ctx, SpawnStore.Packet packet, SpawnStore.Span[] spans, GpuBufferSlice fog, boolean resident) {
        var target = ctx.gameRenderer().mainRenderTarget();
        CameraRenderState camera = ctx.levelState().cameraRenderState;
        float partial = ctx.levelState().worldPartialTicks;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();

        // Everything is uploaded before the pass starts.
        List<Call> calls = new ArrayList<>();
        if (resident) {
            SpawnStore.Ring[] rings = new SpawnStore.Ring[spans.length];
            for (int i = 0; i < rings.length; i++) rings[i] = spans[i].ring();
            buffer.send(encoder, packet.store(), rings);
            for (int i = 0; i < spans.length; i++) {
                SpawnStore.Span span = spans[i];
                if (span.count() == 0) continue;
                calls.add(new Call(view(memory, align, camera, partial, packet, buffer.base(i), span.first(), span.ring().limit), null, span.count()));
            }
        } else {
            GpuBufferSlice view = view(memory, align, camera, partial, packet, 0, 0, Integer.MAX_VALUE);
            for (SpawnStore.Span span : spans) {
                for (Block block : blocks(memory, align, span)) calls.add(new Call(view, block.data, block.spawns));
            }
        }

        try (RenderPass pass = encoder.createRenderPass(() -> "Atmosphere Tweaks " + name, RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(resident ? residentPipeline : pipeline, pass.activeSubpass()));
            pass.setUniform("Fog", fog);
            pass.setUniform("Sampler0", picture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            if (resident) pass.setUniform(blockName + "Data", buffer.data());
            for (Call call : calls) {
                pass.setUniform(blockName + "View", call.view);
                if (call.spawns != null) pass.setUniform(blockName + "Spawns", call.spawns);
                pass.draw(4, call.count, 0, 0);
            }
        }
    }

    /**
     * Camera, the store's block relative to it, the time, and where the spawns are: base is the texel where their
     * ring starts in the buffer that stays on the card, first and limit say which of them comes first and after how
     * many the ring starts over (the older way hands over the spawns in their order).
     */
    private static GpuBufferSlice view(TransientMemory memory, int align, CameraRenderState camera, float partial,
                                       SpawnStore.Packet packet, int base, long first, int limit) {
        SpawnStore store = packet.store();
        try (var block = memory.allocateGpuMapped(VIEW_BYTES, align, GpuBuffer.USAGE_UNIFORM)) {
            ByteBuffer bytes = block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0, bytes);
            camera.viewRotationMatrix.get(64, bytes);
            bytes.position(128);
            bytes.putFloat((float) (store.x - camera.pos.x)).putFloat((float) (store.y - camera.pos.y))
                .putFloat((float) (store.z - camera.pos.z)).putFloat(partial);
            bytes.putFloat(packet.now()).putFloat(0).putFloat(0).putFloat(0);
            bytes.putInt((int) (first % limit)).putInt(limit).putInt(base).putInt(0);
            return block.slice();
        }
    }

    /** Up to 256 spawns in a uniform block. */
    record Block(GpuBufferSlice data, int spawns) {}

    static List<Block> blocks(TransientMemory memory, int align, SpawnStore.Span span) {
        List<Block> blocks = new ArrayList<>();
        float[] data = span.ring().data;
        for (SpawnBuffer.Run run : SpawnBuffer.runs(span.ring(), span.first(), span.first() + span.count())) {
            for (int done = 0; done < run.count(); done += SPAWNS) {
                int n = Math.min(SPAWNS, run.count() - done);
                try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
                    block.data().order(ByteOrder.nativeOrder()).asFloatBuffer()
                        .put(data, (run.slot() + done) * SpawnStore.RECORD, n * SpawnStore.RECORD);
                    blocks.add(new Block(block.slice(), n));
                }
            }
        }
        return blocks;
    }
}
