#version 330

// Atmosphere Tweaks: the haze puffs (see haze.vsh). The picture times the puff's colour and strength, faded into the
// game's fog. The puffs are added onto what is there (colour x alpha), so a pixel whose alpha is under half a
// step of 8-bit colour adds nothing and is left out.

#moj_import <minecraft:fog.glsl>

uniform sampler2D Sampler0;

in float sphericalDistance;
in float cylindricalDistance;
in vec2 texCoord;
in vec4 puffColor;

out vec4 fragColor;

void main() {
    vec4 colour = texture(Sampler0, texCoord) * puffColor;
    if (colour.a < 0.5 / 255.0) {
        discard;
    }
    fragColor = apply_fog(colour, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
