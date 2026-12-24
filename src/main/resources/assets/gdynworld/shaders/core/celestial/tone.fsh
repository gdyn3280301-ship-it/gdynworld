#version 330
// 最后一步：加泛光和体积光，把亮度压进屏幕范围（ACES 近似曲线，Narkowicz 2015），去色带
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D Bloom1Sampler;
uniform sampler2D Bloom2Sampler;
uniform sampler2D Bloom3Sampler;
uniform sampler2D Bloom4Sampler;
uniform sampler2D RaysSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;     // 泛光、体积光、曝光、饱和度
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

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec3 c = cel_decode(textureLod(SceneSampler, uv, 0.0).rgb);
    if (Effect.x > 0.0) c += (smooth_(Bloom1Sampler, uv) * 0.30 + smooth_(Bloom2Sampler, uv) * 0.26 + smooth_(Bloom3Sampler, uv) * 0.24 + smooth_(Bloom4Sampler, uv) * 0.20) * Effect.x;
    if (Effect.y > 0.0) c += smooth_(RaysSampler, uv) * Effect.y;
    c *= Effect.z;
    c = c * (2.51 * c + 0.03) / (c * (2.43 * c + 0.59) + 0.14);
    c = max(mix(vec3(cel_luma(c)), c, Effect.w), 0.0);
    fragColor = vec4(cel_dither(pow(min(c, 1.0), vec3(1.0 / 2.2)), gl_FragCoord.xy), 1.0);
}
