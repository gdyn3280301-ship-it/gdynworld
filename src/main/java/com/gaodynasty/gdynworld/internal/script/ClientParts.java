package com.gaodynasty.gdynworld.internal.script;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 服务端编译前去掉源码里的客户端部分：继承 {@code ClientScript} 的内部类，以及 {@code api.script.client} 的导入。
 * 同一个内置脚本文件两端各编各的：服务端看不到客户端类（专用服务器上根本没有），客户端另外编完整的。
 * 按大括号配对去掉整个类；字符串、文本块和注释里写的不算代码，不动。
 */
final class ClientParts {
    private static final Pattern CLIENT_CLASS = Pattern.compile("\\bclass\\s+\\w+\\s+extends\\s+(?:[\\w.]+\\.)?ClientScript\\b");
    private static final Pattern CLIENT_IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?(?:com\\.gaodynasty\\.gdynworld\\.api\\.script\\.client|net\\.minecraft\\.client)\\.[\\w.*]+\\s*;\\s*$");

    private ClientParts() {}

    static String strip(String src) {
        if (!src.contains("ClientScript")) return src;
        // 在挖空了字符串和注释的副本上找，位置和原文一一对应
        String code = blankText(src);
        var out = new StringBuilder(src);
        for (Matcher m = CLIENT_IMPORT.matcher(code); m.find(); ) erase(out, m.start(), m.end());
        int from = 0;
        for (Matcher m = CLIENT_CLASS.matcher(code); m.find(from); ) {
            int open = code.indexOf('{', m.end()), close = open < 0 ? -1 : matchBrace(code, open);
            if (close < 0) break;
            erase(out, declarationStart(code, m.start()), close + 1);
            from = close + 1;
        }
        return out.toString();
    }

    /** 换成空格，换行留着：编译错误的行号能对上作者的源文件。 */
    private static void erase(StringBuilder s, int from, int to) {
        for (int i = from; i < to; i++) if (s.charAt(i) != '\n' && s.charAt(i) != '\r') s.setCharAt(i, ' ');
    }

    /** 声明的开头：往前跳过修饰符和注解，到上一个语句 / 块结束。 */
    private static int declarationStart(String s, int i) {
        while (i > 0 && ";{}".indexOf(s.charAt(i - 1)) < 0) i--;
        while (Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    private static int matchBrace(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }

    /** 字符串、字符、文本块、注释的内容全换成空格，长度不变。 */
    private static String blankText(String s) {
        var out = new StringBuilder(s);
        for (int i = 0; i < s.length(); i++) {
            int end;
            char c = s.charAt(i);
            if (c == '"' || c == '\'') end = quoted(s, i, s.startsWith("\"\"\"", i) ? "\"\"\"" : String.valueOf(c));
            else if (s.startsWith("//", i)) end = s.indexOf('\n', i);
            else if (s.startsWith("/*", i)) end = s.indexOf("*/", i + 2) < 0 ? -1 : s.indexOf("*/", i + 2) + 2;
            else continue;
            if (end < 0) end = s.length();
            erase(out, i, end);
            i = end - 1;
        }
        return out.toString();
    }

    /** 从 {@code i} 开始、用 {@code q} 括起来的一段到哪里结束。 */
    private static int quoted(String s, int i, String q) {
        for (int j = i + q.length(); j < s.length(); j++) {
            if (s.charAt(j) == '\\') j++;
            else if (s.startsWith(q, j)) return j + q.length();
        }
        return -1;
    }
}
