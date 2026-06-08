#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
void main() {
    FragColor = texture(source, TexCoord);
}
