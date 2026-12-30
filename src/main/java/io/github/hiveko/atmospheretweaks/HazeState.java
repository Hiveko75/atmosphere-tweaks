package io.github.hiveko.atmospheretweaks;

/**
 * What the haze ring and the horizon cover look like right now. The values follow their targets a
 * little at a time, so the ring changes colour and height smoothly when the camera enters another
 * biome, when day turns to night and when the camera goes under water.
 */
public final class HazeState {
    /** Seconds for the ring to get most of the way (63 %) to a new biome's haze. */
    private static final float RING_SECONDS = 2.5f;
    /** The same for the horizon cover rising and sinking (under water, below the world). */
    private static final float COVER_SECONDS = 0.35f;
    /** The ring is all red from about three quarters of the red's window strength on. */
    static final float RED_GAIN = 1.35f;

    public float r, g, b;
    public float strength;
    /** Heights in degrees. {@code top} is the one towards the sun, {@code topAway} the one opposite it. */
    public float bottom = -6f, middle = 0f, top = 10f, topAway = 10f;
    /** How far the ring has turned to the red of dusk and dawn, 0 to 1. */
    public float red;
    /** Horizon cover: clear above {@code coverStart}, solid from {@code coverEnd} down (degrees). */
    public float coverStart = -1f, coverEnd = -8f;
    private boolean ringSet;
    private boolean coverSet;

    /**
     * @param look     the haze of the biome the camera is in, or null for none
     * @param day      1 by day, 0 at night
     * @param fogR     the game's fog colour, for hazes without a colour of their own
     * @param seconds  time since the last call
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds) {
        ring(look, day, fogR, fogG, fogB, seconds, -1, 0f, 0f, 0f);
    }

    /**
     * As above, and the whole ring turned towards {@code violetColor} (-1 for none) by {@code violet}
     * (0 to 1; it is fully that colour from about three quarters on). {@code rain} (0 to 1) turns the ring
     * towards the look's rain colour and holds the violet back;
     * {@code thunder} (0 to 1) then turns it towards the thunder colour. By night, while it rains or
     * thunders, the result turns to the look's rainy and stormy night colours; a look without them is
     * darkened by its weather night darkening.
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds,
                     int violetColor, float violet, float rain, float thunder) {
        ring(look, day, fogR, fogG, fogB, seconds, violetColor, violet, Float.NaN, rain, thunder);
    }

    /**
     * As above, and while the ring turns violet its top rises towards {@code violetTop} (degrees; NaN for
     * none), by the same share as the colour. A ring whose top is already higher keeps it.
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds,
                     int violetColor, float violet, float violetTop, float rain, float thunder) {
        ring(look, day, fogR, fogG, fogB, seconds, violetColor, violet, violetTop, Float.NaN, rain, thunder);
    }

    /**
     * As above, and opposite the sun the top goes to {@code violetAway} (degrees; NaN for the same height all the way
     * round) by the same share, also when the biome's ring is higher than that.
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds,
                     int violetColor, float violet, float violetTop, float violetAway, float rain, float thunder) {
        float violetShare = 0f;
        float wantStrength = 0f;
        if (look != null) wantStrength = mix(look.nightStrength, look.strength, day);
        float k = ringSet ? step(seconds, RING_SECONDS) : 1f;
        if (look != null && wantStrength > 0f) {
            // A ring that is not visible yet takes the new look at once and only fades in.
            float kLook = strength <= 0.002f ? 1f : k;
            rain = clamp(rain, 0f, 1f);
            thunder = clamp(thunder, 0f, 1f);
            float wetNight = (1f - clamp(day, 0f, 1f)) * Math.min(1f, Math.max(rain, thunder) * 10f);
            float wr = channel(look, day, fogR, 16, rain, thunder, wetNight);
            float wg = channel(look, day, fogG, 8, rain, thunder, wetNight);
            float wb = channel(look, day, fogB, 0, rain, thunder, wetNight);
            if (violetColor >= 0 && violet > 0f) {
                float v = clamp(violet * (1f - rain) * RED_GAIN, 0f, 1f);
                violetShare = v;
                wr += (((violetColor >> 16) & 255) / 255f - wr) * v;
                wg += (((violetColor >> 8) & 255) / 255f - wg) * v;
                wb += ((violetColor & 255) / 255f - wb) * v;
            }
            r += (wr - r) * kLook;
            g += (wg - g) * kLook;
            b += (wb - b) * kLook;
            bottom += (mix(look.nightBottom, look.bottom, day) - bottom) * kLook;
            middle += (mix(look.nightMiddle, look.middle, day) - middle) * kLook;
            float wantTop = mix(look.nightTop, look.top, day);
            float wantAway = wantTop;
            if (!Float.isNaN(violetTop) && violetShare > 0f) wantTop += (Math.max(wantTop, violetTop) - wantTop) * violetShare;
            wantAway = Float.isNaN(violetAway) ? wantTop : wantAway + (violetAway - wantAway) * violetShare;
            top += (wantTop - top) * kLook;
            topAway += (wantAway - topAway) * kLook;
            red += (violetShare - red) * kLook;
        }
        strength += (wantStrength - strength) * k;
        ringSet = true;
    }

    /** The ring's colour with this share (0 to 1) of another one in it. The ring's own values stay as they are. */
    float[] mixedWith(float red, float green, float blue, float share) {
        return new float[] {mix(r, red, share), mix(g, green, share), mix(b, blue, share)};
    }

