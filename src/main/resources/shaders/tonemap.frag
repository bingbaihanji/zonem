#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;

vec3 ACESFilm(vec3 x) {
    float a = 2.51;
    float b = 0.03;
    float c = 2.43;
    float d = 0.59;
    float e = 0.14;
    return clamp((x*(a*x+b))/(x*(c*x+d)+e), 0.0, 1.0);
}

void main() {
    vec3 color = texture(source, TexCoord).rgb;
    // Input is sRGB-encoded (gamma applied by geometry shaders).
    // ACES expects linear HDR — linearise first, then tonemap, then re-encode.
    color = pow(color, vec3(2.2));      // sRGB → linear
    color = ACESFilm(color);
    color = pow(color, vec3(1.0 / 2.2)); // linear → sRGB
    FragColor = vec4(color, 1.0);
}
