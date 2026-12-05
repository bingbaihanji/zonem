#version 330 core
in vec3 WorldPos;
in vec3 Normal;
in vec2 TexCoord;
in vec4 VertColor;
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

// Shadow (CSM)
uniform sampler2DArray shadowMap;
uniform mat4 lightSpaceMatrices[3];
uniform vec4 cascadeSplits; // x=split0, y=split1, z=split2, w=split3 (=far)
uniform mat4 view;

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
uniform int useMaterialOverride;

// New OBJ MTL textures
uniform sampler2D specularMap;      uniform int hasSpecularMap;
uniform sampler2D opacityMap;       uniform int hasOpacityMap;
uniform sampler2D roughnessMap;     uniform int hasRoughnessMap;
uniform sampler2D metallicMap;      uniform int hasMetallicMap;

uniform float opacityFactor;        // MTL d，默认 1.0
uniform float shininess;            // MTL Ns，默认 32.0
uniform int useSpecularWorkflow;    // 1 = 启用 map_Ks → PBR 近似
uniform float normalScale;          // MTL -bm，默认 1.0
uniform int outputLinear;

// Fog
uniform int fogMode;
uniform vec3 fogColor;
uniform float fogDensity;
uniform float fogHeightFalloff;

// Clipping plane (world space): dot(WorldPos, clipPlane.xyz) + clipPlane.w < 0 → discard
uniform int clipEnabled;
uniform vec4 clipPlane;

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

float ShadowCalculation(vec3 worldPos, vec3 N, vec3 L) {
    vec4 viewPos = view * vec4(worldPos, 1.0);
    float depth = abs(viewPos.z);

    int cascade = 0;
    if (depth > cascadeSplits.y) cascade = 1;
    if (depth > cascadeSplits.z) cascade = 2;

    vec4 fragPosLightSpace = lightSpaceMatrices[cascade] * vec4(worldPos, 1.0);
    vec3 projCoords = fragPosLightSpace.xyz / fragPosLightSpace.w;
    projCoords = projCoords * 0.5 + 0.5;
    if (projCoords.z > 1.0) return 0.0;

    float bias = max(0.05 * (1.0 - dot(N, L)), 0.005);
    float shadow = 0.0;
    vec2 texelSize = 1.0 / vec2(textureSize(shadowMap, 0).xy);
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            vec2 offset = vec2(x, y) * texelSize;
            float pcfDepth = texture(shadowMap, vec3(projCoords.xy + offset, float(cascade))).r;
            shadow += projCoords.z - bias > pcfDepth ? 1.0 : 0.0;
        }
    }
    return shadow / 9.0;
}

