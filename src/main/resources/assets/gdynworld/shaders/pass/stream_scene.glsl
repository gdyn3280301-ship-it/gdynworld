uniform sampler2D StreamScene;
uniform bool HasScene;
// Offsets in framebuffer pixels, positive y points up.
vec3 streamScene(vec2 offset) {
    if (!HasScene) return vec3(0);
    vec2 size = vec2(textureSize(StreamScene,0));
    vec2 p = clamp(gl_FragCoord.xy+offset,vec2(.5),size-.5);
    return textureLod(StreamScene,p/size,0.0).rgb;
}
