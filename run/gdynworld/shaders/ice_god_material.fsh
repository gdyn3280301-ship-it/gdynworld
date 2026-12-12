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
    float rim = pow(1.0 - abs(clamp(dot(normalize(normal), normalize(viewDirection)), -1.0, 1.0)), 2.0);
    float crack = sin(skinUv.x * 30.0 + skinUv.y * 26.0 + sin(skinUv.y * 33.0 - time * 1.3) * 1.9 - time * 1.6);
    float seam = smoothstep(0.78, 0.99, crack);
    float breath = 0.72 + 0.28 * sin(time * 1.0);
    float speck = hash(floor(skinUv * 180.0));
    float skinLight = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 frost = vec3(0.55, 0.82, 0.98) * (0.6 + skinLight);
    vec3 pale = vec3(0.86, 0.95, 1.0);
    vec3 edge = pale * (rim * 0.8 + seam * 0.55 + speck * 0.06) * breath;
    vec3 color = frost * (0.6 + 0.4 * lightColor) + edge;
    fragColor = vec4(color, clamp(0.78 + rim * 0.2, 0.0, 1.0));
}
