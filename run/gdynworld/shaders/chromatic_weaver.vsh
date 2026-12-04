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
out vec2 fx;
out vec3 surfaceNormal;
out vec3 viewDirection;
out vec3 lightColor;

void main() {
    fx = vec2(UV1) / 1000.0;
    float time = GameTime * 1200.0;
    vec3 localNormal = Normal / max(length(Normal), 0.0001);

    // 高潮阶段才让表面轻微膨动。形变贴着各个骨骼当前变换后的法线。
    float finale = step(2.0, fx.y);
    float envelope = sin(clamp(fx.x, 0.0, 1.0) * 3.14159);
    float ripple = sin(dot(UV0, vec2(38.0, 57.0)) - time * 8.0);
    vec3 expanded = Position + localNormal * (0.018 + ripple * 0.014) * envelope * finale;
    vec4 view = ModelViewMat * vec4(expanded, 1.0);

    gl_Position = ProjMat * view;
    skinUv = UV0;
    tint = Color;
    surfaceNormal = mat3(ModelViewMat) * localNormal;
    viewDirection = -view.xyz;
    lightColor = texelFetch(Sampler2, clamp(UV2 / 16, ivec2(0), ivec2(15)), 0).rgb;
}
