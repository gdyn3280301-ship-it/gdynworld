#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float GameTime;

out vec2 skinUv;
out vec4 tint;
out vec3 lightColor;
out vec3 facing;
out vec3 viewDirection;
out float avatar;

void main() {
    float time = GameTime * 1200.0;
    vec3 n = normalize(Normal);
    // 同一空间位置的顶点获得相同的位移，相邻的面和 UV 接缝不会被分别顶开。
    float shear = Position.y * 4.4 + sin(Position.z * 1.6 - time * 1.17) - time * 2.6;
    float fold = Position.x * 4.1 + Position.y * 5.4 + time * 2.1;
    vec3 bend = vec3(0.048 * sin(shear) + 0.011 * sin(fold * 1.8),
            0.023 * sin(fold - Position.z * 2.0),
            0.042 * cos(shear + Position.x * 1.9));
    avatar = clamp(float(UV1.y) / 1000.0, 0.0, 1.0);
    vec4 view = ModelViewMat * vec4(Position + bend * mix(1.0, 2.12, avatar), 1.0);
    gl_Position = ProjMat * view;
    skinUv = UV0;
    tint = Color;
    facing = mat3(ModelViewMat) * n;
    viewDirection = -view.xyz;
    lightColor = texelFetch(Sampler2, clamp(UV2 / 16, ivec2(0), ivec2(15)), 0).rgb;
}
