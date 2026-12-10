#version 330 core
uniform int pickId;
out vec4 FragColor;
void main() {
    int r = pickId & 0xFF;
    int g = (pickId >> 8) & 0xFF;
    int b = (pickId >> 16) & 0xFF;
    FragColor = vec4(float(r) / 255.0, float(g) / 255.0, float(b) / 255.0, 1.0);
}
