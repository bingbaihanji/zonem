#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
uniform int sourceLinear;
void main() {
    vec4 color = texture(source, TexCoord);
    if (sourceLinear != 0) {
        color.rgb = pow(max(color.rgb, vec3(0.0)), vec3(1.0 / 2.2));
    }
    FragColor = color;
}
