package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Draws the dust in the air after the game's main pass: depth-tested against the world, not written to depth,
 * lit with the game's light map and faded into the game's fog. One instance is one grain, several to a spawn.
 *
 * <p>The spawns and the height map stay in one buffer on the graphics card ({@link SpawnBuffer}). A tick sends only
 * what is new: its own spawns, and a row of chunks of the height map where that changed. The older way, everything
 * written anew on every frame, is kept as for the other kinds (see {@link SpawnDraw}).
 */
final class DustRenderer {
    /** Bytes of the DustView block in the shader. */
    static final long VIEW_BYTES = 208;
    private static final int HEIGHT_BYTES = Heights.COLUMNS / 4 * Integer.BYTES;
    /** The spawns of both kinds and behind them the height map, in the buffer that stays on the card. */
    static final SpawnBuffer BUFFER = new SpawnBuffer("Atmosphere Tweaks dust", HEIGHT_BYTES / SpawnBuffer.TEXEL_BYTES,
        SpawnStore.OPEN_LIMIT, SpawnStore.SHELTERED_LIMIT);
    static final int HEIGHTS_BASE = BUFFER.texels - HEIGHT_BYTES / SpawnBuffer.TEXEL_BYTES;
    static final RenderPipeline PIPELINE = builder("atmosphere-tweaks:pipeline/dust")
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustGrains", UniformType.UNIFORM_BUFFER)
            .withUniform("DustHeights", UniformType.UNIFORM_BUFFER)
            .build())
        .build();
    static final RenderPipeline RESIDENT_PIPELINE = builder("atmosphere-tweaks:pipeline/dust_resident")
        .withShaderDefine(SpawnDraw.RESIDENT_DEFINE)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustData", UniformType.TEXEL_BUFFER, SpawnBuffer.FORMAT)
            .build())
        .build();

    /** Every part of the height map: one bit for each of its rows of chunks. */
    private static final int ALL_BANDS = (1 << Heights.CHUNKS) - 1;

    private static boolean residentFailed;

    private DustRenderer() {}

    private static RenderPipeline.Builder builder(String location) {
        return RenderPipeline.builder()
            .withLocation(Identifier.parse(location))
            .withVertexShader(Identifier.parse("atmosphere-tweaks:core/dust"))
            .withFragmentShader(Identifier.parse("atmosphere-tweaks:core/dust"))
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
    }

    static void draw(LevelTerrainRenderContext ctx, SpawnStore.Packet packet) {
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (!ctx.gameRenderer().mainRenderTarget().hasDepth() || fog == null) return;
        if (!residentFailed && AtmosphereTweaks.settings().residentBuffers && BUFFER.fits()) {
            try {
                drawResident(ctx, packet, fog);
                return;
            } catch (RuntimeException | LinkageError e) {
                residentFailed = true;
                BUFFER.close();
                AtmosphereTweaks.LOG.warn("The dust could not be kept on the graphics card; it is uploaded on every frame from now on", e);
            }
        }
        drawPerFrame(ctx, packet, fog);
    }

    /** The new spawns once a tick, two draw calls a frame. */
    private static void drawResident(LevelTerrainRenderContext ctx, SpawnStore.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        CameraRenderState camera = ctx.levelState().cameraRenderState;
        float partial = ctx.levelState().worldPartialTicks;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        send(encoder, packet.store());
        TransientMemory memory = encoder.transientMemory();
        SpawnStore.Span open = packet.open(), sheltered = packet.sheltered();
        GpuBufferSlice openView = view(memory, align, camera, partial, packet, 3f, 1.5f, 3f, 4, true, BUFFER.base(0), open.first(), open.ring().limit);
        GpuBufferSlice shelteredView = view(memory, align, camera, partial, packet, 1f, 0.5f, 1f, 3, false, BUFFER.base(1), sheltered.first(), sheltered.ring().limit);

        try (var pass = encoder.createRenderPass(() -> "Atmosphere Tweaks dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(RESIDENT_PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustData", BUFFER.data());
            if (open.count() > 0) {
                pass.setUniform("DustView", openView);
                pass.draw(4, open.count() * 4, 0, 0);
            }
            if (sheltered.count() > 0) {
                pass.setUniform("DustView", shelteredView);
                pass.draw(4, sheltered.count() * 3, 0, 0);
            }
        }
    }

    /** Brings the buffer on the graphics card up to the store: usually a tick's new spawns and nothing else. */
    static void send(CommandEncoder encoder, SpawnStore store) {
        int bands = BUFFER.send(encoder, store, store.open, store.sheltered) ? ALL_BANDS : store.newBands;
        for (int band = 0; band < Heights.CHUNKS; band++) {
            if ((bands >> band & 1) == 0) continue;
            int first = band;
            while (band + 1 < Heights.CHUNKS && (bands >> band + 1 & 1) != 0) band++;
            int from = first * Heights.BAND, ints = (band + 1 - first) * Heights.BAND;
            BUFFER.write(encoder, (long) HEIGHTS_BASE * SpawnBuffer.TEXEL_BYTES + from * Integer.BYTES, ints * Integer.BYTES,
                bytes -> bytes.asIntBuffer().put(store.heights, from, ints));
        }
        store.newBands = 0;
    }

    private static void common(RenderPass pass, LevelTerrainRenderContext ctx, GpuBufferSlice fog) {
        pass.setUniform("Fog", fog);
        pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }

    /** Everything written anew on this frame: 16 KiB blocks of 256 spawns, one draw call each. */
    private static void drawPerFrame(LevelTerrainRenderContext ctx, SpawnStore.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        CameraRenderState camera = ctx.levelState().cameraRenderState;
        float partial = ctx.levelState().worldPartialTicks;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();

        // Everything is uploaded before the pass starts.
        GpuBufferSlice heights;
        try (var block = memory.allocateGpuMapped(HEIGHT_BYTES, align, GpuBuffer.USAGE_UNIFORM)) {
            block.data().order(ByteOrder.nativeOrder()).asIntBuffer().put(packet.store().heights);
            heights = block.slice();
        }
        // Open grains: four to a spawn, spread over 3 x 1.5 x 3 blocks, hidden under roofs.
        GpuBufferSlice openView = view(memory, align, camera, partial, packet, 3f, 1.5f, 3f, 4, true, 0, 0, Integer.MAX_VALUE);
        List<SpawnDraw.Block> open = SpawnDraw.blocks(memory, align, packet.open());
        // Sheltered grains: three to a spawn, spread over 1 x 0.5 x 1 blocks.
        GpuBufferSlice shelteredView = view(memory, align, camera, partial, packet, 1f, 0.5f, 1f, 3, false, 0, 0, Integer.MAX_VALUE);
        List<SpawnDraw.Block> sheltered = SpawnDraw.blocks(memory, align, packet.sheltered());

        try (var pass = encoder.createRenderPass(() -> "Atmosphere Tweaks dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustHeights", heights);
            pass.setUniform("DustView", openView);
            for (SpawnDraw.Block block : open) {
                pass.setUniform("DustGrains", block.data());
                pass.draw(4, block.spawns() * 4, 0, 0);
            }
            pass.setUniform("DustView", shelteredView);
            for (SpawnDraw.Block block : sheltered) {
                pass.setUniform("DustGrains", block.data());
                pass.draw(4, block.spawns() * 3, 0, 0);
            }
        }
    }

    /**
     * Camera, the store's block relative to it, the time, and what differs between the two kinds of grain. grainBase
     * is the texel where this kind's spawns start in the buffer that stays on the card, first and limit say which of
     * them comes first and after how many the ring starts over (the older way hands over the spawns in their order).
     */
    private static GpuBufferSlice view(TransientMemory memory, int align, CameraRenderState camera, float partial,
                                       SpawnStore.Packet packet, float boxX, float boxY, float boxZ, int perSpawn,
                                       boolean hideUnderRoofs, int grainBase, long first, int limit) {
        SpawnStore store = packet.store();
        try (var block = memory.allocateGpuMapped(VIEW_BYTES, align, GpuBuffer.USAGE_UNIFORM)) {
            ByteBuffer buffer = block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0, buffer);
            camera.viewRotationMatrix.get(64, buffer);
            buffer.position(128);
            buffer.putFloat((float) (store.x - camera.pos.x)).putFloat((float) (store.y - camera.pos.y))
                .putFloat((float) (store.z - camera.pos.z)).putFloat(partial);
            buffer.putFloat(boxX).putFloat(boxY).putFloat(boxZ).putFloat(packet.now());
            buffer.putInt(store.x).putInt(store.y).putInt(store.z).putInt(HEIGHTS_BASE);
            buffer.putInt(store.heightBase).putInt(hideUnderRoofs ? 1 : 0).putInt(perSpawn).putInt(grainBase);
            buffer.putInt((int) (first % limit)).putInt(limit).putInt(store.heightX).putInt(store.heightZ);
            return block.slice();
        }
    }
}
