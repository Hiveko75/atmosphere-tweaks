package io.github.hiveko.atmospheretweaks;

/** The evening's fog colour for the soft clouds, which this version does not have; only the time is shared. */
final class CloudFog {
    private CloudFog() {}

    /** For a tick of the evening the one of the morning with the sun at the same height; every other tick stays. */
    static double morning(double time) {
        return time > 6000 && time < 18000 ? (36000 - time) % 24000 : time;
    }
}
