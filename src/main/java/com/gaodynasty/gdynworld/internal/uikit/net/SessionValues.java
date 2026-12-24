package com.gaodynasty.gdynworld.internal.uikit.net;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 会话里能传的值：种类、大小上限、编码。大小一律按 UTF-8 字节算。 */
public final class SessionValues {
    public static final int STRING_BYTES = 2048, ITEMS = 256, ITEM_BYTES = 256, FIELDS = 128, NAME_BYTES = 64, VIEW_BYTES = 128, ARGS = 8;
    public static final int STATE_BYTES = 32 * 1024, ACTION_BYTES = 4 * 1024;
    private static final int BOOL = 0, INT = 1, LONG = 2, FLOAT = 3, DOUBLE = 4, STRING = 5, STRINGS = 6, INTS = 7;

    private SessionValues() {}

    /** 查过的值，列表换成不可变副本。不能传的抛 {@link IllegalArgumentException}。 */
    @SuppressWarnings("unchecked")
    public static <T> T copy(T v) {
        T out = v instanceof List<?> l ? (T) List.copyOf(l) : v;
        size(out);
        return out;
    }

    public static int kind(Object v) {
        return switch (v) {
            case Boolean b -> BOOL;
            case Integer i -> INT;
            case Long l -> LONG;
            case Float f -> FLOAT;
            case Double d -> DOUBLE;
            case String s -> STRING;
            case List<?> l -> l.isEmpty() || l.getFirst() instanceof String ? STRINGS : INTS;
            case null, default -> throw new IllegalArgumentException("Not a session value: " + (v == null ? "null" : v.getClass().getName()));
        };
    }

    /** 空列表分不出装什么，两种列表之间都放行。 */
    public static boolean fits(int kind, Object v) {
        int k = kind(v);
        return k == kind || k >= STRINGS && kind >= STRINGS;
    }

    /** 编码后占几个字节（略往大里算）。超出单值上限、小数不是正常数时抛异常。 */
    public static int size(Object v) {
        return switch (kind(v)) {
            case BOOL -> 2;
            case INT, FLOAT -> {
                if (v instanceof Float f && !Float.isFinite(f)) throw new IllegalArgumentException("Not a finite number: " + f);
                yield 6;
            }
            case LONG, DOUBLE -> {
                if (v instanceof Double d && !Double.isFinite(d)) throw new IllegalArgumentException("Not a finite number: " + d);
                yield 10;
            }
            case STRING -> 3 + bytes((String) v, STRING_BYTES);
            case STRINGS -> {
                int n = 4;
                for (Object o : items(v)) {
                    if (!(o instanceof String s)) throw new IllegalArgumentException("Mixed list");
                    n += 3 + bytes(s, ITEM_BYTES);
                }
                yield n;
            }
            default -> {
                for (Object o : items(v)) if (!(o instanceof Integer)) throw new IllegalArgumentException("List items must be String or Integer");
                yield 4 + 5 * items(v).size();
            }
        };
    }

    private static List<?> items(Object v) {
        List<?> l = (List<?>) v;
        if (l.size() > ITEMS) throw new IllegalArgumentException("List has " + l.size() + " items, at most " + ITEMS);
        return l;
    }

    public static int bytes(String s, int max) {
        int n = s.getBytes(StandardCharsets.UTF_8).length;
        if (n > max) throw new IllegalArgumentException("Text takes " + n + " bytes, at most " + max);
        return n;
    }

    public static int actionSize(String name, List<?> args) {
        if (args.size() > ARGS) throw new IllegalArgumentException("At most " + ARGS + " arguments");
        int n = 16 + bytes(name, NAME_BYTES);
        for (Object a : args) n += size(a);
        if (n > ACTION_BYTES) throw new IllegalArgumentException("Action takes " + n + " bytes, at most " + ACTION_BYTES);
        return n;
    }

    // ---- 编码。读的一侧先看长度再分配 ----

    static void text(FriendlyByteBuf b, String s) {
        byte[] raw = s.getBytes(StandardCharsets.UTF_8);
        b.writeVarInt(raw.length);
        b.writeBytes(raw);
    }

    static String text(FriendlyByteBuf b, int max) {
        int n = b.readVarInt();
        if (n < 0 || n > max || n > b.readableBytes()) throw new DecoderException("Text of " + n + " bytes, at most " + max);
        String s = b.toString(b.readerIndex(), n, StandardCharsets.UTF_8);
        b.skipBytes(n);
        return s;
    }

    static int count(FriendlyByteBuf b, int max) {
        int n = b.readVarInt();
        if (n < 0 || n > max) throw new DecoderException("Count " + n + ", at most " + max);
        return n;
    }

    static void write(FriendlyByteBuf b, Object v) {
        int k = kind(v);
        b.writeByte(k);
        switch (k) {
            case BOOL -> b.writeBoolean((Boolean) v);
            case INT -> b.writeInt((Integer) v);
            case LONG -> b.writeLong((Long) v);
            case FLOAT -> b.writeFloat((Float) v);
            case DOUBLE -> b.writeDouble((Double) v);
            case STRING -> text(b, (String) v);
            default -> {
                List<?> l = (List<?>) v;
                b.writeVarInt(l.size());
                for (Object o : l) if (o instanceof String s) text(b, s); else b.writeInt((Integer) o);
            }
        }
    }

    static Object read(FriendlyByteBuf b) {
        int k = b.readByte();
        Object v = switch (k) {
            case BOOL -> b.readBoolean();
            case INT -> b.readInt();
            case LONG -> b.readLong();
            case FLOAT -> b.readFloat();
            case DOUBLE -> b.readDouble();
            case STRING -> text(b, STRING_BYTES);
            case STRINGS, INTS -> {
                int n = count(b, ITEMS);
                List<Object> l = new ArrayList<>(n);
                for (int i = 0; i < n; i++) l.add(k == STRINGS ? (Object) text(b, ITEM_BYTES) : (Object) b.readInt());
                yield List.copyOf(l);
            }
            default -> throw new DecoderException("Unknown value kind " + k);
        };
        if (v instanceof Float f && !Float.isFinite(f) || v instanceof Double d && !Double.isFinite(d)) throw new DecoderException("Not a finite number");
        return v;
    }

    static void write(FriendlyByteBuf b, Map<String, Object> fields) {
        b.writeVarInt(fields.size());
        fields.forEach((k, v) -> {
            text(b, k);
            write(b, v);
        });
    }

    static Map<String, Object> fields(FriendlyByteBuf b) {
        limit(b, STATE_BYTES + 1024);
        int n = count(b, FIELDS);
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) out.put(text(b, NAME_BYTES), read(b));
        return out;
    }

    static void limit(FriendlyByteBuf b, int max) {
        if (b.readableBytes() > max) throw new DecoderException("Packet of " + b.readableBytes() + " bytes, at most " + max);
    }
}
