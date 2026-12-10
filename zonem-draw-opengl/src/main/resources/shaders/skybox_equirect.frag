#version 330 core
in vec3 TexCoords;
out vec4 FragColor;
uniform sampler2D equirectMap;

const vec2 invAtan = vec2(0.1591, 0.3183);
vec2 SampleSphericalMap(vec3 v) {
    vec2 uv = vec2(atan(v.z, v.x), asin(v.y));
    uv *= invAtan;
    uv += 0.5;
    return uv;
}

void main() {
    gl_FragDepth = 1.0;
    vec2 uv = SampleSphericalMap(normalize(TexCoords));
    FragColor = vec4(texture(equirectMap, uv).rgb, 1.0);
}
