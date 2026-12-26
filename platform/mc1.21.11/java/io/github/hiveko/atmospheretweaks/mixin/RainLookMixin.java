package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import io.github.hiveko.atmospheretweaks.Water;

/**
 * Rain look: the falling rain is drawn from the mod's own picture. Every frame the game asks for the way
 * to draw the rain and the snow, by the name of their picture; the rain's name is exchanged, the snow's is left alone.
 */
@Mixin(WeatherEffectRenderer.class)
abstract class RainLookMixin {
    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;weather(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private Identifier atmosphereTweaks$rainLook(Identifier asked) {
        return Water.streaks(asked);
    }
}
