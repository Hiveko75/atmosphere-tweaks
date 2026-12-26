// The values the light on the clouds needs from the mod, filled in before the clouds are drawn.
layout(std140) uniform AtmosphereSky {
    float PolySunAngle;   // the game's sun angle in radians, minus a quarter turn
    float PolyDayTime;    // the Overworld clock in ticks (not wrapped at the end of a day)
    float RainNumber;     // the resource pack's number for clouds and rain (see clouds_lit.vsh); 0: take the clouds' own
};
