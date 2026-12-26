package vf.atmosphere;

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
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Draws the dust in the air after the game's main pass: depth-tested against the world, not written to depth,
 * lit with the game's light map and faded into the game's fog. One instance is one grain.
 *
 * <p>The spawns and the height map stay in one buffer on the graphics card ({@link DustStore} says what is in it).
 * A tick sends only what is new: its own spawns, and a row of chunks of the height map where that changed. A frame
 * writes the small block with the camera and the time, and draws each kind of grain in one call. The older way is
 * kept: everything written anew on every frame, in uniform blocks of 16 KiB with 256 spawns and one draw call each.
 * It is used when the graphics card cannot read a buffer of that size in a shader, when the new way has failed once,
 * and with {@code gpu_upload=frame} in the settings file. Both ways draw the same picture.
 */
final class DustRenderer {
    private static final long BLOCK = 16384;
    private static final int SPAWNS = (int) BLOCK / (DustStore.RECORD * Float.BYTES);
    /** Bytes of the DustView block in the shader. */
    static final long VIEW_BYTES = 208;
    /** Texels of one spawn, and where the three parts of a packet start in the buffer that stays on the card. */
    static final int SPAWN_TEXELS = DustStore.RECORD * Float.BYTES / ResidentBuffer.TEXEL_BYTES;
    static final int OPEN_BASE = 0, SHELTERED_BASE = DustStore.OPEN_LIMIT * SPAWN_TEXELS,
        HEIGHTS_BASE = SHELTERED_BASE + DustStore.SHELTERED_LIMIT * SPAWN_TEXELS,
        TEXELS = HEIGHTS_BASE + Heights.COLUMNS / 4 * Integer.BYTES / ResidentBuffer.TEXEL_BYTES;
    /** The define that makes the shader read the packet from the buffer that stays on the card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    static final RenderPipeline PIPELINE = builder("vf_atmosphere:pipeline/dust")
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustGrains", UniformType.UNIFORM_BUFFER)
            .withUniform("DustHeights", UniformType.UNIFORM_BUFFER)
            .build())
        .build();
    static final RenderPipeline RESIDENT_PIPELINE = builder("vf_atmosphere:pipeline/dust_resident")
        .withShaderDefine(RESIDENT_DEFINE)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustData", UniformType.TEXEL_BUFFER, ResidentBuffer.FORMAT)
            .build())
        .build();

    /** Every part of the height map: one bit for each of its rows of chunks. */
    private static final int ALL_BANDS = (1 << Heights.CHUNKS) - 1;

    /** The buffer on the graphics card, and what of which store it holds: spawns up to these numbers. */
    private static GpuBuffer data;
    private static DustStore held;
    private static int heldVersion;
    private static long heldOpen, heldSheltered;
    private static boolean residentFailed;

    private DustRenderer() {}

    private static RenderPipeline.Builder builder(String location) {
        return RenderPipeline.builder()
            .withLocation(Identifier.parse(location))
            .withVertexShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withFragmentShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
    }

    /** Gives the buffers on the graphics card back, for example when the world is left. */
    static void close() {
        held = null;
        if (data != null) {
            data.close();
            data = null;
        }
    }

    static void draw(LevelTerrainRenderContext ctx, DustStore.Packet packet) {
        var target = ctx.gameRenderer().mainRenderTarget();
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (!target.hasDepth() || fog == null) return;
        if (!residentFailed && Atmosphere.settings().residentBuffers && ResidentBuffer.fits(TEXELS)) {
            try {
                drawResident(ctx, packet, fog);
                return;
            } catch (RuntimeException | LinkageError e) {
                residentFailed = true;
                close();
                Atmosphere.LOG.warn("The dust could not be kept on the graphics card; it is uploaded on every frame from now on", e);
            }
        }
        drawPerFrame(ctx, packet, fog);
    }

    /** The new spawns once a tick, two draw calls a frame. */
    private static void drawResident(LevelTerrainRenderContext ctx, DustStore.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        var state = ctx.levelState();
        CameraRenderState camera = state.cameraRenderState;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        send(encoder, packet);
        TransientMemory memory = encoder.transientMemory();
        GpuBufferSlice openView = view(memory, align, camera, state.worldPartialTicks, packet, 3f, 1.5f, 3f, 4, true, OPEN_BASE, packet.open(), DustStore.OPEN_LIMIT);
        GpuBufferSlice shelteredView = view(memory, align, camera, state.worldPartialTicks, packet, 1f, 0.5f, 1f, 3, false, SHELTERED_BASE, packet.sheltered(), DustStore.SHELTERED_LIMIT);

        try (var pass = encoder.createRenderPass(() -> "Atmosphere dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(RESIDENT_PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustData", data);
            if (packet.openCount() > 0) {
                pass.setUniform("DustView", openView);
                pass.draw(4, packet.openCount() * 4, 0, 0);
            }
            if (packet.shelteredCount() > 0) {
                pass.setUniform("DustView", shelteredView);
                pass.draw(4, packet.shelteredCount() * 3, 0, 0);
            }
        }
    }

