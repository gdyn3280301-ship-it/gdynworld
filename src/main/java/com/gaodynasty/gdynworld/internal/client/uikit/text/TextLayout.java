package com.gaodynasty.gdynworld.internal.client.uikit.text;

import com.gaodynasty.gdynworld.internal.client.uikit.layout.TextMeasure;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯 Java 文字排版工具：
 * <ul>
 *   <li>五档标准字号（11 / 12 / 13 / 16 / 20），行高固定为字号的 1.4 倍；</li>
 *   <li>中文换行禁止行首出现句读/闭括号标点，英文按单词换行；</li>
 *   <li>单行省略号截断并返回 {@code truncated} 标记（供悬停自动显示全文提示）。</li>
 * </ul>
 */
public final class TextLayout {
    public static final int SIZE_XS = 11;
    public static final int SIZE_SM = 12;
    public static final int SIZE_MD = 13;
    public static final int SIZE_LG = 16;
    public static final int SIZE_XL = 20;
    public static final float LINE_HEIGHT_RATIO = 1.4f;

    /** 中文/通用避头标点（不允许出现在行首）。 */
    private static final String NO_LINE_START = "，。、；：！？）】》」』”’.,;:!?)]}%…—";

    public record EllipsisResult(String text, boolean truncated) {}

    private TextLayout() {}

    /** 归档到最接近的五档标准字号（11, 12, 13, 16, 20）。 */
    public static int snapFontSize(int requested) {
        if (requested <= 11) return SIZE_XS;
        if (requested == 12) return SIZE_SM;
        if (requested <= 14) return SIZE_MD;
        if (requested <= 18) return SIZE_LG;
        return SIZE_XL;
    }

    public static float lineHeight(int fontSize) {
        return Math.round(snapFontSize(fontSize) * LINE_HEIGHT_RATIO);
    }

    public static boolean isNoLineStart(char c) {
        return NO_LINE_START.indexOf(c) >= 0;
    }

    public static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0x3000 && c <= 0x303F)
                || (c >= 0xFF00 && c <= 0xFFEF);
    }

    /**
     * 按最大宽度折行：保留显式换行符；中文按字换行且避开行首标点；英文尽量按单词边界换行。
     */
    public static List<String> wrap(String text, int fontSize, float maxWidth, TextMeasure measure) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        if (maxWidth <= 0f || Float.isInfinite(maxWidth)) {
            for (String para : text.split("\n", -1)) out.add(para);
            return out;
        }
        for (String para : text.split("\n", -1)) {
            wrapParagraph(para, fontSize, maxWidth, measure, out);
        }
        return out;
    }

    private static void wrapParagraph(String para, int fontSize, float maxWidth,
                                      TextMeasure measure, List<String> out) {
        if (para.isEmpty()) {
            out.add("");
            return;
        }
        int start = 0;
        int n = para.length();
        while (start < n) {
            if (measure.measure(para.substring(start), fontSize, Float.POSITIVE_INFINITY).width() <= maxWidth) {
                out.add(para.substring(start));
                break;
            }
            // Binary search largest end that fits
            int lo = start + 1, hi = n;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                float w = measure.measure(para.substring(start, mid), fontSize, Float.POSITIVE_INFINITY).width();
                if (w <= maxWidth) lo = mid;
                else hi = mid - 1;
            }
            int cut = Math.max(start + 1, lo);

            if (cut < n) {
                char next = para.charAt(cut);
                // Rule 1: Never put CJK/closing punctuation at the start of the next line
                if (isNoLineStart(next)) {
                    // Pull one character back into next line so punctuation stays attached to previous char
                    if (cut - 1 > start) {
                        cut = cut - 1;
                    } else {
                        // Even a single char + punctuation: allow punctuation on current line rather than orphan
                        cut = Math.min(n, cut + 1);
                    }
                } else if (!isCjk(next) && !Character.isWhitespace(next)
                        && !isCjk(para.charAt(cut - 1)) && !Character.isWhitespace(para.charAt(cut - 1))) {
                    // Rule 2: English word boundary wrap
                    int ws = cut - 1;
                    while (ws > start && !Character.isWhitespace(para.charAt(ws)) && !isCjk(para.charAt(ws))) {
                        ws--;
                    }
                    if (ws > start) {
                        cut = Character.isWhitespace(para.charAt(ws)) ? ws + 1 : ws + 1;
                    }
                }
            }

            String line = para.substring(start, cut);
            if (cut < n && line.endsWith(" ")) {
                line = line.stripTrailing();
            }
            out.add(line);
            start = cut;
            while (start < n && para.charAt(start) == ' ') start++;
        }
    }

    /** 单行省略号截断，返回截断后的文字与是否发生截断。 */
    public static EllipsisResult ellipsis(String text, int fontSize, float maxWidth, TextMeasure measure) {
        if (text == null || text.isEmpty() || maxWidth <= 0f || Float.isInfinite(maxWidth)) {
            return new EllipsisResult(text == null ? "" : text, false);
        }
        if (measure.measure(text, fontSize, Float.POSITIVE_INFINITY).width() <= maxWidth) {
            return new EllipsisResult(text, false);
        }
        String dots = "…";
        float dotsW = measure.measure(dots, fontSize, Float.POSITIVE_INFINITY).width();
        float budget = maxWidth - dotsW;
        if (budget <= 0f) return new EllipsisResult(dots, true);

        int lo = 0, hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            float w = measure.measure(text.substring(0, mid), fontSize, Float.POSITIVE_INFINITY).width();
            if (w <= budget) lo = mid;
            else hi = mid - 1;
        }
        return new EllipsisResult(text.substring(0, lo) + dots, true);
    }
}