void main() {
    // Clipping plane
    if (clipEnabled == 1 && dot(WorldPos, clipPlane.xyz) + clipPlane.w < 0.0) discard;

    // ---- Normal (with optional normal map) ----
    // Re-orthogonalize TBN after interpolation
    vec3 tbnN = normalize(TBN[2]);
    vec3 tbnT = normalize(TBN[0] - dot(TBN[0], tbnN) * tbnN);
    vec3 tbnB = cross(tbnN, tbnT);
    vec3 N;
    if (hasNormalMap != 0) {
        vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
        sampledN.xy *= normalScale;            // bump 缩放
        N = normalize(mat3(tbnT, tbnB, tbnN) * sampledN);
    } else {
        N = normalize(Normal);
    }

    vec3 V = normalize(camPos - WorldPos);
    vec3 R = reflect(-V, N);

    // ---- Albedo ----
    vec4 diffuseSample;
    vec3 albedo;
    if (useTexture == 1) {
        diffuseSample = texture(diffuseTexture, TexCoord);
        albedo = diffuseSample.rgb;
    } else {
        diffuseSample = vec4(0.0);
        albedo = baseColor;
    }
    albedo *= VertColor.rgb;  // 顶点颜色（偏差热力图 / 点云颜色）


    // ---- MetallicRoughness ----
    // 优先级：独立 map_Pr/map_Pm > 打包 metallicRoughnessMap > 标量
    float mat_metallic;
    float mat_roughness;

    if (hasRoughnessMap != 0 && useMaterialOverride == 0) {
        mat_roughness = clamp(texture(roughnessMap, TexCoord).r, 0.001, 1.0);
    } else if (hasMetallicRoughnessMap != 0 && useMaterialOverride == 0) {
        mat_roughness = clamp(texture(metallicRoughnessMap, TexCoord).g, 0.001, 1.0);
    } else {
        mat_roughness = roughness;
    }

    if (hasMetallicMap != 0 && useMaterialOverride == 0) {
        mat_metallic = clamp(texture(metallicMap, TexCoord).r, 0.0, 1.0);
    } else if (hasMetallicRoughnessMap != 0 && useMaterialOverride == 0) {
        mat_metallic = clamp(texture(metallicRoughnessMap, TexCoord).b, 0.0, 1.0);
    } else {
        mat_metallic = metallic;
    }

    // ---- AO ----
    float mat_ao = (hasAoMap != 0 && useMaterialOverride == 0) ? texture(aoMap, TexCoord).r : ao;

    // ---- F0 ----
    vec3 F0 = mix(vec3(0.04), albedo, mat_metallic);
    // OBJ Phong→PBR 近似：当材质带 map_Ks 且无 PBR 贴图时
    vec3 specTint = vec3(1.0);
    if (hasSpecularMap != 0 && useSpecularWorkflow == 1) {
        specTint = texture(specularMap, TexCoord).rgb;
        float specStrength = max(max(specTint.r, specTint.g), specTint.b);
        float roughFromNs = sqrt(2.0 / (max(shininess, 1.0) + 2.0));
        mat_roughness = clamp(min(roughFromNs, 1.0 - specStrength * 0.75), 0.05, 1.0);
        F0 = mix(F0, specTint, 0.5);   // 部分混合，避免过亮
    }

    // ---- Direct Lighting (Cook-Torrance, specular only) ----
    vec3 Lo = vec3(0.0);
    for (int i = 0; i < numDirLights; i++) {
        vec3 L = normalize(-dirDirections[i].xyz);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = dirColors[i].rgb * dirColors[i].a;

        // Shadow for this light (only if it casts shadows)
        float shadow = 1.0;
        if (dirCastsShadows[i].x > 0.5) {
            shadow = 1.0 - ShadowCalculation(WorldPos, N, L);
        }

        if (shadow > 0.0) {
            float D = DistributionGGX(N, H, mat_roughness);
            float G = GeometrySmith(N, V, L, mat_roughness);
            vec3  F = fresnelSchlick(max(dot(H, V), 0.0), F0);

            vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
            kD = max(kD, vec3(0.15));
            vec3 specular = (D * G * F) / (4.0 * max(dot(N, V), 0.0) * NdotL + 0.0001);
            Lo += (kD * albedo / PI + specular) * radiance * NdotL * shadow;
        }
    }

    // ---- IBL or Ambient ----
    vec3 ambient;
    if (useIBL == 1) {
        vec3 F = fresnelSchlickRoughness(max(dot(N, V), 0.0), F0, mat_roughness);
        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        kD = max(kD, vec3(0.15));
        vec3 irradiance = texture(irradianceMap, N).rgb * 1.2; // boost ambient
        vec3 diffuse = irradiance * albedo;
        float MAX_REFLECTION_LOD = 4.0;
        vec3 prefilteredColor = textureLod(prefilterMap, R, mat_roughness * MAX_REFLECTION_LOD).rgb;
        vec2 envBRDF = texture(brdfLUT, vec2(max(dot(N, V), 0.0), mat_roughness)).rg;
        vec3 specular = prefilteredColor * (F * envBRDF.x + envBRDF.y);
        vec3 iblAmbient = kD * diffuse * mat_ao + specular;
        vec3 fallbackAmbient = ambientColor * ambientIntensity * albedo * mat_ao;
        ambient = max(iblAmbient, fallbackAmbient);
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

    // Subtle rim fill: keeps silhouettes readable without washing out material color.
    float rim = 1.0 - max(dot(N, V), 0.0);
    rim = pow(rim, 4.0) * 0.08;

    vec3 color = ambient + Lo + emissive + albedo * rim;

    // ---- Fog ----
    if (fogMode == 1) {
        float camDist = length(camPos - WorldPos);
        float fogFactor = exp(-camDist * fogDensity);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    } else if (fogMode == 2) {
        float camDist = length(camPos - WorldPos);
        float heightFactor = exp(-WorldPos.y * fogHeightFalloff);
        float fogFactor = exp(-camDist * fogDensity * heightFactor);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    }

    if (outputLinear == 0) {
        color = pow(color, vec3(1.0 / 2.2));
    }

    // Alpha from opacity map and factor
    float alpha = 1.0;
    if (hasOpacityMap != 0) alpha = texture(opacityMap, TexCoord).r;
    alpha *= opacityFactor;

    // 漫反射纹理的 alpha 通道也参与（复用 diffuseSample）
    if (useTexture == 1) {
        alpha *= diffuseSample.a;
    }

    FragColor = vec4(color, alpha);
}
