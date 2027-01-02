package io.github.hiveko.atmospheretweaks;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * What the halo needs to know of the sky of one frame, the same on every Minecraft version.
 *
 * @param sunAngle  how far the sun has turned from straight above, in radians, as the game turns it
 * @param moonAngle the same for the moon
 * @param clear     1 in clear weather, 0 in full rain: how visible the game wants the sun and the moon
 * @param moonPhase 0 (full moon) to 7, the game's order
 * @param view      the turn of the camera that the sky is drawn with
 * @param eye       where the camera is
 */
record HaloSky(float sunAngle, float moonAngle, float clear, int moonPhase, Matrix4fc view, Vec3 eye) {}
