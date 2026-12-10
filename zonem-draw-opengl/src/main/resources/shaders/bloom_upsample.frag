#version 330 core
in vec2 TexCoord;
out vec4 fragColor;

uniform sampler2D srcTexture;
uniform vec2 srcTexelSize;
uniform float filterRadius;

void main() {
    vec2 ts = srcTexelSize * filterRadius;
    vec2 uv = TexCoord;

    vec3 a = texture(srcTexture, uv + vec2(-1.0, 1.0)*ts).rgb;
    vec3 b = texture(srcTexture, uv + vec2( 0.0, 1.0)*ts).rgb;
    vec3 c = texture(srcTexture, uv + vec2( 1.0, 1.0)*ts).rgb;
    vec3 d = texture(srcTexture, uv + vec2(-1.0, 0.0)*ts).rgb;
    vec3 e = texture(srcTexture, uv                    ).rgb;
    vec3 f = texture(srcTexture, uv + vec2( 1.0, 0.0)*ts).rgb;
    vec3 g = texture(srcTexture, uv + vec2(-1.0,-1.0)*ts).rgb;
    vec3 h = texture(srcTexture, uv + vec2( 0.0,-1.0)*ts).rgb;
    vec3 i = texture(srcTexture, uv + vec2( 1.0,-1.0)*ts).rgb;

    vec3 color = (a + c + g + i) * 1.0
               + (b + d + f + h) * 2.0
               + e * 4.0;
    color /= 16.0;

    fragColor = vec4(color, 1.0);
}
