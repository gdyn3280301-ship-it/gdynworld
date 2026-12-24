package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 节点图数据模型（纯 Java，只负责显示、编辑与自动排版，<b>不负责执行</b>）。
 * 支持平移/缩放、端口类型与颜色、连线、分组框、小地图与分层自动排版（供行为树与转换图使用）。
 */
public final class Graph {
    public record Port(String id, String label, String type, int color, boolean input) {}

    public static final class Node {
        public final String id;
        public String title;
        public String subtitle;
        public float x, y, width, height;
        public int headerColor;
        /** 收起来没画的子孙有几个。 */
        public int folded;
        public final List<Port> inputs = new ArrayList<>();
        public final List<Port> outputs = new ArrayList<>();

        public Node(String id, String title, String subtitle, float x, float y, int headerColor) {
            this.id = Objects.requireNonNull(id, "id");
            this.title = title == null ? id : title;
            this.subtitle = subtitle == null ? "" : subtitle;
            this.x = x;
            this.y = y;
            this.width = 148f;
            this.height = 56f;
            this.headerColor = headerColor;
        }

        public Node in(String id, String label, String type, int color) {
            inputs.add(new Port(id, label, type, color, true));
            recomputeHeight();
            return this;
        }

        public Node out(String id, String label, String type, int color) {
            outputs.add(new Port(id, label, type, color, false));
            recomputeHeight();
            return this;
        }

        private void recomputeHeight() {
            int rows = Math.max(1, Math.max(inputs.size(), outputs.size()));
            this.height = 30f + rows * 18f + 8f;
        }
    }

    public record Edge(String fromNode, String fromPort, String toNode, String toPort) {}

    public record Group(String id, String title, float x, float y, float w, float h, int color) {}

    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<Group> groups = new ArrayList<>();

    /** 从上往下的树：父节点底边连子节点顶边，不画端口。配 {@link #autoLayoutTree}。 */
    public boolean down;

    public float panX = 24f;
    public float panY = 24f;
    public float zoom = 1.0f;

    public Node addNode(String id, String title, String subtitle, int headerColor) {
        Node n = new Node(id, title, subtitle, 0f, 0f, headerColor);
        nodes.put(id, n);
        return n;
    }

    public Graph connect(String fromNode, String fromPort, String toNode, String toPort) {
        edges.add(new Edge(fromNode, fromPort, toNode, toPort));
        return this;
    }

    public Graph addGroup(String id, String title, float x, float y, float w, float h, int color) {
        groups.add(new Group(id, title, x, y, w, h, color));
        return this;
    }

    /** 一个端口和它所在的节点。 */
    public record Hit(Node node, Port port) {}

    /** 写了它，玩家就能从端口拉线、拔线；返回 false 表示这两个口不能接。没写就只能看。 */
    public java.util.function.BiPredicate<Hit, Hit> onConnect;
    /** 玩家接上或拔掉一根线以后。 */
    public Runnable onChanged;

    /** 端口在图里的位置。 */
    public static float portY(Node n, int index) { return n.y + 34f + index * 18f; }

    public Hit portAt(float x, float y, float near) {
        for (Node n : nodes.values()) {
            for (int side = 0; side < 2; side++) {
                List<Port> list = side == 0 ? n.inputs : n.outputs;
                for (int i = 0; i < list.size(); i++) if (Math.hypot(x - (n.x + side * n.width), y - portY(n, i)) <= near) return new Hit(n, list.get(i));
            }
        }
        return null;
    }

    /** 一个出口接到一个入口，类型要一样。入口只能接一根，原来的顶掉。 */
    public boolean tryConnect(Hit a, Hit b) {
        if (a.port.input()) {
            Hit t = a;
            a = b;
            b = t;
        }
        if (a.port.input() || !b.port.input() || a.node == b.node || !a.port.type().equals(b.port.type()) || onConnect == null || !onConnect.test(a, b)) return false;
        Hit to = b;
        edges.removeIf(e -> e.toNode().equals(to.node.id) && e.toPort().equals(to.port.id()));
        connect(a.node.id, a.port.id(), b.node.id, b.port.id());
        if (onChanged != null) onChanged.run();
        return true;
    }

