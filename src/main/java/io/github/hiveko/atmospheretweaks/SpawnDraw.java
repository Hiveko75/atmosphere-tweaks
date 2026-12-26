package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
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

    /** name: for messages. glow: its light is added to what is there. shader: the two shader files' name, also the pipeline's. block: how its uniforms start. */
    SpawnDraw(String name, String shader, String block, String picture, boolean glow, int... limits) {
        this.name = name;
        blockName = block;
        pictureId = Identifier.parse(picture);
        pipeline = Pipelines.spawns(shader, block, glow, false);
        residentPipeline = Pipelines.spawns(shader, block, glow, true);
        buffer = new SpawnBuffer("Atmosphere Tweaks " + name, 0, limits);
    }

    /** Reads the picture again. Without it this kind is not drawn and not started. */
    void reload(ResourceManager resources) {
        closePicture();
        try (InputStream in = resources.getResourceOrThrow(pictureId).open(); NativeImage image = NativeImage.read(in)) {
            GpuDevice device = RenderSystem.getDevice();
            texture = Compat.texture("Atmosphere Tweaks " + name, image.getWidth(), image.getHeight());
            picture = device.createTextureView(texture);
            Compat.upload(image, texture);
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
        if (picture == null || !Compat.hasDepth(ctx.gameRenderer().mainRenderTarget()) || fog == null) return;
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
        float partial = Compat.partial(ctx.levelState());
        var device = RenderSystem.getDevice();
        var encoder = device.createCommandEncoder();
        FrameMemory memory = new FrameMemory(encoder);

        // Everything is uploaded before the pass starts.
        List<Call> calls = new ArrayList<>();
        if (resident) {
            SpawnStore.Ring[] rings = new SpawnStore.Ring[spans.length];
            for (int i = 0; i < rings.length; i++) rings[i] = spans[i].ring();
            buffer.send(encoder, packet.store(), rings);
            for (int i = 0; i < spans.length; i++) {
                SpawnStore.Span span = spans[i];
                if (span.count() == 0) continue;
                calls.add(new Call(view(memory, camera, partial, packet, buffer.base(i), span.first(), span.ring().limit), null, span.count()));
            }
        } else {
            GpuBufferSlice view = view(memory, camera, partial, packet, 0, 0, Integer.MAX_VALUE);
            for (SpawnStore.Span span : spans) {
                for (Block block : blocks(memory, span)) calls.add(new Call(view, block.data, block.spawns));
            }
        }

        try (RenderPass pass = Compat.pass(encoder, "Atmosphere Tweaks " + name, target)) {
            Compat.use(pass, resident ? residentPipeline : pipeline);
            pass.setUniform("Fog", fog);
            Compat.picture(pass, "Sampler0", picture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            Compat.picture(pass, "Sampler2", ctx.gameRenderer().levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            if (resident) pass.setUniform(blockName + "Data", buffer.data());
            for (Call call : calls) {
                pass.setUniform(blockName + "View", call.view);
                if (call.spawns != null) pass.setUniform(blockName + "Spawns", call.spawns);
                Compat.squares(pass, call.count);
            }
        }
    }

    /**
     * Camera, the store's block relative to it, the time, and where the spawns are: base is the texel where their
     * ring starts in the buffer that stays on the card, first and limit say which of them comes first and after how
     * many the ring starts over (the older way hands over the spawns in their order).
     */
    private static GpuBufferSlice view(FrameMemory memory, CameraRenderState camera, float partial,
                                       SpawnStore.Packet packet, int base, long first, int limit) {
        SpawnStore store = packet.store();
        return memory.write(VIEW_BYTES, bytes -> {
            camera.projectionMatrix.get(0, bytes);
            camera.viewRotationMatrix.get(64, bytes);
            bytes.position(128);
            bytes.putFloat((float) (store.x - camera.pos.x)).putFloat((float) (store.y - camera.pos.y))
                .putFloat((float) (store.z - camera.pos.z)).putFloat(partial);
            bytes.putFloat(packet.now()).putFloat(0).putFloat(0).putFloat(0);
            bytes.putInt((int) (first % limit)).putInt(limit).putInt(base).putInt(0);
        });
    }

    /** Up to 256 spawns in a uniform block. */
    record Block(GpuBufferSlice data, int spawns) {}

    static List<Block> blocks(FrameMemory memory, SpawnStore.Span span) {
        List<Block> blocks = new ArrayList<>();
        float[] data = span.ring().data;
        for (SpawnBuffer.Run run : SpawnBuffer.runs(span.ring(), span.first(), span.first() + span.count())) {
            for (int done = 0; done < run.count(); done += SPAWNS) {
                int n = Math.min(SPAWNS, run.count() - done);
                int from = (run.slot() + done) * SpawnStore.RECORD;
                blocks.add(new Block(memory.write(BLOCK, bytes -> bytes.asFloatBuffer().put(data, from, n * SpawnStore.RECORD)), n));
            }
        }
        return blocks;
    }
}
