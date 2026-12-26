package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;

/**
 * The Overworld's stars, part of "Sky, fog and colours": about twice as many as the game's, each at 70 % of its size
 * (the resource pack's star_count 2996 and star_size v * 0.7). The mod makes a star field of its own and hands it to
 * the game's star draw; the game's field stays untouched and is back as soon as the setting is off.
 */
public final class Stars {
    private static GpuBuffer buffer;
    private static int indices;
    private static boolean on, failed;

    private Stars() {}

    /** The setting. Makes the star field the first time it is wanted; called on the client tick, outside any pass. */
    static void set(boolean wanted) {
        if (wanted && buffer == null && !failed) {
            try (ByteBufferBuilder bytes = Compat.bytes(StarField.BYTES);
                 MeshData mesh = StarField.mesh(bytes, StarField.ROLLS, StarField.SIZE)) {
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
}
