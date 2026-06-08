#version 330 core
in vec3 WorldPos;
in vec3 Normal;
in vec2 TexCoord;
in mat3 TBN;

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

// PBR textures
uniform sampler2D normalMap;
uniform int hasNormalMap;
uniform sampler2D metallicRoughnessMap;
uniform int hasMetallicRoughnessMap;
uniform sampler2D aoMap;
uniform int hasAoMap;
uniform sampler2D emissiveMap;
uniform int hasEmissiveMap;
uniform vec3 emissiveFactor;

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

float DistributionGGX(vec3 N, vec3 H, float r) {
    float a = r * r;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = NdotH * NdotH * (a2 - 1.0) + 1.0;
    return a2 / (PI * denom * denom);
}

float GeometrySchlickGGX(float NdotV, float r) {
    float k = (r + 1.0) * (r + 1.0) / 8.0;
    return NdotV / (NdotV * (1.0 - k) + k);
}

float GeometrySmith(vec3 N, vec3 V, vec3 L, float r) {
    return GeometrySchlickGGX(max(dot(N, V), 0.0), r)
         * GeometrySchlickGGX(max(dot(N, L), 0.0), r);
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
    // ---- Normal (with optional normal map) ----
    vec3 N;
    if (hasNormalMap != 0) {
        vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
        N = normalize(TBN * sampledN);
    } else {
        N = normalize(TBN[2]);
    }

    vec3 V = normalize(camPos - WorldPos);
    vec3 R = reflect(-V, N);

    // ---- Albedo ----
    vec3 albedo;
    if (useTexture == 1) {
        albedo = texture(diffuseTexture, TexCoord).rgb;
    } else {
        albedo = baseColor;
    }

    // ---- MetallicRoughness ----
    float mat_metallic  = metallic;
    float mat_roughness = roughness;
    if (hasMetallicRoughnessMap != 0) {
        vec2 mr = texture(metallicRoughnessMap, TexCoord).gb;
        mat_roughness = clamp(mr.x, 0.001, 1.0);
        mat_metallic  = clamp(mr.y, 0.0,   1.0);
    }

    // ---- AO ----
    float mat_ao = (hasAoMap != 0) ? texture(aoMap, TexCoord).r : ao;

    // ---- F0 ----
    vec3 F0 = mix(vec3(0.04), albedo, mat_metallic);

    // ---- Direct Lighting (full Cook-Torrance) ----
    vec3 Lo = vec3(0.0);
    for (int i = 0; i < numDirLights; i++) {
        vec3 L = normalize(-dirDirections[i].xyz);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = dirColors[i].rgb * dirColors[i].a;

        float D = DistributionGGX(N, H, mat_roughness);
        float G = GeometrySmith(N, V, L, mat_roughness);
        vec3  F = fresnelSchlick(max(dot(H, V), 0.0), F0);

        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        vec3 specular = (D * G * F) / (4.0 * max(dot(N, V), 0.0) * NdotL + 0.0001);

        float shadow = 0.0;
        if (dirCastsShadows[i].x > 0.5) {
            vec4 fragPosLS = lightSpaceMatrix * vec4(WorldPos, 1.0);
            shadow = ShadowCalculation(fragPosLS, N, L);
        }

        Lo += (kD * albedo / PI + specular) * radiance * NdotL * (1.0 - shadow);
    }
    for (int i = 0; i < numPointLights; i++) {
        vec3 L = normalize(pointPositions[i].xyz - WorldPos);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        float dist = length(pointPositions[i].xyz - WorldPos);
        float attenuation = 1.0 / (dist * dist);
        vec3 radiance = pointColors[i].rgb * pointColors[i].a * attenuation;

        float D = DistributionGGX(N, H, mat_roughness);
        float G = GeometrySmith(N, V, L, mat_roughness);
        vec3  F = fresnelSchlick(max(dot(H, V), 0.0), F0);

        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        vec3 specular = (D * G * F) / (4.0 * max(dot(N, V), 0.0) * NdotL + 0.0001);

        Lo += (kD * albedo / PI + specular) * radiance * NdotL;
    }

    // ---- IBL or Ambient ----
    vec3 ambient;
    if (useIBL == 1) {
        vec3 F = fresnelSchlickRoughness(max(dot(N, V), 0.0), F0, mat_roughness);
        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        vec3 irradiance = texture(irradianceMap, N).rgb;
        vec3 diffuse = irradiance * albedo;
        float MAX_REFLECTION_LOD = 4.0;
        vec3 prefilteredColor = textureLod(prefilterMap, R, mat_roughness * MAX_REFLECTION_LOD).rgb;
        vec2 envBRDF = texture(brdfLUT, vec2(max(dot(N, V), 0.0), mat_roughness)).rg;
        vec3 specular = prefilteredColor * (F * envBRDF.x + envBRDF.y);
        ambient = (kD * diffuse + specular) * mat_ao;
    } else {
        ambient = ambientColor * ambientIntensity * albedo * mat_ao;
    }

    // ---- Emissive ----
    vec3 emissive;
    if (hasEmissiveMap != 0) {
        emissive = texture(emissiveMap, TexCoord).rgb * emissiveFactor;
    } else {
        emissive = albedo * emissiveIntensity;
    }

    vec3 color = ambient + Lo + emissive;

    // ---- Fog ----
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
