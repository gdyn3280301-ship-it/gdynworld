#version 330
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;
layout(location = 6) in vec4 PrevPosition;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 PrevViewProjMat;
uniform vec3 PrevCameraDelta;
out vec4 tint;
out vec4 nowClip;
out vec4 oldClip;
out vec2 texCoord0;
out vec3 normal;
out vec2 light;
flat out vec4 overlay;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    nowClip = gl_Position;
    oldClip = PrevViewProjMat * vec4(PrevPosition.w > 0.5 ? PrevPosition.xyz : Position + PrevCameraDelta, 1.0);
    tint = Color;
    texCoord0 = UV0;
    normal = Normal;
    light = clamp(vec2(UV2) / 240.0, 0.0, 1.0);
    // 和原版的受伤 / 闪白贴图同一套数：上半边受伤发红，其余按 u 发白
    overlay = UV1.y < 8 ? vec4(1.0, 0.0, 0.0, 0.302) : vec4(1.0, 1.0, 1.0, float(UV1.x) / 15.0 * 0.75);
}
