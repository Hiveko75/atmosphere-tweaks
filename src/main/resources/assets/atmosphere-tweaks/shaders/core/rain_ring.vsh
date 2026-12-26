#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere Tweaks: the rings that rain leaves on water. One instance is one ring, drawn as a square of 0.38 blocks lying
// flat on the surface. The ring grows through eight steps, which lie one below the other in the picture. It never
// moves. Its strength is worked out for every frame:
// - weaker close to the camera, from full strength 8 blocks away down to a quarter, never less;
// - in over the first 2 ticks, and out towards the end of its life by the square of its age.
// A ring is four vec4: place and time of birth; nothing and lifetime; colour; light.

#include <minecraft:projection.glsl>

layout(std140) uniform RingView {
    mat4 viewRotation;
    vec4 originAndPartial;  // the store's block minus the camera, and the part of the tick that has passed
    vec4 time;              // x: the time in ticks
    ivec4 ring;             // which spawn comes first, after how many they start over, and the texel where they start
};

#ifdef ATMOSPHERE_RESIDENT_BUFFER
// The rings stay in a buffer on the graphics card. A texel is four 32-bit numbers; the floats are stored bit for bit.
uniform usamplerBuffer RingData;
vec4 part(int index) { return uintBitsToFloat(texelFetch(RingData, ring.z + index)); }
#else
// The same, written anew on every frame: 256 rings to a block, one draw call for each block.
layout(std140) uniform RingSpawns { vec4 spawns[1024]; };
vec4 part(int index) { return spawns[index]; }
#endif

uniform sampler2D Sampler2; // the game's light map

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec2 texCoord;
layout(location = 3) out vec4 ringColor;

const float HALF_SIZE = 0.19;
const float STEPS = 8.0;

void main() {
    // Until a ring is known to be visible, all four corners sit on one point outside the view.
    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
    sphericalDistance = 0.0;
    cylindricalDistance = 0.0;
    texCoord = vec2(0.0);
    ringColor = vec4(0.0);

    int spawn = gl_InstanceIndex + ring.x;
    if (spawn >= ring.y) {
        spawn -= ring.y;
    }
    vec4 place = part(spawn * 4);
    float life = part(spawn * 4 + 1).w;
    float age = time.x - place.w + originAndPartial.w;
    if (life <= 0.0 || age < 0.0 || age >= life) {
        return;
    }
    float done = age / life;

    vec3 centre = place.xyz + originAndPartial.xyz;
    vec2 corner = vec2(gl_VertexIndex & 1, (gl_VertexIndex >> 1) & 1);
    vec3 fromCamera = centre + vec3(corner.x * 2.0 - 1.0, 0.0, corner.y * 2.0 - 1.0) * HALF_SIZE;
    float grown = min(floor(done * STEPS), STEPS - 1.0);
    texCoord = vec2(corner.x, (grown + corner.y) / STEPS);

    float strength = clamp((length(centre) - 1.5) / 6.5, 0.25, 1.0) * min(1.0, age / 2.0) * (1.0 - done * done);
    vec3 light = texelFetch(Sampler2, ivec2(part(spawn * 4 + 3).xy) / 16, 0).rgb;
    ringColor = vec4(part(spawn * 4 + 2).rgb * light, clamp(strength, 0.0, 1.0));
    sphericalDistance = length(fromCamera);
    cylindricalDistance = max(length(fromCamera.xz), abs(fromCamera.y));
    gl_Position = ProjMat * (viewRotation * vec4(fromCamera, 1.0));
}
