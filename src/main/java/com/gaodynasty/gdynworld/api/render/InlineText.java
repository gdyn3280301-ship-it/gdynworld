package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.api.script.client.ClientPart;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import java.util.*;
import java.util.function.Function;

/** Client thread only. Keep a Scope field on a ClientScript, or close it explicitly in an addon. */
public final class InlineText {
    private InlineText() {}

    public sealed interface Part permits Text, Node { String source(); }
    public record Text(String source) implements Part {}
    /** Values must be immutable. Renderer dispatch uses the exact runtime class. */
    public record Node(String source, Object value) implements Part {}

    public interface Renderer<T> {
        /** GUI pixels. Return a nonpositive width to display the original token. */
        default int width(T value, int lineHeight) { return lineHeight; }
        void draw(T value, GuiGraphics gui, Font font, int x, int y, int width, int height);
        default void hover(T value, GuiGraphics gui, Font font, int mouseX, int mouseY) {}
    }
    public interface Handle extends AutoCloseable { @Override void close(); }

    private record Rule(String end, Function<String,?> parse) {}
    private static final Map<String,Deque<Slot<Rule>>> RULES = new LinkedHashMap<>();
    private static final Map<Class<?>,Deque<Slot<Renderer<?>>>> RENDERERS = new HashMap<>();
    private static final Map<Character,List<String>> PREFIXES = new HashMap<>();
    private static final LinkedHashMap<String,List<Part>> CACHE = new LinkedHashMap<>(64,.75f,true);
    private record Slot<V>(V value) {}

    /** Discard resource-dependent results without removing registrations. */
    public static void invalidate() {
        InlineView.clear();
        CACHE.clear();
    }

    private static void changed() {
        invalidate();
        PREFIXES.clear();
        for (String key : RULES.keySet())
            PREFIXES.computeIfAbsent(key.charAt(0), k -> new ArrayList<>()).add(key);
        PREFIXES.values().forEach(keys -> keys.sort(Comparator.comparingInt(String::length).reversed()));
    }

    public static final class Scope extends ClientPart implements Handle {
        private final List<Handle> owned = new ArrayList<>();

        /** The parser gets the body between delimiters. Return Text, a custom value or null (literal fallback). */
        public Handle parser(String prefix, String end, Function<String,?> parser) {
            if (prefix.isEmpty()) throw new IllegalArgumentException("Empty prefix");
            return add(RULES, prefix, new Rule(Objects.requireNonNull(end), Objects.requireNonNull(parser)));
        }

        public Handle literal(String token, String replacement) {
            return parser(token, "", ignored -> new Text(replacement));
        }

        public <T> Handle renderer(Class<T> type, Renderer<T> renderer) {
            return add(RENDERERS, type, renderer);
        }

        // First live registration wins. A later owner waits without overwriting the earlier one.
        private <K,V> Handle add(Map<K,Deque<Slot<V>>> registry, K key, V value) {
            Objects.requireNonNull(key);
            Objects.requireNonNull(value);
            var queue = registry.computeIfAbsent(key, k -> new ArrayDeque<>());
            var slot = new Slot<>(value);
            queue.addLast(slot);
            changed();
            var handle = new Handle() {
                @Override public void close() {
                    if (!owned.remove(this)) return;
                    for (var it = queue.iterator(); it.hasNext();) {
                        if (it.next() == slot) { it.remove(); break; }
                    }
                    if (queue.isEmpty()) registry.remove(key);
                    changed();
                }
            };
            owned.add(handle);
            return handle;
        }

        @Override public void close() {
            while (!owned.isEmpty()) owned.getLast().close();
        }
    }

    @SuppressWarnings("unchecked")
    static Renderer<Object> renderer(Node node) {
        var queue = RENDERERS.get(node.value().getClass());
        return queue == null ? null : (Renderer<Object>) queue.getFirst().value();
    }

    public static List<Part> parse(String source) {
        if (source.length() > 4096) return scan(source);
        var parts = CACHE.computeIfAbsent(source, InlineText::scan);
        if (CACHE.size() > 256) CACHE.pollFirstEntry();
        return parts;
    }

    private static List<Part> scan(String source) {
        var parts = new ArrayList<Part>();
        var text = new StringBuilder();
        for (int i = 0; i < source.length();) {
            var keys = PREFIXES.get(source.charAt(i));
            String prefix = null;
            if (keys != null) for (var key : keys) {
                if (source.startsWith(key, i)) { prefix = key; break; }
            }
            if (prefix == null) {
                text.append(source.charAt(i++));
                continue;
            }
            var rule = RULES.get(prefix).getFirst().value();
            int body = i + prefix.length();
            int end = source.indexOf(rule.end(), body);
            if (end < 0) {
                text.append(source, i, source.length());
                break;
            }
            int next = end + rule.end().length();
            Object value;
            try { value = rule.parse().apply(source.substring(body, end)); }
            catch (RuntimeException invalid) { value = null; }
            if (value == null) text.append(source, i, next);
            else if (value instanceof Text literal) text.append(literal.source());
            else {
                if (!text.isEmpty()) parts.add(new Text(text.toString()));
                text.setLength(0);
                parts.add(new Node(source.substring(i, next), value));
            }
            i = next;
        }
        if (!text.isEmpty()) parts.add(new Text(text.toString()));
        return List.copyOf(parts);
    }
}
