package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.api.script.client.ClientPart;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 内联标记：写在普通文字里的 {@code [名字:值 参数=值]}，成对的写 {@code [名字]内容[/名字]}（{@code [/]} 关最近的一个），可以嵌套。
 * 核心只管解析和转义，每个标记是什么意思由脚本用 {@link Scope} 登记。
 * <ul>
 *   <li>值里有空格或方括号就加引号：{@code [tip:"小麦 [item:wheat]"]}，引号里的引号写 {@code \"}。</li>
 *   <li>{@code [[} 是一个左方括号；{@code [raw]…[/raw]} 里面全部原样。</li>
 *   <li>没登记的、写错的、没关上的，按原文显示。</li>
 * </ul>
 * 只在客户端主线程用。
 */
public final class InlineText {
    private InlineText() {}

    /** 一个标记。{@code source} 是它的原文，值和参数没写就是空的。 */
    public record Tag(String source, String name, String value, Map<String, String> args) {
        public boolean has(String key) { return args.containsKey(key); }

        public String get(String key, String fallback) { return args.getOrDefault(key, fallback); }

        /** 写的不是数字就用后备值。 */
        public float number(String key, float fallback) {
            try { return Float.parseFloat(args.getOrDefault(key, "")); }
            catch (NumberFormatException e) { return fallback; }
        }

        /** {@code #RRGGBB}、{@code #AARRGGBB} 或原版颜色名（red、gold……），认不出来是 null。 */
        public static @Nullable Integer color(String text) {
            var named = net.minecraft.ChatFormatting.getByName(text);
            if (named != null) return named.getColor() == null ? null : 0xFF000000 | named.getColor();
            if (!text.startsWith("#") || text.length() != 7 && text.length() != 9) return null;
            try {
                int c = (int) Long.parseLong(text.substring(1), 16);
                return text.length() == 7 ? 0xFF000000 | c : c;
            } catch (NumberFormatException e) { return null; }
        }
    }

    public sealed interface Part permits Text, Icon, Span {}

    public record Text(String text) implements Part {}

    public record Icon(Tag tag, Widget widget) implements Part {}

    public record Span(Tag tag, BiFunction<Tag, Look, Look> rule, List<Part> parts) implements Part {
        Look look(Look outer) {
            try {
                Look mine = rule.apply(tag, outer);
                return mine == null ? outer : mine;
            } catch (RuntimeException broken) { return outer; }
        }
    }

    /** 占一块地方的东西：物品、图标、小条……不可变。 */
    public interface Widget {
        /** 占多宽，{@code size} 是这一行图标的边长。 */
        default float width(int size) { return size; }

        void draw(Canvas at);

        /** 鼠标停在上面时画提示。 */
        default void hover(GuiGraphics gui, Font font, int mouseX, int mouseY) {}

        /** 能点就返回点了做什么。 */
        default @Nullable Runnable click() { return null; }
    }

    /** 左上角是 (0,0)。 */
    public record Canvas(GuiGraphics gui, Font font, float width, float height, boolean hovered, float seconds) {}

    // ---- 登记 ----

    private sealed interface Rule permits Leaf, Pair, Macro {}
    private record Leaf(Function<Tag, @Nullable Widget> make) implements Rule {}
    private record Pair(BiFunction<Tag, Look, @Nullable Look> look) implements Rule {}
    private record Macro(Function<Tag, @Nullable String> expand) implements Rule {}

    /** 同名的后登记的生效，它撤掉以后前一个接着用。 */
    private static final Map<String, Deque<Object[]>> RULES = new HashMap<>(), ACTIONS = new HashMap<>();
    private static final LinkedHashMap<String, List<Part>> CACHE = new LinkedHashMap<>(64, .75f, true);
    private static int version;

    /** 同样的原文可能解析出不同结果时会变，自己缓存排版的人拿来比。 */
    public static int version() { return version; }

    /** 标记用到的外部东西变了（图标换了大小之类）时调，登记的规则不动。 */
    public static void invalidate() {
        version++;
        InlineView.clear();
        CACHE.clear();
    }

    /** 放进客户端脚本的字段里，脚本停用或重载时自动撤掉它登记的。附属自己建的要自己 {@link #close}。 */
    public static final class Scope extends ClientPart implements AutoCloseable {
        private final List<Runnable> undo = new ArrayList<>();

        /** 单个的标记变成一块东西。返回 null 或出错就按原文显示。 */
        public Scope icon(String name, Function<Tag, @Nullable Widget> make) { return add(RULES, name, new Leaf(make)); }

        /** 成对的标记改里面内容的样子：拿到外层的样子，返回新的。里面可以再套别的标记。 */
        public Scope pair(String name, BiFunction<Tag, Look, @Nullable Look> look) { return add(RULES, name, new Pair(look)); }

        /** 单个的标记展开成另一段带标记的文字。把别人写的字拼进去要先 {@link InlineText#escape}。 */
        public Scope macro(String name, Function<Tag, @Nullable String> expand) { return add(RULES, name, new Macro(expand)); }

        /** 点了 {@link Look#action} 指着这个名字（标记的值）的东西时做什么。 */
        public Scope action(String name, Consumer<Tag> run) { return add(ACTIONS, name, run); }

        private Scope add(Map<String, Deque<Object[]>> to, String name, Object value) {
            if (name.isEmpty()) throw new IllegalArgumentException("Empty name");
            if (to == RULES && (name.equals("raw") || !name.chars().allMatch(InlineText::nameChar))) throw new IllegalArgumentException("Bad tag name: " + name);
            Object[] slot = {Objects.requireNonNull(value)};
            to.computeIfAbsent(name, k -> new ArrayDeque<>()).addLast(slot);
            undo.add(() -> {
                var queue = to.get(name);
                queue.remove(slot);
                if (queue.isEmpty()) to.remove(name);
            });
            invalidate();
            return this;
        }

        @Override public void close() {
            if (undo.isEmpty()) return;
            undo.forEach(Runnable::run);
            undo.clear();
            invalidate();
        }
    }

    /** 做这个标记指着的事，没人登记返回 false。 */
    @SuppressWarnings("unchecked")
    public static boolean act(Tag tag) {
        var queue = ACTIONS.get(tag.value());
        if (queue == null) return false;
        ((Consumer<Tag>) queue.getLast()[0]).accept(tag);
        return true;
    }

    // ---- 解析 ----

    /** 让一段字原样显示，里面的方括号不当标记。 */
    public static String escape(String text) { return text.replace("[", "[["); }

    public static List<Part> parse(String source) {
        if (source.indexOf('[') < 0) return source.isEmpty() ? List.of() : List.of(new Text(source));
        if (source.length() > 4096) return parse(source, 0);
        var known = CACHE.get(source);
        if (known != null) return known;
        var parts = parse(source, 0);
        CACHE.put(source, parts);
        if (CACHE.size() > 256) CACHE.pollFirstEntry();
        return parts;
    }

    /** 去掉标记只留字，图标没有字。 */
    public static String plain(String source) {
        var out = new StringBuilder();
        plain(parse(source), out);
        return out.toString();
    }

    private static void plain(List<Part> parts, StringBuilder out) {
        for (var p : parts) {
            if (p instanceof Text t) out.append(t.text);
            else if (p instanceof Span s) plain(s.parts, out);
        }
    }

    private static boolean nameChar(int c) { return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.'; }

    /** 正在写的一层。{@code tag} 是空的就是最外层。 */
    private static final class Level {
        final @Nullable Tag tag;
        final BiFunction<Tag, Look, Look> rule;
        final List<Part> parts = new ArrayList<>();

        Level(@Nullable Tag tag, BiFunction<Tag, Look, Look> rule) {
            this.tag = tag;
            this.rule = rule;
        }

        void text(String s) {
            if (s.isEmpty()) return;
            if (!parts.isEmpty() && parts.getLast() instanceof Text t) parts.set(parts.size() - 1, new Text(t.text + s));
            else parts.add(new Text(s));
        }

        void all(List<Part> more) {
            for (var p : more) if (p instanceof Text t) text(t.text); else parts.add(p);
        }
    }

    private static List<Part> parse(String s, int depth) {
        var open = new ArrayDeque<Level>();
        open.push(new Level(null, null));
        int from = 0;
        for (int at; (at = s.indexOf('[', from)) >= 0; ) {
            var here = open.peek();
            here.text(s.substring(from, at));
            if (s.startsWith("[[", at)) {
                here.text("[");
                from = at + 2;
                continue;
            }
            int end;
            if (s.startsWith("[raw]", at) && (end = s.indexOf("[/raw]", at)) > 0) {
                here.text(s.substring(at + 5, end));
                from = end + 6;
                continue;
            }
            if (s.startsWith("[/", at) && (end = s.indexOf(']', at)) > 0) {
                String name = s.substring(at + 2, end);
                boolean match = open.size() > 1 && name.isEmpty();
                for (var l : open) match |= l.tag != null && l.tag.name.equals(name);
                if (match) {
                    // 里面忘了关的当普通字
                    while (!name.isEmpty() && !open.peek().tag.name.equals(name)) giveUp(open);
                    var done = open.pop();
                    open.peek().parts.add(new Span(done.tag, done.rule, List.copyOf(done.parts)));
                    from = end + 1;
                    continue;
                }
            }
            Tag tag = read(s, at);
            var rules = tag == null ? null : RULES.get(tag.name);
            if (rules == null || !enter(open, tag, (Rule) rules.getLast()[0], depth)) {
                here.text("[");
                from = at + 1;
            } else from = at + tag.source.length();
        }
        open.peek().text(s.substring(from));
        while (open.size() > 1) giveUp(open);
        return List.copyOf(open.peek().parts);
    }

    private static void giveUp(Deque<Level> open) {
        var lost = open.pop();
        open.peek().text(lost.tag.source);
        open.peek().all(lost.parts);
    }

    private static boolean enter(Deque<Level> open, Tag tag, Rule rule, int depth) {
        try {
            switch (rule) {
                case Leaf leaf -> {
                    var widget = leaf.make.apply(tag);
                    if (widget == null) return false;
                    open.peek().parts.add(new Icon(tag, widget));
                }
                case Pair pair -> {
                    if (open.size() > 32 || pair.look.apply(tag, Look.PLAIN) == null) return false;
                    open.push(new Level(tag, pair.look));
                }
                case Macro macro -> {
                    String more = depth >= 8 ? null : macro.expand.apply(tag);
                    if (more == null) return false;
                    open.peek().all(parse(more, depth + 1));
                }
            }
            return true;
        } catch (RuntimeException invalid) { return false; }
    }

    /** 从 {@code [} 开始读一个标记，不成形返回 null。 */
    private static @Nullable Tag read(String s, int start) {
        int[] at = {start + 1};
        int n = s.length();
        while (at[0] < n && nameChar(s.charAt(at[0]))) at[0]++;
        String name = s.substring(start + 1, at[0]), value = "";
        if (name.isEmpty()) return null;
        if (at[0] < n && s.charAt(at[0]) == ':') {
            at[0]++;
            value = word(s, at);
            if (value == null) return null;
        }
        Map<String, String> args = new LinkedHashMap<>();
        while (true) {
            int gap = at[0];
            while (at[0] < n && s.charAt(at[0]) == ' ') at[0]++;
            if (at[0] >= n) return null;
            if (s.charAt(at[0]) == ']') return new Tag(s.substring(start, at[0] + 1), name, value, Collections.unmodifiableMap(args));
            int key = at[0];
            while (at[0] < n && nameChar(s.charAt(at[0]))) at[0]++;
            if (gap == key || key == at[0]) return null;
            String k = s.substring(key, at[0]), v = "";
            if (at[0] < n && s.charAt(at[0]) == '=') {
                at[0]++;
                v = word(s, at);
                if (v == null) return null;
            }
            args.put(k, v);
        }
    }

    private static @Nullable String word(String s, int[] at) {
        int n = s.length();
        if (at[0] < n && s.charAt(at[0]) == '"') {
            var out = new StringBuilder();
            for (int i = at[0] + 1; i < n; i++) {
                char c = s.charAt(i);
                if (c == '"') {
                    at[0] = i + 1;
                    return out.toString();
                }
                out.append(c == '\\' && i + 1 < n ? s.charAt(++i) : c);
            }
            return null;
        }
        int from = at[0];
        while (at[0] < n && " []\n\"".indexOf(s.charAt(at[0])) < 0) at[0]++;
        return s.substring(from, at[0]);
    }
}
