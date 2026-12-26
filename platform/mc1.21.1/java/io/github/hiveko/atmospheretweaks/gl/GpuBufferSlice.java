package io.github.hiveko.atmospheretweaks.gl;

/** A part of a buffer. */
public record GpuBufferSlice(GpuBuffer buffer, long offset, long length) {}
