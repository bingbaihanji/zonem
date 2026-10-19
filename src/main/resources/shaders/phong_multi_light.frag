#version 330 core
in vec3 Normal;
in vec2 TexCoord;
in vec4 VertColor;
in mat3 TBN;
in vec3 WorldPos;
in vec4 FragPosLightSpace;

out vec4 FragColor;

uniform sampler2D diffuseTexture;
uniform int useTexture;
uniform vec3 baseColor;
uniform float ambientStrength;
uniform float emissiveIntensity;

// Directional lights
uniform vec4 dirDirections[4];
uniform vec4 dirColors[4];
uniform int numDirLights;

// Point lights
uniform vec4 pointPositions[8];
uniform vec4 pointColors[8];
uniform int numPointLights;

// Shadow
uniform sampler2D shadowMap;
uniform mat4 lightSpaceMatrix;
uniform vec4 dirCastsShadows[4];

// Fog
uniform int fogMode;
uniform vec3 fogColor;
uniform float fogDensity;
uniform float fogHeightFalloff;
uniform vec3 camPos;

// Normal map
uniform sampler2D normalMap;
uniform int hasNormalMap;

uniform float uPointSize;

// Specular & Opacity
uniform sampler2D specularMap;   uniform int hasSpecularMap;
uniform sampler2D opacityMap;    uniform int hasOpacityMap;
uniform float opacityFactor;
uniform float shininessFactor;   // 替代硬编码的 64.0
uniform vec3 specularColor;      // MTL Ks
uniform float normalScale;
uniform int outputLinear;

// Clipping plane (world space): dot(WorldPos, clipPlane.xyz) + clipPlane.w < 0 → discard
uniform int clipEnabled;
uniform vec4 clipPlane;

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
    // Clipping plane
    if (clipEnabled == 1 && dot(WorldPos, clipPlane.xyz) + clipPlane.w < 0.0) discard;

    // Normal (with optional normal map)
    vec3 tbnN = normalize(TBN[2]);
    vec3 tbnT = normalize(TBN[0] - dot(TBN[0], tbnN) * tbnN);
    vec3 tbnB = cross(tbnN, tbnT);
    vec3 N;
    if (hasNormalMap != 0) {
        vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
        sampledN.xy *= normalScale;
        N = normalize(mat3(tbnT, tbnB, tbnN) * sampledN);
    } else {
        N = normalize(Normal);
    }

    // Albedo
    vec3 albedo;
    float alpha;
    if (useTexture == 1) {
        vec4 texColor = texture(diffuseTexture, TexCoord);
        albedo = texColor.rgb;
        alpha = texColor.a;
    } else {
        albedo = baseColor;
        alpha = 1.0;
    }
    albedo *= VertColor.rgb;  // 顶点颜色（偏差热力图 / 点云颜色）

    vec3 V = normalize(camPos - WorldPos);

    // Ambient
    vec3 ambient = ambientStrength * albedo;

    // Directional lights (Blinn-Phong)
    vec3 Lo = vec3(0.0);
    for (int i = 0; i < numDirLights; i++) {
        vec3 L = normalize(-dirDirections[i].xyz);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = dirColors[i].rgb * dirColors[i].a;

        // Diffuse
        vec3 diffuse = albedo * NdotL;

        // Specular (Blinn-Phong)
        vec3 specTint = specularColor;
        if (hasSpecularMap != 0) specTint *= texture(specularMap, TexCoord).rgb;
        float spec = pow(max(dot(N, H), 0.0), max(shininessFactor, 1.0));
        vec3 specular = specTint * spec;

        // Shadow
        float shadow = 0.0;
        if (int(dirCastsShadows[i].x) != 0) {
            shadow = ShadowCalculation(FragPosLightSpace, N, L);
        }

        Lo += (1.0 - shadow) * radiance * (diffuse + specular);
    }

    // Point lights
    for (int j = 0; j < numPointLights; j++) {
        vec3 lightPos = pointPositions[j].xyz;
        vec3 L = normalize(lightPos - WorldPos);
        vec3 H = normalize(V + L);
        float dist = length(lightPos - WorldPos);
        float attenuation = 1.0 / (1.0 + 0.09 * dist * dist);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = pointColors[j].rgb * pointColors[j].a * attenuation;

        vec3 diffuse = albedo * NdotL;
        vec3 specTintP = specularColor;
        if (hasSpecularMap != 0) specTintP *= texture(specularMap, TexCoord).rgb;
        float specP = pow(max(dot(N, H), 0.0), max(shininessFactor, 1.0));
        vec3 specularP = specTintP * specP;

        Lo += radiance * (diffuse + specularP);
    }

    // Emissive
    vec3 emissive = albedo * emissiveIntensity;

    // Final
    vec3 color = ambient + Lo + emissive;

    // Fog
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

    if (outputLinear == 0) {
        color = pow(color, vec3(1.0 / 2.2));
    }

    float fragAlpha = alpha;
    if (hasOpacityMap != 0) fragAlpha *= texture(opacityMap, TexCoord).r;
    fragAlpha *= opacityFactor;
    FragColor = vec4(color, fragAlpha);
}
