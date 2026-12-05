#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
uniform vec2 texelSize;

void main() {
    vec3 rgbNW = texture(source, TexCoord + vec2(-1.0, -1.0) * texelSize).rgb;
    vec3 rgbNE = texture(source, TexCoord + vec2(1.0, -1.0) * texelSize).rgb;
    vec3 rgbSW = texture(source, TexCoord + vec2(-1.0, 1.0) * texelSize).rgb;
    vec3 rgbSE = texture(source, TexCoord + vec2(1.0, 1.0) * texelSize).rgb;
    vec3 rgbM  = texture(source, TexCoord).rgb;

    float lumaNW = dot(rgbNW, vec3(0.299, 0.587, 0.114));
    float lumaNE = dot(rgbNE, vec3(0.299, 0.587, 0.114));
    float lumaSW = dot(rgbSW, vec3(0.299, 0.587, 0.114));
    float lumaSE = dot(rgbSE, vec3(0.299, 0.587, 0.114));
    float lumaM  = dot(rgbM,  vec3(0.299, 0.587, 0.114));

    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
    float lumaRange = lumaMax - lumaMin;
    if (lumaRange < max(0.0312, lumaMax * 0.125)) {
        FragColor = vec4(rgbM, 1.0);
        return;
    }
    vec2 dir = vec2(
        -((lumaNW + lumaNE) - (lumaSW + lumaSE)),
         (lumaNW + lumaSW) - (lumaNE + lumaSE)
    );
    float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 0.0078125);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = min(vec2(8.0), max(vec2(-8.0), dir * rcpDirMin)) * texelSize;

    vec3 rgbA = 0.5 * (
        texture(source, TexCoord + dir * 0.166667).rgb +
        texture(source, TexCoord + dir * 0.5).rgb
    );
    vec3 rgbB = rgbA * 0.5 + 0.25 * (
        texture(source, TexCoord + dir * -0.166667).rgb +
        texture(source, TexCoord + dir * -0.5).rgb
    );
    float lumaB = dot(rgbB, vec3(0.299, 0.587, 0.114));
    FragColor = vec4((lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB, 1.0);
}
