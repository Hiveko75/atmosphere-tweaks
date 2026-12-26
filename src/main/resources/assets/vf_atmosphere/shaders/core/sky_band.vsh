#version 330
#extension GL_ARB_separate_shader_objects : require

// The game's sky disc (shaders/core/sky.vsh, read in 26.4.1) with the resource pack's horizon: the disc reaches down
// to the horizon, and the colour depends on the height above it (see sky_band.fsh).

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;

layout(location = 0) out vec3 skyPosition;
layout(location = 1) flat out float red;

void main() {
    // Three times as wide and a third as high: the disc's edge lies 0.2 degrees above the horizon, the game's 1.8.
    vec3 position = vec3(Position.x * 3.0, Position.y / 3.0, Position.z * 3.0);
    float len = length(position);
    if (len > 900.0) {
        position *= 900.0 / len;
    }
    skyPosition = position;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    // The red dusk and dawn: the mod puts the time of day's share into the model offset, which this draw does not use
    // otherwise. The fog colour itself is the second test: in rain and in biomes without the red fog it is not warm.
    red = ModelOffset.x * smoothstep(0.02, 0.15, FogColor.r - FogColor.b);
}
