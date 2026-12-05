#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D scene;
uniform sampler2D bloom;
uniform float intensity;
void main() {
    vec3 sceneColor = texture(scene, TexCoord).rgb;
    vec3 bloomColor = texture(bloom, TexCoord).rgb;
    FragColor = vec4(sceneColor + bloomColor * intensity, 1.0);
}
