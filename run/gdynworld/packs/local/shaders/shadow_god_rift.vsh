#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Time;
uniform float Progress;
uniform vec4 Params;
out vec2 uv;
out float along;
out float opened;
out float isCurtain;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 center = Position - vec3(corner.x * 10.0, 0.02, corner.y * 10.0);
    vec3 span = Params.xyz;
    vec2 normal = normalize(vec2(-span.z, span.x));
    isCurtain = step(0.0, Params.w);
    opened = isCurtain * smoothstep(0.0, 0.27, Progress);
    float closing = isCurtain * smoothstep(0.64, 1.0, Progress);
    along = abs(Params.w) + UV0.x * length(span.xz);
    float wave = sin(along * 1.83 - Time * 3.3);
    float edge = sin(along * 4.8 + 0.71 * wave + Time * 4.7);
    float inkWidth = 0.18 + 0.032 * wave;
    // 已展开的边沿只由整条轨迹上的累计距离驱动，转角两侧共享同一个世界坐标。
    vec2 drift = vec2(0.23 * wave, 0.17 * edge) * opened * UV0.y;
    vec2 side = (1.0 - isCurtain) * inkWidth * corner.y * normal + drift;
    float height = (0.04 * isCurtain + (2.9 + 0.20 * wave + 0.09 * edge) * opened) * (1.0 - 0.65 * closing);
    vec3 world = center + span * (UV0.x - 0.5) + vec3(side.x, 0.055 + UV0.y * height, side.y);
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);
    uv = UV0;
}