    /** Brings the buffer on the graphics card up to this packet: usually a tick's new spawns and nothing else. */
    static void send(CommandEncoder encoder, DustStore.Packet packet) {
        DustStore store = packet.store();
        if (data == null) {
            data = RenderSystem.getDevice().createBuffer(() -> "Atmosphere dust",
                GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, (long) TEXELS * ResidentBuffer.TEXEL_BYTES);
            held = null;
        }
        if (held != store || heldVersion != store.version) {
            held = store;
            heldVersion = store.version;
            heldOpen = heldSheltered = 0;
            store.newBands = ALL_BANDS;
        }
        send(encoder, store.open, heldOpen, OPEN_BASE);
        heldOpen = store.open.next;
        send(encoder, store.sheltered, heldSheltered, SHELTERED_BASE);
        heldSheltered = store.sheltered.next;
        for (int band = 0; band < Heights.CHUNKS; band++) {
            if ((store.newBands >> band & 1) == 0) continue;
            int first = band;
            while (band + 1 < Heights.CHUNKS && (store.newBands >> band + 1 & 1) != 0) band++;
            int from = first * Heights.BAND, ints = (band + 1 - first) * Heights.BAND;
            write(encoder, HEIGHTS_BASE * ResidentBuffer.TEXEL_BYTES + from * Integer.BYTES, ints * Integer.BYTES,
                bytes -> bytes.asIntBuffer().put(store.heights, from, ints));
        }
        store.newBands = 0;
    }

    /** Sends the spawns from this number on, in one piece or, where the ring starts over, in two. */
    private static void send(CommandEncoder encoder, DustStore.Ring ring, long from, int base) {
        for (Run run : runs(ring, Math.max(from, ring.first), ring.next)) {
            write(encoder, (base + run.slot * SPAWN_TEXELS) * ResidentBuffer.TEXEL_BYTES, run.count * DustStore.RECORD * Float.BYTES,
                bytes -> bytes.asFloatBuffer().put(ring.data, run.slot * DustStore.RECORD, run.count * DustStore.RECORD));
        }
    }

    /** Spawns that lie one after the other in a ring. */
    record Run(int slot, int count) {}

    /** The slots of the spawns from one number up to another: up to two runs, since a ring starts over at its end. */
    static Run[] runs(DustStore.Ring ring, long from, long to) {
        int count = (int) Math.max(0, to - from);
        if (count == 0) return new Run[0];
        int slot = (int) (from % ring.limit), first = Math.min(count, ring.limit - slot);
        return first == count ? new Run[]{new Run(slot, count)} : new Run[]{new Run(slot, first), new Run(0, count - first)};
    }

    private static void write(CommandEncoder encoder, long offset, int length, Consumer<ByteBuffer> fill) {
        ByteBuffer bytes = MemoryUtil.memAlloc(length);
        try {
            fill.accept(bytes);
            encoder.writeToBuffer(data.slice(offset, length), bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    private static void common(RenderPass pass, LevelTerrainRenderContext ctx, GpuBufferSlice fog) {
        pass.setUniform("Fog", fog);
        pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }

    /** Everything written anew on this frame: 16 KiB blocks of 256 spawns, one draw call each. */
    private static void drawPerFrame(LevelTerrainRenderContext ctx, DustStore.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        var state = ctx.levelState();
        CameraRenderState camera = state.cameraRenderState;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();

        // Everything is uploaded before the pass starts.
        GpuBufferSlice heights;
        try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
            block.data().order(ByteOrder.nativeOrder()).asIntBuffer().put(packet.store().heights);
            heights = block.slice();
        }
        // Open grains: four to a spawn, spread over 3 x 1.5 x 3 blocks, hidden under roofs.
        GpuBufferSlice openView = view(memory, align, camera, state.worldPartialTicks, packet, 3f, 1.5f, 3f, 4, true, 0, 0, Integer.MAX_VALUE);
        List<Block> openGrains = blocks(memory, align, packet.store().open, packet.open(), packet.openCount());
        // Sheltered grains: three to a spawn, spread over 1 x 0.5 x 1 blocks.
        GpuBufferSlice shelteredView = view(memory, align, camera, state.worldPartialTicks, packet, 1f, 0.5f, 1f, 3, false, 0, 0, Integer.MAX_VALUE);
        List<Block> shelteredGrains = blocks(memory, align, packet.store().sheltered, packet.sheltered(), packet.shelteredCount());

        try (var pass = encoder.createRenderPass(() -> "Atmosphere dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustHeights", heights);
            pass.setUniform("DustView", openView);
            for (Block block : openGrains) {
                pass.setUniform("DustGrains", block.data);
                pass.draw(4, block.spawns * 4, 0, 0);
            }
            pass.setUniform("DustView", shelteredView);
            for (Block block : shelteredGrains) {
                pass.setUniform("DustGrains", block.data);
                pass.draw(4, block.spawns * 3, 0, 0);
            }
        }
    }

    /**
     * Camera, the store's block relative to it, the time, and what differs between the two kinds of grain. grainBase
     * is the texel where this kind's spawns start in the buffer that stays on the card, first and limit say which of
     * them comes first and after how many the ring starts over (the older way hands over the spawns in their order).
     */
    private static GpuBufferSlice view(TransientMemory memory, int align, CameraRenderState camera, float partial,
                                       DustStore.Packet packet, float boxX, float boxY, float boxZ, int perSpawn,
                                       boolean hideUnderRoofs, int grainBase, long first, int limit) {
        DustStore store = packet.store();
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
            buffer.putInt((int) (first % limit)).putInt(limit).putInt(0).putInt(0);
            return block.slice();
        }
    }

    /** Up to 256 spawns in a uniform block. */
    private record Block(GpuBufferSlice data, int spawns) {}

    private static List<Block> blocks(TransientMemory memory, int align, DustStore.Ring ring, long from, int count) {
        List<Block> blocks = new ArrayList<>();
        for (Run run : runs(ring, from, from + count)) {
            for (int done = 0; done < run.count; done += SPAWNS) {
                int n = Math.min(SPAWNS, run.count - done);
                try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
                    block.data().order(ByteOrder.nativeOrder()).asFloatBuffer()
                        .put(ring.data, (run.slot + done) * DustStore.RECORD, n * DustStore.RECORD);
                    blocks.add(new Block(block.slice(), n));
                }
            }
        }
        return blocks;
    }
}
