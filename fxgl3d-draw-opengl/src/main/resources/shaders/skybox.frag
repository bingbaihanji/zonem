#version 330 core
in vec3 TexCoords;
out vec4 FragColor;

uniform samplerCube skybox;

void main() {
    gl_FragDepth = 1.0;
    FragColor = texture(skybox, TexCoords);
}
