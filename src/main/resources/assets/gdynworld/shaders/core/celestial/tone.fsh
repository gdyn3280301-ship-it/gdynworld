#version 330
// 最后一步：加泛光和体积光，按眼睛适应的亮度，把亮度压进屏幕范围（AgX，Troy Sobotka；多项式近似出自 Benjamin Wrensch），去色带
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D SteadySampler;
uniform sampler2D BloomSampler;
uniform sampler2D MeterSampler;
uniform sampler2D RaysSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;     // 泛光、体积光、曝光、饱和度
uniform vec4 Source;     // 有没有抗锯齿过的画面、有没有测光、锐化
in float strength;
out vec4 fragColor;

// 三次样条放大（四次双线性），粗的那几级看不出格子
vec3 smooth_(sampler2D s, vec2 uv) {
    vec2 size = vec2(textureSize(s, 0)), p = uv * size - 0.5, f = fract(p), i = p - f;
    vec2 w0 = (1.0 - f) * (1.0 - f) * (1.0 - f) / 6.0, w1 = (4.0 - 6.0 * f * f + 3.0 * f * f * f) / 6.0, w3 = f * f * f / 6.0, w2 = 1.0 - w0 - w1 - w3;
    vec2 a = w0 + w1, b = w2 + w3, x = (i - 0.5 + w1 / a) / size, y = (i + 1.5 + w3 / b) / size;
    return textureLod(s, x, 0.0).rgb * a.x * a.y + textureLod(s, vec2(y.x, x.y), 0.0).rgb * b.x * a.y
            + textureLod(s, vec2(x.x, y.y), 0.0).rgb * a.x * b.y + textureLod(s, y, 0.0).rgb * b.x * b.y;
}

vec3 agx(vec3 c) {
    c = mat3(0.842479062253094, 0.0423282422610123, 0.0423756549057051, 0.0784335999999992, 0.878468636469772, 0.0784336, 0.0792237451477643, 0.0791661274605434, 0.879142973793104) * c;
    c = clamp((log2(max(c, 1e-6)) + 12.47393) / 16.5, 0.0, 1.0);
    vec3 a = c * c, b = a * a;
    c = 15.5 * b * a - 40.14 * b * c + 31.96 * b - 6.868 * a * c + 0.4298 * a + 0.1191 * c - 0.00232;
    // 原样偏灰，加一点对比和颜色
    c = pow(max(c, 0.0), vec3(1.18));
    c = max(mix(vec3(cel_luma(c)), c, 1.22 * Effect.w), 0.0);
    return mat3(1.19687900512017, -0.0528968517574562, -0.0529716355144438, -0.0980208811401368, 1.15190312990417, -0.0980434501171241, -0.0990297440797205, -0.0989611768448433, 1.15107367264116) * c;
}

vec3 scene(ivec2 at) {
    return Source.x > 0.5 ? texelFetch(SteadySampler, at, 0).rgb : texelFetch(SceneSampler, at, 0).rgb;
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    ivec2 at = ivec2(gl_FragCoord.xy), most = ivec2(TargetSize) - 1;
    vec3 c = scene(at);
    if (Source.z > 0.0) {   // 抗锯齿会软一点，锐回来；夹在邻居范围里，不出白边
        vec3 l = scene(max(at - ivec2(1, 0), 0)), r = scene(min(at + ivec2(1, 0), most)), d = scene(max(at - ivec2(0, 1), 0)), u = scene(min(at + ivec2(0, 1), most));
        c = clamp(c + (c * 4.0 - l - r - d - u) * Source.z, min(c, min(min(l, r), min(d, u))), max(c, max(max(l, r), max(d, u))));
    }
    c = cel_decode(c);
    if (Effect.x > 0.0) c += smooth_(BloomSampler, uv) * Effect.x;
    if (Effect.y > 0.0) c += smooth_(RaysSampler, uv) * Effect.y;
    c *= Effect.z * (Source.y > 0.5 ? texelFetch(MeterSampler, ivec2(0), 0).r : 1.0);
    fragColor = vec4(cel_dither(clamp(agx(c), 0.0, 1.0), gl_FragCoord.xy), 1.0);
}
