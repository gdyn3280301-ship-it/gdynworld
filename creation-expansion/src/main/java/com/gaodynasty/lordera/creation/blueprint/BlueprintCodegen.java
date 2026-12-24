package com.gaodynasty.lordera.creation.blueprint;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 通用蓝图代码生成器：与具体业务节点完全解耦，仅负责图遍历、防环校验、类型求值与 Java 类壳拼装；
 * 具体节点代码完全由 {@link BlueprintNodes.Def} 自带的发射器提供。
 */
public final class BlueprintCodegen {
    private BlueprintCodegen() {}

    public record Result(String className, String relativePath, String source, List<String> warnings) {}

    public static Result generate(BlueprintGraph graph) {
        String id = BlueprintGraph.sanitizeId(graph.id);
        String className = toClassName(id);
        List<String> warnings = new ArrayList<>();

        StringBuilder sb = new StringBuilder();
        sb.append("package blueprints;\n\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.After;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Args;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Effect;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Explosions;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Gdyn;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.NpcScript;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Script;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Select;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.SelectionSpec;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Shaders;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Skill;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.SkillTarget;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Sounds;\n");
        sb.append("import com.gaodynasty.gdynworld.api.script.Update;\n");
        sb.append("import com.gaodynasty.gdynworld.internal.npc.GdynNpc;\n");
        sb.append("import com.gaodynasty.gdynworld.internal.npc.ai.Node;\n");
        sb.append("import net.minecraft.network.chat.Component;\n");
        sb.append("import net.minecraft.server.level.ServerLevel;\n");
        sb.append("import net.minecraft.sounds.SoundSource;\n");
        sb.append("import net.minecraft.world.damagesource.DamageSource;\n");
        sb.append("import net.minecraft.world.entity.Entity;\n");
        sb.append("import net.minecraft.world.entity.LivingEntity;\n");
        sb.append("import net.minecraft.world.phys.Vec3;\n\n");
        sb.append("/** 由创造附属「蓝图可视化编辑器」自动生成（源文件：blueprints/").append(id).append(".bp.json）。 */\n");
        sb.append("@Script\n");
        sb.append("public final class ").append(className).append(" extends NpcScript {\n");

        EmitterImpl ctx = new EmitterImpl(graph, sb, warnings);
        int eventIndex = 0;
        for (BlueprintGraph.Node n : graph.nodes) {
            BlueprintNodes.Def def = BlueprintNodes.get(n.type);
            if (def == null || def.eventEmitter() == null) continue;
            eventIndex++;
            sb.append("\n");
            ctx.line("// @node:" + n.id);
            def.eventEmitter().emit(ctx, n, eventIndex);
        }

        if (eventIndex == 0) {
            warnings.add(BlueprintText.of("no_event").getString());
        }
        sb.append("}\n");
        return new Result(className, "blueprints/" + className + ".java", sb.toString(), warnings);
    }

    private static final class EmitterImpl implements BlueprintNodes.EmitContext {
        private final BlueprintGraph g;
        private final StringBuilder sb;
        private final List<String> warnings;
        private int indentLevel = 1;
        private Set<String> activePath = new HashSet<>();

        EmitterImpl(BlueprintGraph g, StringBuilder sb, List<String> warnings) {
            this.g = g;
            this.sb = sb;
            this.warnings = warnings;
        }

        @Override
        public void line(String code) {
            sb.append("    ".repeat(Math.max(0, indentLevel))).append(code).append('\n');
        }

        @Override
        public void raw(String code) {
            sb.append(code);
        }

        @Override
        public void indent() {
            indentLevel++;
        }

        @Override
        public void dedent() {
            indentLevel = Math.max(0, indentLevel - 1);
        }

        @Override
        public void emitExec(BlueprintGraph.Node fromNode, String outputPin) {
            BlueprintGraph.Wire wire = g.outgoingExec(fromNode.id, outputPin);
            if (wire == null) return;
            BlueprintGraph.Node next = g.findNode(wire.toNode);
            if (next == null) return;
            BlueprintNodes.Def def = BlueprintNodes.get(next.type);
            if (def == null || def.execEmitter() == null) return;
            if (!activePath.add(next.id)) {
                warnings.add(BlueprintText.of("loop", next.id).getString());
                return;
            }
            Set<String> prevPath = activePath;
            activePath = new HashSet<>(prevPath);
            line("// @node:" + next.id);
            def.execEmitter().emit(this, next);
            activePath = prevPath;
        }

        @Override
        public String evalEntity(BlueprintGraph.Node node, String inputPin, String fallback) {
            String wired = evalWired(node, inputPin);
            return wired != null ? wired : fallback;
        }

        @Override
        public String evalNumber(BlueprintGraph.Node node, String inputPin, double fallback) {
            String wired = evalWired(node, inputPin);
            return wired != null ? wired : Double.toString(parseDouble(node.values.get(inputPin), fallback));
        }

        @Override
        public String evalBool(BlueprintGraph.Node node, String inputPin, boolean fallback) {
            String wired = evalWired(node, inputPin);
            if (wired != null) return wired;
            String raw = node.values.getOrDefault(inputPin, Boolean.toString(fallback));
            return "true".equalsIgnoreCase(raw) ? "true" : "false";
        }

        @Override
        public String evalString(BlueprintGraph.Node node, String inputPin, String fallback) {
            BlueprintGraph.Wire w = g.incoming(node.id, inputPin);
            if (w != null) {
                BlueprintGraph.Node src = g.findNode(w.fromNode);
                BlueprintNodes.Def sd = src != null ? BlueprintNodes.get(src.type) : null;
                if (sd != null && sd.valueEmitter() != null) {
                    String expr = sd.valueEmitter().eval(this, src, w.fromPin);
                    BlueprintNodes.Pin sp = sd.output(w.fromPin);
                    return sp != null && sp.type() == BlueprintNodes.PinType.NUMBER
                            ? "String.valueOf(" + expr + ")" : expr;
                }
            }
            return quote(node.values.getOrDefault(inputPin, fallback));
        }

        private String evalWired(BlueprintGraph.Node node, String inputPin) {
            BlueprintGraph.Wire w = g.incoming(node.id, inputPin);
            if (w == null) return null;
            BlueprintGraph.Node src = g.findNode(w.fromNode);
            if (src == null) return null;
            BlueprintNodes.Def sd = BlueprintNodes.get(src.type);
            if (sd == null || sd.valueEmitter() == null) return null;
            return sd.valueEmitter().eval(this, src, w.fromPin);
        }

        @Override
        public int parseInt(String raw, int fallback) {
            try { return raw == null ? fallback : Integer.parseInt(raw.trim()); } catch (Exception e) { return fallback; }
        }

        @Override
        public int parseColor(String raw, int fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            try {
                String t = raw.trim();
                if (t.startsWith("0x") || t.startsWith("0X")) return (int) Long.parseLong(t.substring(2), 16);
                if (t.startsWith("#")) return (int) Long.parseLong(t.substring(1), 16) | 0xFF000000;
                return (int) Long.parseLong(t, 16);
            } catch (Exception e) {
                return fallback;
            }
        }
    }

    private static String toClassName(String id) {
        StringBuilder out = new StringBuilder();
        for (String part : id.split("_+")) {
            if (part.isEmpty()) continue;
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.isEmpty() ? "CustomNpcBp" : out.toString();
    }

    private static String quote(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private static double parseDouble(String s, double def) {
        try { return s == null ? def : Double.parseDouble(s.trim()); } catch (Exception e) { return def; }
    }
}
