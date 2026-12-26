#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <atmosphere-tweaks:atmosphere_sunset.glsl>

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
    // Behind the haze ring the red band is high towards the sun and no higher than by day opposite it, and it fades
    // from the horizon up: a part in full fog colour would show through the ring as an edge. The mod puts the sun's side
    // into the model offset's y: 1 for the east (+x), -1 for the west. With 0, without the ring, the band is the resource
    // pack's: the same height all the way round, the full fog colour up to 12 degrees.
    float rise = red;
    float full = RED_BAND_FULL * red;
    if (ModelOffset.y != 0.0) {
        float alongSun = ModelOffset.y * skyPosition.x / max(length(skyPosition.xz), 1e-4);
        rise *= highSide(alongSun);
        full = 0.0;
    }
    float shade = 1.0 - smoothstep(full, mix(BAND_TOP, RED_BAND_TOP, rise), up);
    fragColor = vec4(mix(ColorModulator.rgb, FogColor.rgb, shade * FogColor.a), ColorModulator.a);
}
