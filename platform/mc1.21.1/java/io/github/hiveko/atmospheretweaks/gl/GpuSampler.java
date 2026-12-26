package io.github.hiveko.atmospheretweaks.gl;

/** Stands for the way a picture is read. The mod's shaders read single pixels, so nothing is set for it here. */
public record GpuSampler(FilterMode filter) {}
