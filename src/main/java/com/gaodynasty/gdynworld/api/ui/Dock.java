package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 编辑器停靠与分栏布局模型（纯 Java，支持左右/上下拆分、选项卡、双击最大化、布局序列化与一键恢复默认）。
 */
public final class Dock {
    public enum Axis { HORIZONTAL, VERTICAL }

    public sealed interface Node permits SplitNode, TabGroup {}

    public static final class SplitNode implements Node {
        public final Axis axis;
        public float ratio;
        /** 双击分隔线回到这个比例。 */
        public final float usual;
        public Node first;
        public Node second;

        public SplitNode(Axis axis, float ratio, Node first, Node second) {
            this.axis = axis;
            this.ratio = usual = Math.clamp(ratio, 0.08f, 0.92f);
            this.first = Objects.requireNonNull(first, "first");
            this.second = Objects.requireNonNull(second, "second");
        }
    }

    public static final class TabGroup implements Node {
        public final List<String> panelIds = new ArrayList<>();
        public int activeIndex = 0;

        public TabGroup(String... ids) {
            for (String id : ids) if (id != null && !id.isEmpty()) panelIds.add(id);
        }

        public String activePanelId() {
            if (panelIds.isEmpty()) return "";
            return panelIds.get(Math.clamp(activeIndex, 0, panelIds.size() - 1));
        }
    }

    public record PanelDef(String id, String title, Consumer<Build> content) {}

    private final Map<String, PanelDef> panels = new LinkedHashMap<>();
    private final Node defaultRoot;
    private Node root;
    private String maximizedPanelId = null;

    public Dock(Node defaultRoot) {
        this.defaultRoot = Objects.requireNonNull(defaultRoot, "defaultRoot");
        this.root = cloneNode(defaultRoot);
    }

    public static SplitNode splitH(float ratio, Node left, Node right) {
        return new SplitNode(Axis.HORIZONTAL, ratio, left, right);
    }

    public static SplitNode splitV(float ratio, Node top, Node bottom) {
        return new SplitNode(Axis.VERTICAL, ratio, top, bottom);
    }

    public static TabGroup tabs(String... panelIds) {
        return new TabGroup(panelIds);
    }

    public Dock panel(String id, String title, Consumer<Build> content) {
        panels.put(id, new PanelDef(id, title, content));
        return this;
    }

    private String name;
    private boolean restored;

    /** 起个名字，玩家拖好的分栏就记在本机，下次打开照旧。 */
    public Dock remember(String name) {
        this.name = name;
        return this;
    }

    public String name() { return name; }

    /** 第一次画之前返回 true，只有一次。 */
    public boolean firstTime() {
        boolean first = !restored;
        restored = true;
        return first;
    }

    public PanelDef panel(String id) { return panels.get(id); }
    public Node root() { return root; }
    public String maximizedPanelId() { return maximizedPanelId; }

    public void toggleMaximize(String panelId) {
        if (Objects.equals(maximizedPanelId, panelId)) maximizedPanelId = null;
        else maximizedPanelId = panelId;
    }

    public enum Side { CENTER, LEFT, RIGHT, TOP, BOTTOM }

    /** 正拖着的面板松手会放到哪。 */
    public record Hint(TabGroup group, Side side) {}

    private Hint hint;

    public Hint hint() { return hint; }
    public void hint(Hint h) { hint = h; }

    private static TabGroup group(Node n, String id) {
        if (n instanceof TabGroup t) return t.panelIds.contains(id) ? t : null;
        var s = (SplitNode) n;
        TabGroup found = group(s.first, id);
        return found != null ? found : group(s.second, id);
    }

    private static TabGroup first(Node n) { return n instanceof SplitNode s ? first(s.first) : (TabGroup) n; }

    /** 去掉空了的面板组，两边只剩一边时另一边占满。全空了返回 null。 */
    private static Node prune(Node n) {
        if (n instanceof TabGroup t) return t.panelIds.isEmpty() ? null : t;
        var s = (SplitNode) n;
        Node a = prune(s.first), b = prune(s.second);
        if (a == null || b == null) return a == null ? b : a;
        s.first = a;
        s.second = b;
        return s;
    }

    private void remove(String id) {
        TabGroup from = group(root, id);
        if (from == null) return;
        from.panelIds.remove(id);
        from.activeIndex = Math.clamp(from.activeIndex, 0, Math.max(0, from.panelIds.size() - 1));
        Node left = prune(root);
        root = left == null ? new TabGroup() : left;
    }

    /** 把面板挪到另一组里，或者挪到那一组的某一边。 */
    public void move(String id, TabGroup to, Side side) {
        if (side == Side.CENTER) {
            if (to.panelIds.contains(id)) return;
            to.panelIds.add(id);   // 先放进去，那一组就不会被当成空的
            Node kept = root;
            TabGroup from = other(kept, id, to);
            if (from != null) {
                from.panelIds.remove(id);
                from.activeIndex = Math.clamp(from.activeIndex, 0, Math.max(0, from.panelIds.size() - 1));
                root = prune(root);
            }
            to.activeIndex = to.panelIds.size() - 1;
            return;
        }
        if (to.panelIds.size() == 1 && to.panelIds.contains(id)) return;
        remove(id);
        TabGroup fresh = tabs(id);
        boolean before = side == Side.LEFT || side == Side.TOP;
        var split = new SplitNode(side == Side.LEFT || side == Side.RIGHT ? Axis.HORIZONTAL : Axis.VERTICAL, 0.5f, before ? fresh : to, before ? to : fresh);
        root = replace(root, to, split);
    }

