// The red dusk and dawn stand high towards the sun and low opposite it (Hiveko, 26 December 2026). This is how much of
// the high side a direction has: 1 towards the sun, 0.35 to its sides, 0 opposite. alongSun is the cosine of the angle
// between the two along the ground.
float highSide(float alongSun) {
    return pow(max(0.5 + 0.5 * alongSun, 0.0), 1.5);
}
