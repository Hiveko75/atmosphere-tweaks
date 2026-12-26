package io.github.hiveko.atmospheretweaks;

import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeLayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;

/** Puts the values of {@link Sky} into the game: one last layer for each of its own sky, fog and cloud values. */
public final class SkyLayers {
    private SkyLayers() {}

    /** Called by the mixin when the game has put together a client world's own layers. */
    public static void addLayers(EnvironmentAttributeSystem.Builder builder, Level level) {
        add(builder, level, EnvironmentAttributes.SKY_COLOR, Sky.SKY);
        add(builder, level, EnvironmentAttributes.FOG_COLOR, Sky.FOG);
        add(builder, level, EnvironmentAttributes.FOG_START_DISTANCE, Sky.FOG_START);
        add(builder, level, EnvironmentAttributes.FOG_END_DISTANCE, Sky.FOG_END);
        add(builder, level, EnvironmentAttributes.STAR_BRIGHTNESS, Sky.STARS);
        add(builder, level, EnvironmentAttributes.SUNRISE_SUNSET_COLOR, Sky.SUNRISE);
        add(builder, level, EnvironmentAttributes.CLOUD_COLOR, Sky.CLOUDS);
    }

    private static <T> void add(EnvironmentAttributeSystem.Builder builder, Level level, EnvironmentAttribute<T> attribute, int value) {
        if (!attribute.isPositional()) {
            AtmosphereTweaks.LOG.warn("The game's value {} does not depend on the place; the mod leaves it alone", Sky.NAMES[value]);
            return;
        }
        EnvironmentAttributeLayer.Positional<T> layer = (base, place, interpolator) -> Sky.apply(level, value, base, place, interpolator != null);
        builder.addPositionalLayer(attribute, layer);
    }
}
