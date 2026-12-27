package io.github.hiveko.atmospheretweaks.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Empty in this version: the draw after an Iris shader pack's last pass is only in 26.1.2 and newer. */
@Mixin(LevelRenderer.class)
abstract class AfterShaderPackMixin {
}
