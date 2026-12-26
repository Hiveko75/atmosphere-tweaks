#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere Tweaks: the rain rings on water (see rain_ring.vsh). The picture times the ring's colour and strength, faded
// into the game's fog.

#include <minecraft:fog.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec2 texCoord;
layout(location = 3) in vec4 ringColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 colour = texture(Sampler0, texCoord) * ringColor;
    if (colour.a < 0.004) {
        discard;
    }
    fragColor = apply_fog(colour, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
