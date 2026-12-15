package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.file.*;
import java.util.List;
import org.joml.Matrix4f;
import java.util.zip.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;
import org.lwjgl.opengl.GL;
import org.lwjgl.glfw.GLFWErrorCallback;
class GlbGpuCheck {
 public static void main(String[] args)throws Exception {
  GLFWErrorCallback.createPrint(System.err).set();
  if(!glfwInit())throw new Error("No GLFW");
  glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
  glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);
  glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,2);
  glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
  long win=glfwCreateWindow(64,64,"GLB",0,0); if(win==0)throw new Error("No GL 3.2");
  glfwMakeContextCurrent(win); GL.createCapabilities();
  System.out.println(glGetString(GL_RENDERER));
  int p=glCreateProgram();
  try(var z=new ZipFile("build/moddev/artifacts/neoforge-21.1.267-client-extra-aka-minecraft-resources.jar")){
   for(String ext:new String[]{"vsh","fsh"}){
    int shader=glCreateShader(ext.equals("vsh")?GL_VERTEX_SHADER:GL_FRAGMENT_SHADER);
    String s=Files.readString(Path.of("src/main/resources/assets/gdynworld/shaders/core/glb_skin."+ext));
    for(String inc:new String[]{"light.glsl","fog.glsl"})s=s.replace("#moj_import <"+inc+">",new String(z.getInputStream(z.getEntry("assets/minecraft/shaders/include/"+inc)).readAllBytes()).replace("#version 150",""));
    s=s.replace("#moj_import <gdynworld:model_light.glsl>",Files.readString(Path.of("src/main/resources/assets/gdynworld/shaders/include/model_light.glsl")));
    glShaderSource(shader,s);glCompileShader(shader);
    if(glGetShaderi(shader,GL_COMPILE_STATUS)==0)throw new Error(glGetShaderInfoLog(shader));
    glAttachShader(p,shader);
   }
  }
  glTransformFeedbackVaryings(p,new CharSequence[]{"gl_Position"},GL_INTERLEAVED_ATTRIBS);
  glLinkProgram(p);if(glGetProgrami(p,GL_LINK_STATUS)==0)throw new Error(glGetProgramInfoLog(p));
  for(String name:new String[]{"Position","Normal","UV0","Joints","Weights"})assert glGetAttribLocation(p,name)>=0;
  int bones=glGetUniformBlockIndex(p,"Bones");assert bones>=0 && glGetActiveUniformBlocki(p,bones,GL_UNIFORM_BLOCK_DATA_SIZE)==16384;
  System.out.println("PASS GPU shaders linked and palette layout verified");
  glUseProgram(p);
  pixels(p);
  com.gaodynasty.gdynworld.internal.client.fx.SceneCheck.useShaderFiles();
  BloomCheck.check();
  MeshFxCheck.check();
  var pose=new Matrix4f().translation(2,3,-1).rotateY(0.6f).scale(0.7f);
  for(String uniform:new String[]{"ModelViewMat","ProjMat","Pose"})
    glUniformMatrix4fv(glGetUniformLocation(p,uniform),false,(uniform.equals("Pose")?pose:new Matrix4f()).get(new float[16]));
  glUniformMatrix3fv(glGetUniformLocation(p,"PoseNormal"),false,new org.joml.Matrix3f().get(new float[9]));
  glUniformBlockBinding(p,bones,0);
  glEnable(GL_RASTERIZER_DISCARD);
  var levels=new GlbLod("examples/aurora-wings/assets/models/aurora_wings.glb");
  assert levels.order(47*47,1,48,96)[0].endsWith("wings.glb");
  assert levels.order(48*48,1,48,96)[0].endsWith("_lod1.glb");
  assert levels.order(96*96,1,48,96)[0].endsWith("_lod2.glb");
  assert levels.order(96*96,2,48,96)[0].endsWith("_lod1.glb");
  for(String path:levels.order(0,1,48,96)) {
  var wing=new GlbModel(Files.readAllBytes(Path.of(path)));
  var parts=GlbModel.class.getDeclaredField("parts");
  parts.setAccessible(true);
  var meshClass=Class.forName(GlbGpu.class.getName()+"$Mesh");
  var paletteClass=Class.forName(GlbGpu.class.getName()+"$Palette");
  var makeMesh=meshClass.getDeclaredConstructor();
  var makePalette=paletteClass.getDeclaredConstructor();
  makeMesh.setAccessible(true); makePalette.setAccessible(true);
  var upload=meshClass.getDeclaredMethod("upload",GlbModel.Part.class,int.class);
  var bind=paletteClass.getDeclaredMethod("bind",GlbModel.Part.class,long.class);
  var free=meshClass.getDeclaredMethod("free");
  var ubo=paletteClass.getDeclaredField("buffer");
  for(var m:new java.lang.reflect.AccessibleObject[]{upload,bind,free,ubo}) m.setAccessible(true);
  float max=0;
  int checked=0;
  for(var item:(List<?>)parts.get(wing)) {
    var part=(GlbModel.Part)item;
    var mesh=makeMesh.newInstance();
    var palette=makePalette.newInstance();
    upload.invoke(mesh,part,p);
    int count=part.indices()==null?part.source().length/8:part.indices().length;
    if(path.contains("_lod")) assert part.indices()!=null && part.source().length/8<count;
    int feedback=glGenBuffers();
    glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,feedback);
    glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER,16L*count,GL_STREAM_READ);
    float[] result=new float[4*count];
    for(int sample=0;sample<4;sample++){
      wing.sample("Soar",sample*.5);
      bind.invoke(palette,part,(long)sample);
      glBeginTransformFeedback(GL_TRIANGLES);
      if(part.indices()==null) glDrawArrays(GL_TRIANGLES,0,count);
      else glDrawElements(GL_TRIANGLES,count,GL_UNSIGNED_INT,0L);
      glEndTransformFeedback();
      glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER,0,result);
      var a=part.vertices();
      for(int k=0;k<count;k++) {
        int i=8*(part.indices()==null?k:part.indices()[k]);
        var v=pose.transformPosition(new org.joml.Vector3f(a[i],a[i+1],a[i+2]));
        max=Math.max(max,v.distance(result[4*k],result[4*k+1],result[4*k+2]));
        checked++;
      }
      int error=glGetError();
      if(error!=0)throw new AssertionError("GL error "+error);
    }
    free.invoke(mesh);
    glDeleteBuffers(ubo.getInt(palette));
    glDeleteBuffers(feedback);
  }
  assert max<1e-5f:max;
  System.out.println("PASS "+path+" CPU/GPU positions: "+checked+" max distance="+max);
  }
  glfwDestroyWindow(win);glfwTerminate();
 }

 // Rasterize a flat triangle with controlled linear texture samples, then read the back buffer.
 static void pixels(int p) {
  int vao=glGenVertexArrays(),buf=glGenBuffers(),ubo=glGenBuffers();
  glBindVertexArray(vao);
  glBindBuffer(GL_ARRAY_BUFFER,buf);
  glBufferData(GL_ARRAY_BUFFER,new float[]{-1,-1,-.5f,0,0, 3,-1,-.5f,2,0, -1,3,-.5f,0,2},GL_STATIC_DRAW);
  for(String name:new String[]{"Position","UV0"}) {
   int a=glGetAttribLocation(p,name);
   glEnableVertexAttribArray(a);
   glVertexAttribPointer(a,name.equals("UV0")?2:3,GL_FLOAT,false,20,name.equals("UV0")?12L:0L);
  }
  glVertexAttrib3f(glGetAttribLocation(p,"Normal"),0,0,1);
  glVertexAttrib4f(glGetAttribLocation(p,"Joints"),0,0,0,0);
  glVertexAttrib4f(glGetAttribLocation(p,"Weights"),1,0,0,0);
  glBindBufferBase(GL_UNIFORM_BUFFER,0,ubo);
  glBufferData(GL_UNIFORM_BUFFER,new Matrix4f().get(new float[4096]),GL_STATIC_DRAW);
  for(String u:new String[]{"ModelViewMat","ProjMat","Pose"})
   glUniformMatrix4fv(glGetUniformLocation(p,u),false,new Matrix4f().get(new float[16]));
  glUniformMatrix3fv(glGetUniformLocation(p,"PoseNormal"),false,new org.joml.Matrix3f().get(new float[9]));
  glUniform4f(glGetUniformLocation(p,"BaseColor"),.6f,.6f,.6f,1);
  glUniform4f(glGetUniformLocation(p,"ColorModulator"),1,1,1,1);
  glUniform1f(glGetUniformLocation(p,"FogStart"),10);
  glUniform1f(glGetUniformLocation(p,"FogEnd"),20);
  glUniform3f(glGetUniformLocation(p,"Light0_Direction"),.6f,0,.8f);
  glUniform3f(glGetUniformLocation(p,"Light1_Direction"),0,0,-1);
  int[] textures=new int[6];
  glGenTextures(textures);
  for(int i=0;i<6;i++){
   glUniform1i(glGetUniformLocation(p,"Sampler"+i),i);
   glActiveTexture(GL_TEXTURE0+i);
   glBindTexture(GL_TEXTURE_2D,textures[i]);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
   tex(1,1,1);
  }
  glViewport(0,0,64,64);
  glUniform1i(glGetUniformLocation(p,"HasMetalMap"),1);
  glUniform4f(glGetUniformLocation(p,"Surface"),1,1,0,1);
  glActiveTexture(GL_TEXTURE3);
  tex(1,1,0); int matte=pixel();
  tex(1,1,1); int metal=pixel();
  tex(1,.45f,1); int polished=pixel();
  tex(1,1,0);
  glActiveTexture(GL_TEXTURE5);tex(0,1,1); int occluded=pixel();
  glUniform4f(glGetUniformLocation(p,"Surface"),1,1,1,0);
  glActiveTexture(GL_TEXTURE4);tex(0,.5f,.5f); int tilted=pixel();
  System.out.println("red matte/metal/polished/AO/normal "+matte+"/"+metal+"/"+polished+"/"+occluded+"/"+tilted);
  assert matte>10 && matte!=metal && metal!=polished && occluded<matte && tilted<matte;
  int framebuffer=glGenFramebuffers(),surface=glGenTextures();
  glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);
  glActiveTexture(GL_TEXTURE6);
  glBindTexture(GL_TEXTURE_2D,surface);
  glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA16,64,64,0,GL_RGBA,GL_FLOAT,0L);
  glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,surface,0);
  glUniform1i(glGetUniformLocation(p,"ModelPass"),2);
  glUniform1i(glGetUniformLocation(p,"HasMetalMap"),0);
  glUniform4f(glGetUniformLocation(p,"Surface"),1,.4f,0,0);
  glDrawArrays(GL_TRIANGLES,0,3);
  float[] packed=new float[4];
  glReadPixels(32,32,1,1,GL_RGBA,GL_FLOAT,packed);
  assert Math.abs(packed[0]-.5)<.001 && Math.abs(packed[1]-.5)<.001;
  assert Math.round(packed[2]*65535)==255*256+102;
  assert Math.round(packed[3]*65535)==19*2048+38*32+19;
  glUniform1i(glGetUniformLocation(p,"ModelPass"),0);
  glBindFramebuffer(GL_FRAMEBUFFER,0);
  glDeleteTextures(surface);
  glDeleteFramebuffers(framebuffer);
  glActiveTexture(GL_TEXTURE0);
  System.out.println("PASS GLB material encoding and normal");
  assert glGetError()==0;
  glDeleteTextures(textures);
  glDeleteBuffers(ubo);glDeleteBuffers(buf);glDeleteVertexArrays(vao);
 }
 static void tex(float r,float g,float b) {
  glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,1,1,0,GL_RGBA,GL_FLOAT,new float[]{r,g,b,1});
 }
 static int pixel() {
  glClear(GL_COLOR_BUFFER_BIT);
  glDrawArrays(GL_TRIANGLES,0,3);
  int[] result=new int[1];
  glReadPixels(32,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,result);
  return result[0]&255;
 }
}
