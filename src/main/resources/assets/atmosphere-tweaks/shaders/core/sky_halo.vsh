#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere Tweaks: the halo of the sun and the moon (SkyHalo.java), one square over the whole picture. Hands over the
// direction every pixel looks in, in the camera's own space.

#include <minecraft:projection.glsl>

layout(location = 0) out vec3 ray;

vec3 row(int index) {
    return vec3(ProjMat[0][index], ProjMat[1][index], ProjMat[2][index]);
}

void main() {
    vec2 at = vec2(gl_VertexIndex & 1, (gl_VertexIndex >> 1) & 1) * 2.0 - 1.0;
    gl_Position = vec4(at, 0.5, 1.0);
    // A direction lands on this place of the picture when row x = at.x * row w and row y = at.y * row w hold for it: it
    // is square to both differences. That leaves out the depth, which differs between versions, and grows evenly across
    // the picture, so it may be worked out at the corners only.
    vec3 w = row(3);
    vec3 across = cross(row(0) - at.x * w, row(1) - at.y * w);
    ray = dot(w, across) < 0.0 ? -across : across;
}
