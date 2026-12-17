package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import com.gaodynasty.gdynworld.internal.client.asset.GlbLayerOrder;
import com.gaodynasty.gdynworld.internal.client.asset.GlbNodes;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Standalone JVM. Do not include precompiled example scripts in the parent loader. */
public final class GlbEquipmentCheck {
    static final class Hands {}
    static final class Cape {}
    static final class Body {}

    private static void order() {
        var cache = new GlbLayerOrder<>();
        var first = new Object();
        var last = new Object();
        var body = new Body();
        var cape = new Cape();
        var hands = new Hands();
        var raw = new ArrayList<>(List.of(first, hands, cape, last, body));
        var sorted = cache.beforeEquipment(raw, Body.class, Hands.class, Cape.class);
        assert sorted.equals(List.of(first, body, hands, cape, last));
        assert raw.getLast() == body;
        assert sorted == cache.beforeEquipment(raw, Body.class, Hands.class, Cape.class);
        raw.set(1, new Object());
        assert cache.beforeEquipment(raw, Body.class, Hands.class, Cape.class).get(2) == body;
        raw.removeLast();
        assert cache.beforeEquipment(raw, Body.class, Hands.class, Cape.class).equals(raw);
        raw.addFirst(body);
        assert cache.beforeEquipment(raw, Body.class, Hands.class, Cape.class).equals(raw);
    }

    // Validate the actual compiled mixin selectors against this Minecraft jar.
    private static ClassNode read(String name) throws Exception {
        var node = new ClassNode();
        try (var stream = GlbEquipmentCheck.class.getResourceAsStream("/" + name + ".class")) {
            new ClassReader(Objects.requireNonNull(stream)).accept(node, ClassReader.SKIP_FRAMES);
        }
        return node;
    }
    private static Object value(AnnotationNode annotation, String key) {
        return annotation.values.get(annotation.values.indexOf(key) + 1);
    }
    private static void hook(String mixinName, String targetClass) throws Exception {
        var mixin = read("com/gaodynasty/gdynworld/internal/mixin/client/" + mixinName);
        var handler = mixin.methods.stream().filter(m -> m.name.startsWith("gdynworld$")).findFirst().orElseThrow();
        var annotation = handler.visibleAnnotations.getFirst();
        String selector = (String) ((List<?>) value(annotation, "method")).getFirst();
        Object at = value(annotation, "at");
        if (at instanceof List<?> list) at = list.getFirst();
        String target = (String) value((AnnotationNode) at, "target");
        int count = 0;
        for (var m : read("net/minecraft/client/renderer/entity/" + targetClass).methods) {
            if (!selector.equals(m.name) && !selector.equals(m.name + m.desc)) continue;
            for (var i : m.instructions) {
                if (i instanceof MethodInsnNode call && target.equals("L"+call.owner+";"+call.name+call.desc)) count++;
                if (i instanceof FieldInsnNode ref && target.equals("L"+ref.owner+";"+ref.name+":"+ref.desc)) count++;
            }
        }
        if (count != 1) throw new AssertionError(mixinName + " found " + count + " sites");
    }

    private static void registration() throws Exception {
        net.neoforged.fml.ModList.of(List.of(),List.of());
        var parent = GlbEquipmentCheck.class.getClassLoader();
        var library = new ScriptLibrary(false);
        String code = Files.readString(Path.of("examples/glb-equipment/client_scripts/BodyEquipment.java"));
        library.reload(null, parent, Map.of("local/BodyEquipment.java",code));
        var entry = library.byMainClass("BodyEquipment");
        if (!entry.errors.isEmpty()) throw new AssertionError(entry.errors);
        var loader = library.newGeneration(parent);
        var script = (ClientScript) loader.loadClass("BodyEquipment").getConstructor().newInstance();
        var field = GlbNodes.class.getDeclaredField("slots");
        field.setAccessible(true);
        var slots = (Map<?, ?>) field.get(null);
        script.init();
        script.init();
        assert ((Map<?, ?>) slots.get("demo:body")).keySet().equals(Set.of("Grip_R","Grip_L","CapeRoot"));
        GlbEquipment.unbind("demo:body", GlbEquipment.Slot.LEFT_HAND);
        assert ((Map<?, ?>) slots.get("demo:body")).keySet().equals(Set.of("Grip_R","CapeRoot"));
        var pose = new PoseStack();
        pose.translate(1,2,3);
        var before = new Matrix4f(pose.last().pose());
        assert !GlbNodes.apply(null,"demo:body","missing",pose) && before.equals(pose.last().pose());
        script.close();
        GlbEquipment.purge(c -> c.getClassLoader() == loader);
        assert slots.isEmpty();
        try {
            GlbEquipment.bind("demo:body", GlbEquipment.Slot.CAPE, "CapeRoot",0,0,0,0,0,0,Double.NaN);
            throw new AssertionError("Invalid scale accepted");
        } catch (IllegalArgumentException expected) {}
        assert slots.isEmpty();
    }

    public static void main(String[] args) throws Exception {
        if (!GlbEquipmentCheck.class.desiredAssertionStatus()) throw new AssertionError("Run with -ea");
        order();
        hook("GlbEquipmentOrderMixin", "LivingEntityRenderer");
        hook("GlbCapeMixin", "layers/CapeLayer");
        hook("GlbHeldItemMixin", "layers/ItemInHandLayer");
        registration();
        System.out.println("PASS equipment order, three bytecode selectors, script registration, fallback, cleanup");
    }
}
