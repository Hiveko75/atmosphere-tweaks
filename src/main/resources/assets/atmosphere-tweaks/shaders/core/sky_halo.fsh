#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere Tweaks: the halo of the sun and the moon (SkyHalo.java). A light that depends on the angle to the sun alone.
// It is put onto the picture as picture * (1 - light) + light, so nothing gets brighter than white.

layout(std140) uniform SkyHalo {
    vec4 HaloSun;       // the direction of the sun in the camera's own space
    vec4 HaloSunLight;  // its light right at the sun
    vec4 HaloMoon;
    vec4 HaloMoonLight;
};

layout(location = 0) in vec3 ray;

layout(location = 0) out vec4 fragColor;

// The squared length between two directions stands in for the squared angle, which saves the inverse cosine. Half of
// the light is left at 7 degrees, a tenth at 19, and the last of it ends smoothly at 45.
vec3 haloOf(vec3 look, vec3 body, vec3 light) {
    vec3 apart = look - body;
    float q = dot(apart, apart);
    float rim = max(1.0 - q / 0.5858, 0.0);
    return light * (pow(1.0 + q / 0.0195, -1.25) * rim * rim);
}

void main() {
    vec3 look = normalize(ray);
    vec3 light = min(haloOf(look, HaloSun.xyz, HaloSunLight.rgb) + haloOf(look, HaloMoon.xyz, HaloMoonLight.rgb), 1.0);
    // Half a step of an 8-bit picture up or down, by a fixed pattern, or the faint light of the moon would show rings.
    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    light += grain / 255.0 * clamp(light * 510.0, 0.0, 1.0);
    fragColor = vec4(light, 1.0);
}
