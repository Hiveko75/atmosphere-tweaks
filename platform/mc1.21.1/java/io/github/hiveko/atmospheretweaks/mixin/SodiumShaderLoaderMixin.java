package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.hiveko.atmospheretweaks.AirFog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Adds the fog of the air to Sodium's terrain shader as Sodium reads it, see {@link AirFog}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader", remap = false)
abstract class SodiumShaderLoaderMixin {
    @ModifyReturnValue(method = "getShaderSource", at = @At("RETURN"), require = 0)
    // skipcq: JAVA-W0324
    private static String atmosphereTweaks$airFog(String source) {
        return AirFog.sodium(source);
    }
}
