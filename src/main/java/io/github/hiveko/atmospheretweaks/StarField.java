package io.github.hiveko.atmospheretweaks;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.util.RandomSource;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Where the mod's stars stand, see {@link Stars}. */
final class StarField {
    /** How many times a star is rolled; about half of the rolls become stars. The game rolls 1500 times. */
    static final int ROLLS = 2996;
    /** Times the size the game rolls for a star. */
    static final float SIZE = 0.7f;
    /** The most memory their corners can take. */
    static final int BYTES = ROLLS * 4 * DefaultVertexFormat.POSITION.getVertexSize();

    private StarField() {}

    /**
     * The game's star field (SkyRenderer.buildStars, read in 26.4.1) with another number of rolls and another size.
     * The seed and the order of the rolls are the game's, so its own stars are all there and the others are added.
     */
    static MeshData mesh(ByteBufferBuilder bytes, int rolls, float size) {
        RandomSource random = Compat.random(10842L);
        BufferBuilder builder = Compat.quads(bytes, DefaultVertexFormat.POSITION);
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
