#version 150

// 一个框的参数跟着顶点走，很多框一次画。颜色是 0xAARRGGBB 原样的整数。
in vec3 Position;
in vec4 BoxShape;   // 宽、高、四周多出来的、界面放大几倍
in vec4 BoxRadii;   // 左上、右上、右下、左下
in vec4 BoxEdge;    // 描边宽、阴影偏移、阴影多宽
in vec4 BoxMix;     // 透明度、横着渐变、玻璃、折射
in uvec4 BoxColors; // 填充、填充末端、描边、阴影

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 localPos;
flat out vec4 Shape;
flat out vec4 Radii;
flat out vec4 Edge;
flat out vec4 Mix;
flat out vec4 FillColor;
flat out vec4 FillColorEnd;
flat out vec4 BorderColor;
flat out vec4 ShadowColor;

vec4 color(uint c) { return vec4((c >> 16) & 255u, (c >> 8) & 255u, c & 255u, c >> 24) / 255.0; }

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    int corner = gl_VertexID & 3;
    localPos = vec2(corner == 0 || corner == 3 ? 0.0 : BoxShape.x + BoxShape.z * 2.0, corner < 2 ? BoxShape.y + BoxShape.z * 2.0 : 0.0);
    Shape = BoxShape;
    Radii = BoxRadii;
    Edge = BoxEdge;
    Mix = BoxMix;
    FillColor = color(BoxColors.x);
    FillColorEnd = color(BoxColors.y);
    BorderColor = color(BoxColors.z);
    ShadowColor = color(BoxColors.w);
}
