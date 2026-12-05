#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 3) in vec4 aColor;
out vec4 vColor;
uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
uniform float pointSize;
uniform float zScale;
void main() {
    gl_Position = projection * view * model * vec4(aPosition, 1.0);
    gl_PointSize = max(1.0, pointSize / gl_Position.w);
    float z = (aPosition.z + 1.0) * 0.5 * zScale;
    vColor = aColor.a > 0.0 ? aColor : vec4(z, 1.0 - z, 0.5, 1.0);
}
