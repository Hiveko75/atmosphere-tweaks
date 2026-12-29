package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.api.Parts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.StairBlock;

import io.github.hiveko.atmospheretweaks.mixin.QuadColorAccessor;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The rain's look, bubbles in the colour of their biome, and no rain drops where rain rings are drawn.
 *
 * <p>No resource pack is involved. The slim rain streaks are a picture of the mod's own that the game is handed
 * where it asks for its rain picture (see the mixin package). The game's own rain drop and bubble particles get a
 * grey picture of the mod's and their colour when they are made; the grey pictures lie in the mod's particle
 * folder, which puts them into the game's particle atlas. "Rain look" and "Water-coloured bubbles" are settings
 * of the mod, so a resource pack profile cannot switch them off. While one is on, the mod's pictures are used
 * whatever a resource pack says about the game's rain or bubbles.
 */
public final class Water {
    static final Identifier GAME_STREAKS = Identifier.withDefaultNamespace("textures/environment/rain.png");
    static final Identifier STREAKS = Identifier.parse("atmosphere-tweaks:textures/environment/rain.png");
    static final int DROPS = 4, POPS = 5;

    /** The mod's grey particle pictures as they are in the atlas now. Replaced as a whole, never changed. */
    private static final class Sprites {
        final TextureAtlasSprite[] drops;
        final TextureAtlasSprite bubble;
        final Frames pops;

        Sprites(TextureAtlasSprite[] drops, TextureAtlasSprite bubble, Frames pops) {
            this.drops = drops;
            this.bubble = bubble;
            this.pops = pops;
        }
    }

    private static volatile boolean rainLook, bubbles, rainRings;
    private static volatile Sprites sprites;

    private Water() {}

    /** Called after resource packs were loaded and when a setting changes. */
    static void refresh(boolean packDraws) {
        Settings settings = AtmosphereTweaks.settings();
        rainLook = !packDraws && settings.rainLook;
        bubbles = !packDraws && settings.bubbles;
        // Only while the rings can be drawn, because the rain drops on water are hidden for them.
        rainRings = !packDraws && settings.rainRings && !AtmosphereTweaks.failed() && RainRingRenderer.RENDERER.ready();
    }

    /**
     * Every tick: takes the grey pictures from the particle atlas again when the atlas was rebuilt. Without them
     * (the atlas could not take them) the game's own drops and bubbles stay as they are.
     */
    static void tick(Minecraft client) {
        TextureAtlas atlas = Compat.particlePictures();
        TextureAtlasSprite bubble = atlas.getSprite(Identifier.parse("atmosphere-tweaks:bubble"));
        // skipcq: JAVA-W1060
        Sprites now = sprites;
        if (now != null && now.bubble == bubble) return;
        TextureAtlasSprite missing = Compat.missing(atlas);
        TextureAtlasSprite[] drops = new TextureAtlasSprite[DROPS], pops = new TextureAtlasSprite[POPS];
        boolean complete = bubble != missing;
        for (int i = 0; i < DROPS; i++) complete &= (drops[i] = atlas.getSprite(Identifier.parse("atmosphere-tweaks:rain_" + i))) != missing;
        for (int i = 0; i < POPS; i++) complete &= (pops[i] = atlas.getSprite(Identifier.parse("atmosphere-tweaks:bubble_pop_" + i))) != missing;
        if (!complete && now == null) return;
        if (!complete) AtmosphereTweaks.LOG.warn("The particle atlas lacks the mod's rain drop or bubble pictures; the game's own are used");
        sprites = complete ? new Sprites(drops, bubble, new Frames(pops)) : null;
    }

    /** True while rain rings are made: switched on, and not left out by another mod for the moment (api.Parts). */
    static boolean rainRings() {
        return rainRings && !Parts.leftOut(Parts.RAIN_RING);
    }

    /** The picture the game draws its falling rain from: the mod's slim streaks while "Rain look" is on. */
    public static Identifier streaks(Identifier asked) {
        return rainLook && GAME_STREAKS.equals(asked) ? STREAKS : asked;
    }

    record RainColour(float red, float green, float blue) {}
    private static final RainColour SWAMP = new RainColour(0.672f, 0.793f, 0.604f);
    private static final RainColour MANGROVE = new RainColour(0.599f, 0.781f, 0.690f);
    private static final RainColour ELSEWHERE = new RainColour(0.692f, 0.713f, 0.800f);

