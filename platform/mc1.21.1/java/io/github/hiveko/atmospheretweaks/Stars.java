package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.vertex.VertexBuffer;

/** The Overworld's stars, part of "Sky, fog and colours", kept in the kind of buffer 1.21.1 draws its own from. */
public final class Stars {
    private static VertexBuffer buffer;
    private static boolean on, failed;

    private Stars() {}

    /** The setting. Makes the star field the first time it is wanted; called on the client tick, on the render thread. */
    static void set(boolean wanted) {
        if (wanted && buffer == null && !failed) {
            try (var bytes = Compat.bytes(StarField.BYTES)) {
                VertexBuffer made = new VertexBuffer(VertexBuffer.Usage.STATIC);
                made.bind();
                made.upload(StarField.mesh(bytes, StarField.ROLLS, StarField.SIZE));
                VertexBuffer.unbind();
                buffer = made;
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                AtmosphereTweaks.LOG.warn("The mod's stars could not be made. The game's own are drawn", e);
            }
        }
        on = wanted && buffer != null;
    }

    /** The star field to draw: the mod's while it is on, otherwise the game's. */
    public static VertexBuffer buffer(VertexBuffer game) {
        return on ? buffer : game;
    }
}
