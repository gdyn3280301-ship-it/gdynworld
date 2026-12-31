#version 150
in vec4 color;
in vec2 uv;
in float fogAt;
uniform sampler2D Skin;
uniform vec4 FogColor;
uniform vec2 FogRange;
out vec4 result;

void main() {
    vec4 c = texture(Skin, uv);
    if (c.a < 0.1) discard;
    c *= color;
    float fog = fogAt <= FogRange.x ? 0.0 : fogAt < FogRange.y ? smoothstep(FogRange.x, FogRange.y, fogAt) : 1.0;
    result = vec4(mix(c.rgb, FogColor.rgb, fog * FogColor.a), c.a);
}
