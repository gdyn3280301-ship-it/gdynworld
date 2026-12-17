#version 150

in vec4 vertexColor;
in vec2 uv;
in vec4 lightColor;
in vec3 normal;
uniform sampler2D Sampler0;
uniform float GameTime;
out vec4 fragColor;

void main() {
    vec4 skin = texture(Sampler0, uv);
    if (skin.a < 0.5) discard;
    float time = GameTime * 1200.0;
    float value = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    float edge = pow(1.0 - abs(normalize(normal).z), 2.1);
    float vein = sin(uv.x * 48.0 + uv.y * 32.0 - time * 2.3 + sin(uv.y * 31.0 + time * 1.4) * 2.0);
    float scar = smoothstep(0.79, 0.99, vein);
    vec3 charcoal = vec3(0.043, 0.016, 0.031) * (0.65 + value * 1.25);
    vec3 red = vec3(0.75, 0.035, 0.14);
    vec3 color = mix(charcoal * (0.69 + lightColor.rgb * 0.31), red, 0.12 + edge * 0.45 + scar * 0.33);
    fragColor = vec4(color, clamp(0.36 + 0.15 * edge + 0.09 * scar, 0.0, 0.62));
}
