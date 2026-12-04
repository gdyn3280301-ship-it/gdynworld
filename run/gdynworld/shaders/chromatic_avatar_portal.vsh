#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Progress;
uniform vec4 Params;
out vec2 uv;
out vec4 vertexColor;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    float growth = smoothstep(0.0, 0.52, Progress);
    float inset = mix((Params.x - 1.4) * 1.10, 0.0, growth);
    vec3 point = Position - vec3(corner.x * inset, 0.0, corner.y * inset);
    gl_Position = ProjMat * ModelViewMat * vec4(point, 1.0);
    uv = UV0;
    vertexColor = Color;
}
