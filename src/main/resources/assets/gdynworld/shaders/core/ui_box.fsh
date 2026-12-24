#version 150

in vec2 localPos;

flat in vec4 Shape;
flat in vec4 Radii;        // tl, tr, br, bl
flat in vec4 Edge;
flat in vec4 Mix;
flat in vec4 FillColor;
flat in vec4 FillColorEnd;
flat in vec4 BorderColor;
flat in vec4 ShadowColor;
uniform sampler2D Sampler0;  // 背景，缩得很小
uniform sampler2D Sampler1;  // 背景，缩了一半
uniform vec2 Pixels;

#define BoxSize Shape.xy
#define BoxPad Shape.zz
#define GuiScale Shape.w
#define BorderWidth Edge.x
#define ShadowParams Edge.yzw   // 偏移、多宽
#define Opacity Mix.x
#define GradAxis Mix.y          // 0 = 竖着渐变，1 = 横着
#define Glass Mix.z             // 大于 0 是玻璃，值是填充色占多少
#define Lens Mix.w              // 边缘折射多强，0 = 只有磨砂

out vec4 fragColor;

float sdRoundedBox(vec2 p, vec2 b, vec4 r) {
    // r: x=tl, y=tr, z=br, w=bl (y goes down in GUI coords)
    vec2 rad = (p.x > 0.0) ? vec2(r.y, r.z) : vec2(r.x, r.w);
    float corner = (p.y > 0.0) ? rad.y : rad.x;
    corner = min(corner, min(b.x, b.y));
    vec2 q = abs(p) - b + vec2(corner);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - corner;
}

// 缩小过的背景再糊一圈
vec3 frost(vec2 uv) {
    vec2 px = 1.0 / vec2(textureSize(Sampler0, 0));
    vec3 c = texture(Sampler0, uv).rgb * 2.0;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.7854;
        vec2 d = vec2(cos(a), sin(a));
        c += texture(Sampler0, uv + d * px * 1.3).rgb + texture(Sampler0, uv + d * px * 2.6).rgb * 0.6;
    }
    return c / 14.8;
}

// 液态玻璃：中间是磨砂，靠边一圈像透镜，把里面的背景压缩着折过来，红绿蓝折的角度差一点
vec3 glass(float d, vec2 n, float rim) {
    vec2 uv = gl_FragCoord.xy / Pixels;
    vec3 c = frost(uv);
    if (Lens > 0.0) {
        float bend = rim * rim * Lens * 26.0 * GuiScale;
        vec2 dir = vec2(-n.x, n.y) * bend / Pixels;   // 屏幕坐标朝上
        vec3 seen;
        seen.r = texture(Sampler1, uv + dir * 1.12).r;
        seen.g = texture(Sampler1, uv + dir).g;
        seen.b = texture(Sampler1, uv + dir * 0.88).b;
        c = mix(c, seen, smoothstep(0.0, 0.55, rim) * 0.85);
    }
    float l = dot(c, vec3(0.3, 0.59, 0.11));
    return clamp(mix(vec3(l), c, 1.35), 0.0, 1.0);
}

void main() {
    vec2 halfSize = BoxSize * 0.5;
    vec2 p = (localPos - BoxPad) - halfSize;
    float aa = 0.6 / max(GuiScale, 0.5);

    // 阴影：越远越淡，只画在框外面
    float shade = 0.0;
    float d = sdRoundedBox(p, halfSize, Radii);
    if (ShadowColor.a > 0.001 && ShadowParams.z > 0.01) {
        float sd = sdRoundedBox(p - ShadowParams.xy, halfSize, Radii);
        float t = clamp(1.0 - max(sd, 0.0) / ShadowParams.z, 0.0, 1.0);
        shade = ShadowColor.a * t * t * smoothstep(-aa * 2.0, aa, d);
    }

    float boxAlpha = 1.0 - smoothstep(-aa, aa, d);
    float gt = clamp(GradAxis > 0.5 ? (localPos.x - BoxPad.x) / max(BoxSize.x, 1.0)
                                    : (localPos.y - BoxPad.y) / max(BoxSize.y, 1.0), 0.0, 1.0);
    vec4 surface = mix(FillColor, FillColorEnd, gt);
    if (Glass > 0.0) {
        vec2 e = vec2(0.5, 0.0);
        vec2 n = vec2(sdRoundedBox(p + e.xy, halfSize, Radii) - sdRoundedBox(p - e.xy, halfSize, Radii),
                      sdRoundedBox(p + e.yx, halfSize, Radii) - sdRoundedBox(p - e.yx, halfSize, Radii));
        n /= max(length(n), 1e-3);
        float bevel = clamp(min(halfSize.x, halfSize.y) * 0.5, 2.0, 14.0);
        float rim = clamp(1.0 + d / bevel, 0.0, 1.0);
        surface.rgb = mix(glass(d, n, rim), surface.rgb, Glass);
        if (Lens > 0.0) {
            // 光从左上来：左上和右下的边发亮，另两个角暗下去
            float facing = dot(n, normalize(vec2(-0.6, -0.8)));
            float line = smoothstep(-1.4, -0.3, d) * (0.18 + 0.62 * pow(abs(facing), 2.5));
            float sheen = rim * rim * rim * 0.10 * max(facing, 0.0);
            surface.rgb = mix(surface.rgb, vec3(1.0), clamp((line + sheen) * Lens, 0.0, 1.0));
        }
        surface.a = 1.0;
    }

    // 描边叠在填充上面
    if (BorderWidth > 0.001 && BorderColor.a > 0.001) {
        float edge = BorderColor.a * smoothstep(-BorderWidth - aa, -BorderWidth + aa, d);
        float a = edge + surface.a * (1.0 - edge);
        surface = vec4((BorderColor.rgb * edge + surface.rgb * surface.a * (1.0 - edge)) / max(a, 0.001), a);
    }

    float srcA = surface.a * boxAlpha;
    float a = srcA + shade * (1.0 - srcA);
    if (a * Opacity < 0.002) discard;
    fragColor = vec4((surface.rgb * srcA + ShadowColor.rgb * shade * (1.0 - srcA)) / a, a * Opacity);
}
