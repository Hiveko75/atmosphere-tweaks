#version 330

// Atmosphere Tweaks: the rain rings on water (see rain_ring.vsh). The picture times the ring's colour and strength, faded
// into the game's fog.

#moj_import <minecraft:fog.glsl>

uniform sampler2D Sampler0;

in float sphericalDistance;
in float cylindricalDistance;
in vec2 texCoord;
in vec4 ringColor;

out vec4 fragColor;

void main() {
    vec4 colour = texture(Sampler0, texCoord) * ringColor;
    if (colour.a < 0.004) {
        discard;
    }
    fragColor = apply_fog(colour, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
