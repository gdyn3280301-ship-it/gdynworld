#version 150
uniform sampler2D SceneSampler;
uniform sampler2D Velocity;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv=gl_FragCoord.xy/TargetSize;
    vec4 scene=texture(SceneSampler,uv);
    ivec2 p=ivec2(uv*vec2(textureSize(Velocity,0)));
    vec2 velocity=texelFetch(Velocity,p,0).rg;
    float magnitude=length(velocity*TargetSize);
    vec3 color=vec3(.5+.5*velocity/max(length(velocity),1e-6),.82);
    float amount=velocity.x>1.0 ? 0.0 : .8*smoothstep(.15,5.0,magnitude);
    fragColor=vec4(mix(scene.rgb,color,amount*strength),scene.a);
}
