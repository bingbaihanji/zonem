#version 330 core
in vec2 TexCoord;
out vec4 FragColor;

uniform sampler2D depthTex;
uniform sampler2D sceneTex;
uniform sampler2D noiseTex;
uniform mat4 projection;
uniform vec3 samples[64];
uniform vec2 noiseScale;
uniform float radius;
uniform float bias;
uniform float intensity;
uniform int sampleCount;

void main() {
    float depth = texture(depthTex, TexCoord).r;
    if (depth >= 1.0) {
        FragColor = vec4(1.0, 1.0, 1.0, 1.0); // no occlusion at far plane
        return;
    }

    // Reconstruct view-space position from depth + UV
    vec4 ndc = vec4(TexCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 viewH = inverse(projection) * ndc;
    vec3 fragPos = viewH.xyz / viewH.w;

    // Compute view-space normal from depth derivatives
    vec2 ts = 1.0 / textureSize(depthTex, 0);
    float dR = texture(depthTex, TexCoord + vec2(ts.x, 0.0)).r;
    float dU = texture(depthTex, TexCoord + vec2(0.0, ts.y)).r;
    vec4 nrH = inverse(projection) * vec4((TexCoord + vec2(ts.x, 0.0)) * 2.0 - 1.0, dR * 2.0 - 1.0, 1.0);
    vec4 nuH = inverse(projection) * vec4((TexCoord + vec2(0.0, ts.y)) * 2.0 - 1.0, dU * 2.0 - 1.0, 1.0);
    vec3 fragPosR = nrH.xyz / nrH.w;
    vec3 fragPosU = nuH.xyz / nuH.w;
    vec3 normal = normalize(cross(fragPosR - fragPos, fragPosU - fragPos));

    // TBN from random noise
    vec3 rvec = texture(noiseTex, TexCoord * noiseScale).xyz;
    vec3 tangent = normalize(rvec - normal * dot(rvec, normal));
    vec3 bitangent = cross(normal, tangent);
    mat3 TBN = mat3(tangent, bitangent, normal);

    float occlusion = 0.0;
    for (int i = 0; i < sampleCount; i++) {
        vec3 s = TBN * samples[i];
        s = fragPos + s * radius;

        vec4 offset = projection * vec4(s, 1.0);
        offset.xyz /= offset.w;
        offset.xyz = offset.xyz * 0.5 + 0.5;

        float sd = texture(depthTex, offset.xy).r;
        vec4 sndc = vec4(offset.xy * 2.0 - 1.0, sd * 2.0 - 1.0, 1.0);
        vec4 svH = inverse(projection) * sndc;
        float svZ = (svH.xyz / svH.w).z;

        float rangeCheck = smoothstep(0.0, 1.0, radius / abs(fragPos.z - svZ));
        occlusion += (svZ >= s.z + bias ? 1.0 : 0.0) * rangeCheck;
    }

    float ao = 1.0 - (occlusion / float(sampleCount));
    FragColor = vec4(vec3(ao), 1.0);
}
