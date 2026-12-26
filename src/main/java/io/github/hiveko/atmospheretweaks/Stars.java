package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.util.RandomSource;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * The Overworld's stars, part of "Sky, fog and colours": about twice as many as the game's, each at 70 % of its size
 * (the resource pack's star_count 2996 and star_size v * 0.7). The mod makes a star field of its own and hands it to
 * the game's star draw; the game's field stays untouched and is back as soon as the setting is off.
 */
public final class Stars {
    /** How many times a star is rolled; about half of the rolls become stars. The game rolls 1500 times. */
    static final int ROLLS = 2996;
    /** Times the size the game rolls for a star. */
    static final float SIZE = 0.7f;

    private static GpuBuffer buffer;
    private static int indices;
    private static boolean on, failed;

    private Stars() {}

    /** The setting. Makes the star field the first time it is wanted; called on the client tick, outside any pass. */
    static void set(boolean wanted) {
        if (wanted && buffer == null && !failed) {
            try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(ROLLS * 4 * DefaultVertexFormat.POSITION.getVertexSize());
                 MeshData mesh = mesh(bytes, ROLLS, SIZE)) {
                buffer = RenderSystem.getDevice().createBuffer(() -> "Atmosphere Tweaks stars", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
                indices = mesh.drawState().indexCount();
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                AtmosphereTweaks.LOG.warn("The mod's stars could not be made. The game's own are drawn", e);
            }
        }
        on = wanted && buffer != null;
    }

    /** The star field to draw, and its number of indices: the mod's while it is on, otherwise the game's. */
    public static GpuBuffer buffer(GpuBuffer game) {
        return on ? buffer : game;
    }

    public static int indexCount(int game) {
        return on ? indices : game;
    }

    /**
     * The game's star field (SkyRenderer.buildStars, read in 26.4.1) with another number of rolls and another size.
     * The seed and the order of the rolls are the game's, so its own stars are all there and the others are added.
     */
    static MeshData mesh(ByteBufferBuilder bytes, int rolls, float size) {
        RandomSource random = RandomSource.createThreadLocalInstance(10842L);
        BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION);
        for (int i = 0; i < rolls; i++) {
            float x = random.nextFloat() * 2f - 1f;
            float y = random.nextFloat() * 2f - 1f;
            float z = random.nextFloat() * 2f - 1f;
            float half = (0.15f + random.nextFloat() * 0.1f) * size;
            float length = x * x + y * y + z * z;
            if (length <= 0.010000001f || length >= 1f) continue;
            Vector3f middle = new Vector3f(x, y, z).normalize(100f);
            float turn = (float) (random.nextDouble() * (float) Math.PI * 2.0);
            Matrix3f facing = new Matrix3f().rotateTowards(new Vector3f(middle).negate(), new Vector3f(0f, 1f, 0f)).rotateZ(-turn);
            builder.addVertex(new Vector3f(half, -half, 0f).mul(facing).add(middle));
            builder.addVertex(new Vector3f(half, half, 0f).mul(facing).add(middle));
            builder.addVertex(new Vector3f(-half, half, 0f).mul(facing).add(middle));
            builder.addVertex(new Vector3f(-half, -half, 0f).mul(facing).add(middle));
        }
        return builder.buildOrThrow();
    }
}
