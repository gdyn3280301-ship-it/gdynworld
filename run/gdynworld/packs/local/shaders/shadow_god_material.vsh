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
out vec2 skinUv;
out vec3 lightColor;
out vec3 normal;
out vec3 viewDirection;
out float dive;

void main() {
    float progress = float(UV1.x) / 1000.0;
    dive = step(500.0, float(UV1.y)) * smoothstep(0.02, 0.26, progress)
            * (1.0 - smoothstep(0.822, 0.99, progress));
    vec4 view = ModelViewMat * vec4(Position - vec3(0.0, 0.40 * dive, 0.0), 1.0);
    gl_Position = ProjMat * view;
    skinUv = UV0;
    lightColor = texelFetch(Sampler2, clamp(UV2 / 16, ivec2(0), ivec2(15)), 0).rgb;
    normal = normalize(mat3(ModelViewMat) * Normal);
    viewDirection = -view.xyz;
}
