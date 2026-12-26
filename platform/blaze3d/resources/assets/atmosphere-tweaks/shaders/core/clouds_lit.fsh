#version 330

// Fluffy Fancy Clouds - Thinner by Water_puddle (MIT), with softer edges and sun and moon light added
// (include/fluffy_soft_edges.glsl, include/atmosphere_cloud_light.glsl). See LICENSE-Fluffy-Fancy-Clouds.txt.

#moj_import <minecraft:fog.glsl>
#moj_import <atmosphere-tweaks:atmosphere_globals.glsl>
#moj_import <atmosphere-tweaks:atmosphere_cloud_light.glsl>
#moj_import <atmosphere-tweaks:fluffy_soft_edges.glsl>


in float vertexDistance;
in vec4 vertexColor;
in vec3 Pos;
in vec3 PlayerPos;
flat in vec3 FaceNormal;
in float FaceY;
flat in float CloudsLeft;
flat in vec4 AtmosphereWeather;

out vec4 fragColor;

// All clouds are 20 % less opaque than the resource pack's (Hiveko, 26 December 2026).
const float CLOUD_OPACITY = 0.8;

void main() {

    vec4 color = vertexColor;

    // In the evening the clouds have the morning's fog colour (Hiveko, 26 December 2026). FogColor.a is 0 while the
    // game's fog is switched off (F3 + F).
    vec4 cloudFog = vec4(FogColor.rgb + CloudFogShift * FogColor.a, FogColor.a);
    color = clamp(mix(color, cloudFog, 0.5), 0.0, 0.9);

    color.a *= 1.0f - linear_fog_value(vertexDistance, 0, FogCloudsEnd);

    float fadeDirection = -10;
    float fadeIntensity = abs(PlayerPos.y/40);

    float topFadeHeight = 1 - ((10-Pos.y) / 10);
    float bottomFadeHeight = 1 - (Pos.y / 20);
    float fadeHeight = mix(topFadeHeight, bottomFadeHeight, clamp(fadeDirection, 0.2, 1));
    float fadeFinal = mix(1.0, fadeHeight, clamp(fadeIntensity, 0, 1));

    vec3 topColor = mix(vec3(1.3), cloudFog.rgb, 0.25); 
    vec3 bottomColor = mix(vec3(0.85, 0.9, 1.3), cloudFog.rgb, 0.25); 

    color.rgb *= mix(bottomColor, topColor, fadeFinal);
    color.a *= mix(1, 0.75, fadeFinal);
    color.a *= fluffySoftEdges(FaceNormal, FaceY, PlayerPos);

    color.rgb = atmosphereCloudLight(color.rgb, color.a, PlayerPos, AtmosphereWeather);
    color.a *= CloudsLeft * CLOUD_OPACITY; // CloudsLeft: faint clouds in the desert and the badlands

    fragColor = color;
}
