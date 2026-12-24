package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 逐行对比两段文字，以及把结果画成一列。 */
public final class TextDiff {
    /** 中间这块比它大就不细比了，整块算换掉。 */
    private static final long CELLS = 4_000_000;
    private static final int AROUND = 3, MAX_TEXT = 1 << 20;

    /** {@code kind}：{@code ' '} 没变，{@code '+'} 新的，{@code '-'} 旧的，{@code '@'} 跳过了 {@code before} 行没变的。行号从 1 起，没有是 0。 */
    public record Line(char kind, int before, int after, String text) {}

    private TextDiff() {}

    /** 不是文字，或者太大就是 null。 */
    public static @Nullable String text(byte @Nullable [] data) {
        if (data == null || data.length > MAX_TEXT) return null;
        for (byte b : data) if (b == 0) return null;
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static String[] split(@Nullable String s) {
        if (s == null || s.isEmpty()) return new String[0];
        String[] lines = s.replace("\r\n", "\n").split("\n", -1);
        return lines[lines.length - 1].isEmpty() ? java.util.Arrays.copyOf(lines, lines.length - 1) : lines;   // 最后的换行不算一行
    }

    public static List<Line> plain(@Nullable String s) {
        String[] lines = split(s);
        var out = new ArrayList<Line>(lines.length);
        for (int i = 0; i < lines.length; i++) out.add(new Line(' ', 0, i + 1, lines[i]));
        return out;
    }

    public static List<Line> compare(@Nullable String before, @Nullable String after) { return fold(full(split(before), split(after))); }

    private static List<Line> full(String[] a, String[] b) {
        int head = 0, tail = 0;
        while (head < a.length && head < b.length && a[head].equals(b[head])) head++;
        while (tail < a.length - head && tail < b.length - head && a[a.length - 1 - tail].equals(b[b.length - 1 - tail])) tail++;
        int n = a.length - head - tail, m = b.length - head - tail;
        var out = new ArrayList<Line>();
        for (int i = 0; i < head; i++) out.add(new Line(' ', i + 1, i + 1, a[i]));
        int i = 0, j = 0;
        if ((n + 1L) * (m + 1L) <= CELLS) {
            int w = m + 1;
            int[] common = new int[(n + 1) * w];   // 从这里往后，两边最多有几行相同
            for (int x = n - 1; x >= 0; x--) for (int y = m - 1; y >= 0; y--)
                common[x * w + y] = a[head + x].equals(b[head + y]) ? common[(x + 1) * w + y + 1] + 1 : Math.max(common[(x + 1) * w + y], common[x * w + y + 1]);
            while (i < n && j < m) {
                if (a[head + i].equals(b[head + j])) {
                    out.add(new Line(' ', head + i + 1, head + j + 1, a[head + i]));
                    i++;
                    j++;
                } else if (common[(i + 1) * w + j] >= common[i * w + j + 1]) out.add(old(a, head + i++));
                else out.add(fresh(b, head + j++));
            }
        }
        while (i < n) out.add(old(a, head + i++));
        while (j < m) out.add(fresh(b, head + j++));
        for (int k = tail; k > 0; k--) out.add(new Line(' ', a.length - k + 1, b.length - k + 1, a[a.length - k]));
        return out;
    }

    private static Line old(String[] a, int i) { return new Line('-', i + 1, 0, a[i]); }
    private static Line fresh(String[] b, int i) { return new Line('+', 0, i + 1, b[i]); }

    /** 长段没变的只留挨着改动的几行。 */
    private static List<Line> fold(List<Line> all) {
        var out = new ArrayList<Line>();
        for (int i = 0; i < all.size(); ) {
            if (all.get(i).kind != ' ') {
                out.add(all.get(i++));
                continue;
            }
            int end = i;
            while (end < all.size() && all.get(end).kind == ' ') end++;
            int from = i == 0 ? i : i + AROUND, to = end == all.size() ? end : end - AROUND;
            if (to - from < 2) out.addAll(all.subList(i, end));
            else {
                out.addAll(all.subList(i, from));
                out.add(new Line('@', to - from, 0, ""));
                out.addAll(all.subList(to, end));
            }
            i = end;
        }
        return out;
    }

    private static String number(int n) { return n == 0 ? "" : Integer.toString(n); }

    public static void show(Build ui, List<Line> lines) {
        // 行号会重复，键用第几行
        var rows = new ArrayList<Integer>(lines.size());
        for (int i = 0; i < lines.size(); i++) rows.add(i);
        ui.list(rows, i -> i, 15, i -> {
            Line l = lines.get(i);
            var row = ui.row().widthPercent(100).height(15).gap(6).center();
            if (l.kind == '+') row.background(0x3030B860);
            else if (l.kind == '-') row.background(0x30E05048);
            row.build(() -> {
                if (l.kind == '@') {
                    ui.text(net.minecraft.network.chat.Component.translatable("gui.lordera_creation.files.skipped", l.before)).muted().fontSize(10).padding(8, 0);
                    return;
                }
                ui.text(number(l.before)).muted().fontSize(10).width(30);
                ui.text(number(l.after)).muted().fontSize(10).width(30);
                ui.text(l.kind == ' ' ? "" : String.valueOf(l.kind)).plain().fontSize(11).width(8);
                ui.text(l.text.replace("\t", "    ")).plain().fontSize(11).grow().ellipsis();
            });
        }).widthPercent(100).grow();
    }
}
