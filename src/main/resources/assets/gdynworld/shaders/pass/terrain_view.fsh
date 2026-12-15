#version 150
uniform sampler2D atlas;
uniform sampler2D glowMask;
uniform vec3 emission;
uniform bool transparent;
in vec2 uv;
in vec4 tint;
out vec4 result;
out vec4 bloomColor;
void main() {
    vec4 c=texture(atlas,uv);
    float a=transparent?c.a*tint.a:1.0;
    if(!transparent && c.a<0.5) discard;
    vec3 glow=vec3(0);
    if(any(greaterThan(emission,vec3(0)))) glow=texture(glowMask,uv).rgb*emission;
    result=vec4(c.rgb*tint.rgb+glow,a);
    bloomColor=vec4(glow,a);
}