    public void disconnect(Edge edge) {
        if (edges.remove(edge) && onChanged != null) onChanged.run();
    }

    /** 挪动缩放到整张图正好看全。太大了就停在字还看得清的大小，从第一个节点那头开始看。 */
    public void fit(float viewW, float viewH) {
        if (nodes.isEmpty()) return;
        float x0 = Float.MAX_VALUE, y0 = x0, x1 = -x0, y1 = -x0;
        for (Node n : nodes.values()) {
            x0 = Math.min(x0, n.x);
            y0 = Math.min(y0, n.y);
            x1 = Math.max(x1, n.x + n.width);
            y1 = Math.max(y1, n.y + n.height);
        }
        setZoom(Math.clamp(Math.min((viewW - 32) / (x1 - x0), (viewH - 32) / (y1 - y0)), 0.6f, 1.25f));
        Node first = nodes.values().iterator().next();
        panX = (x1 - x0) * zoom <= viewW - 16 ? (viewW - (x0 + x1) * zoom) / 2
                : Math.clamp(viewW / 2 - (first.x + first.width / 2) * zoom, viewW - 16 - x1 * zoom, 16 - x0 * zoom);
        panY = (y1 - y0) * zoom <= viewH - 16 ? (viewH - (y0 + y1) * zoom) / 2
                : Math.clamp(viewH / 2 - (first.y + first.height / 2) * zoom, viewH - 16 - y1 * zoom, 16 - y0 * zoom);
    }

    public Node node(String id) { return nodes.get(id); }
    public List<Node> nodes() { return new ArrayList<>(nodes.values()); }
    public List<Edge> edges() { return List.copyOf(edges); }
    public List<Group> groups() { return List.copyOf(groups); }

    public void setZoom(float z) {
        this.zoom = Math.clamp(z, 0.35f, 2.5f);
    }

    /**
     * 排成从上往下的树：同一层一样高，父节点在子节点正中间，左右两棵子树尽量靠拢但不叠。没有父节点的都算根。
     */
    public void autoLayoutTree(float gapX, float gapY) {
        down = true;
        Map<String, List<Node>> kids = new LinkedHashMap<>();
        java.util.Set<String> child = new java.util.HashSet<>();
        for (Edge e : edges) {
            Node to = nodes.get(e.toNode());
            if (to != null && nodes.containsKey(e.fromNode()) && child.add(to.id)) kids.computeIfAbsent(e.fromNode(), k -> new ArrayList<>()).add(to);
        }
        List<Node> tops = new ArrayList<>();
        for (Node n : nodes.values()) if (!child.contains(n.id)) tops.add(n);
        List<Float> rows = new ArrayList<>();
        spread(tops, kids, gapX, 0, rows);
        for (int i = 1; i < rows.size(); i++) rows.set(i, rows.get(i) + rows.get(i - 1) + gapY);
        for (Node n : tops) drop(n, kids, 0, 0, gapY, rows);
    }

