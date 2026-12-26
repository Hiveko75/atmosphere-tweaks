#version 330

// Atmosphere Tweaks: the dust in the air (see dust.vsh). A plain square in the grain's colour, faded into the game's fog.

#moj_import <minecraft:fog.glsl>

in float sphericalDistance;
in float cylindricalDistance;
in vec4 grainColor;

out vec4 fragColor;

void main() {
    if (grainColor.a < 0.004) {
        discard;
    }
    fragColor = apply_fog(grainColor, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
