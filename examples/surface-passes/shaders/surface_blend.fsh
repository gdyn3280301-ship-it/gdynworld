#version 150
uniform sampler2D SceneSampler;
uniform sampler2D LayerSampler;
uniform vec4 Params;
in float strength;
out vec4 fragColor;

void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 scene=texelFetch(SceneSampler,pixel,0);
    vec4 layer=texture(LayerSampler,gl_FragCoord.xy / vec2(textureSize(SceneSampler,0)));
    fragColor=vec4(mix(scene.rgb,layer.rgb,clamp(strength*Params.x,0.0,1.0)),scene.a);
}
