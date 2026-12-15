uniform sampler2D MaterialSampler;
uniform sampler2D MaterialDepth;
uniform int UseMaterial;

// Main depth may include a nearer object drawn after the model pass.
bool materialVisible(ivec2 pixel,float z) {
    if(UseMaterial==0) return false;
    float stored=texelFetch(MaterialDepth,pixel,0).r;
    return stored<1.0 && abs(stored-z)<=1.5/16777215.0;
}
