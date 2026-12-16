#version 330
#moj_import <gdynworld:object_motion.glsl>

uniform sampler2D Sampler0;
uniform vec2 ScreenSize;
uniform vec4 FrameJitter;
uniform vec4 TemporalInfo;

in vec4 curClip;
in vec4 prevClip;
in vec2 texCoord0;
in float alpha;
flat in uvec4 info;
flat in float prevValid;

layout(location = 0) out vec4 velocity;   // xy = 像素速度，z = 有效
layout(location = 1) out uvec4 object;    // x = 对象号，y = 材质，z = 绘制类型序号，w = 种类

void main() {
    if (texture(Sampler0, texCoord0).a * alpha < 0.1) discard;   // 镂空部分不算对象
    bool valid = prevValid > 0.5 && TemporalInfo.x > 0.5;
    vec2 v = valid ? motion_pixels(motion_uv(curClip, prevClip, FrameJitter, ScreenSize), ScreenSize) : vec2(0.0);
    velocity = vec4(v, valid ? 1.0 : 0.0, 1.0);
    object = info;
}
