// Four texels of four bytes each as the four 32-bit numbers they were written from (the graphics card hands every byte
// over as a share of 255).
uint atmosphereNumber(samplerBuffer data, int index) {
    uvec4 part = uvec4(texelFetch(data, index) * 255.0 + 0.5);
    return part.x | part.y << 8 | part.z << 16 | part.w << 24;
}

uvec4 atmosphereTexel(samplerBuffer data, int index) {
    return uvec4(atmosphereNumber(data, index * 4), atmosphereNumber(data, index * 4 + 1),
        atmosphereNumber(data, index * 4 + 2), atmosphereNumber(data, index * 4 + 3));
}
