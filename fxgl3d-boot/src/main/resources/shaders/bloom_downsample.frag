#version 330 core
in vec2 TexCoord;
out vec4 fragColor;

uniform sampler2D srcTexture;
uniform vec2 srcTexelSize;

void main() {
    vec2 uv = TexCoord;
    vec2 ts = srcTexelSize;

    vec3 a = texture(srcTexture, uv + vec2(-2.0,-2.0)*ts).rgb;
    vec3 b = texture(srcTexture, uv + vec2( 0.0,-2.0)*ts).rgb;
    vec3 c = texture(srcTexture, uv + vec2( 2.0,-2.0)*ts).rgb;
    vec3 d = texture(srcTexture, uv + vec2(-1.0,-1.0)*ts).rgb;
    vec3 e = texture(srcTexture, uv                    ).rgb;
    vec3 f = texture(srcTexture, uv + vec2( 1.0,-1.0)*ts).rgb;
    vec3 g = texture(srcTexture, uv + vec2(-2.0, 0.0)*ts).rgb;
    vec3 h = texture(srcTexture, uv + vec2(-1.0, 1.0)*ts).rgb;
    vec3 i = texture(srcTexture, uv + vec2( 0.0, 2.0)*ts).rgb;
    vec3 j = texture(srcTexture, uv + vec2( 1.0, 1.0)*ts).rgb;
    vec3 k = texture(srcTexture, uv + vec2( 2.0, 0.0)*ts).rgb;
    vec3 l = texture(srcTexture, uv + vec2(-2.0, 2.0)*ts).rgb;
    vec3 m = texture(srcTexture, uv + vec2( 2.0, 2.0)*ts).rgb;

    vec3 color =
        e * 0.125 +
        (a + c + l + m) * 0.03125 +
        (b + g + k + i) * 0.0625 +
        (d + f + h + j) * 0.0625;

    fragColor = vec4(color, 1.0);
}
