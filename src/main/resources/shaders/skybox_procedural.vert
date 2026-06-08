#version 330 core
layout (location = 0) in vec3 aPosition;
out vec3 TexCoords;
uniform mat4 view;
uniform mat4 projection;
uniform float scale;
void main() {
    TexCoords = aPosition;
    vec3 scaledPos = aPosition * scale;
    mat4 viewNoTrans = mat4(mat3(view));
    vec4 clipPos = projection * viewNoTrans * vec4(scaledPos, 1.0);
    gl_Position = clipPos.xyww;
}
