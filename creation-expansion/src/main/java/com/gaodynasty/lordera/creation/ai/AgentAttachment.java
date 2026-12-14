package com.gaodynasty.lordera.creation.ai;

import java.nio.file.*;
import java.io.IOException;
import java.util.Base64;
import java.nio.charset.StandardCharsets;

/** An explicitly selected, immutable snapshot. Never pass local file paths to a model. */
public final class AgentAttachment {
    public static final int MAX_COUNT=4;
    public final String name;
    public final int width,height;
    private final byte[] bytes;
    private Path temporary;
    private final Path source;

    public AgentAttachment(String name,byte[] bytes,int width,int height) {
        this(name,bytes,width,height,null);
    }
    public AgentAttachment(String name,byte[] bytes,int width,int height,Path source) {
        this.source=source;
        this.name=name;
        this.bytes=bytes.clone();
        this.width=width;
        this.height=height;
    }
    public boolean image() { return width>0; }
    public int size() { return bytes.length; }
    public byte[] data() { return bytes.clone(); }
    String payload() {
        return image() ? "data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes)
                : new String(bytes,StandardCharsets.UTF_8);
    }
    public synchronized Path systemFile() throws IOException {
        if (source!=null && Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)
                && source.getFileName().toString().equals(name)
                && name.matches("(?i).+\\.(java|txt|md|json|glsl|fsh|vsh|mcmeta|obj|mtl|png|jpg|jpeg|bmp|gif)")) return source;
        if (temporary==null || !Files.isRegularFile(temporary,LinkOption.NOFOLLOW_LINKS)) {
            String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(java.util.Locale.ROOT);
            String suffix=image()?".png":ext.matches("java|txt|md|json|glsl|fsh|vsh|mcmeta|obj|mtl")?"."+ext:".txt";
            temporary=Files.createTempFile("lordera-attachment-",suffix);
            temporary.toFile().deleteOnExit();
            Files.write(temporary,bytes,LinkOption.NOFOLLOW_LINKS);
        }
        return temporary;
    }
    @Override public String toString() { return "AgentAttachment["+size()+"]"; }
}
