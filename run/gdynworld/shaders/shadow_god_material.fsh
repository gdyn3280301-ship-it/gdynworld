#version 150

in vec2 skinUv;
in vec3 lightColor;
in vec3 normal;
in vec3 viewDirection;
in float dive;
uniform sampler2D Sampler0;
uniform float GameTime;
out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(157.7, 266.3))) * 43758.5453); }

void main() {
    vec4 skin = texture(Sampler0, skinUv);
    if (skin.a < 0.5) discard;
    float time = GameTime * 1200.0;
    float edge = pow(1.0 - abs(clamp(dot(normalize(normal), normalize(viewDirection)), -1.0, 1.0)), 2.6);
    float groove = sin(skinUv.x * 31.0 + skinUv.y * 28.0 + sin(skinUv.y * 33.0 - time * 1.7) * 2.5 - time * 2.3);
    float seam = smoothstep(0.77, 0.98, groove);
    float speck = hash(floor(skinUv * 192.0));
    if (dive >= 0.999 || speck < dive * 0.94) discard;
    float embers = max(edge * 0.62, seam * 0.51) * (0.74 + 0.26 * sin(time * 2.0 + speck));
    float skinLight = dot(skin.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 dusk = vec3(0.04, 0.026, 0.035) * (0.75 + skinLight);
    vec3 blood = vec3(0.80, 0.035, 0.10);
    vec3 color = mix(dusk * (0.76 + 0.24 * lightColor), blood, embers + 0.23 * dive);
    fragColor = vec4(color, clamp(0.70 + edge * 0.24 + dive * 0.25, 0.0, 1.0));
}
