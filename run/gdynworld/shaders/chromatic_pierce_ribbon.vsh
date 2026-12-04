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
out vec4 vertexColor;
out float along;

void main() {
    // 地面四边形提供中心，四个顶点重新摆成沿真实冲刺方向展开的扭曲光面。
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 center = Position - vec3(corner.x * 2.5, 0.02, corner.y * 2.5);
    vec3 segment = Params.xyz;
    vec2 side = normalize(vec2(-segment.z, segment.x));
    along = Params.w + UV0.x / 3.0;
    float opening = smoothstep(0.0, 0.33, Progress);
    float closing = 1.0 - smoothstep(0.66, 1.0, Progress);
    float turn = along * 0.79 - Time * 1.85;
    vec3 crossAxis = vec3(side.x * sin(turn), cos(turn), side.y * sin(turn));
    float width = mix(0.045, 1.37, opening) * closing;
    width *= mix(0.50, 1.0, smoothstep(0.0, 1.75, along));
    vec3 world = center + segment * (UV0.x - 0.5) + crossAxis * corner.y * width;
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);
    uv = UV0;
    vertexColor = Color;
}
