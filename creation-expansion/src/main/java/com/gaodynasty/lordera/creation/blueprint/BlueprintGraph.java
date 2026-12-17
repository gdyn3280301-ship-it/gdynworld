package com.gaodynasty.lordera.creation.blueprint;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * UE 风格蓝图的数据模型与 {@code .bp.json} 读写。
 * <p>
 * 一张蓝图由节点（{@link Node}）与连线（{@link Wire}）组成，最终由 {@link BlueprintCodegen}
 * 转译为标准 {@code NpcScript} Java 源码并交给本体热重载运行。
 */
public final class BlueprintGraph {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public String id = "custom_npc_bp";
    public String displayName = "NPC 蓝图";
    public int nextNodeId = 1;
    public final List<Node> nodes = new ArrayList<>();
    public final List<Wire> wires = new ArrayList<>();

    public static final class Node {
        public String id;
        public String type;
        public float x;
        public float y;
        /** 输入引脚的常量默认值（未连线时使用）。 */
        public Map<String, String> values = new LinkedHashMap<>();

        public Node() {}

        public Node(String id, String type, float x, float y) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.y = y;
        }
    }

    public static final class Wire {
        public String fromNode;
        public String fromPin;
        public String toNode;
        public String toPin;

        public Wire() {}

        public Wire(String fromNode, String fromPin, String toNode, String toPin) {
            this.fromNode = fromNode;
            this.fromPin = fromPin;
            this.toNode = toNode;
            this.toPin = toPin;
        }
    }

    public Node addNode(String type, float x, float y) {
        Node n = new Node("n" + (nextNodeId++), type, x, y);
        BlueprintNodes.Def def = BlueprintNodes.get(type);
        if (def != null) {
            for (BlueprintNodes.Pin pin : def.inputs()) {
                if (pin.type() != BlueprintNodes.PinType.EXEC && pin.defaultValue() != null) {
                    n.values.put(pin.id(), pin.defaultValue());
                }
            }
        }
        nodes.add(n);
        return n;
    }

    public Node findNode(String id) {
        for (Node n : nodes) {
            if (n.id.equals(id)) return n;
        }
        return null;
    }

    public void removeNode(String id) {
        nodes.removeIf(n -> n.id.equals(id));
        wires.removeIf(w -> w.fromNode.equals(id) || w.toNode.equals(id));
    }

    /** 连接两个引脚：Exec 输出一对一，Data 输入一对一（重连时自动替换旧线）。 */
    public boolean connect(String fromNode, String fromPin, String toNode, String toPin) {
        if (fromNode.equals(toNode)) return false;
        Node fn = findNode(fromNode);
        Node tn = findNode(toNode);
        if (fn == null || tn == null) return false;
        BlueprintNodes.Def fd = BlueprintNodes.get(fn.type);
        BlueprintNodes.Def td = BlueprintNodes.get(tn.type);
        if (fd == null || td == null) return false;
        BlueprintNodes.Pin fp = fd.output(fromPin);
        BlueprintNodes.Pin tp = td.input(toPin);
        if (fp == null || tp == null) return false;
        if (!BlueprintNodes.compatible(fp.type(), tp.type())) return false;

        if (fp.type() == BlueprintNodes.PinType.EXEC) {
            wires.removeIf(w -> w.fromNode.equals(fromNode) && w.fromPin.equals(fromPin));
        } else {
            wires.removeIf(w -> w.toNode.equals(toNode) && w.toPin.equals(toPin));
        }
        wires.removeIf(w -> w.fromNode.equals(fromNode) && w.fromPin.equals(fromPin)
                && w.toNode.equals(toNode) && w.toPin.equals(toPin));
        wires.add(new Wire(fromNode, fromPin, toNode, toPin));
        return true;
    }

    public void disconnectPin(String nodeId, String pinId, boolean isInput) {
        if (isInput) {
            wires.removeIf(w -> w.toNode.equals(nodeId) && w.toPin.equals(pinId));
        } else {
            wires.removeIf(w -> w.fromNode.equals(nodeId) && w.fromPin.equals(pinId));
        }
    }

    public Wire incoming(String nodeId, String inputPin) {
        for (Wire w : wires) {
            if (w.toNode.equals(nodeId) && w.toPin.equals(inputPin)) return w;
        }
        return null;
    }

    public Wire outgoingExec(String nodeId, String outputPin) {
        for (Wire w : wires) {
            if (w.fromNode.equals(nodeId) && w.fromPin.equals(outputPin)) return w;
        }
        return null;
    }

    /** 创建一个开箱即用的默认示范蓝图：受击时回血并放音效 + 粒子。 */
    public static BlueprintGraph sample(String id) {
        BlueprintGraph g = new BlueprintGraph();
        g.id = sanitizeId(id);
        g.displayName = "反击蓝图 (" + g.id + ")";
        Node ev = g.addNode("event.on_hurt", 30, 50);
        Node msg = g.addNode("action.message", 230, 30);
        msg.values.put("text", "竟敢偷袭我！");
        Node beam = g.addNode("action.beam_fx", 440, 30);
        beam.values.put("color", "0xFF5CEBFF");
        Node dmg = g.addNode("action.damage", 650, 30);
        dmg.values.put("amount", "6.0");

        g.connect(ev.id, "exec", msg.id, "exec");
        g.connect(msg.id, "exec", beam.id, "exec");
        g.connect(ev.id, "attacker", beam.id, "target");
        g.connect(beam.id, "exec", dmg.id, "exec");
        g.connect(ev.id, "attacker", dmg.id, "target");
        return g;
    }

    public static String sanitizeId(String raw) {
        if (raw == null || raw.isBlank()) return "custom_npc_bp";
        String cleaned = raw.trim().toLowerCase().replaceAll("[^a-z0-9_]", "_");
        if (cleaned.isEmpty() || Character.isDigit(cleaned.charAt(0))) {
            cleaned = "bp_" + cleaned;
        }
        return cleaned;
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
    }

    public static BlueprintGraph load(Path file) throws IOException {
        String json = Files.readString(file, StandardCharsets.UTF_8);
        BlueprintGraph g = GSON.fromJson(json, BlueprintGraph.class);
        if (g == null) g = new BlueprintGraph();
        if (g.id == null || g.id.isBlank()) g.id = sanitizeId(file.getFileName().toString().replace(".bp.json", ""));
        for (Node n : g.nodes) {
            if (n.values == null) n.values = new LinkedHashMap<>();
        }
        return g;
    }
}