    private static TabGroup other(Node n, String id, TabGroup not) {
        if (n instanceof TabGroup t) return t != not && t.panelIds.contains(id) ? t : null;
        var s = (SplitNode) n;
        TabGroup found = other(s.first, id, not);
        return found != null ? found : other(s.second, id, not);
    }

    private static Node replace(Node n, Node old, Node with) {
        if (n == old) return with;
        if (n instanceof SplitNode s) {
            s.first = replace(s.first, old, with);
            s.second = replace(s.second, old, with);
        }
        return n;
    }

    /** 拿出去。返回的动作把它放回来：这期间布局没动过就回原处，动过就进第一组。 */
    public Runnable take(String id) {
        maximizedPanelId = null;
        Node before = cloneNode(root);
        remove(id);
        String after = serializeLayout();
        return () -> {
            if (group(root, id) != null) return;
            if (serializeLayout().equals(after)) root = before;
            else first(root).panelIds.add(id);
        };
    }

    public void resetLayout() {
        this.root = cloneNode(defaultRoot);
        this.maximizedPanelId = null;
    }

    /** 将当前分栏比例与选中标签序列化为轻量字符串，便于持久化到本地配置。 */
    public String serializeLayout() {
        StringBuilder sb = new StringBuilder();
        writeNode(root, sb);
        return sb.toString();
    }

    /** 从序列化字符串恢复布局；格式不合法时安全回退默认布局。 */
    public boolean restoreLayout(String data) {
        if (data == null || data.isBlank()) return false;
        try {
            int[] pos = {0};
            Node parsed = readNode(data, pos);
            if (parsed != null) {
                this.root = parsed;
                this.maximizedPanelId = null;
                if (!panels.isEmpty()) {
                    strip(parsed);   // 已经没有的面板
                    Node left = prune(parsed);
                    root = parsed = left == null ? new TabGroup() : left;
                }
                // 存的时候正好在单独窗口里、或者后来新加的面板，补回来
                for (String id : panels.keySet()) if (group(parsed, id) == null) first(parsed).panelIds.add(id);
                return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    private void strip(Node n) {
        if (n instanceof SplitNode s) {
            strip(s.first);
            strip(s.second);
        } else if (n instanceof TabGroup t) {
            t.panelIds.removeIf(id -> !panels.containsKey(id));
            t.activeIndex = Math.clamp(t.activeIndex, 0, Math.max(0, t.panelIds.size() - 1));
        }
    }

    private static Node cloneNode(Node n) {
        if (n instanceof SplitNode s) {
            return new SplitNode(s.axis, s.ratio, cloneNode(s.first), cloneNode(s.second));
        }
        TabGroup tg = (TabGroup) n;
        TabGroup copy = new TabGroup(tg.panelIds.toArray(String[]::new));
        copy.activeIndex = tg.activeIndex;
        return copy;
    }

    private static void writeNode(Node n, StringBuilder sb) {
        if (n instanceof SplitNode s) {
            sb.append(s.axis == Axis.HORIZONTAL ? "H(" : "V(")
              .append(String.format(java.util.Locale.ROOT, "%.3f", s.ratio)).append(',');
            writeNode(s.first, sb);
            sb.append(',');
            writeNode(s.second, sb);
            sb.append(')');
        } else {
            TabGroup tg = (TabGroup) n;
            sb.append("T(").append(tg.activeIndex);
            for (String id : tg.panelIds) sb.append(',').append(id);
            sb.append(')');
        }
    }

    private static Node readNode(String s, int[] pos) {
        char kind = s.charAt(pos[0]++);
        if (s.charAt(pos[0]++) != '(') throw new IllegalArgumentException("Expected '('");
        if (kind == 'H' || kind == 'V') {
            int comma = s.indexOf(',', pos[0]);
            float ratio = Float.parseFloat(s.substring(pos[0], comma));
            pos[0] = comma + 1;
            Node first = readNode(s, pos);
            if (s.charAt(pos[0]++) != ',') throw new IllegalArgumentException("Expected ','");
            Node second = readNode(s, pos);
            if (s.charAt(pos[0]++) != ')') throw new IllegalArgumentException("Expected ')'");
            return new SplitNode(kind == 'H' ? Axis.HORIZONTAL : Axis.VERTICAL, ratio, first, second);
        } else if (kind == 'T') {
            int close = s.indexOf(')', pos[0]);
            String[] parts = s.substring(pos[0], close).split(",");
            pos[0] = close + 1;
            int active = Integer.parseInt(parts[0]);
            TabGroup tg = new TabGroup();
            for (int i = 1; i < parts.length; i++) if (!parts[i].isEmpty()) tg.panelIds.add(parts[i]);
            tg.activeIndex = Math.clamp(active, 0, Math.max(0, tg.panelIds.size() - 1));
            return tg;
        }
        throw new IllegalArgumentException("Unknown node kind: " + kind);
    }
}
