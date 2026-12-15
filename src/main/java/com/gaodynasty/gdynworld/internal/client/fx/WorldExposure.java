package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.opengl.GL32C.*;

/** The scene stays on the GPU. A single blended float texel stores the adapted exposure. */
final class WorldExposure {
    private static int hdr, meter, target, program, vao, width, height;
    private static long last;

    static int prepare(int w,int h) {
        if(hdr!=0 && width==w && height==h) return hdr;
        release();
        try(var state=new PassState()) {
            width=w;
            height=h;
            program=PassState.program("""
                #version 150
                void main() {
                    vec2 q=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
                    gl_Position=vec4(q*2.0-1.0,0,1);
                }
                ""","""
                #version 150
                uniform sampler2D scene, exposure;
                uniform float adaptation;
                uniform int measure;
                out vec4 result;
                void main() {
                    if(measure!=0) {
                        float logY=0.0;
                        for(int y=0;y<8;y++) for(int x=0;x<12;x++) {
                            vec2 uv=(vec2(x,y)+0.5)/vec2(12,8);
                            vec3 c=max(vec3(0),textureLod(scene,uv,0.0).rgb);
                            float l=dot(c*c,vec3(0.2126,0.7152,0.0722));
                            logY+=log2(clamp(l,0.006,4.0));
                        }
                        float gain=clamp(exp2((-2.7-logY/96.0)*0.27),0.72,1.55);
                        result=vec4(gain,0,0,adaptation);
                        return;
                    }
                    vec4 src=texelFetch(scene,ivec2(gl_FragCoord.xy),0);
                    vec3 c=max(src.rgb,vec3(0))*texelFetch(exposure,ivec2(0),0).r;
                    float peak=max(c.r,max(c.g,c.b));
                    if(peak>0.76) c*=(1.0-0.24*exp((0.76-peak)/0.24))/peak;
                    result=vec4(c,src.a);
                }
                """);
            vao=glGenVertexArrays();
            hdr=PassState.texture(GL_RGBA16F,w,h);
            meter=PassState.texture(GL_R16F,1,1);
            target=glGenFramebuffers();
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
            PassState.attach(GL_COLOR_ATTACHMENT0,meter);
            PassState.check();
            glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
            return hdr;
        } catch(RuntimeException e) { release(); throw e; }
    }

    static void resolve(int destination,boolean auto,long now) {
        try(var state=new PassState()) {
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindTexture(GL_TEXTURE_2D,hdr);
            glUniform1i(glGetUniformLocation(program,"scene"),0);
            glUniform1i(glGetUniformLocation(program,"exposure"),1);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D,0);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
            glViewport(0,0,1,1);
            if(auto) {
                double dt=Math.clamp((now-last)*1e-9,0,0.15);
                float amount=last==0?1:(float)-Math.expm1(-dt*1.8);
                glUniform1f(glGetUniformLocation(program,"adaptation"),amount);
                glUniform1i(glGetUniformLocation(program,"measure"),1);
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
                glDrawArrays(GL_TRIANGLES,0,3);
                RenderProfile.draw();
                glDisable(GL_BLEND);
                last=now;
            } else {
                glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
                last=0;
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,destination);
            glViewport(0,0,width,height);
            glBindTexture(GL_TEXTURE_2D,meter);
            glUniform1i(glGetUniformLocation(program,"measure"),0);
            glDrawArrays(GL_TRIANGLES,0,3);
            RenderProfile.draw();
        }
    }

    static long bytes() { return hdr==0?0:8L*width*height+2; }

    static void release() {
        if(program!=0) glDeleteProgram(program);
        if(vao!=0) glDeleteVertexArrays(vao);
        glDeleteFramebuffers(target);
        glDeleteTextures(hdr);
        glDeleteTextures(meter);
        program=vao=target=hdr=meter=0;
        last=0;
    }
}
