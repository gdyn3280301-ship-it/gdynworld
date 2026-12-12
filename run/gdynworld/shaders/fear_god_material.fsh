#version 150

in vec2 skinUv;
in vec3 lightColor;
in vec3 normal;
in vec3 viewDirection;
uniform sampler2D Sampler0;
uniform float GameTime;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(157.7, 266.3))) * 43758.5453); }

void main() {
    vec4 skin = texture(Sampler0, skinUv);
    if (skin.a < 0.5) discard;
    float time = GameTime * 1200.0;
    float rim = pow(1.0 - abs(clamp(dot(normalize(normal), normalize(viewDirection)), -1.0, 1.0)), 2.4);
    float crack = sin(skinUv.x * 38.0 + skinUv.y * 31.0 + sin(skinUv.y * 40.0 - time * 1.5) * 2.1 - time * 1.9);
    float seam = smoothstep(0.80, 0.99, crack);
    float breath = 0.70 + 0.30 * sin(time * 1.1);
    float speck = hash(floor(skinUv * 160.0));
    float skinLight = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 voidCol = vec3(0.015, 0.04, 0.055) * (0.6 + skinLight);
    vec3 cyan = vec3(0.42, 0.88, 0.84);
    vec3 edge = cyan * (rim * 0.7 + seam * 0.5 + speck * 0.06) * breath;
    vec3 color = voidCol * (0.72 + 0.28 * lightColor) + edge;
    fragColor = vec4(color, clamp(0.82 + rim * 0.16, 0.0, 1.0));
}
