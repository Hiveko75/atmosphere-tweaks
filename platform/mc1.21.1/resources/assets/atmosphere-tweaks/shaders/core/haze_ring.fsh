#version 330

// The haze ring's colour as its vertex shader works it out. The newer versions use the game's own shader for this.
#moj_import <minecraft:dynamictransforms.glsl>

in vec4 vertexColor;

out vec4 fragColor;

void main() {
    if (vertexColor.a == 0.0) {
        discard;
    }
    fragColor = vertexColor * ColorModulator;
}
