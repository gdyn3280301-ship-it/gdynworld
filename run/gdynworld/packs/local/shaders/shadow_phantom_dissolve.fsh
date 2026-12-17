#version 150

in vec4 vertexColor;
in vec2 uv;
in vec4 lightColor;
in vec3 normal;
in vec2 fx;
uniform sampler2D Sampler0;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(112.9, 271.1))) * 43758.5453); }

void main() {
    if (texture(Sampler0, uv).a < 0.5) discard;
    float age = clamp(fx.x, 0.0, 1.0);
    float breakup = hash(floor(uv * 200.0)) * 0.70 + hash(floor(uv * 44.0)) * 0.30;
    float boundary = breakup - age * 1.12;
    if (boundary <= 0.0) discard;
    float ember = (1.0 - smoothstep(0.04, 0.23, boundary)) * smoothstep(0.01, 0.20, age);
    float silhouette = pow(1.0 - abs(normalize(normal).z), 1.9);
    vec3 smoke = vec3(0.052, 0.017, 0.037);
    vec3 glow = vec3(0.85, 0.047, 0.17);
    vec3 color = mix(smoke, glow, max(0.73 * ember, 0.32 * silhouette));
    fragColor = vec4(color, (0.67 + 0.29 * ember) * (1.0 - smoothstep(0.70, 1.0, age)));
}
