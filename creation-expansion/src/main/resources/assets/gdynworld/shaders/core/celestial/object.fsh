#version 330
#moj_import <gdynworld:celestial/common.glsl>
#moj_import <gdynworld:object_motion.glsl>
uniform sampler2D Sampler0;
uniform vec4 FrameJitter;
uniform vec2 ScreenSize;
uniform vec4 ColorModulator;
in vec4 tint;
in vec4 nowClip;
in vec4 oldClip;
in vec2 texCoord0;
in vec3 normal;
in vec2 light;
flat in vec4 overlay;
layout(location = 0) out vec4 albedo;
layout(location = 1) out vec4 lighting;
layout(location = 2) out vec4 motion;     // 屏幕上动了多少

void main() {
    vec4 color = texture(Sampler0, texCoord0) * tint * ColorModulator;
    if (color.a < 0.1) discard;
    motion = vec4(motion_uv(nowClip, oldClip, FrameJitter, ScreenSize), 0.0, 0.0);
    albedo = vec4(mix(color.rgb, overlay.rgb, overlay.a), 1.0);
    lighting = vec4(cel_pack_normal(normalize(normal)), light);
}
