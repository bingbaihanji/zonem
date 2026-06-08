#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D aoTex;
uniform sampler2D sceneTex;
uniform float intensity;

void main() {
    vec2 ts = 1.0 / textureSize(aoTex, 0);
    float ao = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            ao += texture(aoTex, TexCoord + vec2(float(x), float(y)) * ts).r;
        }
    }
    ao /= 9.0;
    vec3 sceneColor = texture(sceneTex, TexCoord).rgb;
    FragColor = vec4(sceneColor * mix(1.0, ao, intensity), 1.0);
}
