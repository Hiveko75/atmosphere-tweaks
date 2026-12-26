package io.github.hiveko.atmospheretweaks.mixin;

import io.github.hiveko.atmospheretweaks.AirFog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the distances of the fog in the air to Sodium's terrain shader each time it is set up. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface", remap = false)
abstract class SodiumShaderInterfaceMixin {
    @Inject(method = "setupState", at = @At("TAIL"), require = 0)
    private void atmosphereTweaks$airFog(CallbackInfo info) {
        AirFog.uploadToCurrent();
    }
}
