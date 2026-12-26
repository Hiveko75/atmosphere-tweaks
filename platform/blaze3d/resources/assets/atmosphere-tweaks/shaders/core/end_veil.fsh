#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <atmosphere-tweaks:end_veil_sky.glsl>

in vec3 skyDirection;
out vec4 fragColor;

void main() {
    // Same vanilla GameTime (normalized 24,000-tick phase) and ColorModulator as the animated resource pack.
    // The vanilla draw still binds its Sampler0, but the procedural sky does not sample the portal texture.
    // ModelOffset is not used by this draw, so it carries the End flash: its direction, as long as it is strong.
    // The game leaves it zero, and so does the mod while there is no flash.
    fragColor = vec4(end_veil_sky(skyDirection, GameTime, ModelOffset), 1.0) * ColorModulator;
}
