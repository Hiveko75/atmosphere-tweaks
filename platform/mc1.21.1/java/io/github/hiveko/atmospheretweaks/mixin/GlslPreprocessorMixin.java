package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import io.github.hiveko.atmospheretweaks.AirFog;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Adds the fog of the air to the fog function that the game puts into its shaders, see {@link AirFog}. */
@Mixin(GlslPreprocessor.class)
abstract class GlslPreprocessorMixin {
    @ModifyReturnValue(method = "process", at = @At("RETURN"))
    // skipcq: JAVA-W0324
    private List<String> atmosphereTweaks$airFog(List<String> parts) {
        return AirFog.game(parts);
    }
}
