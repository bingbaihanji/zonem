#version 330 core
in vec3 Normal;
in vec2 TexCoord;
in vec4 VertColor;
in mat3 TBN;

out vec4 FragColor;

uniform sampler2D diffuseTexture;
uniform int useTexture;
uniform vec3 baseColor;
uniform float ambientStrength;
uniform float emissiveIntensity;
uniform bool fogEnabled;
uniform vec3 fogColor;
uniform float fogDensity;
uniform sampler2D normalMap;
uniform int hasNormalMap;

void main() {
    // Compute normal (with normal map support)
    vec3 norm;
    if (hasNormalMap != 0) {
        vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
        norm = normalize(TBN * sampledN);
    } else {
        norm = normalize(TBN[2]);
    }

    // Get base color from texture or uniform
    vec3 color;
    float alpha;
    if (useTexture == 1) {
        vec4 texColor = texture(diffuseTexture, TexCoord);
        color = texColor.rgb;
        alpha = texColor.a;
    } else {
        color = baseColor;
        alpha = 1.0;
    }

    // Ambient lighting
    vec3 ambient = ambientStrength * color;

    // Emissive: texture color itself glows (multiplied by intensity)
    vec3 emissive = color * emissiveIntensity;

    // Final: ambient + emissive
    vec3 result = ambient + emissive;

    // Fog (Phong has no world-space position, apply subtle atmospheric tint)
    if (fogEnabled) {
        result = mix(fogColor, result, 0.95);
    }

    // Gamma correction: linear → sRGB
    result = pow(result, vec3(1.0 / 2.2));

    FragColor = vec4(result, alpha);
}
