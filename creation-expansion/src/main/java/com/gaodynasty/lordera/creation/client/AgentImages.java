package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import com.gaodynasty.lordera.creation.ai.ClientAgent;
import net.minecraft.client.Minecraft;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

final class AgentImages {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("agent-attachments").factory());

    private static Path screenshots() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    static void openFolder(java.util.function.Consumer<String> hint) {
        Path dir=screenshots();
        IO.execute(()->{
            try {
                Files.createDirectories(dir);
                net.minecraft.Util.getPlatform().openFile(dir.toFile());
            } catch (Exception e) { Minecraft.getInstance().execute(()->hint.accept("folder_error")); }
        });
    }

    static Path newest(Path dir) throws IOException {
        if (Files.notExists(dir)) return null;
        Path latest=null;
        java.nio.file.attribute.FileTime time=null;
        try (var paths=Files.newDirectoryStream(dir)) {
            for (Path p:paths) {
                if (!p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png")) continue;
                try {
                    var attr=Files.readAttributes(p,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                    if (!attr.isRegularFile()) continue;
                    var modified=attr.lastModifiedTime();
                    if (latest==null || modified.compareTo(time)>0 || modified.equals(time) && p.compareTo(latest)>0) {
                        latest=p;
                        time=modified;
                    }
                } catch (NoSuchFileException ignored) {}
            }
        }
        return latest;
    }

    static void latest(java.util.function.Consumer<String> hint) {
        Path dir=screenshots();
        var owner=ClientAgent.current();
        IO.execute(()->{
            try {
                Path file=newest(dir);
                var files=file==null ? List.<AgentAttachment>of() : load(List.of(file));
                Minecraft.getInstance().execute(()->{
                    if (owner!=ClientAgent.current()) return;
                    if (files.isEmpty()) hint.accept("no_f2");
                    else if (ClientAgent.busy()) hint.accept("busy");
                    else ClientAgent.attach(owner,files);
                });
            } catch (Exception e) { Minecraft.getInstance().execute(()->hint.accept("image_error")); }
        });
    }

    static void external(AgentAttachment file) {
        IO.execute(()->{
            try { net.minecraft.Util.getPlatform().openFile(file.systemFile().toFile()); }
            catch (IOException | RuntimeException ignored) {
                Minecraft.getInstance().execute(()->{
                    var player=Minecraft.getInstance().player;
                    if (player!=null) player.displayClientMessage(ClientAgent.label("file_error"),false);
                });
            }
        });
    }

    static void drop(List<Path> paths) {
        var files=List.copyOf(paths);
        prepare(()->load(files));
    }
    static void paste() {
        prepare(()->{
            if (GraphicsEnvironment.isHeadless() && com.sun.jna.Platform.isWindows())
                return WindowsClipboard.read();
            var clipboard=Toolkit.getDefaultToolkit().getSystemClipboard();
            if (clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                var files=(List<?>)clipboard.getData(DataFlavor.javaFileListFlavor);
                return load(files.stream().map(f->((File)f).toPath()).toList());
            }
            var image=(Image)clipboard.getData(DataFlavor.imageFlavor);
            return List.of(resize("Clipboard.png",image));
        });
    }
    private static void prepare(Callable<List<AgentAttachment>> task) {
        var owner=ClientAgent.current();
        CompletableFuture.supplyAsync(()->{
            try { return task.call(); }
            catch (Exception | LinkageError | java.awt.AWTError e) { return List.<AgentAttachment>of(); }   // 空的由 attach 提示
        },IO).thenAccept(files->Minecraft.getInstance().execute(()->ClientAgent.attach(owner,files)));
    }

    static List<AgentAttachment> load(List<Path> paths) throws IOException {
        if (paths.size()>AgentAttachment.MAX_COUNT) throw new IOException();
        var files=new java.util.ArrayList<AgentAttachment>();
        for (var path:paths) {
            if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) throw new IOException();
            String name=path.getFileName().toString();
            boolean image=name.matches("(?i).+\\.(png|jpg|jpeg|bmp|gif)");
            if (!image && !name.matches("(?i).+\\.(java|txt|md|json|glsl|fsh|vsh|mcmeta|obj|mtl)")) throw new IOException();
            int limit=image ? 12_000_000 : 524288;
            try (var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
                byte[] data=in.readNBytes(limit+1);
                if (data.length>limit) throw new IOException();
                if (image) {
                    var imageFile=decode(name,data);
                    files.add(new AgentAttachment(name,imageFile.data(),imageFile.width,imageFile.height,path));
                }
                else {
                    var text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data));
                    if (text.toString().indexOf(0)>=0) throw new IOException();
                    files.add(new AgentAttachment(name,data,0,0,path));
                }
            }
        }
        return files;
    }
    private static AgentAttachment decode(String name,byte[] data) throws IOException {
        try (var in=new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var reader=ImageIO.getImageReaders(in).next();
            try {
                reader.setInput(in);
                if ((long)reader.getWidth(0)*reader.getHeight(0)>20_000_000) throw new IOException();
                return resize(name,reader.read(0));
            } finally { reader.dispose(); }
        }
    }
    static AgentAttachment resize(String name,Image image) throws IOException {
        int w=image.getWidth(null),h=image.getHeight(null);
        if (w<=0 || h<=0 || (long)w*h>20_000_000) throw new IOException();
        double scale=Math.min(1,1024.0/Math.max(w,h));
        var resized=new BufferedImage(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)),BufferedImage.TYPE_INT_ARGB);
        var g=resized.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (!g.drawImage(image,0,0,resized.getWidth(),resized.getHeight(),null)) throw new IOException();
        } finally { g.dispose(); }
        var out=new ByteArrayOutputStream();
        ImageIO.write(resized,"png",out);
        return new AgentAttachment(name,out.toByteArray(),resized.getWidth(),resized.getHeight());
    }
}
