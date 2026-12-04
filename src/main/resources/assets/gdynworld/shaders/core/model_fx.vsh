#version 150

// 领主纪元模型着色器共用的顶点着色器（实体格式 NEW_ENTITY）。
// 每个 NPC 的进度和参数放在 UV1（原版的受击叠色坐标）里：UV1.x / 1000 = 进度（0~1），UV1.y / 1000 = 参数，
// 所以几百个 NPC 用同一种效果也能一次提交（不用每个单独设 uniform）。
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vertexColor;
out vec2 uv;
out vec4 lightColor;
out vec3 normal;
out vec2 fx;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
    uv = UV0;
    lightColor = texelFetch(Sampler2, UV2 / 16, 0);
    normal = normalize(mat3(ModelViewMat) * Normal);
    fx = vec2(UV1) / 1000.0;
}
