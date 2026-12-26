#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 skyPosition;
layout(location = 1) flat in float red;

layout(location = 0) out vec4 fragColor;

// Heights are sines of the angle above the horizon.
const float BAND_TOP = 0.180;       // by day and night the fog colour ends here (about 10 degrees)
const float RED_BAND_FULL = 0.208;  // red dusk and dawn: full fog colour up to here (12 degrees)
const float RED_BAND_TOP = 0.469;   // red dusk and dawn: it ends here (28 degrees)

// The flat sky colour, shaded into the fog colour only in a band above the horizon. The game's own shader spreads the
// fog colour over the whole sky.
void main() {
    float up = normalize(skyPosition).y;
    float shade = 1.0 - smoothstep(RED_BAND_FULL * red, mix(BAND_TOP, RED_BAND_TOP, red), up);
    fragColor = vec4(mix(ColorModulator.rgb, FogColor.rgb, shade * FogColor.a), ColorModulator.a);
}
