package com.gaodynasty.gdynworld.internal.script;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 服务端编译前去掉源码里的客户端部分：继承 {@code ClientScript} 的内部类，以及 {@code api.script.client} 的导入。
 * 同一个内置脚本文件两端各编各的：服务端看不到客户端类（专用服务器上根本没有），客户端另外编完整的。
 * 按大括号配对去掉整个类，跳过字符串、字符和注释里的括号。
 */
final class ClientParts {
    private static final Pattern CLIENT_CLASS = Pattern.compile("\\bclass\\s+\\w+\\s+extends\\s+(?:[\\w.]+\\.)?ClientScript\\b");
    private static final Pattern CLIENT_IMPORT = Pattern.compile("(?m)^\\s*import\\s+com\\.gaodynasty\\.gdynworld\\.api\\.script\\.client\\.[\\w.*]+\\s*;\\s*$");

    private ClientParts() {}

    static String strip(String src) {
        if (!src.contains("ClientScript")) {
            return src;
        }
        String out = CLIENT_IMPORT.matcher(src).replaceAll("");
        Matcher m = CLIENT_CLASS.matcher(out);
        while (m.find()) {
            int start = declarationStart(out, m.start());
            int open = out.indexOf('{', m.end());
            int close = open < 0 ? -1 : matchBrace(out, open);
            if (close < 0) {
                break;
            }
            // 换成同样多的换行，保持行号（编译错误能对上作者的源文件）
            String removed = out.substring(start, close + 1);
            String blank = removed.replaceAll("[^\\n]", "");
            out = out.substring(0, start) + blank + out.substring(close + 1);
            m = CLIENT_CLASS.matcher(out);
        }
        return out;
    }

    /** 声明的开头：往前跳过修饰符和注解，到上一个语句 / 块结束。 */
    private static int declarationStart(String s, int classAt) {
        int i = classAt;
        while (i > 0) {
            char c = s.charAt(i - 1);
            if (c == ';' || c == '{' || c == '}') {
                break;
            }
            i--;
        }
        // 跳过开头的空白（保留换行由 strip 处理）
        while (i < classAt && Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    private static int matchBrace(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipQuoted(s, i, c);
            } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                i = s.indexOf('\n', i);
                if (i < 0) {
                    return -1;
                }
            } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                i = s.indexOf("*/", i + 2);
                if (i < 0) {
                    return -1;
                }
                i++;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                if (--depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int skipQuoted(String s, int i, char q) {
        if (q == '"' && s.startsWith("\"\"\"", i)) {   // 文本块
            int end = s.indexOf("\"\"\"", i + 3);
            return end < 0 ? s.length() : end + 2;
        }
        for (int j = i + 1; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '\\') {
                j++;
            } else if (c == q) {
                return j;
            }
        }
        return s.length();
    }
}
