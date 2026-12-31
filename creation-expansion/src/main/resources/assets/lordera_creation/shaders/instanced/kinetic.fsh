#version 150
uniform sampler2D Atlas;
uniform int Textured;
uniform vec2 FogRange;
uniform vec4 FogColor;
in vec2 uv;
in vec4 tint;
in float depth;
out vec4 result;
void main() {
    vec4 color = tint;
    if (Textured!=0) color *= texture(Atlas,uv);
    if (color.a < 0.1) discard;
    float fog = smoothstep(FogRange.x,max(FogRange.y,FogRange.x+0.001),depth);
    result = vec4(mix(color.rgb,FogColor.rgb,fog*FogColor.a),color.a);
}
