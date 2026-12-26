package io.github.hiveko.atmospheretweaks;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * A frame whose main stage has ended, as the mod's draws need it: what the last tick left to draw, the turn of the
 * camera, its place, and the part of the tick that has passed.
 */
record Scene(AtmosphereTweaks.Frame frame, Matrix4fc view, Vec3 camera, float partial) {}