    /** Moves the horizon cover towards the given angles. */
    public void cover(float start, float end, float seconds) {
        float k = coverSet ? step(seconds, COVER_SECONDS) : 1f;
        coverStart += (start - coverStart) * k;
        coverEnd += (end - coverEnd) * k;
        coverSet = true;
    }

    /** Forget the current look (new world): the next values are taken at once. */
    public void reset() {
        ringSet = false;
        coverSet = false;
        strength = 0f;
    }

    /** The ring's angles in order, at least half a degree apart, within what can be drawn. */
    public float[] ringAngles() {
        float lo = clamp(bottom, -80f, 79f);
        float mid = clamp(Math.max(middle, lo + 0.5f), -79.5f, 79.5f);
        float hi = clamp(Math.max(top, mid + 0.5f), -79f, 80f);
        return new float[] {lo, mid, hi};
    }

    /** The top's angle opposite the sun, within the same limits. */
    public float topAwayAngle() {
        return clamp(Math.max(topAway, ringAngles()[1] + 0.5f), -79f, 80f);
    }

    private static float channel(HazeSettings.Look look, float day, float fog, int shift,
                                 float rain, float thunder, float wetNight) {
        float lighten = 0.12f + 0.13f * day;
        float light = look.dayColor < 0 ? fog + (1f - fog) * lighten : component(look.dayColor, shift);
        float dark = look.nightColor < 0 ? light : component(look.nightColor, shift);
        float value = mix(dark, light, day);
        if (look.rainColor >= 0 && rain > 0f) value += (component(look.rainColor, shift) - value) * rain;
        if (look.thunderColor >= 0 && thunder > 0f) value += (component(look.thunderColor, shift) - value) * thunder;
        // Wet nights use the configured colours or darken the daytime weather colour.
        if (wetNight > 0f) {
            if (look.rainNightColor >= 0) {
                int stormy = look.thunderNightColor >= 0 ? look.thunderNightColor : look.rainNightColor;
                value += (mix(component(look.rainNightColor, shift), component(stormy, shift), thunder) - value) * wetNight;
            } else {
                float storm = look.thunderNightColor < 0 ? 0f : thunder;
                float faded = value * (1f - look.weatherNightDarkening);
                value = mix(value, mix(faded, component(look.thunderNightColor, shift), storm), wetNight);
            }
        }
        return value;
    }

    private static float component(int colour, int shift) {
        return ((colour >> shift) & 255) / 255f;
    }

    private static float step(float seconds, float tau) {
        if (seconds <= 0f) return 0f;
        if (seconds > 5f) return 1f;
        return 1f - (float) Math.exp(-seconds / tau);
    }

    private static float mix(float night, float day, float t) {
        return night + (day - night) * t;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
