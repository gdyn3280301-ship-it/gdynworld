package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.MeshFx;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import static org.lwjgl.opengl.GL32C.*;

final class MeshFxCheck {
    static void check() throws Exception {
        var fx=new MeshFx(Vec3.ZERO,4);
        var quad=new Mesh().quad(Vec3.ZERO,new Vec3(1,0,0),new Vec3(1,1,0),new Vec3(0,1,0),-1);
        assert fx.particle(quad,Vec3.ZERO,1,-1);
        assert !fx.frame(Vec3.ZERO,Vec3.ZERO,Vec3.ZERO,4,4,16,-1);
        assert fx.frame(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0),4,4,15,-1);
        assert fx.triangles()==4 && !fx.particle(quad,Vec3.ZERO,1,-1);
        for(String effect:new String[]{"mesh_vat","mesh_atlas","mesh_color","swarm"}) {
            int p=glCreateProgram();
            var dir=Path.of("src/main/resources/assets/gdynworld/shaders/core");
            var json=com.google.gson.JsonParser.parseString(Files.readString(dir.resolve(effect+".json"))).getAsJsonObject();
            for(String stage:new String[]{"vertex","fragment"}) {
                boolean vertex=stage.equals("vertex");
                String file=json.get(stage).getAsString().split(":")[1]+(vertex?".vsh":".fsh");
                int s=glCreateShader(vertex?GL_VERTEX_SHADER:GL_FRAGMENT_SHADER);
                glShaderSource(s,Files.readString(dir.resolve(file)).replace("#moj_import <gdynworld:effect_blocks.glsl>",
                        Files.readString(dir.resolve("../include/effect_blocks.glsl"))));
                glCompileShader(s);
                if(glGetShaderi(s,GL_COMPILE_STATUS)==0) throw new AssertionError(glGetShaderInfoLog(s));
                glAttachShader(p,s);
                glDeleteShader(s);
            }
            glLinkProgram(p);
            if(glGetProgrami(p,GL_LINK_STATUS)==0) throw new AssertionError(glGetProgramInfoLog(p));
            for(String key:new String[]{"samplers","uniforms"})
                for(var u:json.getAsJsonArray(key))
                    assert glGetUniformLocation(p,u.getAsJsonObject().get("name").getAsString())>=0;
            if(effect.equals("swarm")) swarm(p);
            glDeleteProgram(p);
        }
        System.out.println("PASS mesh batches, frame bounds, shader linking and uniforms");
    }

    static void swarm(int p) {
        int previous=glGetInteger(GL_CURRENT_PROGRAM);
        int vao=glGenVertexArrays();
        glBindVertexArray(vao);
        glUseProgram(p);
        for(String key:new String[]{"ModelViewMat","ProjMat"})
            glUniformMatrix4fv(glGetUniformLocation(p,key),false,new org.joml.Matrix4f().get(new float[16]));
        glUniform1f(glGetUniformLocation(p,"EffectRadius"),.75f);
        glUniform4f(glGetUniformLocation(p,"Tint"),1,1,1,1);
        glUniform4f(glGetUniformLocation(p,"Params"),256,.05f,.4f,3);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        int[] last=null;
        for(float time:new float[]{0,.25f,1}) {
            glClear(GL_COLOR_BUFFER_BIT);
            glUniform1f(glGetUniformLocation(p,"Time"),time);
            glUniform1f(glGetUniformLocation(p,"Progress"),time);
            glDrawArraysInstanced(GL_TRIANGLES,0,6,256);
            int[] pixels=new int[4096];
            glReadPixels(0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            int lit=0;
            for(int pixel:pixels) if((pixel&255)>0) lit++;
            assert time==1?lit==0:lit>100;
            assert !java.util.Arrays.equals(last,pixels);
            last=pixels;
        }
        glUniform4f(glGetUniformLocation(p,"Params"),256,.05f,-1,0);
        glUniform1f(glGetUniformLocation(p,"Progress"),0);
        glUniform3f(glGetUniformLocation(p,"GridCenter"),4.5f,3.25f,4.5f);
        float[] floor=new float[16];
        java.util.Arrays.fill(floor,0x104104); // y=2 in all four columns
        for(int mode=0;mode<3;mode++) {
            glClear(GL_COLOR_BUFFER_BIT);
            if(mode==1) glUniformMatrix4fv(glGetUniformLocation(p,"BlockMask"),false,floor);
            if(mode==2) glUniform4f(glGetUniformLocation(p,"Params"),256,.05f,-1,.9f);
            glDrawArraysInstanced(GL_TRIANGLES,0,6,256);
            int[] pixels=new int[4096];
            glReadPixels(0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            int below=0;
            for(int j=0;j<24*64;j++) if((pixels[j]&255)>0) below++;
            assert mode==0?below>0:below==0:below;
            assert java.util.Arrays.stream(pixels).anyMatch(pixel -> (pixel&255)>0);
            assert !java.util.Arrays.equals(last,pixels);
            last=pixels;
        }
        glDisable(GL_BLEND);
        glDeleteVertexArrays(vao);
        glUseProgram(previous);
        assert glGetError()==0;
        System.out.println("PASS instanced swarm, motion, fade, floor collision and restitution");
    }
}
