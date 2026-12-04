#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 ScreenSize;
uniform float GameTime;
uniform vec4 Params;
flat out vec4 points[5];
flat out float finishing;
out vec4 vertexColor;

vec3 unpackOffset(float value, float sampleScale) {
    int word = int(abs(value)) - 1;
    return (vec3(word & 255, (word >> 8) & 255, (word >> 16) & 255) - 128.0) / sampleScale;
}

vec3 alongPath(vec3 path[5], float offset) {
    float index = clamp(offset, 0.0, 4.0);
    int i = min(int(index), 3);
    return mix(path[i], path[i + 1], index - float(i));
}

void main() {
    vertexColor = Color;
    int flags = int(Color.a * 255.0 + 0.5);
    int sampleTick = 0;
    for (int i = 0; i < 4; ++i) {
        if (Params[i] < 0.0) sampleTick |= 1 << i;
    }
    // GameTime 在 24000 刻处循环，周期是 16 的整数倍。
    float elapsed = mod(GameTime * 24000.0 - float(sampleTick), 16.0);
    bool last = (flags & 1) != 0;
    if (elapsed < 2.0 || elapsed >= (last ? 6.0 : 4.0)) {
        gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        return;
    }
    finishing = last ? 1.0 - smoothstep(4.1, 6.0, elapsed) : 1.0;
    bool strike = flags < 96;
    float radius = strike ? 0.66 : flags >= 224 ? 0.41 : flags >= 172 ? 0.21 : 0.09;
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 center = Position - vec3(corner.x * 8.0, 0.02, corner.y * 8.0);
    vec3 path[5];
    path[0] = vec3(0.0);
    for (int i = 1; i < 5; ++i) path[i] = unpackOffset(Params[i - 1], strike ? 16.0 : 32.0);

    // 此区间从上一份样本的终点开始，每一帧在同一条路径上同时采样球心及尾光。
    float head = max(0.0, 4.0 - elapsed);
    vec2 screen = max(ScreenSize, vec2(1.0));
    mat4 viewProjection = ProjMat * ModelViewMat;
    vec2 lo = screen;
    vec2 hi = vec2(0.0);
    int visiblePoints = 0;
    for (int i = 0; i < 5; ++i) {
        vec3 point = center + alongPath(path, head + float(i) * 0.53);
        vec4 clip = viewProjection * vec4(point, 1.0);
        if (clip.w <= 0.05) {
            points[i] = vec4(0.0, 0.0, 1.0, -1.0);
            continue;
        }
        vec3 ndc = clip.xyz / clip.w;
        vec2 pixel = (ndc.xy * 0.5 + 0.5) * screen;
        float width = clamp(radius * abs(ProjMat[1][1]) * screen.y * 0.5 / clip.w, 1.0, 42.0);
        points[i] = vec4(pixel, ndc.z * 0.5 + 0.5, width);
        lo = min(lo, pixel - width * 3.2);
        hi = max(hi, pixel + width * 3.2);
        ++visiblePoints;
    }
    if (visiblePoints == 0) {
        gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        return;
    }
    vec2 pixel = mix(clamp(lo, vec2(0.0), screen), clamp(hi, vec2(0.0), screen), UV0);
    gl_Position = vec4(pixel * 2.0 / screen - 1.0, 0.0, 1.0);
}
