package io.github.hiveko.atmospheretweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.hiveko.atmospheretweaks.SkyColours;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sky and cloud colour of 1.21.1, see {@link SkyColours}. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @ModifyReturnValue(method = "getSkyColor", at = @At("RETURN"))
    // skipcq: JAVA-W0324
    private Vec3 atmosphereTweaks$sky(Vec3 colour) {
        return SkyColours.sky(colour);
    }

    @ModifyReturnValue(method = "getCloudColor", at = @At("RETURN"))
    // skipcq: JAVA-W0324
    private Vec3 atmosphereTweaks$clouds(Vec3 colour) {
        return SkyColours.clouds(colour);
    }
}
