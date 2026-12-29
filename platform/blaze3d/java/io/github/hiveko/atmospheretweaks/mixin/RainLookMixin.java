package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import io.github.hiveko.atmospheretweaks.Water;

/**
 * Rain look: the falling rain is drawn from the mod's own picture. Every frame the game asks its texture manager
 * for the rain picture and for the snow picture by name; the rain's name is exchanged, the snow's is left alone.
 */
@Mixin(WeatherEffectRenderer.class)
abstract class RainLookMixin {
    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/TextureManager;getTexture(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/AbstractTexture;"))
    // skipcq: JAVA-W0324
    private Identifier atmosphereTweaks$rainLook(Identifier asked) {
        return Water.streaks(asked);
    }
}
