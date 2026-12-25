package com.gaodynasty.gdynworld.internal.script;

import org.eclipse.jdt.core.compiler.InvalidInputException;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.parser.Scanner;
import org.eclipse.jdt.internal.compiler.parser.TerminalTokens;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 一份源码的词法分析结果，跟着源码缓存，源码没变就不再算。用来判断改动的影响：
 * <ul>
 *   <li>{@link #code} 不含注释和空白：只改注释时不变，用到它的脚本不用重编。</li>
 *   <li>{@link #lines} 是每个词所在的行：也没变就连自己都不用重编（报错行号还是对的）。</li>
 *   <li>{@link #names} 只有代码里的标识符。注释、普通字符串、钩子的目标字符串（{@code "core:Foo#bar"}）都不算引用；
 *       钩子要改的位置由 {@link ScriptRewriter} 单独管。</li>
 * </ul>
 */
final class ScriptSource {
    private static final Set<String> TYPE_WORDS = Set.of("class", "interface", "enum", "record");
    private static final Set<String> HOOKS = Set.of("Before", "After", "Around", "Replace", "Remove");
    private static final Pattern WORD = Pattern.compile("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*");

    final String text;
    final String code, lines;
    final Set<String> names;
    /** 这个文件顶层声明的类型（简单名），不只是和文件同名的那个。 */
    final Set<String> types;
    /** 包名的每一段。 */
    final List<String> pkg;
    /** 这个文件作为改写方要改的位置。 */
    final List<ScriptRewriter.Anchor> anchors;

    private ScriptSource(String text, String code, String lines, Set<String> names, Set<String> types, List<String> pkg,
                         List<ScriptRewriter.Anchor> anchors) {
        this.text = text;
        this.code = code;
        this.lines = lines;
        this.names = names;
        this.types = types;
        this.pkg = pkg;
        this.anchors = anchors;
    }

    static ScriptSource of(String id, String text) {
        String file = id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1);
        Set<String> names = new HashSet<>(), types = new HashSet<>();
        types.add(file);
        String p = ScriptLibrary.packageOf(text);
        List<String> pkg = p.isEmpty() ? List.of() : List.of(p.split("\\."));
        MessageDigest code = sha(), lines = sha();
        Scanner scan = scanner(text);
        try {
            int depth = 0, line = 1, at = 0;
            String last = "";
            for (int t; (t = scan.getNextToken()) != TerminalTokens.TokenNameEOF; ) {
                String s = text.substring(scan.startPosition, scan.currentPosition);
                for (; at < scan.startPosition; at++) if (text.charAt(at) == '\n') line++;
                code.update(s.getBytes(StandardCharsets.UTF_8));
                code.update((byte) 0);
                lines.update(Integer.toString(line).getBytes(StandardCharsets.US_ASCII));
                lines.update((byte) 0);
                if (s.equals("{")) depth++;
                else if (s.equals("}")) depth--;
                else if (Character.isJavaIdentifierStart(s.charAt(0)) || s.charAt(0) == '\\') {
                    String name = s.indexOf('\\') < 0 ? s : new String(scan.getCurrentTokenSource());   // \\uXXXX 写法
                    names.add(name);
                    if (depth == 0 && TYPE_WORDS.contains(last)) types.add(name);
                }
                last = s;
            }
        } catch (InvalidInputException | RuntimeException e) {
            // 词都切不开（少了引号之类）：编译会报错，这里宁多勿漏，把所有单词都算上
            WORD.matcher(text).results().forEach(m -> names.add(m.group()));
            code.update(text.getBytes(StandardCharsets.UTF_8));
            lines.update(text.getBytes(StandardCharsets.UTF_8));
        }
        List<ScriptRewriter.Anchor> anchors = names.stream().anyMatch(HOOKS::contains) ? ScriptRewriter.anchors(id, text) : List.of();
        return new ScriptSource(text, hex(code), hex(lines), Set.copyOf(names), Set.copyOf(types), pkg, anchors);
    }

    /** 代码里第一次写这个名字的行，没写返回 0。 */
    int lineOf(String name) {
        if (!names.contains(name)) return 0;
        Scanner scan = scanner(text);
        try {
            for (int t; (t = scan.getNextToken()) != TerminalTokens.TokenNameEOF; ) {
                if (t != TerminalTokens.TokenNameStringLiteral && t != TerminalTokens.TokenNameTextBlock && name.contentEquals(new String(scan.getCurrentTokenSource())))
                    return 1 + (int) text.chars().limit(scan.startPosition).filter(c -> c == '\n').count();
            }
        } catch (InvalidInputException | RuntimeException ignored) {
        }
        return 0;
    }

    /** 去掉注释、空白和字符串内容的代码：两个单词之间留一个空格，别的紧挨着。 */
    static String plain(String text) {
        Scanner scan = scanner(text);
        StringBuilder out = new StringBuilder();
        try {
            for (int t; (t = scan.getNextToken()) != TerminalTokens.TokenNameEOF; ) {
                boolean string = t == TerminalTokens.TokenNameStringLiteral || t == TerminalTokens.TokenNameTextBlock;
                String s = string ? "\"\"" : new String(scan.getCurrentTokenSource());
                if (!s.isEmpty() && !out.isEmpty() && Character.isJavaIdentifierPart(s.charAt(0)) && Character.isJavaIdentifierPart(out.charAt(out.length() - 1))) out.append(' ');
                out.append(s);
            }
        } catch (InvalidInputException | RuntimeException e) {
            return text;
        }
        return out.toString();
    }

    private static Scanner scanner(String text) {
        Scanner scan = new Scanner(false, false, false, ClassFileConstants.JDK21, ClassFileConstants.JDK21, null, null, false, false);
        scan.setSource(text.toCharArray());
        return scan;
    }

    /** 代码里有没有用到那个包里叫这个名字的类型。同一个包直接写名字；别的包要写得出包名（import 或全名）。宁多勿漏。 */
    boolean uses(List<String> otherPkg, String type) {
        return names.contains(type) && (pkg.equals(otherPkg) || names.containsAll(otherPkg));
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(MessageDigest d) {
        return java.util.HexFormat.of().formatHex(d.digest());
    }
}
