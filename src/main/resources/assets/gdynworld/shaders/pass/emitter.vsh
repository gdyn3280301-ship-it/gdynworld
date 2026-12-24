#version 150
// 一个发射器的所有粒子一次画完。位置公式和 EmitterSim.at、velocity 是同一条，外形和 EmitterFx 的处理器版一样，改一边要改两边
uniform samplerBuffer Particles;
uniform sampler2D Lightmap;
uniform mat4 View;
uniform mat4 Proj;
uniform vec3 Origin;       // 发射器原点，相对镜头
uniform float Now;
uniform vec3 Motion;       // 重力、阻力、湍流
uniform vec4 Range;        // 大小、转速的最小最大
uniform vec2 SizeKeys[16];
uniform float ColorTimes[16];
uniform vec4 Colors[16];
uniform ivec2 Keys;        // 尺寸、颜色各几个点
uniform int Render;        // 0 面向镜头 1 沿速度拉长 2 平放 3 小方块
uniform float Glow;
uniform ivec2 Frames;
uniform vec2 Trail;        // 几秒、多宽（0 是画粒子本身）
uniform int FogShape;
out vec2 uv;
out vec4 color;
out float fogAt;
out float depth;

const vec2 CORNERS[6] = vec2[](vec2(-1, -1), vec2(1, -1), vec2(1, 1), vec2(-1, -1), vec2(1, 1), vec2(-1, 1));

float sway(float t, float r, int axis) {
    float q = r * 6.2831855 * float(1 + axis * 7), a = float(axis);
    return Motion.z * 0.5 * (sin(t * (1.7 + a * 0.6) + q) + 0.5 * sin(t * (4.1 - a * 0.7) + q * 3.0));
}

vec3 place(vec4 a, vec4 b, vec4 c, float t) {
    if (c.w != 0.0) return a.xyz;
    float s = max(0.0, t - a.w), k = Motion.y, glide = s, fall = 0.5 * Motion.x * s * s;
    if (k > 0.01) {
        glide = (1.0 - exp(-k * s)) / k;
        fall = Motion.x * (s - glide) / k;
    }
    vec3 p = a.xyz + b.xyz * glide + vec3(0.0, fall, 0.0);
    if (Motion.z > 0.0) {
        float t0 = a.w - c.x, t1 = t0 + s;
        for (int i = 0; i < 3; i++) p[i] += sway(t1, b.w, i) - sway(t0, b.w, i);
    }
    return p;
}

vec3 velocity(vec4 a, vec4 b, vec4 c, float t) {
    if (c.w != 0.0) return vec3(0.0);
    float s = max(0.0, t - a.w), k = Motion.y, slow = exp(-k * s);
    return b.xyz * slow + vec3(0.0, Motion.x * (k > 0.01 ? (1.0 - slow) / k : s), 0.0);
}

float sizeAt(float t) {
    if (t <= SizeKeys[0].x) return SizeKeys[0].y;
    for (int i = 1; i < Keys.x; i++) if (t <= SizeKeys[i].x)
        return mix(SizeKeys[i - 1].y, SizeKeys[i].y, (t - SizeKeys[i - 1].x) / max(1e-5, SizeKeys[i].x - SizeKeys[i - 1].x));
    return SizeKeys[Keys.x - 1].y;
}

vec4 colorAt(float t) {
    if (t <= ColorTimes[0]) return Colors[0];
    for (int i = 1; i < Keys.y; i++) if (t <= ColorTimes[i])
        return mix(Colors[i - 1], Colors[i], (t - ColorTimes[i - 1]) / max(1e-5, ColorTimes[i] - ColorTimes[i - 1]));
    return Colors[Keys.y - 1];
}

