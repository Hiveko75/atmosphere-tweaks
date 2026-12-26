/**
 * The few drawing calls of the newer Minecraft versions that the mod uses, written with OpenGL for 1.21.1, which has
 * none of them. The classes have the names and methods the shared code expects, so that the code that draws the dust,
 * the haze, the rings, the haze ring and End Veil is the same in every version (versions/1.21.1.renames points it
 * here). Render thread only. What the game keeps track of itself (program, textures, blending, depth, culling) is
 * changed through the game's own calls and put back when a pass ends.
 */
package io.github.hiveko.atmospheretweaks.gl;
