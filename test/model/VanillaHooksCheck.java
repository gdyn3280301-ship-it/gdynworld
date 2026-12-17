package com.gaodynasty.gdynworld.api.render;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Run with assertions enabled on the development classpath. Does not launch Minecraft. */
public final class VanillaHooksCheck {
    public static void main(String[] args) throws Exception {
        targets("LevelRendererMixin", "LevelRenderer", 16);
        targets("LevelRendererVanillaTerrainMixin", "LevelRenderer", 3);
        targets("SectionCompilerMixin", "chunk/SectionCompiler", 2);
        targets("LivingEntityRendererMixin", "entity/LivingEntityRenderer", 1);
        targets("ItemInHandRendererMixin", "ItemInHandRenderer", 1);
        targets("BlockTintMixin", "block/ModelBlockRenderer", 1);
        targets("FluidTintMixin", "block/LiquidBlockRenderer", 1);
        targets("GameRendererMixin", "GameRenderer", 1);
        terrain();
        RenderHooks.STARS.on((frame, value) -> value * .5f);
        assert RenderHooks.STARS.apply(null, .8f) == .4f;
        RenderHooks.HAND_POSE.on((hand, pose) -> new RenderHooks.Pose(pose.offset(),pose.degrees(),.7f));
        assert RenderHooks.HAND_POSE.apply(null, RenderHooks.Pose.IDENTITY).scale()==.7f;
        RenderHooks.clearAll();
        assert !RenderHooks.HAND_POSE.active() && !RenderHooks.STARS.active();
        var cloud = RenderHooks.CLOUD_HEIGHT;
        var first = cloud.on((frame, value) -> value + 10);
        var twice = cloud.on((frame, value) -> value * 2);
        assert cloud.apply(null, 3f) == 26;
        first.close();
        first.close();
        assert cloud.apply(null, 3f) == 6;
        var calls = new AtomicInteger();
        cloud.on((frame, value) -> { calls.incrementAndGet(); return Float.NaN; });
        cloud.on((frame, value) -> cloud.apply(frame, value + 1));
        assert cloud.apply(null, 3f) == 7;
        assert cloud.apply(null, 3f) == 7;
        assert calls.get() == 1;
        RenderHooks.clearAll();
        assert !cloud.active();
        var replacement = cloud.on((frame, value) -> value - 1);
        twice.close();
        assert cloud.apply(null, 3f) == 2;
        replacement.close();
        var flag = RenderHooks.ENTITY;
        var later = new RenderHooks.Binding[1];
        flag.on((entity, show) -> { later[0].close(); return show; });
        later[0] = flag.on((entity, show) -> false);
        assert flag.apply(null, true);
        RenderHooks.clearAll();
        assert !flag.active() && !RenderHooks.enabled();
        System.out.println("PASS composition, invalid result isolation, recursion, removal and reload");
    }

    private static ClassNode read(String name) throws Exception {
        var node = new ClassNode();
        try (var stream = VanillaHooksCheck.class.getResourceAsStream("/" + name + ".class")) {
            new ClassReader(stream).accept(node, ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static Object field(AnnotationNode a, String key) {
        for (int i = 0; i < a.values.size(); i += 2)
            if (key.equals(a.values.get(i))) return a.values.get(i+1);
        return null;
    }

    private static void terrain() throws Exception {
        // Stub key avoids bootstrapping game registries in this standalone test.
        var ctor = Class.forName(TerrainTints.class.getName()+"$Rule").getDeclaredConstructor(Object.class,int.class);
        ctor.setAccessible(true);
        var key = new Object();
        var first = (RenderHooks.Binding)ctor.newInstance(key,0x224466);
        var second = (RenderHooks.Binding)ctor.newInstance(key,0xbbccdd);
        assert TerrainTints.publish(true) && !TerrainTints.publish(true);
        assert TerrainTints.apply(key,0x99123456)==0x99bbccdd;
        assert TerrainTints.apply(new Object(),-1)==-1;
        second.close();
        assert TerrainTints.publish(true);
        assert TerrainTints.apply(key,0x99123456)==0x99224466;
        assert TerrainTints.publish(false) && TerrainTints.apply(key,-1)==-1;
        assert TerrainTints.publish(true);
        RenderHooks.clearAll();
        first.close();
        assert TerrainTints.publish(true) && TerrainTints.apply(key,-1)==-1;
        System.out.println("PASS terrain snapshots, alpha preservation, override, rollback, disable and cleanup");
    }

    private static void targets(String source,String destination,int expected) throws Exception {
        var mixin = read("com/gaodynasty/gdynworld/internal/mixin/client/"+source);
        var renderer = read("net/minecraft/client/renderer/"+destination);
        int checked = 0;
        for (var handler : mixin.methods) {
            var annotations = new ArrayList<AnnotationNode>();
            if (handler.visibleAnnotations != null) annotations.addAll(handler.visibleAnnotations);
            if (handler.invisibleAnnotations != null) annotations.addAll(handler.invisibleAnnotations);
            for (var annotation : annotations) {
                if (annotation.values == null) continue;
                Object at = field(annotation, "at");
                if (at instanceof List<?> list) at = list.getFirst();
                var methods = field(annotation,"method");
                if (!(methods instanceof List<?> names)) continue;
                String method = (String)names.getFirst();
                int found = 0;
                for (var m : renderer.methods) if (m.name.equals(method) || (m.name+m.desc).equals(method)) {
                    if (annotation.desc.endsWith("/WrapMethod;")) {
                        assert handler.desc.startsWith(m.desc.substring(0,m.desc.indexOf(')')));
                        found++;
                        continue;
                    }
                    if (field(annotation,"constant") instanceof List<?> values) {
                        var value=field((AnnotationNode)values.getFirst(),"floatValue");
                        for (var insn : m.instructions) if (insn instanceof org.objectweb.asm.tree.LdcInsnNode ldc
                                && ldc.cst.equals(value)) found++;
                        continue;
                    }
                    if (!(at instanceof AnnotationNode point) || !(field(point,"target") instanceof String target)) continue;
                    for (var insn : m.instructions) {
                        if (insn instanceof MethodInsnNode call && target.equals("L"+call.owner+";"+call.name+call.desc)) found++;
                        if (insn instanceof org.objectweb.asm.tree.FieldInsnNode f && target.equals("L"+f.owner+";"+f.name+":"+f.desc)) found++;
                    }
                }
                if (at instanceof AnnotationNode point && field(point,"target")==null) continue;
                if (annotation.desc.endsWith("/WrapMethod;") && source.equals("LevelRendererMixin")) continue;
                assert found > 0 : source + " " + handler.name + " missing " + method;
                checked++;
            }
        }
        assert checked == expected : source+" matched "+checked;
        System.out.println("PASS " + checked + " targets in "+source);
    }
}