void main() {
    vec4 a = texelFetch(Particles, gl_InstanceID * 3), b = texelFetch(Particles, gl_InstanceID * 3 + 1), c = texelFetch(Particles, gl_InstanceID * 3 + 2);
    float age = Now - c.x, life = age / c.y;
    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);   // 没活着的画到外面去
    uv = vec2(0.0);
    color = vec4(0.0);
    fogAt = depth = 0.0;
    if (age < 0.0 || life >= 1.0) return;
    float r = b.w, size = sizeAt(life) * mix(Range.x, Range.y, fract(r * 37.0));
    float spin = (Range.z == Range.w ? 0.0 : fract(r * 17.0) * 6.2831855) + mix(Range.z, Range.w, fract(r * 91.0)) * age;
    color = colorAt(life);
    float shade = 1.0;
    vec3 at;
    if (Trail.x > 0.0) {
        int step = gl_VertexID / 6;
        vec2 q = CORNERS[gl_VertexID % 6];
        float along = (float(step) + (q.y + 1.0) * 0.5) / 8.0, back = min(Trail.x, age);
        vec3 p = place(a, b, c, Now - along * back), n = place(a, b, c, Now - min(1.0, along + 0.125) * back), l = place(a, b, c, Now - max(0.0, along - 0.125) * back);
        vec3 side = cross(l - n, Origin + p);
        float len = length(side);
        at = Origin + p + (len < 1e-6 ? vec3(0.0) : side / len) * q.x * size * Trail.y * (1.0 - along);
        color.a *= 1.0 - along;
        uv = vec2(q.x * 0.5 + 0.5, 0.5);
    } else {
        vec3 p = Origin + place(a, b, c, Now);
        float s = sin(spin), k = cos(spin);
        if (Render == 3) {
            int face = gl_VertexID / 6, axis = face / 2;
            vec2 q = CORNERS[gl_VertexID % 6];
            vec3 v = vec3(q, face % 2 == 0 ? 1.0 : -1.0), n = vec3(0.0, 0.0, v.z);
            if (axis == 0) { v = v.zxy; n = n.zxy; } else if (axis == 1) { v = v.yzx; n = n.yzx; }
            v.xz = vec2(v.x * k + v.z * s, v.z * k - v.x * s);
            n.xz = vec2(n.x * k + n.z * s, n.z * k - n.x * s);
            v.yz = vec2(v.y * k - v.z * s, v.y * s + v.z * k);
            n.yz = vec2(n.y * k - n.z * s, n.y * s + n.z * k);
            shade = mix(0.75 + 0.25 * n.y - 0.15 * abs(n.x), 1.0, Glow);
            at = p + v * size;
            uv = q * vec2(0.5, -0.5) + 0.5;
        } else {
            vec2 q = CORNERS[gl_VertexID % 6], t = vec2(q.x * k - q.y * s, q.x * s + q.y * k) * size;
            uv = q * vec2(0.5, -0.5) + 0.5;
            vec3 right = vec3(View[0][0], View[1][0], View[2][0]), up = vec3(View[0][1], View[1][1], View[2][1]);
            if (Render == 1) {
                vec3 v = velocity(a, b, c, Now);
                float speed = length(v);
                if (speed > 0.05) {
                    vec3 side = cross(v / speed, p);
                    float len = length(side);
                    right = len < 1e-5 ? right : side / len;
                    up = v / speed;
                    t = q * vec2(size, size + speed * 0.05);
                }
                at = p + right * t.x + up * t.y;
            } else if (Render == 2) at = p + vec3(t.x, 0.0, -t.y);
            else at = p + right * t.x + up * t.y;
        }
        int n = Frames.x * Frames.y, f = min(n - 1, int(life * float(n)));
        uv = (uv + vec2(f % Frames.x, f / Frames.x)) / vec2(Frames);
    }
    vec3 lit = texelFetch(Lightmap, ivec2(mod(c.z, 16.0) + 0.5, floor(c.z / 16.0) + 0.5), 0).rgb;
    color.rgb *= mix(lit, vec3(1.0), Glow) * shade;
    vec4 view = View * vec4(at, 1.0);
    depth = -view.z;
    fogAt = FogShape == 0 ? length(at) : max(length(at.xz), abs(at.y));
    gl_Position = Proj * view;
}
