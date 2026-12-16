package com.gaodynasty.gdynworld.internal.client.fx;

import java.nio.file.*;
import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL;
import net.minecraft.world.phys.Vec3;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

public final class FeedbackCheck {
    private static final Matrix4f VP = new Matrix4f();

    public static void main(String[] args) throws Exception {
        if (!glfwInit()) throw new AssertionError();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,2);
        glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
        long window = glfwCreateWindow(64,64,"Feedback",0,0);
        if (window == 0) throw new AssertionError();
        try {
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println(glGetString(GL_RENDERER));
            glViewport(0,0,64,64);
            glClearColor(0,0,0,0);
            int vao = glGenVertexArrays(), buffer = glGenBuffers();
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, buffer);
            glDisable(GL_PROGRAM_POINT_SIZE);
            glDisable(GL_BLEND);
            glDisable(GL_DEPTH_TEST);
            glDepthMask(true);

            String step = "void update(inout vec4 a,inout vec4 b){b.x+=Control.x; a.x+=b.x;}";
            String point = "void point(vec4 a,vec4 b){gl_Position=vec4(a.x,0,0,1);gl_PointSize=3;Tint=vec4(1);}";
            String shade = "vec4 shade(vec4 c,vec2 uv){return c;}";
            var sim = new FeedbackStream(1,step,point,shade);
            // velocity +.125, +.125, +.125, 0, -.125. Re-rendering one frame must not step twice.
            position(sim, 0,.125f,36);
            position(sim, 1,0,40);
            position(sim, 1,.5f,40);
            position(sim, 2,0,44);
            position(sim, 3,-.125f,44);
            position(sim, 4,-.125f,40);
            assert glGetInteger(GL_VERTEX_ARRAY_BINDING)==vao && glGetInteger(GL_ARRAY_BUFFER_BINDING)==buffer;
            assert glGetInteger(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING)==buffer;
            assert glGetIntegeri(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING,0)==0;
            assert !glIsEnabled(GL_RASTERIZER_DISCARD) && !glIsEnabled(GL_PROGRAM_POINT_SIZE);
            assert !glIsEnabled(GL_BLEND) && !glIsEnabled(GL_DEPTH_TEST) && glGetBoolean(GL_DEPTH_WRITEMASK);
            assert glGetInteger(GL_CURRENT_PROGRAM)==0;
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,buffer);
            assert !sim.render(VP,Vec3.ZERO,.1,new Vector4f(),1,null);
            assert glGetIntegeri(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING,0)==buffer;
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,0);
            sim.close();
            sim.close();
            assert !sim.render(VP,Vec3.ZERO,.2,new Vector4f(),1,null);
            try {
                new FeedbackStream(1,step,"bad shader",shade).render(VP,Vec3.ZERO,0,new Vector4f(),1,null);
                throw new AssertionError();
            } catch (IllegalStateException expected) { }
            System.out.println("PASS velocity memory, reversal, duplicate time, GL restoration, occupied binding and failed link cleanup");

            SceneCheck.useShaderFiles();
            checkCells();
            int[] cells = new int[192];
            for(int z=0; z<8; z++) for(int x=0; x<8; x++) for(int y=0; y<6; y++)
                EffectBlocks.put(cells,x,y,z,y==1,y==1,0,0);
            var grid = new EffectBlocks.Snapshot(cells,4,3,4,new int[96],0);
            var src = Files.readString(Path.of("examples/persistent-particles/client_scripts/PersistentParticles.java"));
            String fields = source(Files.readString(Path.of("examples/persistent-particles/client_scripts/visuals/FxFields.java")), "GLSL");
            String events = Files.readString(Path.of("examples/persistent-particles/client_scripts/visuals/FxEvents.java"));
            String update = fields + source(events,"UPDATE") + source(src,"UPDATE");
            checkFields(fields);
            checkResponse(update);
            String material = Files.readString(Path.of("examples/persistent-particles/client_scripts/visuals/FxMaterial.java"));
            String materialPoint = source(material,"POINT");
            String materialShade = source(material,"SHADE")+source(material,"HEAT")+source(src,"SHADE");
            checkMaterial(materialPoint,materialShade);
            checkLighting(source(material,"LIGHT"),source(material,"HEAT"));
            checkDepth(update,materialPoint,materialShade,grid);
            checkEvents(update,grid);
            checkMesh(update,grid);
            checkSamples(update,grid);
            var demo = new FeedbackStream(4608, update, source(events,"POINT")+materialPoint+source(material,"LIGHT")+source(src,"POINT"), materialShade);
            var control = new Vector4f(3.6f,2.7f,.78f,1);
            for (int i=0; i<=180; i++) {
                if (i==120) control.x = -3.6f;
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                assert demo.render(VP,Vec3.ZERO,i/60.0,control,4608,grid);
            }
            int[] rgba = new int[64*64];
            glReadPixels(0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
            assert java.util.Arrays.stream(rgba).anyMatch(v -> (v & 0xffffff) != 0);
            FeedbackStream.clearAll();
            assert !demo.render(VP,Vec3.ZERO,4,control,4608,grid);
            assert glGetError()==GL_NO_ERROR;
            glDeleteBuffers(buffer);
            glDeleteVertexArrays(vao);
            System.out.println("PASS external vortex shaders, 1536 parents + 3072 child slots, 181 frames, reload cleanup");
        } finally {
            glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    private static void checkEvents(String update,EffectBlocks.Snapshot grid) {
        // Three parents in known cells. Trigger birth, impact and expiry exactly once.
        String probe=update.replace("void update(","void simulate(")+"""
            void update(inout vec4 a,inout vec4 b) {
                if (gl_VertexID<3) {
                    if(Time>0.001) return;
                    a=vec4(0,.1,0,.2);
                    b=vec4(0,0,0,1);
                    if(gl_VertexID==0) a.w=-.005;
                    if(gl_VertexID==1) { a.y=-.995; b.y=-1.0; }
                    if(gl_VertexID==2) a.w=.995;
                }
                simulate(a,b);
            }
            """;
        String point="""
            void point(vec4 a, vec4 b) {
                int i=gl_VertexID;
                bool ok=b.w==0.0;
                if(Control.x>0.0) {
                    float kind=float((i-3)/2+1);
                    float life=kind==2.0?.32:.21;
                    if(Control.x>=60.0*life) ok=b.w==0.0;
                    else ok=b.w==-kind && abs(a.w-Control.x/(60.0*life))<.001;
                    if(kind==2.0) {
                        float n=Control.x;
                        float vy=(1.0+3.8/60.0)*.62*.25+1.1;
                        float expected=-.995+vy*n/60.0-4.5*n*(n+1.0)/7200.0;
                        ok=ok && abs(a.y-expected)<.001;
                    }
                }
                gl_Position=vec4((float(i)+.5)/32.0-1.0,.5/32.0-1.0,0,1);
                gl_PointSize=1.0; Tint=vec4(ok?1.0:0.0,0,0,1);
            }
            """;
        int prior=glGenTextures();
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_BUFFER,prior);
        glActiveTexture(GL_TEXTURE0);
        try(var sim=new FeedbackStream(9,probe,point,"vec4 shade(vec4 c,vec2 uv){return c;}")) {
            for(int frame:new int[]{0,1,1,2,6,10,14,18,22}) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                float age=frame>=22?0:frame;
                assert sim.render(VP,Vec3.ZERO,frame/60.0,new Vector4f(age,0,0,0),9,grid);
                int[] row=new int[9];
                glReadPixels(0,0,9,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
                for(int i=3;i<9;i++) {

                    assert (row[i]&255)==255 : "child "+i+" frame "+frame;
                }
                assert glGetInteger(GL_ACTIVE_TEXTURE)==GL_TEXTURE0;
                glActiveTexture(GL_TEXTURE3);
                assert glGetInteger(GL_TEXTURE_BINDING_BUFFER)==prior;
                glActiveTexture(GL_TEXTURE0);
                assert glGetError()==GL_NO_ERROR;
            }
        }
        glDeleteTextures(prior);
        System.out.println("PASS birth, impact, expiry, one-step delivery, no duplicate, recycling and buffer texture restoration");
    }

    private static void checkSamples(String update,EffectBlocks.Snapshot grid) {
        String step="""
            void update(inout vec4 a,inout vec4 b) {
                a.x += 1.0; b.y = 20.0*float(gl_VertexID)+a.x;
            }
            """;
        String point="""
            void point(vec4 a,vec4 b) {
                gl_Position=vec4((float(gl_VertexID)+.5)/32.0-1.0,.5/32.0-1.0,0,1);
                gl_PointSize=1.0;
                bool ok=SampleCount==int(Control.x) && a.x==Control.y &&
                    sampleA(-1)==vec4(0) && sampleB(SampleCount)==vec4(0);
                for(int i=0;i<SampleCount;i++)
                    ok=ok && sampleA(i).x==a.x-float(i) && sampleB(i).y==b.y-float(i);
                Tint=vec4(ok?1.0:0.0,0,0,1);
            }
            """;
        int prior=glGenTextures(), write=glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER,write);
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_BUFFER,prior);
        glActiveTexture(GL_TEXTURE0);
        try(var stream=new FeedbackStream(2,step,point,"vec4 shade(vec4 tint,vec2 uv){return tint;}")) {
            for(int bad:new int[]{1,65}) {
                try { stream.samples(bad); throw new AssertionError(); }
                catch(IllegalArgumentException expected) {}
            }
            stream.samples(6);
            for(int frame:new int[]{0,1,1,4,7,8,17,18}) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                int valid=frame>=17?frame-13:Math.min(frame+1,6);
                var c=new Vector4f(valid,frame>=17?frame-4:frame+1,0,0);
                assert stream.render(VP,Vec3.ZERO,frame/60.,c,2,null);
                int[] row=new int[2];
                glReadPixels(0,0,2,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
                for(int v:row) assert (v&255)==255:"sample frame "+frame;
                assert glGetInteger(GL_COPY_WRITE_BUFFER)==write;
                glActiveTexture(GL_TEXTURE4);
                assert glGetInteger(GL_TEXTURE_BINDING_BUFFER)==prior;
                glActiveTexture(GL_TEXTURE0);
            }
            try { stream.samples(3); throw new AssertionError(); }
            catch(IllegalStateException expected) {}
        } finally {
            glDeleteTextures(prior);
            glDeleteBuffers(write);
        }
        String path="""
            void update(inout vec4 a,inout vec4 b) {
                a.x=Control.x; a.w=Control.y; b.w=2.0;
            }
            """;
        try(var stream=(FeedbackStream)visuals.FxRibbon.create(1,6,path)) {
            float[] positions={-.7f,-.4f,-.1f,.2f,.85f};
            for(int i=0;i<positions.length;i++) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                var c=new Vector4f(positions[i],i<3?.4f+i*.02f:.02f*(i-2),0,1);
                assert stream.render(VP,Vec3.ZERO,i/60.,c,1,null);
                int[] row=new int[64];
                glReadPixels(0,32,64,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
                boolean visible=java.util.Arrays.stream(row).anyMatch(v -> (v&0xffffff)!=0);
                assert visible==(i==1||i==2):"ribbon discontinuity "+i;
            }
        }
        try(var stream=(FeedbackStream)visuals.FxRibbon.create(576,16,update)) {
            for(int i=0;i<=40;i++) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                assert stream.render(VP,Vec3.ZERO,i/60.,new Vector4f(3.6f,2.7f,.78f,1),576,grid);
            }
            int[] pixels=new int[4096];
            glReadPixels(0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            assert java.util.Arrays.stream(pixels).anyMatch(v -> (v&0xffffff)!=0);
        }
        assert glGetError()==GL_NO_ERROR;
        System.out.println("PASS sample ring, stale bounds, duplicate time, stalls, respawn, teleport, vortex ribbons and GL restoration");
    }

    private static void checkMesh(String update,EffectBlocks.Snapshot grid) {
        String move="""
            void update(inout vec4 a,inout vec4 b) {
                a.x = gl_VertexID == 0 ? -.5 : .5;
                a.y += .125;
                b.x = gl_VertexID == 0 ? .25 : .75;
            }
            """;
        String vertex="""
            void vertex(vec4 a, vec4 b, vec3 p, vec2 uv, vec4 color) {
                gl_Position=vec4(a.xy+p.xy,p.z,1);
                Tint=vec4(color.r,b.x,color.b,.5);
            }
            """;
        String shade="vec4 shade(vec4 tint,vec2 uv){return vec4(tint.rg,uv.x,tint.a);}";
        for(boolean opaque:new boolean[]{true,false}) {
            Mesh shape=new Mesh();
            for(int i=0;i<2;i++) {
                int argb=i==0?0xffff0000:0xff000000;
                float z=i==0?-.5f:.5f;
                shape.vertex(-.12,-.1,z,.5,0,argb).vertex(.12,-.1,z,.5,0,argb).vertex(0,.15,z,.5,1,argb);
            }
            String sim=opaque?move:"#moj_import <gdynworld:stream_history.glsl>\n"+move;
            try(var stream=(FeedbackStream)GpuStream.mesh(2,shape,opaque,sim,vertex,shade)) {
                shape.translate(10,10,10);
                for(int i=0;i<2;i++) {
                    glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                    assert stream.render(VP,Vec3.ZERO,i/60.,new Vector4f(),i+1,null);
                    int[] row=new int[64];
                    glReadPixels(0,36+i*4,64,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
                    assert Math.abs((row[16]&255)-(opaque?255:64))<=1 : Integer.toHexString(row[16]);
                    assert Math.abs(((row[16]>>16)&255)-(opaque?128:96))<=1;
                    assert i==0 ? (row[48]&0xffffff)==0 : ((row[48]>>8)&255)>140;
                    assert !glIsEnabled(GL_BLEND) && glGetBoolean(GL_DEPTH_WRITEMASK);
                }
            }
        }
        try(var stream=(FeedbackStream)GpuStream.mesh(576,visuals.FxMaterial.crystal(),true,update,
                visuals.FxMaterial.LIGHT+visuals.FxMaterial.CRYSTAL,visuals.FxMaterial.FACET)) {
            for(int i=0;i<=36;i++) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                assert stream.render(VP,Vec3.ZERO,i/60.,new Vector4f(3.6f,2.7f,.78f,1),576,grid);
            }
            int[] pixels=new int[4096];
            glReadPixels(0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            assert java.util.Arrays.stream(pixels).anyMatch(v -> (v & 0xffffff)!=0);
        }
        assert glGetError()==GL_NO_ERROR;
        System.out.println("PASS mesh template snapshot, UV, ARGB, visible count, both strides, depth/blend and crystal vortex");
    }

    private static void checkLighting(String light,String heat) {
        String update="void update(inout vec4 a,inout vec4 b){}";
        String point=light+"""
            void point(vec4 a,vec4 b) {
                gl_Position=vec4(0,0,0,1); gl_PointSize=4;
                Tint=vec4(particleLight(Control.xyz,Control.w),1);
            }
            """;
        String shade=heat+"""
            vec4 shade(vec4 tint,vec2 uv) {
                return vec4(heatHaze(tint.rgb,vec2(3.25,0),1.0),1);
            }
            """;
        int[] levels=new int[96];
        EffectBlocks.putLight(levels,0,0,0,15,0);
        EffectBlocks.putLight(levels,7,5,7,0,15);
        int[] pixels=new int[4096];
        pixels[32*64+35]=pixels[32*64+36]=0xff00ff00;
        float[] z=new float[4096];
        java.util.Arrays.fill(z,1f);
        glActiveTexture(GL_TEXTURE2);
        int scene=PassState.texture(GL_RGBA8,64,64);
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,64,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        int depth=PassState.texture(GL_DEPTH_COMPONENT24,64,64);
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,64,64,GL_DEPTH_COMPONENT,GL_FLOAT,z);
        try(var sim=new FeedbackStream(1,update,point,shade)) {
            for(int i=0;i<8;i++) {
                var grid=new EffectBlocks.Snapshot(null,0,0,0,levels,i==2?15:0);
                var control=switch(i) {
                    case 1,2 -> new Vector4f(7,5,7,0);
                    case 3 -> new Vector4f(8,6,8,1);
                    default -> new Vector4f(0,0,0,0);
                };
                if(i==5) {
                    z[32*64+36]=.25f;
                    glTexSubImage2D(GL_TEXTURE_2D,0,0,0,64,64,GL_DEPTH_COMPONENT,GL_FLOAT,z);
                }
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                assert sim.render(VP,Vec3.ZERO,i/60.,control,1,grid,i==6?0:depth,0,i>=4 && i!=7?scene:0);
                assert glGetInteger(GL_ACTIVE_TEXTURE)==GL_TEXTURE2 && glGetInteger(GL_TEXTURE_BINDING_2D)==depth;
                glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
                int r=pixels[0]&255,g=(pixels[0]>>8)&255,b=(pixels[0]>>16)&255;
                boolean correct=switch(i) {
                    case 1 -> b==255 && r<220;
                    case 2 -> r<35 && g<35 && b<35;
                    case 3 -> r==255 && g==255 && b==255;
                    case 4 -> g==255 && r==0 && b==0;
                    default -> r==255 && g>175 && b<150;
                };
                assert correct:i+" "+r+" "+g+" "+b;
            }
        } finally {
            glDeleteTextures(scene);
            glDeleteTextures(depth);
            glActiveTexture(GL_TEXTURE0);
        }
        assert glGetError()==GL_NO_ERROR;
        System.out.println("PASS block/sky light, night, emission, shifted color, foreground rejection, fallback and unit 2 restoration");
    }

    private static void checkMaterial(String point,String shade) {
        int atlas=glGenTextures(), other=glGenTextures();
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D,atlas);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        int[] colors={0xff0000ff,0xff00ff00,0xffff0000,0xffffffff};
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,2,2,0,GL_RGBA,GL_UNSIGNED_BYTE,colors);
        glBindTexture(GL_TEXTURE_2D,other);
        String fixed=point+"""
            void point(vec4 a,vec4 b) {
                gl_Position=vec4(0,0,0,1); gl_PointSize=8; Tint=vec4(1);
                sprite(vec3(Control.xy,0),.5,Control.z);
            }
            """;
        try(var sim=new FeedbackStream(1,"void update(inout vec4 a,inout vec4 b){}",fixed,shade)) {
            for(int i=0;i<7;i++) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                var input=new Vector4f(i==5?1:0,i==6?1:0,i==4?1f/6:i/3f,0);
                assert sim.render(VP,Vec3.ZERO,i/60.0,input,1,null,0,i<5?atlas:0);
                assert glGetInteger(GL_ACTIVE_TEXTURE)==GL_TEXTURE1 && glGetInteger(GL_TEXTURE_BINDING_2D)==other;
                int[] pixel=new int[1];
                glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                if(i<4) assert (pixel[0]&0xffffff)==(colors[i]&0xffffff):i;
                else if(i==4) {
                    assert Math.abs((pixel[0]&255)-128)<=1 && Math.abs(((pixel[0]>>8)&255)-128)<=1;
                } else {
                    assert (pixel[0]&255)>240;
                    glReadPixels(38,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                    assert ((pixel[0]&255)>0)==(i==5);
                    glReadPixels(32,38,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                    assert ((pixel[0]&255)>0)==(i==6);
                }
            }
        } finally {
            glDeleteTextures(atlas);
            glDeleteTextures(other);
            glActiveTexture(GL_TEXTURE0);
        }
        assert glGetError()==GL_NO_ERROR;
        System.out.println("PASS four atlas frames, interpolation, missing texture, XY stretch and unit restoration");
    }

    private static void checkDepth(String update,String materialPoint,String shade,EffectBlocks.Snapshot grid) {
        int depth=glGenTextures(), other=glGenTextures();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,depth);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        float[] values=new float[64*64];
        Matrix4f perspective=new Matrix4f().perspective((float)Math.PI/2,1,.1f,20);
        float plane=perspective.transformProject(new org.joml.Vector3f(0,0,-2)).z*.5f+.5f;
        java.util.Arrays.fill(values,plane);
        glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT32F,64,64,0,GL_DEPTH_COMPONENT,GL_FLOAT,values);
        glBindTexture(GL_TEXTURE_2D,other);
        glActiveTexture(GL_TEXTURE1);
        String probe=update.replace("void update(","void simulate(")+"""
            void update(inout vec4 a,inout vec4 b) {
                a=vec4(.03,.03,gl_VertexID==1?-.01:.01,.1);
                b=vec4(0,0,-1.2,1);
                if(gl_VertexID==2) a.x=2.5;
                simulate(a,b);
            }
            """;
        String point="""
            void point(vec4 a,vec4 b) {
                gl_Position=vec4((float(gl_VertexID)+.5)/32.0-1.0,.5/32.0-1.0,0,1);
                gl_PointSize=1.0; Tint=vec4(b.z>0.0?1.0:0.0,0,0,1);
            }
            """;
        try(var sim=new FeedbackStream(9,probe,point,"vec4 shade(vec4 c,vec2 uv){return c;}")) {
            glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
            assert sim.render(perspective,new Vec3(0,0,-2),0,new Vector4f(),3,grid,depth);
            int[] row=new int[3];
            glReadPixels(0,0,3,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
            assert (row[0]&255)==255 && (row[1]&255)==0 && (row[2]&255)==0 : java.util.Arrays.toString(row);
        }
        assert glGetInteger(GL_ACTIVE_TEXTURE)==GL_TEXTURE1;
        glActiveTexture(GL_TEXTURE0);
        assert glGetInteger(GL_TEXTURE_BINDING_2D)==other;
        String fixed=materialPoint+"void point(vec4 a,vec4 b){gl_Position=vec4(0,0,0,1);gl_PointSize=5;Tint=vec4(1);sprite(vec3(0),0.0,-1.0);}";
        try(var sim=new FeedbackStream(1,"void update(inout vec4 a,inout vec4 b){}",fixed,shade)) {
            int frame=0;
            for(float z:new float[]{.5f,.5225f,.55f,1f,-1f}) {
                java.util.Arrays.fill(values,z);
                glBindTexture(GL_TEXTURE_2D,depth);
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,64,64,GL_DEPTH_COMPONENT,GL_FLOAT,values);
                glBindTexture(GL_TEXTURE_2D,other);
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                assert sim.render(VP,Vec3.ZERO,frame++/60.0,new Vector4f(),1,null,z<0?0:depth);
                int[] pixel=new int[1];
                glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
                int intensity=pixel[0]&255;
                assert z==.5f?intensity==0:z==.5225f?intensity>100&&intensity<145:intensity>230 : intensity;
            }
        }
        glDeleteTextures(depth);
        glDeleteTextures(other);
        assert glGetError()==GL_NO_ERROR;
        System.out.println("PASS perspective bounce, behind-surface and offscreen rejection, soft fade, sky, fallback and texture restoration");
    }

    private static void checkFields(String fields) {
        String update = fields + """
            void update(inout vec4 a, inout vec4 b) {
                vec3 f = fieldForce(vec3(1,0,0));
                bool ok = distance(f,Control.xyz)<.0001 && StreamSize==int(Control.w);
                if (StreamSize==0) ok = ok && all(equal(StreamData[0],vec4(0.0))) && all(equal(StreamData[3],vec4(0.0)));
                ok = ok && length(fieldForce(vec3(5,0,0)))==0.0;
                a.x = ok ? 1.0 : 0.0;
            }
            """;
        String point = """
            void point(vec4 a,vec4 b) {
                gl_Position=vec4(0,0,0,1);
                gl_PointSize=3.0;
                Tint=vec4(a.x,0,0,1);
            }
            """;
        try(var sim=new FeedbackStream(1,update,point,"vec4 shade(vec4 c,vec2 uv){return c;}")) {
            // Halfway to the edge means 50% falloff. A rotating field adds a perpendicular force.
            float[] data = {0,0,0,2, 0,0,0,-4, 0,0,0,0,
                            0,0,0,2, 0,2,0,6, 0,4,0,0};
            sim.inputs(data,6);
            data[7] = 100; // already submitted data must not alias caller memory
            fieldPixel(sim,0,new Vector4f(1,1,-2,6));
            data[7] = -4;
            sim.inputs(data,3);
            fieldPixel(sim,1,new Vector4f(-2,0,0,3));
            data[3]=1.25f; data[7]=8; data[11]=.5f;
            sim.inputs(data,3);
            fieldPixel(sim,2,new Vector4f(8,0,0,3));
            data[3]=2;
            sim.inputs(data,3);
            fieldPixel(sim,3,new Vector4f(0,0,0,3));
            sim.inputs(data,0);
            fieldPixel(sim,4,new Vector4f(0,0,0,0));
            try { sim.inputs(data,49); throw new AssertionError(); }
            catch (IllegalArgumentException expected) {}
            data[0]=Float.NaN;
            try { sim.inputs(data,3); throw new AssertionError(); }
            catch (IllegalArgumentException expected) {}
            fieldPixel(sim,5,new Vector4f(0,0,0,0));
        }
        System.out.println("PASS field superposition, pull, push, directional wake, vortex, shell, bounds and clearing");
    }

    private static void fieldPixel(FeedbackStream sim,int frame,Vector4f expected) {
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        assert sim.render(VP,Vec3.ZERO,frame/60.0,expected,1,null);
        int[] pixel = new int[1];
        glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
        assert (pixel[0]&255)==255 : frame;
    }

    private static void checkResponse(String update) {
        // Run the actual external update with deterministic positions and velocities.
        String probe = update.replace("void update(", "void simulate(") + """
            void update(inout vec4 a,inout vec4 b) {
                int i=gl_VertexID;
                a=vec4(float(i)-3.0, .005, 0.0, .25);
                b=vec4(0.0, i==0 ? -1.0 : 0.0, 0.0, 2.0);
                if (i==4) { a.x+=.49; b.x=2.0; }
                simulate(a,b);
            }
            """;
        String point = """
            void point(vec4 a,vec4 b) {
                int i=gl_VertexID;
                bool ok=i==0 ? (b.y>0.0 && a.y>0.0) :
                        i==1 ? (b.y>0.0 && a.y>.005) :
                        i==2 ? (a.w==b.w) :
                        i==3 ? (b.y<0.0 && a.y<.005) :
                        (b.x<0.0 && a.x<1.5);
                gl_Position=vec4((float(i)+.5)/32.0-1.0,.5/32.0-1.0,0,1);
                gl_PointSize=1.0; Tint=vec4(ok?1.0:0.0,0,0,1);
            }
            """;
        int[] cells=new int[192];
        EffectBlocks.put(cells,1,2,4,true,true,0,0);
        for(int i=0;i<6;i++)
            EffectBlocks.put(cells,i+1,3,4,i==5,false,i==1||i==2?i:0,1);
        var grid=new EffectBlocks.Snapshot(cells,4.5f,3,4.5f);
        try(var sim=new FeedbackStream(15,probe,point,"vec4 shade(vec4 c,vec2 uv){return c;}")) {
            glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
            assert sim.render(VP,Vec3.ZERO,0,new Vector4f(),5,grid);
            int[] row=new int[5];
            glReadPixels(0,0,5,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
            for(int i=0;i<5;i++) assert (row[i]&255)==255 : i;
        }
        System.out.println("PASS vortex floor and wall bounce, water buoyancy, lava expiry and dry gravity");
    }

    private static void checkCells() {
        int[] cells = new int[192];
        for(int z=0; z<8; z++) for(int x=0; x<8; x++) for(int y=0; y<6; y++) {
            int i=(z*8+x)*6+y;
            if (i%13!=0) EffectBlocks.put(cells,x,y,z,i%3==0,i%5==0,i%4,.5f);
        }
        String update = """
            #moj_import <gdynworld:stream_environment.glsl>
            void update(inout vec4 a,inout vec4 b) {
                int i=gl_VertexID;
                vec3 p=vec3((i/6)%8,i%6,i/48) + vec3(.25) - vec3(4.25,3.75,4.5);
                WorldCell c=worldCell(p);
                bool ok = !worldCell(vec3(-10,0,0)).known && !worldCell(vec3(0,3,0)).known;
                if(i%13==0) ok = ok && !c.known && !c.solid && mediumAt(p)==0;
                else ok = ok && c.known && c.solid==(i%3==0) && c.opaque==(i%5==0)
                    && mediumAt(p)==i%4 && mediumAt(p+vec3(0,.5,0))==0;
                a.x = ok ? 1.0 : 0.0;
            }
            """;
        String point = """
            void point(vec4 a, vec4 b) {
                int i=gl_VertexID;
                vec2 p=vec2(i%16,i/16)+vec2(.5);
                gl_Position=vec4(p/32.0-1.0,0,1);
                gl_PointSize=1.0; Tint=vec4(a.x,0,0,1);
            }
            """;
        try(var sim=new FeedbackStream(384,update,point,"vec4 shade(vec4 c,vec2 uv){return c;}")) {
            for(int tick=0;tick<2;tick++) {
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                var grid=new EffectBlocks.Snapshot(tick==0?cells:new int[192],4.25f,3.75f,4.5f);
                assert sim.render(VP,Vec3.ZERO,tick/60.0,new Vector4f(),384,grid);
                int[] pixels=new int[384];
                glReadPixels(0,0,16,24,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
                for(int i=0;i<384;i++) assert ((pixels[i]&255)>200)==(tick==0||i%13==0):i;
            }
        }
        System.out.println("PASS all 384 cells, unknown chunks, bounds, fractional origin, liquid heights and refreshed grid");
    }

    private static String source(String src,String name) {
        int start = src.indexOf('\n', src.indexOf("String "+name+" ="));
        return src.substring(start,src.indexOf("\"\"\"",start));
    }

    private static void position(FeedbackStream sim, int frame, float force, int x) {
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        assert sim.render(VP,Vec3.ZERO,frame/60.0,new Vector4f(force,0,0,0),1,null);
        int[] row = new int[64];
        glReadPixels(0,32,64,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
        assert (row[x]&255)>200 && (row[x-3]&255)==0 && (row[x+3]&255)==0 : frame;
    }
}
