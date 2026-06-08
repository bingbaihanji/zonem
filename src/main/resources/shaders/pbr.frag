#version 330 core
in vec3 WorldPos;
in vec3 Normal;
in vec2 TexCoord;

out vec4 FragColor;

uniform vec3 camPos;
uniform vec3 baseColor;
uniform float metallic;
uniform float roughness;
uniform float ao;

// Directional lights
uniform vec4 dirDirections[4];
uniform vec4 dirColors[4];
uniform int numDirLights;
uniform vec4 dirCastsShadows[4];

// Point lights
uniform vec4 pointPositions[8];
uniform vec4 pointColors[8];
uniform int numPointLights;

// Ambient
uniform vec3 ambientColor;
uniform float ambientIntensity;
uniform float emissiveIntensity;

// Textures
uniform sampler2D diffuseTexture;
uniform int useTexture;

// IBL
uniform samplerCube irradianceMap;
uniform samplerCube prefilterMap;
uniform sampler2D brdfLUT;
uniform int useIBL;

// Shadow
uniform sampler2D shadowMap;
uniform mat4 lightSpaceMatrix;

// Fog
uniform int fogMode;
uniform vec3 fogColor;
uniform float fogDensity;
uniform float fogHeightFalloff;

const float PI = 3.14159265359;

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float roughness) {
    return F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

float DistributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = NdotH * NdotH * (a2 - 1.0) + 1.0;
    return a2 / (PI * denom * denom);
}

float GeometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return NdotV / (NdotV * (1.0 - k) + k);
}

float GeometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    return GeometrySchlickGGX(max(dot(N, V), 0.0), roughness)
         * GeometrySchlickGGX(max(dot(N, L), 0.0), roughness);
}

float ShadowCalculation(vec4 fragPosLightSpace, vec3 N, vec3 L) {
    vec3 projCoords = fragPosLightSpace.xyz / fragPosLightSpace.w;
    projCoords = projCoords * 0.5 + 0.5;
    if (projCoords.z > 1.0) return 0.0;
    float bias = max(0.05 * (1.0 - dot(N, L)), 0.005);
    float shadow = 0.0;
    vec2 texelSize = 1.0 / textureSize(shadowMap, 0);
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float pcfDepth = texture(shadowMap, projCoords.xy + vec2(x, y) * texelSize).r;
            shadow += projCoords.z - bias > pcfDepth ? 1.0 : 0.0;
        }
    }
    return shadow / 9.0;
}

void main() {
    vec3 N = normalize(Normal);
    vec3 V = normalize(camPos - WorldPos);
    vec3 R = reflect(-V, N);

    vec3 albedo;
    if (useTexture == 1) {
        vec4 texColor = texture(diffuseTexture, TexCoord);
        albedo = texColor.rgb;
    } else {
        albedo = baseColor;
    }

    vec3 F0 = mix(vec3(0.04), albedo, metallic);

    // ---- Direct Lighting (diffuse-only debug) ----
    vec3 Lo = vec3(0.0);
    for (int i = 0; i < numDirLights; i++) {
        vec3 L = normalize(-dirDirections[i].xyz);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = dirColors[i].rgb * dirColors[i].a;
        Lo += albedo * radiance * NdotL;
    }

    // ---- IBL or Ambient ----
    vec3 ambient;
    if (useIBL == 1) {
        vec3 F = fresnelSchlickRoughness(max(dot(N, V), 0.0), F0, roughness);
        vec3 kS = F;
        vec3 kD = (vec3(1.0) - kS) * (1.0 - metallic);

        vec3 irradiance = texture(irradianceMap, N).rgb;
        vec3 diffuse = irradiance * albedo;

        float MAX_REFLECTION_LOD = 4.0;
        vec3 prefilteredColor = textureLod(prefilterMap, R, roughness * MAX_REFLECTION_LOD).rgb;
        vec2 envBRDF = texture(brdfLUT, vec2(max(dot(N, V), 0.0), roughness)).rg;
        vec3 specular = prefilteredColor * (F * envBRDF.x + envBRDF.y);

        ambient = (kD * diffuse + specular) * ao;
    } else {
        ambient = ambientColor * ambientIntensity * albedo * ao;
    }

    vec3 emissive = albedo * emissiveIntensity;
    vec3 color = ambient + Lo + emissive;

    // Fog (linear-space, before gamma)
    if (fogMode == 1) {
        float dist = length(camPos - WorldPos);
        float fogFactor = exp(-dist * fogDensity);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    } else if (fogMode == 2) {
        float dist = length(camPos - WorldPos);
        float heightFactor = exp(-WorldPos.y * fogHeightFalloff);
        float fogFactor = exp(-dist * fogDensity * heightFactor);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    }

    color = pow(color, vec3(1.0 / 2.2));
    FragColor = vec4(color, 1.0);
}
