#version 330
// 时间抗锯齿：每帧投影错开不到一个像素，和前面的帧攒起来。镜头和会动的东西按各自的位移找上一帧的位置，对不上的颜色夹回这一帧邻居的范围
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D HistorySampler;
uniform sampler2D ObjectAlbedoSampler;
uniform sampler2D MotionSampler;
uniform sampler2D LightSampler;
uniform float HistorySamplerValid;
uniform mat4 ClipToPrevious;
uniform vec4 TemporalInfo;
uniform vec4 FrameJitter;
uniform vec2 TargetSize;
uniform float MotionBlur;
in float strength;
out vec4 fragColor;

vec3 to(vec3 c) { return vec3(dot(c, vec3(0.25, 0.5, 0.25)), (c.r - c.b) * 0.5, (-c.r + 2.0 * c.g - c.b) * 0.25); }
vec3 back(vec3 c) { return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z); }

// 双三次取历史，五个双线性点；双线性会越攒越糊
vec3 sharp(vec2 uv) {
    vec2 p = uv * TargetSize, c = floor(p - 0.5) + 0.5, f = p - c, f2 = f * f, f3 = f2 * f;
    vec2 w0 = -0.5 * f3 + f2 - 0.5 * f, w1 = 1.5 * f3 - 2.5 * f2 + 1.0, w3 = 0.5 * f3 - 0.5 * f2, w2 = 1.0 - w0 - w1 - w3, w12 = w1 + w2;
    vec2 a = (c - 1.0) / TargetSize, b = (c + w2 / w12) / TargetSize, d = (c + 2.0) / TargetSize;
    vec4 s = vec4(textureLod(HistorySampler, vec2(b.x, a.y), 0.0).rgb, 1.0) * (w12.x * w0.y) + vec4(textureLod(HistorySampler, vec2(a.x, b.y), 0.0).rgb, 1.0) * (w0.x * w12.y)
            + vec4(textureLod(HistorySampler, b, 0.0).rgb, 1.0) * (w12.x * w12.y) + vec4(textureLod(HistorySampler, vec2(d.x, b.y), 0.0).rgb, 1.0) * (w3.x * w12.y)
            + vec4(textureLod(HistorySampler, vec2(b.x, d.y), 0.0).rgb, 1.0) * (w12.x * w3.y);
    return max(s.rgb / s.a, 0.0);
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy), most = ivec2(TargetSize) - 1, front = at;
    vec3 sum = vec3(0.0), one = vec3(0.0), two = vec3(0.0);
    float all = 0.0, near = 1.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 c = clamp(at + ivec2(x, y), ivec2(0), most);
        vec3 s = to(texelFetch(SceneSampler, c, 0).rgb);
        vec2 o = vec2(x, y) - FrameJitter.xy;
        float w = exp(-2.6 * dot(o, o)), d = texelFetch(DepthSampler, c, 0).r;
        sum += s * w;
        all += w;
        one += s;
        two += s * s;
        if (d < near) { near = d; front = c; }     // 边上的像素跟着前面那个东西走
    }
    vec3 now = sum / all;
    fragColor = vec4(max(back(now), 0.0), 1.0);
    if (HistorySamplerValid < 0.5 || TemporalInfo.x < 0.5) return;
    vec2 uv = gl_FragCoord.xy / TargetSize, move;
    if (texelFetch(ObjectAlbedoSampler, front, 0).a > 0.5) move = texelFetch(MotionSampler, front, 0).xy;
    else {
        vec2 from = (vec2(front) + 0.5) / TargetSize;
        vec4 q = ClipToPrevious * vec4(vec3(from, near) * 2.0 - 1.0, 1.0);
        if (q.w <= 0.0) return;
        move = from - (q.xy / q.w * 0.5 + 0.5) - (FrameJitter.xy - FrameJitter.zw) / TargetSize;
    }
    vec2 old = uv - move;
    if (any(lessThan(old, vec2(0.0))) || any(greaterThan(old, vec2(1.0)))) return;
    float speed = length(move * TargetSize);
    vec3 mean = one / 9.0, wide = sqrt(max(two / 9.0 - mean * mean, 0.0)) * mix(1.35, 0.9, clamp(speed * 0.1, 0.0, 1.0)) + 0.002;
    vec3 h = to(sharp(old)), off = (h - mean) / wide;
    float far = max(abs(off.x), max(abs(off.y), abs(off.z)));
    if (far > 1.0) h = mean + (h - mean) / far;
    float keep = mix(0.93, 0.80, clamp(speed * 0.04, 0.0, 1.0));
    float hull = texelFetch(LightSampler, front, 0).a;
    if (hull > 0.6 && hull < 0.9) keep *= 0.8;     // 船身没有自己的位移，少信一点历史
    // 帧率低的时候每帧多认一点新的，攒的时间才一样长
    keep = pow(keep, clamp(TemporalInfo.y * 60.0, 0.5, 3.0));
    vec3 res = max(back(mix(now, h, keep)), 0.0);
    if (MotionBlur > 0.5 && speed > 1.0) {
        vec2 stepUv = clamp(move, vec2(-0.035), vec2(0.035)) * 0.45 / 6.0;
        vec3 acc = res;
        for (int i = 1; i <= 5; i++) acc += textureLod(SceneSampler, clamp(uv - stepUv * float(i), vec2(0.0), vec2(1.0)), 0.0).rgb;
        res = acc / 6.0;
    }
    fragColor = vec4(res, 1.0);
}
