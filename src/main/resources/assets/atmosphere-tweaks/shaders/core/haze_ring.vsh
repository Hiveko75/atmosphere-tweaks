#version 330
#extension GL_ARB_separate_shader_objects : require

// A band of the haze ring on a cylinder of radius 1 around the camera, +x towards the sun. The mesh has no heights:
// Position.y is 0 at the band's clear edge and 1 or -1 at its solid one. The mod hands the heights over in the model
// offset: the clear edge towards the sun and opposite it (x and y, degrees above the horizon) and the solid edge (z,
// its height on the cylinder). TextureMat[3].x is the share of the red dusk or dawn: then the opacity fades evenly by
// angle, from the horizon up, and not by height on the cylinder, which would keep a high ring solid far up and end it
// abruptly. The game's core/position_color fragment shader draws the colours.

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <atmosphere-tweaks:atmosphere_sunset.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;

void main() {
    float clear = mix(ModelOffset.y, ModelOffset.x, highSide(Position.x));
    float part = abs(Position.y);
    float height = mix(tan(radians(clear)), ModelOffset.z, part);
    float byAngle = tan(mix(radians(clear), atan(ModelOffset.z), part));
    height = mix(height, byAngle, TextureMat[3].x);
    gl_Position = ProjMat * ModelViewMat * vec4(Position.x, height, Position.z, 1.0);

    vertexColor = Color;
}
