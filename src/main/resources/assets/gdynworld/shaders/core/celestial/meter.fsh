#version 330
// 眼睛适应明暗：整个画面看几十个点，慢慢跟过去。只有一个像素
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D HistorySampler;
uniform float HistorySamplerValid;
uniform vec4 TemporalInfo;
in float strength;
out vec4 fragColor;

void main() {
    float sum = 0.0, all = 0.0;
    for (int y = 0; y < 9; y++) for (int x = 0; x < 14; x++) {
        vec2 uv = (vec2(x, y) + 0.5) / vec2(14.0, 9.0), o = uv - 0.5;
        float w = 1.0 - dot(o, o) * 1.2;     // 看着的地方占得多
        sum += log2(clamp(cel_luma(cel_decode(textureLod(SceneSampler, uv, 0.0).rgb)), 0.004, 8.0)) * w;
        all += w;
    }
    float want = clamp(exp2((-1.9 - sum / all) * 0.22), 0.72, 1.45), old = texelFetch(HistorySampler, ivec2(0), 0).r;
    // 变亮快、变暗慢，和眼睛一样
    if (HistorySamplerValid > 0.5 && TemporalInfo.x > 0.5 && old > 0.0) want = mix(old, want, 1.0 - exp(-TemporalInfo.y * (want < old ? 2.6 : 1.1)));
    fragColor = vec4(want);
}
