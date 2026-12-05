#version 330 core
in vec3 TexCoords;
out vec4 FragColor;

uniform vec3 sunDir;

void main() {
    vec3 dir = normalize(TexCoords);
    float h = dir.y * 0.5 + 0.5;

    vec3 topColor = vec3(0.2, 0.4, 0.9);
    vec3 horizonColor = vec3(0.6, 0.7, 0.8);
    vec3 bottomColor = vec3(0.15, 0.15, 0.2);

    vec3 sky;
    if (h > 0.5) {
        sky = mix(horizonColor, topColor, (h - 0.5) * 2.0);
    } else {
        sky = mix(bottomColor, horizonColor, h * 2.0);
    }

    float sunDot = max(dot(dir, normalize(sunDir)), 0.0);
    sky += vec3(1.0, 0.9, 0.6) * pow(sunDot, 64.0) * 0.5;
    sky += vec3(1.0, 0.95, 0.8) * pow(sunDot, 4.0) * 0.1;

    gl_FragDepth = 1.0;
    FragColor = vec4(sky, 1.0);
}
