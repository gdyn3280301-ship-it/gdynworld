#version 150
in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Offsets;
uniform vec2 Playback;
out vec4 vertexColor;

void main() {
    ivec2 size = textureSize(Offsets,0);
    vec3 offset = vec3(0);
    if (gl_VertexID < size.x) {
        float f = mod(Playback.x,float(size.y));
        int row = int(f);
        vec3 a = texelFetch(Offsets,ivec2(gl_VertexID,row),0).rgb;
        vec3 b = texelFetch(Offsets,ivec2(gl_VertexID,(row+1)%size.y),0).rgb;
        offset = (mix(a,b,fract(f))*255.0-128.0)*(Playback.y/127.0);
    }
    gl_Position = ProjMat*ModelViewMat*vec4(Position+offset,1.0);
    vertexColor = Color;
}
