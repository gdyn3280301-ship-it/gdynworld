package com.gaodynasty.gdynworld.internal.client.asset;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Exercise the production GLB reader without Minecraft or a GL context. */
public final class GlbSkinCheck {
    private static byte[] fixture(int type, int bones, int joint) {
        return fixture(type,bones,joint,java.util.function.UnaryOperator.identity(),1);
    }

    private static byte[] fixture(int type, int bones, int joint,
                                  java.util.function.UnaryOperator<String> edit, float weight) {
        int stride = type == 5121 ? 4 : type == 5123 ? 8 : 16;
        int weights = 36 + 3 * stride, size = weights + 48;
        String ids = IntStream.rangeClosed(1, bones).mapToObj(Integer::toString).collect(Collectors.joining(","));
        String json = """
            {"asset":{"version":"2.0"},"scenes":[{"nodes":[0,1]}],
             "nodes":[{"mesh":0,"skin":0},{"children":[%s]}%s],
             "skins":[{"joints":[%s]}],
             "meshes":[{"primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2}}]}],
             "buffers":[{"byteLength":%d}],
             "bufferViews":[{"buffer":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":%d},
                            {"buffer":0,"byteOffset":%d,"byteLength":48}],
             "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3","min":[0,0,0],"max":[1,1,0]},
                          {"bufferView":1,"componentType":%d,"count":3,"type":"VEC4"},
                          {"bufferView":2,"componentType":5126,"count":3,"type":"VEC4"}]}
            """.formatted(ids.substring(2), ",{}".repeat(bones-1), ids, size, 3*stride, weights, type);
        json = edit.apply(json);
        json += " ".repeat((-json.length()) & 3);
        var b = ByteBuffer.allocate(28 + json.length() + size).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46546c67).putInt(2).putInt(b.capacity()).putInt(json.length()).putInt(0x4e4f534a)
            .put(json.getBytes(StandardCharsets.UTF_8)).putInt(size).putInt(0x004e4942);
        int start = b.position();
        b.putFloat(start+12, 1).putFloat(start+28, 1);
        for(int i=0;i<3;i++) {
            int p = start+36+i*stride;
            if(type==5121) b.put(p,(byte)joint);
            else if(type==5123) b.putShort(p,(short)joint);
            else b.putFloat(p,joint);
            b.putFloat(start+weights+16*i,weight);
        }
        return b.array();
    }

    public static void main(String[] args) throws Exception {
        var parts = GlbModel.class.getDeclaredField("parts");
        parts.setAccessible(true);
        for(int type : new int[]{5121,5123}) {
            var model = new GlbModel(fixture(type,256,255));
            var binding = ((GlbModel.Part)((List<?>)parts.get(model)).getFirst()).binding();
            for(int i=0;i<3;i++)
                if(binding.joints()[4*i]!=255 || binding.weights()[4*i]!=1) throw new AssertionError(type);
        }
        reject(fixture(5126,256,1), "JOINTS_0 is FLOAT");
        reject(fixture(5123,256,256), "JOINTS_0 vertex 0 lane 0 index 256 outside skin palette 0..255");
        reject(fixture(5123,257,1), "257 joints");
        for (String attr : List.of("JOINTS_0","WEIGHTS_0")) {
            int id=attr.equals("JOINTS_0")?1:2;
            String prefix="\"bufferView\":"+id+",\"componentType\":"+(id==1?5121:5126);
            reject(fixture(5121,2,1,s->s.replace(attr,"ignored"),1), "primitive 0: missing "+attr);
            reject(fixture(5121,2,1,s->s.replace(prefix,"\"bufferView\":"+id+",\"componentType\":5125"),1),
                    attr+" accessor "+id+" componentType 5125");
            reject(fixture(5121,2,1,s->s.replace(prefix+",\"count\":3",prefix+",\"count\":2"),1),
                    attr+" accessor "+id+" count 2 expected POSITION count 3");
        }
        reject(fixture(5121,2,1,s->s,0), "WEIGHTS_0 vertex 0 total 0.0");
        reject(fixture(5121,2,1,s->s,Float.NaN), "WEIGHTS_0 vertex 0 lane 0 invalid weight");
        var mesh=new GlbModel(Files.readAllBytes(Path.of("examples/glb-skin-minimal/assets/models/two_bones.glb")));
        var ribbon=(GlbModel.Part)((List<?>)parts.get(mesh)).getFirst();
        float[] vertices=ribbon.vertices();
        near(vertices[64],-.125);
        near(vertices[65],-1);
        mesh.sample("Bend",1);
        near(vertices[0],-.125);
        near(vertices[1],0);
        near(vertices[64],-.125*.5-.5*Math.sin(Math.PI/3));
        near(vertices[65],-(.5+.5*.5-.125*Math.sin(Math.PI/3)));
        near(vertices[32],-.125*.75);
        mesh.sample("Bend",2);
        near(vertices[65],-1);
        mesh.close();
        System.out.println("GlbSkinCheck passed");
    }

    private static void near(float actual,double expected) {
        if(!(Math.abs(actual-expected)<1e-5)) throw new AssertionError(actual+" expected "+expected);
    }

    private static void reject(byte[] data, String diagnostic) {
        try { new GlbModel(data); throw new AssertionError("Invalid skin accepted"); }
        catch(IllegalArgumentException expected) {
            if(!expected.getMessage().contains(diagnostic)) throw expected;
        }
    }
}
