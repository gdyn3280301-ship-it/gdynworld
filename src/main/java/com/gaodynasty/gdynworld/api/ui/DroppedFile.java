package com.gaodynasty.gdynworld.api.ui;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** 拖进界面的一个文件。{@code kind} 看文件开头的内容，不信扩展名：改名成 .png 的文本还是文本。 */
public record DroppedFile(Path path, Kind kind, long size) {
    public enum Kind {
        PNG, JPEG, GIF, OGG, WAV, GLB, NBT, ZIP, JSON, JAVA, TEXT, FOLDER, UNKNOWN;

        public boolean image() { return this == PNG || this == JPEG || this == GIF; }
        /** 能当文字读。 */
        public boolean text() { return this == JSON || this == JAVA || this == TEXT; }
    }

    public String name() { return path.getFileName() == null ? path.toString() : path.getFileName().toString(); }

    /** 只读开头几 KB，读不了算 {@link Kind#UNKNOWN}。 */
    public static DroppedFile of(Path path) {
        try {
            if (Files.isDirectory(path)) return new DroppedFile(path, Kind.FOLDER, 0);
            byte[] head;
            try (var in = Files.newInputStream(path)) {
                head = in.readNBytes(4096);
            }
            return new DroppedFile(path, sniff(head, path.toString()), Files.size(path));
        } catch (IOException | RuntimeException e) {
            return new DroppedFile(path, Kind.UNKNOWN, 0);
        }
    }

    /** {@code name} 只用来在几种文字里分是哪一种。 */
    public static Kind sniff(byte[] head, String name) {
        if (starts(head, 0x89, 'P', 'N', 'G')) return Kind.PNG;
        if (starts(head, 0xFF, 0xD8, 0xFF)) return Kind.JPEG;
        if (starts(head, 'G', 'I', 'F', '8')) return Kind.GIF;
        if (starts(head, 'O', 'g', 'g', 'S')) return Kind.OGG;
        if (starts(head, 'R', 'I', 'F', 'F')) return Kind.WAV;
        if (starts(head, 'g', 'l', 'T', 'F')) return Kind.GLB;
        if (starts(head, 'P', 'K', 3, 4)) return Kind.ZIP;
        if (starts(head, 0x1F, 0x8B)) return Kind.NBT;   // 游戏的结构和存档文件都是 gzip
        for (byte b : head) if (b == 0) return Kind.UNKNOWN;
        String s = text(head);
        if (s == null) return Kind.UNKNOWN;
        String low = name.toLowerCase(Locale.ROOT), body = s.stripLeading();
        if (low.endsWith(".java")) return Kind.JAVA;
        return body.startsWith("{") || body.startsWith("[") && low.matches(".+\\.(json|mcmeta)") ? Kind.JSON : Kind.TEXT;
    }

    private static boolean starts(byte[] head, int... with) {
        if (head.length < with.length) return false;
        for (int i = 0; i < with.length; i++) if ((head[i] & 255) != with[i]) return false;
        return true;
    }

    /** 不是 UTF-8 文字就是 null。最后一个字可能被截断，往回让几个字节。 */
    private static String text(byte[] head) {
        for (int cut = 0; cut < 4 && cut <= head.length; cut++) {
            try {
                return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(head, 0, head.length - cut)).toString();
            } catch (CharacterCodingException e) {
                if (head.length < 4096) return null;
            }
        }
        return null;
    }
}
