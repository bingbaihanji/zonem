#version 330 core
layout (triangles) in;
layout (line_strip, max_vertices = 6) out;
in vec3 vNormal[];
in vec3 vPos[];
uniform float normalLength;
void main() {
    for (int i = 0; i < 3; i++) {
        gl_Position = gl_in[i].gl_Position;
        EmitVertex();
        vec4 end = gl_in[i].gl_Position + vec4(normalize(vNormal[i]) * normalLength, 0.0);
        gl_Position = end;
        EmitVertex();
        EndPrimitive();
    }
}
