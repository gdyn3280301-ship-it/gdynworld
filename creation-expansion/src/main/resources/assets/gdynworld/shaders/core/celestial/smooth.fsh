#version 330
// 把光线追踪的颗粒抹平：只和同一个面上的邻居平均，隔几个像素取一个，三遍下来范围就大了
#moj_import <gdynworld:celestial/surface.glsl>
uniform sampler2D GiSampler;
uniform vec2 TargetSize;
uniform vec4 Effect;      // 隔几个像素
in float strength;
out vec4 fragColor;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy), most = ivec2(TargetSize) - 1;
    vec4 mine = texelFetch(GiSampler, at, 0);
    fragColor = mine;
    if (mine.w == 0.0) return;
    vec2 uv = gl_FragCoord.xy / TargetSize, level;
    float dist = abs(mine.w);
    vec3 dir = normalize(cel_position(uv, 0.5)), p = dir * dist;
    vec4 n = cel_normal(uv, dist, dir, level);
    vec3 sum = mine.rgb;
    float all = 1.0, loose = 40.0 / (0.3 + dist * 0.12);
    int far = int(Effect.x);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        if (x == 0 && y == 0) continue;
        ivec2 c = at + ivec2(x, y) * far;
        if (any(lessThan(c, ivec2(0))) || any(greaterThan(c, most))) continue;
        vec4 h = texelFetch(GiSampler, c, 0);
        if (h.w == 0.0) continue;
        vec2 cuv = (vec2(c) + 0.5) / TargetSize;
        vec3 q = normalize(cel_position(cuv, 0.5)) * abs(h.w), m = textureLod(NormalSampler, cuv, 0.0).xyz;
        float w = exp(-abs(dot(n.xyz, q - p)) * loose) * (x == 0 || y == 0 ? 0.85 : 0.65);
        if (textureLod(ObjectAlbedoSampler, uv, 0.0).a < 0.5) w *= pow(max(dot(m, n.xyz), 0.0), 8.0);
        sum += h.rgb * w;
        all += w;
    }
    fragColor = vec4(sum / all, mine.w);
}
