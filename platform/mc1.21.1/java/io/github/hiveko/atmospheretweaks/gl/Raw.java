package io.github.hiveko.atmospheretweaks.gl;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;

import java.util.function.IntConsumer;

/** Textures on a unit the game does not use and does not keep track of. */
final class Raw {
    /** Above the twelve units the game keeps track of. */
    static final int UNIT = 14;

    private Raw() {}

    /** A new texture of this kind; fill runs while it is bound. */
    static int texture(int kind, IntConsumer fill) {
        int id = GL11C.glGenTextures();
        onUnit(() -> {
            GL11C.glBindTexture(kind, id);
            fill.accept(id);
            GL11C.glBindTexture(kind, 0);
        });
        return id;
    }

    static void bind(int kind, int texture) {
        onUnit(() -> GL11C.glBindTexture(kind, texture));
    }

    static void deleteTexture(int id) {
        GL11C.glDeleteTextures(id);
    }

    private static void onUnit(Runnable work) {
        int before = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + UNIT);
        try {
            work.run();
        } finally {
            GL13C.glActiveTexture(before);
        }
    }
}
