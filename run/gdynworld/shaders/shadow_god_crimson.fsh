#version 150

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
    float band = sin(uv.x * 71.0 + uv.y * 31.0 - time * 2.8 + 1.9 * sin(uv.y * 45.0 + time * 1.4));
    float trace = smoothstep(0.78, 0.99, band);
    float rim = pow(1.0 - abs(normalize(normal).z), 2.3);
    float skinValue = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 driedBlood = vec3(0.22, 0.014, 0.037) * (0.68 + skinValue * 0.44);
    vec3 freshBlood = vec3(0.78, 0.033, 0.078);
    float glow = clamp(rim * 0.36 + trace * 0.31, 0.0, 1.0);
    vec3 color = mix(driedBlood * (0.73 + 0.27 * lightColor.rgb), freshBlood, glow);
    fragColor = vec4(color, 0.83 + 0.11 * rim);
}