    /** Colour of rain drops and rain rings by biome: greenish in swamps, light blue elsewhere. */
    static RainColour rain(Holder<Biome> biome) {
        if (biome.is(Biomes.SWAMP)) return SWAMP;
        return biome.is(Biomes.MANGROVE_SWAMP) ? MANGROVE : ELSEWHERE;
    }

    /**
     * Whether a rain drop is left out while rain rings are on. The game puts a drop on whichever is higher, the water or
     * the block in it, so pos holds water only where the water is on top: still or flowing, or over a waterlogged bottom
     * slab. On a top slab the drop lies in the block above and stays. Stairs keep their drops on both halves.
     */
    static boolean replacesDrop(ClientLevel level, BlockPos pos, boolean rings) {
        return rings && !level.getFluidState(pos).isEmpty() && !(level.getBlockState(pos).getBlock() instanceof StairBlock);
    }

    /** A rain drop the game has just made: hidden on water while rings are on, else grey and coloured by its biome. */
    public static void rainDrop(SingleQuadParticle drop, ClientLevel level, double x, double y, double z) {
        if (drop.getClass() != WaterDropParticle.class) return;   // not the splashes of boats and fishing
        BlockPos pos = BlockPos.containing(x, y, z);
        Sprites grey;
        if (replacesDrop(level, pos, rainRings())) {
            drop.scale(0f);
            drop.remove();
        } else if (rainLook && (grey = sprites) != null) {
            // The game picks one of its four drop pictures at random; so does this. Not the level's random
            // source: that one must not be asked from two threads.
            ((QuadColorAccessor) drop).atmosphereTweaks$setSprite(grey.drops[ThreadLocalRandom.current().nextInt(DROPS)]);
            RainColour colour = rain(level.getBiome(pos));
            drop.setColor(colour.red(), colour.green(), colour.blue());
        }
    }

    /** A bubble the game has just made: the mod's grey bubble in the water colour of its biome, lightened. */
    public static void bubble(SingleQuadParticle bubble, ClientLevel level, double x, double y, double z) {
        Sprites grey;
        if (!bubbles || (grey = sprites) == null) return;
        ((QuadColorAccessor) bubble).atmosphereTweaks$setSprite(grey.bubble);
        colour(bubble, level, x, y, z);
    }

    /** A popping bubble the game has just made. Its pictures come from {@link #pops}, as it changes them itself. */
    public static void pop(SingleQuadParticle bubble, ClientLevel level, double x, double y, double z) {
        if (bubbles && sprites != null) colour(bubble, level, x, y, z);
    }

    /** The pictures a popping bubble runs through: the mod's grey ones while "Water-coloured bubbles" is on. */
    public static SpriteSet pops(SpriteSet game) {
        Sprites grey = sprites;
        return bubbles && grey != null ? grey.pops : game;
    }

    private static void colour(SingleQuadParticle bubble, ClientLevel level, double x, double y, double z) {
        float[] colour = bubble(level.getBiome(BlockPos.containing(x, y, z)).value().getWaterColor());
        bubble.setColor(colour[0], colour[1], colour[2]);
    }

    /** A bubble's colour for a water colour: six tenths of it, the rest white. */
    static float[] bubble(int water) {
        return new float[] {(water >> 16 & 255) / 255f * 0.6f + 0.4f, (water >> 8 & 255) / 255f * 0.6f + 0.4f,
            (water & 255) / 255f * 0.6f + 0.4f};
    }

    /** A fixed row of pictures that answers as the game's own sprite lists do. */
    static final class Frames implements SpriteSet {
        private final TextureAtlasSprite[] frames;

        Frames(TextureAtlasSprite[] frames) {
            this.frames = frames;
        }

        /** As the game: picture number age * (count - 1) / lifetime. */
        static int index(int age, int lifetime, int count) {
            return age * (count - 1) / lifetime;
        }

        @Override
        public TextureAtlasSprite get(int age, int lifetime) {
            return frames[index(age, lifetime, frames.length)];
        }

        @Override
        public TextureAtlasSprite get(RandomSource random) {
            return frames[random.nextInt(frames.length)];
        }

        // Not marked as an override: 1.21.1 does not ask for it.
        public TextureAtlasSprite first() {
            return frames[0];
        }

        // Part of the interface since 26.4.
        public int size() {
            return frames.length;
        }
    }
}
