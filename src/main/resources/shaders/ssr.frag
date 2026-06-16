#version 330 core
in vec2 TexCoord;
out vec4 FragColor;

uniform sampler2D sceneTex;
uniform sampler2D depthTex;
uniform mat4 projection;
uniform mat4 invProjection;
uniform mat4 view;
uniform float maxDistance;
uniform float stepSize;
uniform float thickness;
uniform int maxSteps;
uniform float fadeEdge;

vec3 viewPosFromDepth(vec2 uv, float depth) {
    vec4 ndc = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 vp = invProjection * ndc;
    return vp.xyz / vp.w;
}

vec3 reconstructNormal(vec2 uv, vec3 viewPos) {
    vec2 ts = 1.0 / textureSize(depthTex, 0);
    float dR = texture(depthTex, uv + vec2(ts.x, 0.0)).r;
    float dL = texture(depthTex, uv - vec2(ts.x, 0.0)).r;
    float dU = texture(depthTex, uv + vec2(0.0, ts.y)).r;
    float dD = texture(depthTex, uv - vec2(0.0, ts.y)).r;

    vec3 pR = viewPosFromDepth(uv + vec2(ts.x, 0.0), dR);
    vec3 pL = viewPosFromDepth(uv - vec2(ts.x, 0.0), dL);
    vec3 pU = viewPosFromDepth(uv + vec2(0.0, ts.y), dU);
    vec3 pD = viewPosFromDepth(uv - vec2(0.0, ts.y), dD);

    // Pick the sharpest gradient
    vec3 dx = pR - viewPos;
    vec3 dy = pU - viewPos;
    if (abs(dR - dL) < abs(dU - dD)) {
        dx = pR - pL;
    } else {
        dy = pU - pD;
    }
    return normalize(cross(dx, dy));
}

void main() {
    float depth = texture(depthTex, TexCoord).r;
    vec3 sceneColor = texture(sceneTex, TexCoord).rgb;
    FragColor = vec4(sceneColor, 1.0);

    if (depth >= 1.0) return;

    vec3 viewPos = viewPosFromDepth(TexCoord, depth);
    vec3 viewNormal = reconstructNormal(TexCoord, viewPos);

    vec3 viewDir = normalize(viewPos);
    vec3 reflDir = normalize(reflect(viewDir, viewNormal));

    // Only reflect surfaces facing the camera
    float facing = dot(viewNormal, -viewDir);
    if (facing < 0.1) return;

    float stepLen = stepSize;

    vec3 rayPos = viewPos;
    vec3 rayStep = reflDir * stepLen;

    bool hit = false;
    vec2 hitUV = TexCoord;
    int steps = 0;

    for (int i = 0; i < 128; i++) {
        if (i >= maxSteps) break;
        steps++;

        rayPos += rayStep;

        vec4 clipPos = projection * vec4(rayPos, 1.0);
        vec3 ndcPos = clipPos.xyz / clipPos.w;
        vec2 uv = ndcPos.xy * 0.5 + 0.5;

        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) break;
        if (length(rayPos) > maxDistance) break;

        float sampledDepth = texture(depthTex, uv).r;
        vec3 sampledViewPos = viewPosFromDepth(uv, sampledDepth);

        // Ray passed behind geometry
        float deltaZ = rayPos.z - sampledViewPos.z;
        if (deltaZ > 0.0 && deltaZ < thickness) {
            hitUV = uv;
            hit = true;
            break;
        }
    }

    if (hit) {
        vec2 edgeFade = 1.0 - abs(hitUV * 2.0 - 1.0);
        float edgeAtten = smoothstep(0.0, fadeEdge, min(edgeFade.x, edgeFade.y));

        float fresnel = pow(1.0 - abs(facing), 4.0);
        vec3 reflection = texture(sceneTex, hitUV).rgb;
        vec3 mixed = mix(sceneColor, reflection, fresnel * edgeAtten * 0.5);
        FragColor = vec4(mixed, 1.0);
    }
}
