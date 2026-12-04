#version 150

// 领主纪元脚本着色器共用的顶点着色器：传 UV（0~1，中心 0.5）和颜色。
in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 uv;
out vec4 vertexColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    uv = UV0;
    vertexColor = Color;
}
