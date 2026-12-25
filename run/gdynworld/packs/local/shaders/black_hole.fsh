#version 150

// 黑洞：中间全黑，边上一圈亮环，外面一圈斜着转的热气，再外面的景色被拉弯。公告板，Progress 0~1 是一生。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;

out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

void main() {
    vec2 p = (uv - 0.5) * 2.0;
    float d = length(p);
    if (d >= 1.0) discard;
    float size = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.93, 1.0, Progress));
    float hole = 0.2 * size + 0.0001;
    // 越近弯得越厉害，到公告板边上正好是零
    float bend = hole * hole / max(d, hole) * (1.0 - d) * (1.0 - d) * 1.6;
    vec2 px = vec2(dFdx(p.x), dFdy(p.y));
    vec2 off = p / max(d, 1e-4) * bend / max(abs(px), vec2(1e-5)) * sign(px) / ScreenSize;
    vec3 c = texture(SceneSampler, clamp(gl_FragCoord.xy / ScreenSize - off, 0.0, 1.0)).rgb;
    float dark = 1.0 - smoothstep(hole * 0.96, hole * 1.04, d);
    c *= 1.0 - dark;
    float ring = exp(-pow((d - hole * 1.12) / (hole * 0.07), 2.0));
    // 吸积盘：压扁的圆，近的一半画在黑洞前面
    vec2 q = mat2(0.96, 0.28, -0.28, 0.96) * p;
    q.y *= 4.2;
    float r = length(q) / hole, a = atan(q.y, q.x);
    float front = q.y < 0.0 ? 1.0 : 1.0 - dark;
    float streak = noise(vec2(r * 5.0, 0.0)) * 0.5 + noise(vec2(cos(a + Time * 5.0 / r), sin(a + Time * 5.0 / r)) * 3.0 + r * 2.0) * 0.7;
    float disk = smoothstep(1.3, 1.6, r) * (1.0 - smoothstep(2.2, 3.7, r)) * streak * front;
    vec3 hot = mix(vec3(1.0, 0.42, 0.1), vec3(1.0, 0.93, 0.8), smoothstep(3.2, 1.4, r)) * vertexColor.rgb;
    c += (hot * disk * 1.5 * (1.0 + 0.45 * cos(a)) + vec3(1.0, 0.85, 0.65) * ring * 0.9) * size;
    fragColor = vec4(c, 1.0);
}
