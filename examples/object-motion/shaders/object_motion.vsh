#version 330
in vec3 Position;
in vec4 Color;
in vec2 UV0;
layout(location = 6) in vec4 PrevPosition;
layout(location = 7) in uvec4 ObjectInfo;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 PrevViewProjMat;

out vec4 curClip;
out vec4 prevClip;
out vec2 texCoord0;
out float alpha;
flat out uvec4 info;
flat out float prevValid;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    curClip = gl_Position;
    prevClip = PrevViewProjMat * vec4(PrevPosition.xyz, 1.0);
    prevValid = PrevPosition.w;
    texCoord0 = UV0;
    alpha = Color.a;
    info = ObjectInfo;
}
