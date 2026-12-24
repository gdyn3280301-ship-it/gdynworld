package com.gaodynasty.gdynworld.internal.fx;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 脚本包着色器的引用展开，在服务端做完再发给客户端。
 * <ul>
 *   <li>{@code #include "相对路径.glsl"}（{@code #moj_import "…"} 同义）：同一个包，相对当前文件。</li>
 *   <li>{@code #include <包ID>:路径.glsl}（{@code #include <包ID:路径.glsl>} 同义）：依赖的包，相对它的 {@code shaders/}。</li>
 *   <li>{@code #moj_import <命名空间:文件.glsl>} 不归这里管：那是原版和模组资源包里的公共文件，留给客户端解析。</li>
 * </ul>
 * 每个文件在一份着色器里只展开一次。有展开时插入 {@code #line 行号 文件号}，文件号对照表写在末尾的注释里，
 * 编译报错由 {@link #explain} 换回「包:文件:行号」。
 */
public final class ShaderIncludes {
    /** 去哪儿找文件、能不能引用。 */
    public interface Files {
        /** 包的 shaders/ 下一个文件的内容；没有返回 null。 */
        @Nullable
        String read(String pack, String path);

        /** 这个包能不能引用那个包的这个文件；能返回 null，不能返回原因。 */
        @Nullable
        String denied(String from, String pack, String path);
    }

    /** 展不开：信息里已经带了位置。 */
    public static final class Failed extends RuntimeException {
        Failed(String message) {
            super(message, null, false, false);
        }
    }

    private static final int MAX_FILES = 64;
    /** 片元、顶点各用一段文件号，报错时分得清；避开原版预处理器从 0 开始数的号。 */
    private static final int FRAGMENT = 100, VERTEX = 200;
    private static final Pattern DIRECTIVE = Pattern.compile("^\\h*#\\h*(include|moj_import)\\b\\h*(.*?)\\h*$");
    private static final Pattern LOCAL = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern PACK = Pattern.compile("<([^<>:]+)(?:>:([^<>]+)|:([^<>]+)>)");
    private static final Pattern VERSION = Pattern.compile("^\\h*#\\h*version\\h+(\\d+).*");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_./-]+[.]glsl");
    private static final Pattern ONCE = Pattern.compile("^\\h*#\\h*pragma\\h+once\\b.*");
    private static final String TABLE = "// lordera-source ";
    private static final Pattern TABLE_LINE = Pattern.compile("(?m)^" + TABLE + "(\\d+) (\\S+)$");

    private final Files files;
    private final int base;
    private final List<String> sources = new ArrayList<>();
    private final Deque<String> stack = new ArrayDeque<>();
    private final StringBuilder out = new StringBuilder();
    private final int limit;
    /** {@code #line n} 说的是下一行（330 起）还是下一行减一。 */
    private int lineBias = -1;

    private ShaderIncludes(Files files, boolean vertex, int limit) {
        this.files = files;
        this.base = vertex ? VERTEX : FRAGMENT;
        this.limit = limit;
    }

    /** 展开一份着色器；文件不存在返回空串。没有引用别的文件时原样返回。 */
    public static String expand(String pack, String path, boolean vertex, int limit, Files files) {
        String text = files.read(pack, path);
        if (text == null) return "";
        if (!text.contains("include") && !text.contains("moj_import \"")) return text;
        var x = new ShaderIncludes(files, vertex, limit);
        x.file(pack, path, text, true);
        if (x.sources.size() == 1) return text;
        for (int i = 0; i < x.sources.size(); i++) x.out.append(TABLE).append(x.base + i).append(' ').append(x.sources.get(i)).append('\n');
        x.checkSize();
        return x.out.toString();
    }

    private void checkSize() {
        if (out.length() > limit) throw new Failed(stack.isEmpty() ? sources.get(0) + ": expanded shader is larger than " + limit + " characters"
                : stack.peekLast() + ": expanded shader is larger than " + limit + " characters");
    }

    private void file(String pack, String path, String text, boolean root) {
        String name = pack + ":" + path;
        int id = base + sources.size();
        sources.add(name);
        stack.addLast(name);
        boolean comment = false, versioned = !root;
        if (!root) mark(1, id);
        String[] lines = text.split("\\R", -1);
        int count = lines.length > 0 && lines[lines.length - 1].isEmpty() ? lines.length - 1 : lines.length;
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            boolean inside = comment;
            comment = commentAfter(line, comment);
            if (inside) {
                out.append(line).append('\n');
                continue;
            }
            Matcher v = VERSION.matcher(line);
            if (v.matches()) {
                if (root) {
                    lineBias = Integer.parseInt(v.group(1)) >= 330 ? 0 : -1;
                    out.append(line).append('\n');
                } else {
                    out.append('\n');   // 版本由主文件定
                }
                if (!versioned) {
                    versioned = true;
                    mark(i + 2, id);
                }
                continue;
            }
            if (ONCE.matcher(line).matches()) {   // 本来就只展开一次
                out.append('\n');
                continue;
            }
            Matcher d = DIRECTIVE.matcher(line);
            if (!d.matches()) {
                out.append(line).append('\n');
                continue;
            }
            String what = d.group(2).replaceFirst("\\h*//.*$", "").replaceFirst("\\h*/\\*.*\\*/$", "");
            if (d.group(1).equals("moj_import") && !what.startsWith("\"")) {
                out.append(line).append('\n');
                mark(i + 2, id);   // 客户端展开它时会改行号，展开完改回来
                continue;
            }
            include(pack, path, what, name + ":" + (i + 1));
            mark(i + 2, id);
            checkSize();
        }
        stack.removeLast();
    }

    private void include(String pack, String path, String what, String at) {
        String target, file;
        Matcher m = LOCAL.matcher(what);
        if (m.matches()) {
            target = pack;
            file = resolve(path.substring(0, path.lastIndexOf('/') + 1) + m.group(1));
        } else if ((m = PACK.matcher(what)).matches()) {
            target = m.group(1);
            file = resolve(m.group(2) != null ? m.group(2) : m.group(3));
        } else {
            throw new Failed(at + ": write #include \"file.glsl\" or #include <pack>:file.glsl, got " + what);
        }
        if (file == null || !PATH.matcher(file).matches()) {
            throw new Failed(at + ": bad include path " + what + " (lowercase .glsl inside the pack's shaders folder)");
        }
        String name = target + ":" + file;
        if (stack.contains(name)) {
            List<String> chain = new ArrayList<>(stack).subList(new ArrayList<>(stack).indexOf(name), stack.size());
            throw new Failed(at + ": circular include: " + String.join(" -> ", chain) + " -> " + name);
        }
        if (!target.equals(pack)) {
            String no = files.denied(pack, target, file);
            if (no != null) throw new Failed(at + ": cannot include " + name + ": " + no);
        }
        if (sources.contains(name)) return;
        String text = files.read(target, file);
        if (text == null) throw new Failed(at + ": no such file " + name);
        if (sources.size() >= MAX_FILES) throw new Failed(at + ": more than " + MAX_FILES + " files in one shader");
        file(target, file, text, false);
    }

    /** 去掉 . 和 ..；跑到 shaders/ 外面返回 null。 */
    @Nullable
    private static String resolve(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String s : path.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (!s.equals("..")) parts.addLast(s);
            else if (parts.pollLast() == null) return null;
        }
        return String.join("/", parts);
    }

    /** 接下来那一行是 {@code id} 号文件的第 {@code line} 行。 */
    private void mark(int line, int id) {
        out.append("#line ").append(line + lineBias).append(' ').append(id).append('\n');
    }

    private static boolean commentAfter(String line, boolean comment) {
        for (int i = 0; i + 1 < line.length(); i++) {
            char a = line.charAt(i), b = line.charAt(i + 1);
            if (comment) {
                if (a == '*' && b == '/') {
                    comment = false;
                    i++;
                }
            } else if (a == '/' && b == '/') {
                return false;
            } else if (a == '/' && b == '*') {
                comment = true;
                i++;
            }
        }
        return comment;
    }

    // ---- 客户端 ----

    /** 把编译报错里的「文件号:行号」换成真实的文件和行号。各家驱动写法不同：{@code 101:12:}、{@code 101(12)}、{@code 0:12(5)}。 */
    public static String explain(String message, String... shaders) {
        String out = message;
        for (String s : shaders) {
            Matcher t = TABLE_LINE.matcher(s);
            while (t.find()) {
                out = out.replaceAll("(?<![\\w.:(])" + t.group(1) + "(?::(\\d+)|\\((\\d+)\\))", Matcher.quoteReplacement(t.group(2)) + ":$1$2");
            }
        }
        return out;
    }

    /** 把着色器的 {@code #version} 从低于 330 换成 330 以上之后调：{@code #line} 的算法差一行。 */
    public static String upgraded(String original, String text) {
        Matcher v = Pattern.compile("(?m)" + VERSION.pattern()).matcher(original);
        if (v.find() && Integer.parseInt(v.group(1)) >= 330 || !TABLE_LINE.matcher(original).find()) return text;
        return Pattern.compile("(?m)^#line (-?\\d+) ([12]\\d\\d)$").matcher(text)
                .replaceAll(m -> "#line " + (Integer.parseInt(m.group(1)) + 1) + " " + m.group(2));
    }
}
