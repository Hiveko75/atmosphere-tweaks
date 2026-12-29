package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.function.Consumer;

/** The Overworld's stars, part of "Sky, fog and colours", kept in the kind of buffer 1.21.1 draws its own from. */
public final class Stars {
    private static VertexBuffer buffer;
    private static boolean on, failed;

    private Stars() {}

    /** The setting. Makes the star field the first time it is wanted; called on the client tick, on the render thread. */
    static void set(boolean wanted) {
        // skipcq: JAVA-E1053, JAVA-W1060
        if (wanted && buffer == null && !failed) {
            try (var bytes = Compat.bytes(StarField.BYTES)) {
                buffer = upload(made -> made.upload(StarField.mesh(bytes, StarField.ROLLS, StarField.SIZE)));
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                AtmosphereTweaks.LOG.warn("The mod's stars could not be made. The game's own are drawn", e);
            }
        }
        on = wanted && buffer != null;
    }

    /** Transfer ownership only after the upload and unbind both succeed. */
    static VertexBuffer upload(Consumer<VertexBuffer> write) {
        VertexBuffer made = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            try {
                made.bind();
                write.accept(made);
            } finally {
                VertexBuffer.unbind();
            }
            return made;
        } catch (RuntimeException | Error failure) {
            made.close();
            throw failure;
        }
    }

    /** The star field to draw: the mod's while it is on, otherwise the game's. */
    public static VertexBuffer buffer(VertexBuffer game) {
        return on ? buffer : game;
    }
}
