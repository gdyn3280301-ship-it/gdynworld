#version 150
uniform sampler2D Texture;
uniform sampler2D SceneDepth;
uniform vec4 Tint;
uniform vec4 FogColor;
uniform vec2 Fog;
uniform bool Add;
uniform bool Solid;
uniform vec4 Soft;    // 投影矩阵的两个数、画面大小；最后一个 0 是不做柔边
in vec2 uv;
in vec4 color;
in float fogAt;
in float depth;
out vec4 result;

void main() {
    vec4 c = texture(Texture, uv) * color * Tint;
    if (Solid ? c.a < 0.1 : c.a < 0.004) discard;
    if (Soft.w > 0.0) {
        float z = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r * 2.0 - 1.0;
        c.a *= clamp((Soft.y / (z + Soft.x) - depth) / Soft.z, 0.0, 1.0);
    }
    float f = smoothstep(Fog.x, Fog.y, fogAt) * FogColor.a;
    if (Add) c.a *= 1.0 - f;
    else c.rgb = mix(c.rgb, FogColor.rgb, f);
    result = c;
}
