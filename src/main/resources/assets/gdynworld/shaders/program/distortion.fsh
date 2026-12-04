#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform vec2 Center;
uniform float Radius;
uniform float WavePixels;
uniform float Frequency;
uniform float Phase;
uniform float Twist;
uniform float ChromaticPixels;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    // 按像素计算半径，宽屏下也保持圆形。
    vec2 pixelOffset = (texCoord - Center) * InSize;
    float distanceFromCenter = length(pixelOffset);
    if (Radius <= 0.0 || distanceFromCenter >= Radius) {
        fragColor = texture(DiffuseSampler, texCoord);
        return;
    }

    float normalizedDistance = distanceFromCenter / Radius;
    float falloff = 1.0 - smoothstep(0.12, 1.0, normalizedDistance);
    vec2 direction = pixelOffset / max(distanceFromCenter, 1.0);
    float wave = sin(normalizedDistance * Frequency * 6.2831853 - Phase);
    float angle = Twist * falloff;
    float c = cos(angle);
    float s = sin(angle);
    vec2 rotated = vec2(c * pixelOffset.x - s * pixelOffset.y, s * pixelOffset.x + c * pixelOffset.y);
    vec2 sampleCoord = Center + (rotated + direction * wave * WavePixels * falloff) / InSize;

    vec2 halfPixel = 0.5 / InSize;
    vec2 upperBound = vec2(1.0) - halfPixel;
    vec4 color = texture(DiffuseSampler, clamp(sampleCoord, halfPixel, upperBound));
    if (ChromaticPixels != 0.0) {
        vec2 shift = direction * ChromaticPixels * falloff / InSize;
        color.r = texture(DiffuseSampler, clamp(sampleCoord + shift, halfPixel, upperBound)).r;
        color.b = texture(DiffuseSampler, clamp(sampleCoord - shift, halfPixel, upperBound)).b;
    }
    fragColor = color;
}
