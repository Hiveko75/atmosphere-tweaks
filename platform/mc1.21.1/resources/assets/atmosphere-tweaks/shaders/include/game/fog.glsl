// 1.21.1 has one fog, at the edge of the view: round or upright as FogRound says, and eased at both ends. The fog in the
// air (FogEnvironmental...) is the mod's own and even from its start to its end, as in the newer versions.
layout(std140) uniform Fog {
    vec4 FogColor;
    float FogEnvironmentalStart;
    float FogEnvironmentalEnd;
    float FogRenderDistanceStart;
    float FogRenderDistanceEnd;
    float FogRound;
};

float total_fog_value(float sphericalDistance, float cylindricalDistance, float airStart, float airEnd, float edgeStart, float edgeEnd) {
    float edge = smoothstep(edgeStart, edgeEnd, FogRound > 0.5 ? sphericalDistance : cylindricalDistance);
    float air = clamp((sphericalDistance - airStart) / (airEnd - airStart), 0.0, 1.0);
    return edge + air - edge * air; // one after the other, as in AirFog.java
}

vec4 apply_fog(vec4 color, float sphericalDistance, float cylindricalDistance, float airStart, float airEnd, float edgeStart, float edgeEnd, vec4 fogColor) {
    float share = total_fog_value(sphericalDistance, cylindricalDistance, airStart, airEnd, edgeStart, edgeEnd);
    return vec4(mix(color.rgb, fogColor.rgb, share * fogColor.a), color.a);
}