    /** 排这几个兄弟，返回每一层最左最右到哪（左右交替放）。先把 x 记成离父节点中心多远。 */
    private static List<float[]> spread(List<Node> list, Map<String, List<Node>> kids, float gap, int depth, List<Float> rows) {
        List<float[]> all = new ArrayList<>();
        float[] at = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Node n = list.get(i);
            if (rows.size() <= depth) rows.add(0f);
            rows.set(depth, Math.max(rows.get(depth), n.height));
            List<float[]> own = new ArrayList<>();
            own.add(new float[]{-n.width / 2, n.width / 2});
            own.addAll(spread(kids.getOrDefault(n.id, List.of()), kids, gap, depth + 1, rows));
            float push = i == 0 ? 0 : -Float.MAX_VALUE;
            for (int d = 0; i > 0 && d < Math.min(all.size(), own.size()); d++) push = Math.max(push, all.get(d)[1] + gap - own.get(d)[0]);
            at[i] = push;
            for (int d = 0; d < own.size(); d++) {
                float l = own.get(d)[0] + push, r = own.get(d)[1] + push;
                if (d < all.size()) {
                    all.get(d)[0] = Math.min(all.get(d)[0], l);
                    all.get(d)[1] = Math.max(all.get(d)[1], r);
                } else all.add(new float[]{l, r});
            }
        }
        if (at.length == 0) return all;
        float middle = (at[0] + at[at.length - 1]) / 2;
        for (int i = 0; i < at.length; i++) list.get(i).x = at[i] - middle;
        for (float[] e : all) {
            e[0] -= middle;
            e[1] -= middle;
        }
        return all;
    }

    private static void drop(Node n, Map<String, List<Node>> kids, float centre, int depth, float gapY, List<Float> rows) {
        float c = centre + n.x;
        n.x = c - n.width / 2;
        n.y = depth == 0 ? 0 : rows.get(depth - 1) + gapY;
        for (Node k : kids.getOrDefault(n.id, List.of())) drop(k, kids, c, depth + 1, gapY, rows);
    }

    /** 将画布屏幕坐标换算为图内逻辑坐标。 */
    public float toGraphX(float screenX, float viewOriginX) {
        return (screenX - viewOriginX - panX) / zoom;
    }

    public float toGraphY(float screenY, float viewOriginY) {
        return (screenY - viewOriginY - panY) / zoom;
    }

    /**
     * 拓扑分层自动排版（从左到右）：保证无重叠、每层居中对齐，适合行为树与状态机查看。
     */
    public void autoLayoutLayered(float colGap, float rowGap) {
        if (nodes.isEmpty()) return;
        Map<String, Integer> inDeg = new LinkedHashMap<>();
        Map<String, List<String>> adj = new LinkedHashMap<>();
        for (String id : nodes.keySet()) {
            inDeg.put(id, 0);
            adj.put(id, new ArrayList<>());
        }
        for (Edge e : edges) {
            if (nodes.containsKey(e.fromNode()) && nodes.containsKey(e.toNode())) {
                adj.get(e.fromNode()).add(e.toNode());
                inDeg.put(e.toNode(), inDeg.get(e.toNode()) + 1);
            }
        }

        // Longest-path layering via Kahn topological sweep
        Map<String, Integer> layer = new LinkedHashMap<>();
        Deque<String> q = new ArrayDeque<>();
        for (var e : inDeg.entrySet()) {
            if (e.getValue() == 0) {
                layer.put(e.getKey(), 0);
                q.add(e.getKey());
            }
        }
        while (!q.isEmpty()) {
            String u = q.poll();
            int lu = layer.getOrDefault(u, 0);
            for (String v : adj.get(u)) {
                int lv = Math.max(layer.getOrDefault(v, 0), lu + 1);
                layer.put(v, lv);
                int deg = inDeg.get(v) - 1;
                inDeg.put(v, deg);
                if (deg == 0) q.add(v);
            }
        }
        // Any remaining cycle nodes get layer 0
        for (String id : nodes.keySet()) layer.putIfAbsent(id, 0);

        Map<Integer, List<Node>> columns = new LinkedHashMap<>();
        int maxLayer = 0;
        for (Node n : nodes.values()) {
            int l = layer.get(n.id);
            maxLayer = Math.max(maxLayer, l);
            columns.computeIfAbsent(l, k -> new ArrayList<>()).add(n);
        }

        float tallest = 0f;
        for (List<Node> col : columns.values()) {
            float h = -rowGap;
            for (Node n : col) h += n.height + rowGap;
            tallest = Math.max(tallest, h);
        }
        float x = 0f;
        for (int l = 0; l <= maxLayer; l++) {
            List<Node> col = columns.get(l);
            if (col == null || col.isEmpty()) continue;
            float maxW = 0f;
            float y = tallest + rowGap;
            for (Node n : col) y -= n.height + rowGap;
            y /= 2;
            for (Node n : col) {
                n.x = x;
                n.y = y;
                maxW = Math.max(maxW, n.width);
                y += n.height + rowGap;
            }
            x += maxW + colGap;
        }
    }
}
