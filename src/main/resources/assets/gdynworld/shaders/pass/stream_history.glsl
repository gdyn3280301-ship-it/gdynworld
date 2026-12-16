// Read only the previous fixed step. Signal is cleared for every invocation.
uniform samplerBuffer PreviousStream;
out vec4 NextSignal;
vec4 StreamSignal = vec4(0.0);

int streamCount() { return textureSize(PreviousStream)/3; }

vec4 previousRecord(int index,int lane) {
    if (index < 0 || index >= streamCount() || lane < 0 || lane > 2) return vec4(0.0);
    return texelFetch(PreviousStream,index*3+lane);
}

vec4 previousA(int index) { return previousRecord(index,0); }
vec4 previousB(int index) { return previousRecord(index,1); }
vec4 previousSignal(int index) { return previousRecord(index,2); }
