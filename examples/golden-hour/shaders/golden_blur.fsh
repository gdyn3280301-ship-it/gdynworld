#version 150
uniform sampler2D Source;
uniform vec2 TargetSize;
uniform vec4 Params;   // xy = blur step in source pixels
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec2 stepUV = Params.xy / vec2(textureSize(Source, 0));
    vec3 sum = texture(Source, uv).rgb * 0.227027;
    vec2 a = stepUV * 1.384615;
    vec2 b = stepUV * 3.230769;
    sum += (texture(Source, uv + a).rgb + texture(Source, uv - a).rgb) * 0.316216;
    sum += (texture(Source, uv + b).rgb + texture(Source, uv - b).rgb) * 0.070270;
    fragColor = vec4(sum, 1.0);
}
