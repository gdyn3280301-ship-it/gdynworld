package com.gaodynasty.gdynworld.internal.client.fx;

import java.nio.file.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

public final class SceneCheck {
    public static void useShaderFiles() {
        PassState.resources=path->Files.readString(Path.of("src/main/resources/assets/gdynworld/shaders/pass",path));
    }

    public static void main(String[] args) throws Exception {
        useShaderFiles();
        if(!glfwInit()) throw new AssertionError();
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,2);
        glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
        long win=glfwCreateWindow(32,32,"Scene",0,0);
        glfwMakeContextCurrent(win);
        org.lwjgl.opengl.GL.createCapabilities();
        System.out.println(glGetString(GL_RENDERER));
        for(int format:new int[]{GL_DEPTH_COMPONENT24,GL_DEPTH32F_STENCIL8,GL_DEPTH24_STENCIL8})
            check(format);
        for(String name:new String[]{"point_light","projected_decal","soft_particle","color_grade","depth_focus","surface_post","reflections","volume_mist","energy_field","volume_light","surface_mix","surface_copy","surface_blend"}) link(name);
        reuse();
        exposure();
        int terrain=PassState.program("terrain_view","terrain_view");
        var original=PassState.resources;
        PassState.resources=path->path.endsWith(".fsh")?"#version 150\\ninvalid":original.read(path);
        int fallback=PassState.program("terrain_view","terrain_view");
        assert glGetProgrami(fallback,GL_LINK_STATUS)==GL_TRUE;
        glDeleteProgram(fallback);
        PassState.resources=path->path.endsWith(".fsh")?"#version 150\nuniform float marker; out vec4 result; void main(){result=vec4(marker);}":original.read(path);
        int updated=PassState.program("terrain_view","terrain_view");
        assert glGetUniformLocation(updated,"marker")>=0;
        glDeleteProgram(updated);
        PassState.resources=original;
        PassState.forgetSources();
        System.out.println("PASS shader override, broken source rollback and recovery");
        assert glGetAttribLocation(terrain,"Position")==0 && glGetAttribLocation(terrain,"UV0")==2;
        camera(terrain);
        overlay(terrain,false);
        overlay(terrain,true);
        glDeleteProgram(terrain);
        link("world_view");
        glfwDestroyWindow(win);
        glfwTerminate();
    }

    private static void overlay(int program,boolean sun) {
        var terrain=new TerrainViews.Target();
        try(var state=new PassState(); var mesh=new ViewMesh()) {
            int tex=PassState.texture(GL_RGBA8,1,1);
            glTexSubImage2D(GL_TEXTURE_2D,0,0,0,1,1,GL_RGBA,GL_FLOAT,new float[]{1,1,1,1});
            terrain.bind(32,sun);
            glClearBufferfv(GL_DEPTH,0,new float[]{.6f});
            int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            for(int frame=0;frame<3;frame++) {
                mesh.reset();
                float x=frame==1?.6f:0, z=frame==2?.8f:-.4f;
                mesh.addVertex(x-.25f,-.25f,z);
                mesh.addVertex(x+.25f,-.25f,z);
                mesh.addVertex(x+.25f,.25f,z);
                mesh.addVertex(x-.25f,.25f,z);
                mesh.commit(tex);
                assert mesh.fits(65532,255) && !mesh.fits(65533,1) && !mesh.fits(4,256);
                mesh.addVertex(0,0,0);
                mesh.rollback();
                int array=glGetInteger(GL_ARRAY_BUFFER_BINDING);
                var dynamic=TerrainViews.overlay(terrain,new org.joml.Matrix4f(),sun,mesh,program,false);
                assert glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)==terrain.id;
                assert glGetInteger(GL_READ_FRAMEBUFFER_BINDING)==read;
                assert glGetInteger(GL_ARRAY_BUFFER_BINDING)==array;
                glBindFramebuffer(GL_READ_FRAMEBUFFER,dynamic.id);
                float[] depth=new float[1];
                glReadPixels(16,16,1,1,GL_DEPTH_COMPONENT,GL_FLOAT,depth);
                assert Math.abs(depth[0]-(frame==0?.3f:.6f))<.001f:depth[0];
                if(!sun) {
                    int[] px=new int[1];
                    glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,px);
                    assert frame==0?(px[0]&255)==255:(px[0]&255)<130;
                }
                glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            }
            if(!sun) {
                mesh.reset();
                // Submit near glass before far glass and opaque geometry to check ordering.
                layer(mesh,tex,-.8f,0x80ff0000,true,1,0);
                layer(mesh,tex,-.6f,0x8000ff00,true,4,0);
                layer(mesh,tex,-.4f,0xff000000,false,9,0xff0000ff);
                layer(mesh,tex,.8f,0xffffffff,true,16,0);
                var target=TerrainViews.overlay(terrain,new org.joml.Matrix4f(),false,mesh,program,false);
                glBindFramebuffer(GL_READ_FRAMEBUFFER,target.id);
                float[] rgba=new float[4], depth=new float[1];
                glReadPixels(16,16,1,1,GL_RGBA,GL_FLOAT,rgba);
                glReadPixels(16,16,1,1,GL_DEPTH_COMPONENT,GL_FLOAT,depth);
                assert Math.abs(depth[0]-.3)<.001;
                assert Math.abs(rgba[0]-.5)<.01 && Math.abs(rgba[1]-.25)<.01 && Math.abs(rgba[2]-.25)<.01:
                        java.util.Arrays.toString(rgba);
                glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
                for(boolean blocked:new boolean[]{false,true}) {
                    mesh.reset();
                    layer(mesh,tex,-.4f,0xff000000,false,9,0xffff0000);
                    if(blocked) layer(mesh,tex,-.6f,0xff000000,false,4,0);
                    var lit=TerrainViews.overlay(terrain,new org.joml.Matrix4f(),false,mesh,program,true);
                    assert lit.bloom.bytes()>0;
                    glBindFramebuffer(GL_READ_FRAMEBUFFER,lit.id);
                    glReadPixels(23,16,1,1,GL_RGBA,GL_FLOAT,rgba);
                    assert blocked?rgba[0]<.45:rgba[0]>.47:rgba[0];
                    glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
                }
                System.out.println("PASS secondary bloom halo and occluded emitter");
                System.out.println("PASS secondary glow mask, sorted alpha, occlusion and depth preservation");
            }
            glDeleteTextures(tex);
            terrain.close();
        }
        assert glGetError()==0;
        System.out.println("PASS dynamic "+(sun?"shadow":"view")+" motion, occlusion and GL isolation");
    }

    private static void layer(ViewMesh mesh,int tex,float z,int color,boolean blend,double distance,int glow) {
        for(int i=0;i<4;i++) mesh.addVertex(i==1||i==2?.4f:-.4f,i<2?-.4f:.4f,z).setColor(color);
        mesh.commit(tex,blend,distance,tex,glow);
    }

    private static void reuse() {
        var cache=new ViewReuse();
        var area=new Object();
        var m=TerrainViews.cameraMatrix(10,20,60);
        cache.store(area,0,1,2,3,m,null);
        assert cache.reuse(area,49_999_999,1,2,3,m,null);
        assert !cache.reuse(area,50_000_000,1,2,3,m,null);
        assert !cache.reuse(new Object(),0,1,2,3,m,null);
        assert !cache.reuse(area,1,1.00001,2,3,m,null);
        assert !cache.reuse(area,1,1,2,3,TerrainViews.cameraMatrix(10,20,30),null);
        assert !cache.reuse(area,1,1,2,3,TerrainViews.cameraMatrix(12,20,60),null);
        var sun=new org.joml.Vector3f(.6f,.8f,0);
        m.setOrtho(-24,24,-24,24,-48,48).rotateX(.65f);
        cache.store(area,0,20000000,64,1,m,sun);
        var expected=m.transformPosition(new org.joml.Vector3f(1,2,3));
        var adjusted=new org.joml.Matrix4f();
        for(float movement:new float[]{.1f,.25f,.4f}) {
            assert cache.reuse(area,1,20000000.0+movement,64,1,adjusted,sun);
            var actual=adjusted.transformPosition(new org.joml.Vector3f(1-movement,2,3));
            assert actual.distance(expected)<1e-6f;
        }
        assert !cache.reuse(area,2,20000001,64,1,adjusted,sun);
        assert !cache.reuse(area,2,20000000,64,1,adjusted,new org.joml.Vector3f(0,1,0));
        cache.clear();
        assert !cache.reuse(area,2,20000000,64,1,adjusted,sun);
        System.out.println("PASS view cache expiry, pose, world and shadow reprojection");
    }

    private static void camera(int program) {
        int vao=glGenVertexArrays(),vbo=glGenBuffers(),atlas=glGenTextures();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,vbo);
        glBufferData(GL_ARRAY_BUFFER,new float[]{-.5f,-.5f,3,.5f,-.5f,3,-.5f,.5f,3,.5f,.5f,3},GL_STATIC_DRAW);
        glVertexAttribPointer(0,3,GL_FLOAT,false,0,0L);
        glEnableVertexAttribArray(0);
        glVertexAttrib4f(1,1,1,1,1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,atlas);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,1,1,0,GL_RGBA,GL_FLOAT,new float[]{1,1,1,1});
        glUseProgram(program);
        int normal=0;
        for(int i=0;i<4;i++) {
            var m=TerrainViews.cameraMatrix(i==2?180:0,i==3?60:0,i==1?25:75);
            glUniformMatrix4fv(glGetUniformLocation(program,"transform"),false,m.get(new float[16]));
            centerRed();
            int[] px=new int[1024];
            glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,px);
            int count=(int)java.util.Arrays.stream(px).filter(v->(v&255)>0).count();
            if(i==0) { normal=count; assert normal>0; }
            else if(i==1) assert count>normal*3;
            else assert count==0;
        }
        glUseProgram(0);
        glDeleteTextures(atlas);
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
        assert glGetError()==0;
        System.out.println("PASS terrain camera FOV, yaw and pitch");
    }

    private static void exposure() {
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glDisable(GL_BLEND);
        int texture=WorldExposure.prepare(32,32);
        int scene=glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER,scene);
        PassState.attach(GL_COLOR_ATTACHMENT0,texture);
        PassState.check();
        glClearBufferfv(GL_COLOR,0,new float[]{4,1,.5f,1});
        glEnable(GL_DEPTH_TEST);
        WorldExposure.resolve(0,false,100);
        assert glIsEnabled(GL_DEPTH_TEST) && glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)==scene;
        glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
        int[] px=new int[1];
        glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,px);
        assert (px[0]&255)>245 && Math.abs(((px[0]>>8)&255)-64)<3:Integer.toHexString(px[0]);
        glClearBufferfv(GL_COLOR,0,new float[]{.1f,.1f,.1f,1});
        WorldExposure.resolve(0,true,1_000_000_000L);
        glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,px);
        assert (px[0]&255)>34:(px[0]&255);
        glClearBufferfv(GL_COLOR,0,new float[]{.55f,.55f,.55f,1});
        int previous=256;
        for(int i=1;i<=15;i++) {
            WorldExposure.resolve(0,true,1_000_000_000L+i*100_000_000L);
            glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,px);
            int red=px[0]&255;
            assert red<=previous && (i>1 || red>170):red;
            previous=red;
        }
        assert previous<135:previous;
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glDeleteFramebuffers(scene);
        WorldExposure.release();
        glDisable(GL_DEPTH_TEST);
        assert glGetError()==0;
        System.out.println("PASS HDR ratios, adaptation over 15 frames, state restore");
    }

    private static void sunlight(int program) {
        glUniform1i(glGetUniformLocation(program,"SurfaceFlags"),4);
        glUniformMatrix4fv(glGetUniformLocation(program,"SunMatrix"),false,new org.joml.Matrix4f().get(new float[16]));
        glUniform3f(glGetUniformLocation(program,"SunDir"),0,.6f,.8f);
        glUniform1i(glGetUniformLocation(program,"ShadowMap"),2);
        float[] values=new float[1024];
        java.util.Arrays.fill(values,.6f);
        glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,values);
        int map=glGenTextures();
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,map);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        for(float depth:new float[]{.8f,.2f}) {
            java.util.Arrays.fill(values,depth);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,values);
            int red=centerRed();
            assert depth>.5f?red>250:red<175 && red>140:red;
        }
        glDeleteTextures(map);
        glActiveTexture(GL_TEXTURE0);
        System.out.println("PASS sun shadow depth comparison");
    }

    static int attach(int format,int attachment,int pixel,int type) {
        int tex=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,tex);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D,0,format,32,32,0,pixel,type,0L);
        glFramebufferTexture2D(GL_FRAMEBUFFER,attachment,GL_TEXTURE_2D,tex,0);
        return tex;
    }

    static void check(int format) {
        int main=glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER,main);
        int color=attach(GL_RGBA8,GL_COLOR_ATTACHMENT0,GL_RGBA,GL_UNSIGNED_BYTE);
        int dep=format==GL_DEPTH_COMPONENT24?attach(format,GL_DEPTH_ATTACHMENT,GL_DEPTH_COMPONENT,GL_FLOAT):
                attach(format,GL_DEPTH_STENCIL_ATTACHMENT,GL_DEPTH_STENCIL,
                        format==GL_DEPTH24_STENCIL8?GL_UNSIGNED_INT_24_8:GL_FLOAT_32_UNSIGNED_INT_24_8_REV);
        assert glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
        glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
        glClearBufferfv(GL_DEPTH,0,new float[]{0.25f});
        glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
        glViewport(0,0,32,32);
        assert SceneSnapshot.compatible(main,32,32);
        assert !SceneSnapshot.compatible(main+1,32,32);
        glEnable(GL_STENCIL_TEST);
        assert !SceneSnapshot.compatible(main,32,32);
        glDisable(GL_STENCIL_TEST);
        glViewport(0,0,16,16);
        assert !SceneSnapshot.compatible(main,32,32);
        glViewport(0,0,32,32);
        try(var snapshot=new SceneSnapshot()) {
            assert snapshot.copy(main,32,32,dep,GL_DEPTH_BUFFER_BIT);
            assert snapshot.color()==0;
            assert snapshot.copy(main,32,32,dep,GL_COLOR_BUFFER_BIT);
            assert glGetInteger(GL_TEXTURE_BINDING_2D)==dep;
            assert glGetInteger(GL_READ_FRAMEBUFFER_BINDING)==0;
            assert glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)==main;
            glClearBufferfv(GL_DEPTH,0,new float[]{0.75f});
            glClearBufferfv(GL_COLOR,0,new float[]{0,1,0,1});
            snapshot.invalidateColor();
            assert snapshot.copy(main,32,32,dep,GL_DEPTH_BUFFER_BIT|GL_COLOR_BUFFER_BIT);
            float[] result=new float[1024];
            glBindTexture(GL_TEXTURE_2D,snapshot.depth());
            glGetTexImage(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT,GL_FLOAT,result);
            assert Math.abs(result[0]-.25f)<1e-5f:result[0];
            snapshot.invalidate();
            assert snapshot.copy(main,32,32,dep,GL_DEPTH_BUFFER_BIT);
            glGetTexImage(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT,GL_FLOAT,result);
            assert Math.abs(result[0]-.75f)<1e-5f;
            glBindTexture(GL_TEXTURE_2D,snapshot.color());
            int[] pixels=new int[1024];
            glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            assert (pixels[0]&0xffff)==0xff00;
            assert snapshot.bytes()>0;
            snapshot.begin(true,System.nanoTime()+2_100_000_000L);
            assert snapshot.bytes()==0 && snapshot.color()==0 && snapshot.depth()==0;
            assert snapshot.copy(main,32,32,dep,GL_DEPTH_BUFFER_BIT);
            snapshot.begin(false,System.nanoTime());
            assert snapshot.bytes()==0;
        }
        glDeleteFramebuffers(main);
        glDeleteTextures(color);
        glDeleteTextures(dep);
        int error=glGetError();
        assert error==0:error;
        System.out.println("PASS target isolation, depth/color and invalidation "+format);
    }

    static void link(String name) throws Exception {
        var root=Path.of("src/main/resources/assets/gdynworld/shaders/core");
        var external=java.nio.file.Path.of("examples/ground-reflections/shaders");
        var descriptor=switch(name) {
            case "reflections" -> external;
            case "surface_mix","surface_copy","surface_blend" -> java.nio.file.Path.of("examples/surface-passes/shaders");
            case "volume_light" -> java.nio.file.Path.of("examples/volume-light/shaders");
            default -> root;
        };
        var json=com.google.gson.JsonParser.parseString(Files.readString(descriptor.resolve(name+".json"))).getAsJsonObject();
        int program=glCreateProgram();
        for(String stage:new String[]{"vertex","fragment"}) {
            boolean vertex=stage.equals("vertex");
            String file=json.get(stage).getAsString().split(":")[1]+(vertex?".vsh":".fsh");
            int shader=glCreateShader(vertex?GL_VERTEX_SHADER:GL_FRAGMENT_SHADER);
            var source=json.get(stage).getAsString().startsWith("server:")?descriptor:root;
            glShaderSource(shader,Files.readString(source.resolve(file)).replace("#moj_import <gdynworld:effect_blocks.glsl>",Files.readString(root.resolve("../include/effect_blocks.glsl"))).replace("#moj_import <gdynworld:effect_depth.glsl>",
                    Files.readString(root.resolve("../include/effect_depth.glsl")))
                    .replace("#moj_import <gdynworld:surface_sun.glsl>",Files.readString(root.resolve("../include/surface_sun.glsl")))
                    .replace("#moj_import <gdynworld:surface_contact.glsl>",Files.readString(root.resolve("../include/surface_contact.glsl")))
                    .replace("#moj_import \"world_cells.glsl\"",Files.readString(external.resolve("world_cells.glsl")))
                    .replace("#moj_import \"surface_filter.glsl\"",Files.readString(java.nio.file.Path.of("examples/surface-passes/shaders/surface_filter.glsl")))
                    .replace("#moj_import <gdynworld:effect_material.glsl>",Files.readString(root.resolve("../include/effect_material.glsl")))
                    .replace("#moj_import <gdynworld:model_light.glsl>",Files.readString(root.resolve("../include/model_light.glsl")))
                    .replace("#moj_import <gdynworld:effect_volume.glsl>",Files.readString(root.resolve("../include/effect_volume.glsl")))
                    .replace("#moj_import <gdynworld:effect_medium.glsl>",Files.readString(root.resolve("../include/effect_medium.glsl"))));
            glCompileShader(shader);
            if(glGetShaderi(shader,GL_COMPILE_STATUS)==0) throw new AssertionError(glGetShaderInfoLog(shader));
            glAttachShader(program,shader);
            glDeleteShader(shader);
        }
        glLinkProgram(program);
        if(glGetProgrami(program,GL_LINK_STATUS)==0) throw new AssertionError(glGetProgramInfoLog(program));
        for(String key:new String[]{"samplers","uniforms"})
            for(var u:json.getAsJsonArray(key))
                assert glGetUniformLocation(program,u.getAsJsonObject().get("name").getAsString())>=0;
        if(!name.equals("world_view")) pixels(program,name);
        glDeleteProgram(program);
        System.out.println("PASS "+name);
    }

    static void pixels(int program,String name) {
        glUseProgram(program);
        int vao=glGenVertexArrays(),buf=glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,buf);
        glBufferData(GL_ARRAY_BUFFER,new float[]{-1,-1,0,0,0, 1,-1,0,1,0, -1,1,0,0,1, 1,1,0,1,1},GL_STATIC_DRAW);
        for(String attr:new String[]{"Position","UV0"}) {
            int a=glGetAttribLocation(program,attr);
            if(a<0) continue;
            glEnableVertexAttribArray(a);
            glVertexAttribPointer(a,attr.equals("UV0")?2:3,GL_FLOAT,false,20,attr.equals("UV0")?12L:0L);
        }
        glVertexAttrib4f(glGetAttribLocation(program,"Color"),1,1,1,1);
        var view=new org.joml.Matrix4f();
        if(name.equals("projected_decal")) view.rotateX((float)Math.PI/2);
        var projection=new org.joml.Matrix4f().scale(1,1,-1);
        for(String u:new String[]{"ModelViewMat","ProjMat","InvViewMat","InvProjMat"}) {
            var m=u.contains("View")?view:projection;
            if(u.startsWith("Inv")) m=new org.joml.Matrix4f(m).invert();
            glUniformMatrix4fv(glGetUniformLocation(program,u),false,m.get(new float[16]));
        }
        glUniform3f(glGetUniformLocation(program,"Center"),0,0,.3f);
        glUniform1f(glGetUniformLocation(program,"EffectRadius"),1);
        int pattern=glGenTextures(),depth=glGenTextures();
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D,pattern);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,1,1,0,GL_RGBA,GL_FLOAT,new float[]{1,1,1,1});
        glUniform1i(glGetUniformLocation(program,"Pattern"),1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,depth);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        if(name.equals("surface_post")) {
            glUniform1i(glGetUniformLocation(program,"SurfaceFlags"),1);
            contact(program);
            sunlight(program);
        } else if(name.equals("reflections")) {
            glDisable(GL_BLEND);
            glUniform1i(glGetUniformLocation(program,"SceneSampler"),1);
            reflections(program);
        }
        else if(name.equals("color_grade") || name.equals("depth_focus")) post(program,name);
        else if(name.equals("volume_mist") || name.equals("energy_field")) medium(program,name);
        else if(name.equals("volume_light")) directedLight(program);
        else if(name.equals("surface_mix")) surfaceMix(program);
        else if(name.equals("surface_copy") || name.equals("surface_blend")) targetPixels(program,name.equals("surface_blend"));
        else world(program,name);
        assert glGetError()==0;
        glDisable(GL_BLEND);
        glDeleteTextures(pattern);
        glDeleteTextures(depth);
        glDeleteBuffers(buf);
        glDeleteVertexArrays(vao);
        glUseProgram(0);
    }

    private static void world(int program,String name) {
        boolean soft=name.equals("soft_particle");
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        for(boolean visible:new boolean[]{true,false}) {
            float[] data=new float[1024];
            java.util.Arrays.fill(data,soft?(visible?.85f:.5f):(visible?.5f:1f));
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,data);
            glClear(GL_COLOR_BUFFER_BIT);
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            int[] pixel=new int[1];
            glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
            int red=pixel[0]&255;
            assert visible?red>10:red==0:name+" "+visible+" red "+red;
            if(visible && name.equals("point_light")) {
                localMaterials(program);
                glUniform3f(glGetUniformLocation(program,"GridCenter"),4.5f,3.5f,4.1f);
                glUniform4f(glGetUniformLocation(program,"Params"),1,1,0,0);
                float[] grid=new float[16];
                grid[2*4+1]=1<<15; // (4,3,3), between the receiver and light
                int mask=glGetUniformLocation(program,"BlockMask");
                glUniformMatrix4fv(mask,false,grid);
                assert centerRed()==0;
                grid[9]=0;
                grid[10]=1<<3; // opaque source cell
                glUniformMatrix4fv(mask,false,grid);
                assert centerRed()==0;
                grid[10]=0;
                grid[9]=1<<14;
                glUniformMatrix4fv(mask,false,grid);
                assert centerRed()>10;
                glUniform4f(glGetUniformLocation(program,"Params"),1,0,0,0);
            }
        }
    }

    private static void localMaterials(int p) {
        int old=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        glUniform3f(glGetUniformLocation(p,"Center"),.03f,.03f,.2f);
        glUniform4f(glGetUniformLocation(p,"Params"),.5f,0,0,0);
        // Give the reconstructed view vector a positive Z component at depth 0.5.
        glUniformMatrix4fv(glGetUniformLocation(p,"InvViewMat"),false,
                new org.joml.Matrix4f().translation(0,0,-.45f).get(new float[16]));
        int plain=centerRed();
        PbrBuffer.begin(true,System.nanoTime());
        PbrBuffer.prepare(32,32);
        int target=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        glClearBufferfv(GL_DEPTH,0,new float[]{.5f});
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,PbrBuffer.materialTexture());
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D,PbrBuffer.depthTexture());
        glUniform1i(glGetUniformLocation(p,"MaterialSampler"),2);
        glUniform1i(glGetUniformLocation(p,"MaterialDepth"),3);
        glUniform1i(glGetUniformLocation(p,"UseMaterial"),1);
        int[] result=new int[4];
        for(int i=0;i<4;i++) {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
            float mr=(i==0?255:i==1?65535:255*256+90)/65535f;
            glClearBufferfv(GL_COLOR,0,new float[]{.5f,.5f,mr,(19*2048+38*32+19)/65535f});
            if(i==3) glClearBufferfv(GL_DEPTH,0,new float[]{.7f});
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);
            result[i]=centerRed();
        }
        System.out.println("local matte/metal/polished/occluded "+java.util.Arrays.toString(result)+" plain "+plain);
        assert result[0]>0 && result[0]!=result[1] && result[2]>result[1] && result[3]==plain;
        glUniform1i(glGetUniformLocation(p,"UseMaterial"),0);
        glUniformMatrix4fv(glGetUniformLocation(p,"InvViewMat"),false,new org.joml.Matrix4f().get(new float[16]));
        glUniform3f(glGetUniformLocation(p,"Center"),0,0,.3f);
        glActiveTexture(GL_TEXTURE0);
        PbrBuffer.finish();
        long now=System.nanoTime();
        PbrBuffer.begin(false,now);
        assert PbrBuffer.bytes()==32L*32*12;
        PbrBuffer.begin(false,now+2_000_000_000L);
        assert PbrBuffer.bytes()==0;
        PbrBuffer.release();
    }

    private static int centerRed() {
        glClear(GL_COLOR_BUFFER_BIT);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        int[] pixel=new int[1];
        glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
        return pixel[0]&255;
    }

    private static void reflections(int program) {
        var proj=new org.joml.Matrix4f().perspective((float)Math.PI/2,1,.1f,10);
        glUniformMatrix4fv(glGetUniformLocation(program,"SceneProjMat"),false,proj.get(new float[16]));
        glUniformMatrix4fv(glGetUniformLocation(program,"InvProjMat"),false,proj.invert().get(new float[16]));
        float[] colors=new float[1024],depth=new float[1024];
        for(int taps:new int[]{6,12}) for(boolean wall:new boolean[]{true,false}) {
            glUniform1i(glGetUniformLocation(program,"TapCount"),taps);
            for(int i=0;i<1024;i++) {
                float ndc=(i/32+.5f)/16-1;
                float ground=ndc<0?-.46875f/ndc:10;
                float distance=Math.min(ground,wall?2:10);
                depth[i]=distance>=10?1:(10f-1f/distance)/9.9f;
                colors[i]=ground>2?1:.2f;
            }
            glActiveTexture(GL_TEXTURE1);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,colors);
            glActiveTexture(GL_TEXTURE0);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,depth);
            if(wall) cellSelection(program);
            for(int gain:new int[]{0,1}) {
                glUniform4f(glGetUniformLocation(program,"Params"),gain,1,10,.94f);
                centerRed();
                int[] pixel=new int[1];
                glReadPixels(16,8,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                int red=pixel[0]&255;
                assert wall && gain!=0?red>65:Math.abs(red-51)<=1:taps+" wall="+wall+" gain="+gain+" red="+red;
            }
        }
        System.out.println("PASS external ground reflection, sky rejection, strength control");
        metalReflection(program);
    }

    // The sampled point is (0.03125,-0.46875,-1) relative to the camera.
    // Place it across a 256-block boundary and change only the selected cell.
    private static void cellSelection(int p) {
        int mask=glGenTextures();
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_2D,mask);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glUniform1i(glGetUniformLocation(p,"CellSampler"),4);
        glUniform1f(glGetUniformLocation(p,"UseCells"),1);
        glUniform3f(glGetUniformLocation(p,"CameraLocal"),.25f,.25f,.25f);
        glUniform4f(glGetUniformLocation(p,"Params"),1,0,10,.94f);
        float[] cells=new float[32*513*4];
        cells[0]=cells[2]=240f/255;
        cells[1]=248f/255;
        cells[3]=1;
        for(int x:new int[]{15,16,17}) {
            int offset=4*(x+32*(1+7*32+15));
            cells[offset]=1;
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,32,513,0,GL_RGBA,GL_FLOAT,cells);
            centerRed();
            int[] pixel=new int[1];
            glReadPixels(16,8,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
            int red=pixel[0]&255;
            assert x==16?red>65:Math.abs(red-51)<=1:"cell "+x+" red="+red;
            cells[offset]=0;
        }
        glUniform1f(glGetUniformLocation(p,"UseCells"),0);
        glDeleteTextures(mask);
        glActiveTexture(GL_TEXTURE0);
        System.out.println("PASS selective SSR, neighbor exclusion and wrapped origin");
    }

    private static void targetPixels(int p,boolean blend) {
        glDisable(GL_BLEND);
        glDisable(GL_DEPTH_TEST);
        int main=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int source=glGetInteger(GL_TEXTURE_BINDING_2D);
        glUniform1i(glGetUniformLocation(p,"SceneSampler"),0);
        glUniform1i(glGetUniformLocation(p,"LayerSampler"),1);
        glUniform4f(glGetUniformLocation(p,"Params"),.5f,0,0,0);
        var route=java.util.Map.of("@output","test:a","@history:LayerSampler","test:a");
        var world=new Object();
        try(var pool=new PostTargets()) {
            float[] color=new float[1024];
            int prior=0;
            for(int frame=0;frame<3;frame++) {
                pool.begin(world,32,32,false);
                pool.declare(1,route);
                pool.declare(2,java.util.Map.of("@output","test:a"));
                pool.declare(3,java.util.Map.of("@output","test:b"));
                pool.prepare();
                assert pool.read("test:a",false)==-1 && pool.read("missing",true)==-1;
                assert pool.read("test:a",true)==prior;
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D,source);
                java.util.Arrays.fill(color,frame==0?.8f:.2f);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,color);
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D,prior==0?source:prior);
                glActiveTexture(GL_TEXTURE0);
                assert !pool.draw("test:a",2,()->{throw new AssertionError();});
                assert pool.draw("test:a",1,()->glDrawArrays(GL_TRIANGLE_STRIP,0,4));
                assert glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)==main;
                assert glGetInteger(GL_TEXTURE_BINDING_2D)==source;
                int current=pool.read("test:a",false);
                assert current!=0 && current!=prior && pool.read("test:a",true)==prior;
                glBindTexture(GL_TEXTURE_2D,current);
                glGetTexImage(GL_TEXTURE_2D,0,GL_RED,GL_FLOAT,color);
                float expected=frame==0?.8f:blend?(frame==1?.5f:.35f):.2f;
                assert Math.abs(color[512]-expected)<.006f:color[512]+" expected "+expected;
                assert pool.draw("test:b",3,()->glDrawArrays(GL_TRIANGLE_STRIP,0,4));
                assert pool.read("test:b",false)!=current;
                assert pool.bytes()==32*32*4*3;
                pool.finish();
                prior=current;
            }
            pool.begin(world,32,32,false);
            pool.declare(4,route);
            pool.prepare();
            assert pool.read("test:a",true)==0 && pool.read("test:b",false)<0;
            try {
                pool.draw("test:a",4,()->{throw new IllegalStateException("test");});
                throw new AssertionError();
            } catch(IllegalStateException expected) {
                assert glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)==main;
                assert pool.read("test:a",false)<0;
            }
            pool.finish();
            pool.begin(world,32,32,false);
            pool.declare(4,route);
            pool.prepare();
            assert pool.read("test:a",true)==0;
            assert pool.draw("test:a",4,()->{});
            pool.finish();
            pool.invalidate();
            pool.begin(world,32,32,false);
            pool.declare(4,route);
            pool.prepare();
            assert pool.read("test:a",true)==0;
            assert pool.draw("test:a",4,()->{});
            pool.finish();
            pool.begin(world,16,16,false);
            assert pool.bytes()==0;
            pool.declare(4,route);
            pool.prepare();
            assert pool.read("test:a",true)==0 && pool.draw("test:a",4,()->{});
            pool.finish();
            pool.begin(world,16,16,true);
            assert pool.bytes()==0;
            pool.declare(4,route);
            pool.prepare();
            assert pool.draw("test:a",4,()->{});
            assert pool.bytes()==16*16*8*2;
            pool.finish();
            pool.begin(new Object(),16,16,true);
            assert pool.bytes()==0 && pool.read("test:a",true)<0;
            pool.begin(world,8192,8192,true);
            pool.declare(1,route);
            pool.prepare();
            assert !pool.draw("test:a",1,()->{throw new AssertionError();});
            assert pool.bytes()==0;
        }
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D,0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,source);
        System.out.println("PASS target routing, ping-pong, duplicate writer, isolation, rollback and memory cap");
    }

    private static void surfaceMix(int p) {
        glDisable(GL_BLEND);
        glUniform1i(glGetUniformLocation(p,"SceneSampler"),1);
        glUniform1i(glGetUniformLocation(p,"MaterialSampler"),2);
        glUniform1i(glGetUniformLocation(p,"MaterialDepth"),3);
        int enabled=glGetUniformLocation(p,"UseMaterial"), mode=glGetUniformLocation(p,"MixMode");
        int params=glGetUniformLocation(p,"Params");
        int material=glGenTextures(), z=glGenTextures();
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,material);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D,z);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        float[] data=new float[1024*4],values=new float[1024];
        glUniform4f(glGetUniformLocation(p,"MaterialRange"),.7f,1,0,.35f);
        glUniform4f(glGetUniformLocation(p,"Facing"),0,1,0,.9f);
        glUniform4f(glGetUniformLocation(p,"BaseFilter"),1,0,0,.1f);
        for(int i=0;i<7;i++) {
            for(int j=0;j<1024;j++) {
                data[4*j]=.5f;
                data[4*j+1]=i==3?0:1;
                data[4*j+2]=((i==1?0:255)*256+(i==2?180:51))/65535f;
                data[4*j+3]=i==4?1:63488f/65535f;
            }
            glActiveTexture(GL_TEXTURE2);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA16,32,32,0,GL_RGBA,GL_FLOAT,data);
            for(int unit:new int[]{0,1,3}) {
                java.util.Arrays.fill(values,unit==1?.2f:unit==3 && i==5?.7f:.5f);
                glActiveTexture(GL_TEXTURE0+unit);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,values);
            }
            glUniform1i(enabled,i==6?0:1);
            glUniform1f(mode,1);
            glUniform4f(params,.4f,0,0,1);
            int first=centerRed();
            assert Math.abs(first-(i==0?153:51))<=1:"filter "+i+" red="+first;
            if(i==0) {
                glActiveTexture(GL_TEXTURE1);
                glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,0,0,32,32);
                glUniform1f(mode,2);
                glUniform4f(params,.5f,1,1,1);
                int second=centerRed();
                assert Math.abs(second-77)<=1:"chained red="+second;
            }
        }
        glDeleteTextures(material);
        glDeleteTextures(z);
        glActiveTexture(GL_TEXTURE0);
        System.out.println("PASS ordered color composition, metal, roughness, normal, base color, occlusion and missing material");
    }

    private static void metalReflection(int p) {
        int old=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        PbrBuffer.begin(true,System.nanoTime());
        PbrBuffer.prepare(32,32);
        int buffer=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,PbrBuffer.materialTexture());
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D,PbrBuffer.depthTexture());
        glUniform1i(glGetUniformLocation(p,"MaterialSampler"),2);
        glUniform1i(glGetUniformLocation(p,"MaterialDepth"),3);
        glUniform1i(glGetUniformLocation(p,"UseMaterial"),1);
        for(int taps:new int[]{6,12}) for(boolean sky:new boolean[]{false,true}) {
            glUniform1i(glGetUniformLocation(p,"TapCount"),taps);
            float[] depth=new float[1024],color=new float[1024];
            for(int i=0;i<1024;i++) {
                float ndc=((sky?i/32:i%32)+.5f)/16-1;
                float plane=ndc<0?-.46875f/ndc:10;
                float z=Math.min(plane,sky?10:2);
                depth[i]=z>=10?1:(10f-1f/z)/9.9f;
                color[i]=plane>2?1:.2f;
            }
            glActiveTexture(GL_TEXTURE1);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,color);
            glActiveTexture(GL_TEXTURE0);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,depth);
            int[] values=new int[5];
            for(int i=0;i<5;i++) {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,buffer);
                glClearBufferfv(GL_DEPTH,0,new float[]{i==4?.99f:9f/9.9f});
                int rough=i==1?140:51;
                float mr=((i==2?0:255)*256+rough)/65535f;
                glClearBufferfv(GL_COLOR,0,new float[]{sky?.5f:1,sky?1:.5f,mr,i==3?2047f/65535f:1});
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);
                centerRed();
                int[] pixel=new int[1];
                glReadPixels(sky?16:8,sky?8:16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                values[i]=pixel[0]&255;
            }
            System.out.println("SSR sky="+sky+" taps="+taps+" polished/rough/dielectric/tinted/hidden "+java.util.Arrays.toString(values));
            assert values[0]>values[1] && values[1]>values[2] && values[3]<values[2];
            assert Math.abs(values[2]-51)<=1 && Math.abs(values[4]-51)<=1;
        }
        glUniform1i(glGetUniformLocation(p,"UseMaterial"),0);
        PbrBuffer.release();
    }

    private static void contact(int program) {
        glDisable(GL_BLEND);
        glUniform1i(glGetUniformLocation(program,"SceneSampler"),1);
        float[] colors=new float[1024], z=new float[1024];
        for(int taps:new int[]{6,12}) {
            glUniform1i(glGetUniformLocation(program,"TapCount"),taps);
            for(float brightness:new float[]{.6f,1f}) {
                glActiveTexture(GL_TEXTURE1);
                java.util.Arrays.fill(colors,brightness);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,colors);
                glActiveTexture(GL_TEXTURE0);
                for(float surround:new float[]{.8f,.69f,.1f,1f}) {
                    java.util.Arrays.fill(z,surround);
                    if(surround!=1f)
                        for(int y=15;y<=17;y++) for(int x=15;x<=17;x++) z[y*32+x]=.8f;
                    glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,z);
                    int red=centerRed();
                    if(surround==.69f && brightness<1f) assert red>=100 && red<148:red;
                    else assert Math.abs(red-brightness*255)<=1:red;
                }
            }
        }
    }

    private static void post(int program,String name) {
        glDisable(GL_BLEND);
        glUniform1i(glGetUniformLocation(program,"SceneSampler"),1);
        int params=glGetUniformLocation(program,"Params");
        glActiveTexture(GL_TEXTURE1);
        float[] colors=new float[1024];
        colors[16*32+16]=.6f;
        glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,colors);
        glActiveTexture(GL_TEXTURE0);
        if(name.equals("color_grade")) {
            int neutral=centerRed();
            assert Math.abs(neutral-153)<=1:neutral;
            glUniform4f(params,1,0,0,0);
            assert centerRed()>neutral;
            glUniform4f(params,0,0,-1,0);
            assert centerRed()<neutral;
        } else {
            // The test projection flips Z, so z=.9 corresponds to .8 units in front of the camera.
            glUniformMatrix4fv(glGetUniformLocation(program,"InvProjMat"),false,
                    new org.joml.Matrix4f().scale(1,1,-1).get(new float[16]));
            float[] z=new float[1024];
            java.util.Arrays.fill(z,.9f);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,z);
            for(int taps:new int[]{4,12}) {
                glUniform1i(glGetUniformLocation(program,"TapCount"),taps);
                glUniform4f(params,0,.05f,5,0);
                assert Math.abs(centerRed()-153)<=1;
                glUniform4f(params,.1f,.05f,5,0);
                int blurred=centerRed();
                assert blurred>0 && blurred<100:blurred;
            }
            java.util.Arrays.fill(z,.6f);
            z[16*32+16]=.9f;
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,z);
            assert Math.abs(centerRed()-153)<=1;
        }
        glUniform1f(glGetUniformLocation(program,"Progress"),1);
        assert Math.abs(centerRed()-153)<=1;
    }

    private static void directedLight(int p) {
        var proj=new org.joml.Matrix4f().perspective((float)Math.toRadians(70),1,.05f,100);
        glUniformMatrix4fv(glGetUniformLocation(p,"ProjMat"),false,proj.get(new float[16]));
        glUniformMatrix4fv(glGetUniformLocation(p,"InvProjMat"),false,
                new org.joml.Matrix4f(proj).invert().get(new float[16]));
        int axis=glGetUniformLocation(p,"Axis"), profile=glGetUniformLocation(p,"Profile");
        int params=glGetUniformLocation(p,"Params"), center=glGetUniformLocation(p,"Center");
        glUniform1f(glGetUniformLocation(p,"EffectRadius"),1.5f);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        float[] depth=new float[1024];
        for(int steps:new int[]{4,8,12,20}) {
            glUniform1i(glGetUniformLocation(p,"StepLimit"),steps);
            glUniform3f(center,0,0,-3);
            glUniform3f(axis,0,1,0);
            glUniform4f(profile,2,.05f,.8f,.3f);
            glUniform4f(params,1,0,0,0);
            for(float wall:new float[]{1,8}) {
                float ndc=proj.transformProject(new org.joml.Vector3f(0,0,-wall)).z();
                java.util.Arrays.fill(depth,ndc*.5f+.5f);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,depth);
                int red=centerRed();
                assert wall==1?red==0:red>50:"depth "+red;
            }
            int[] up=new int[1024],down=new int[1024];
            glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,up);
            glUniform3f(axis,0,-1,0);
            centerRed();
            glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,down);
            assert (up[21*32+16]&255)>(down[21*32+16]&255);
            assert (up[10*32+16]&255)<(down[10*32+16]&255);
            glUniform3f(axis,0,0,1);
            glUniform4f(profile,2,.5f,.5f,.2f);
            glUniform4f(params,.2f,.5f,0,0);
            int forward=centerRed();
            glUniform4f(params,.2f,-.5f,0,0);
            assert forward>centerRed();
            glUniform3f(center,0,0,0);
            glClearColor(1,1,1,1);
            glUniform4f(params,-1,0,0,0);
            int dark=centerRed();
            assert dark>0 && dark<200:"inside "+dark;
            glUniform4f(params,0,0,0,0);
            assert centerRed()==255;
            glClearColor(0,0,0,0);
        }
        System.out.println("PASS directed volume, flipped cone, depth, phase, absorption and camera inside");
    }

    private static void medium(int program,String name) {
        var proj=new org.joml.Matrix4f().perspective((float)Math.toRadians(70),1,.05f,100);
        glUniformMatrix4fv(glGetUniformLocation(program,"ProjMat"),false,proj.get(new float[16]));
        glUniformMatrix4fv(glGetUniformLocation(program,"InvProjMat"),false,
                new org.joml.Matrix4f(proj).invert().get(new float[16]));
        int center=glGetUniformLocation(program,"Center"), time=glGetUniformLocation(program,"Time");
        glUniform1i(glGetUniformLocation(program,"SceneSampler"),1);
        glUniform4f(glGetUniformLocation(program,"Params"),2.5f,2,1,0);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        float[] depth=new float[1024];
        for(int steps:new int[]{8,12,20}) {
            glUniform1i(glGetUniformLocation(program,"StepLimit"),steps);
            glUniform3f(center,0,0,-3);
            glUniform1f(time,0);
            int last=-1;
            for(float wall:new float[]{1,2.8f,8}) {
                float ndc=proj.transformProject(new org.joml.Vector3f(0,0,-wall)).z();
                java.util.Arrays.fill(depth,ndc*.5f+.5f);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,depth);
                int red=centerRed();
                assert wall==1?red==0:red>last:name+" z="+wall+" red="+red+" last="+last;
                last=red;
            }
            int[] first=new int[1024],second=new int[1024];
            glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,first);
            assert (first[0]&255)==0;
            glUniform1f(time,1.5f);
            centerRed();
            glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,second);
            assert !java.util.Arrays.equals(first,second);
            glUniform3f(center,0,0,-1.001f);
            int outside=centerRed();
            glUniform3f(center,0,0,-.999f);
            assert Math.abs(outside-centerRed())<5;
            glUniform3f(center,0,0,0);
            assert centerRed()>0;
            glUniform3f(center,0,0,3);
            assert centerRed()==0;
        }
        // Point a rotated camera at a fixed world position, including translated view bob.
        for(float yaw:new float[]{0f,1.57f,3.14f,-1.57f}) {
            var view=new org.joml.Matrix4f().rotateX(.47f).rotateY(yaw);
            var inverse=new org.joml.Matrix4f(view).invert();
            var bob=new org.joml.Matrix4f(proj).translate(.13f,-.07f,.01f);
            var world=inverse.transformPosition(new org.joml.Vector3f(-.13f,.07f,-3.01f));
            glUniform3f(center,world.x,world.y,world.z);
            glUniformMatrix4fv(glGetUniformLocation(program,"ModelViewMat"),false,view.get(new float[16]));
            glUniformMatrix4fv(glGetUniformLocation(program,"InvViewMat"),false,inverse.get(new float[16]));
            glUniformMatrix4fv(glGetUniformLocation(program,"ProjMat"),false,bob.get(new float[16]));
            glUniformMatrix4fv(glGetUniformLocation(program,"InvProjMat"),false,bob.invert().get(new float[16]));
            for(float wall:new float[]{1,8}) {
                var ndc=proj.transformProject(new org.joml.Vector3f(0,0,-wall)).z();
                java.util.Arrays.fill(depth,ndc*.5f+.5f);
                glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,depth);
                int red=centerRed();
                assert wall==1?red==0:red>0:name+" yaw="+yaw+" wall="+wall+" red="+red;
            }
            // Turn away without moving the volume. The center pixel must clear.
            view.rotateLocalY(1.5f);
            glUniformMatrix4fv(glGetUniformLocation(program,"ModelViewMat"),false,view.get(new float[16]));
            glUniformMatrix4fv(glGetUniformLocation(program,"InvViewMat"),false,view.invert().get(new float[16]));
            assert centerRed()==0;
        }
        for(String key:new String[]{"ModelViewMat","InvViewMat"})
            glUniformMatrix4fv(glGetUniformLocation(program,key),false,new org.joml.Matrix4f().get(new float[16]));
        glUniformMatrix4fv(glGetUniformLocation(program,"ProjMat"),false,proj.get(new float[16]));
        glUniformMatrix4fv(glGetUniformLocation(program,"InvProjMat"),false,
                new org.joml.Matrix4f(proj).invert().get(new float[16]));
        if(name.equals("energy_field")) {
            glUniform3f(center,0,0,-3);
            // Black emitter tint isolates refraction from its own radiance.
            glVertexAttrib4f(glGetAttribLocation(program,"Color"),0,0,0,1);
            glActiveTexture(GL_TEXTURE1);
            float[] stripes=new float[1024];
            for(int i=0;i<stripes.length;i++) stripes[i]=(i/2)%2;
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,32,32,0,GL_RED,GL_FLOAT,stripes);
            glActiveTexture(GL_TEXTURE0);
            int[] a=new int[1024],b=new int[1024];
            for(int shift:new int[]{2,8}) {
                glUniform4f(glGetUniformLocation(program,"Params"),2.5f,2,1,shift);
                centerRed();
                glReadPixels(0,0,32,32,GL_RGBA,GL_UNSIGNED_BYTE,shift==2?a:b);
            }
            assert !java.util.Arrays.equals(a,b);
        }
        glUniform3f(center,0,0,-3);
        glUniform1f(glGetUniformLocation(program,"Progress"),1);
        assert centerRed()==0;
    }
}
