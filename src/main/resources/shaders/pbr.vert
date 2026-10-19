#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 2) in vec2 aTexCoord;
layout (location = 3) in vec4 aColor;
layout (location = 4) in vec4 aTangent;

out vec3 WorldPos;
out vec3 Normal;
out vec2 TexCoord;
out vec4 VertColor;
out mat3 TBN;

uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
uniform float uPointSize;

void main() {
    vec4 worldPos = model * vec4(aPosition, 1.0);
    WorldPos = worldPos.xyz;

    mat3 normalMatrix = mat3(transpose(inverse(model)));
    vec3 N = normalize(normalMatrix * aNormal);
    vec3 T = normalize(normalMatrix * aTangent.xyz);
    vec3 t_orth = T - dot(T, N) * N;
    // Fallback when T is nearly parallel to N (e.g. default tangent on X-aligned normals)
    if (dot(t_orth, t_orth) < 1e-5) {
        t_orth = abs(N.y) < 0.9 ? cross(N, vec3(0.0, 1.0, 0.0)) : cross(N, vec3(0.0, 0.0, 1.0));
    }
    T = normalize(t_orth);
    vec3 B = cross(N, T) * sign(aTangent.w);
    TBN = mat3(T, B, N);
    Normal = N;

    TexCoord = aTexCoord;
    VertColor = aColor;
    gl_Position = projection * view * worldPos;
    gl_PointSize = uPointSize;
}
