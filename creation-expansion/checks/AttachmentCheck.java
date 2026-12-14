package com.gaodynasty.lordera.creation.client;

import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.List;
import javax.imageio.ImageIO;

public final class AttachmentCheck {
    public static void main(String[] args) throws Exception {
        var root=Files.createTempDirectory("lordera-f2");
        Path dir=root.resolve("screenshots");
        assert AgentImages.newest(dir)==null;
        Files.createDirectory(dir);
        assert AgentImages.newest(dir)==null;
        Path first=dir.resolve("z.png"),last=dir.resolve("a.PNG");
        var portrait=new BufferedImage(800,1600,BufferedImage.TYPE_INT_RGB);
        ImageIO.write(portrait,"png",last.toFile());
        Files.copy(last,first);
        Files.setLastModifiedTime(first,FileTime.fromMillis(1000));
        Files.setLastModifiedTime(last,FileTime.fromMillis(2000));
        Files.createDirectory(dir.resolve("bad.png"));
        Path text=Files.writeString(dir.resolve("Demo.java"),"class Demo {}");
        assert AgentImages.newest(dir).equals(last);
        var files=AgentImages.load(List.of(last,text));
        var pic=files.getFirst();
        assert pic.width==512 && pic.height==1024 && pic.image();
        assert pic.systemFile().equals(last);
        assert !files.getLast().image() && files.getLast().systemFile().equals(text);
        assert AgentImages.resize("small.png",new BufferedImage(33,11,1)).width==33;
        var copy=AgentImages.resize("Clipboard.png",portrait);
        assert ImageIO.read(copy.systemFile().toFile()).getHeight()==1024;
        try {
            AgentImages.load(List.of(Files.writeString(dir.resolve("invalid.exe"),"ignored")));
            throw new AssertionError();
        } catch (java.io.IOException expected) {}
        System.out.println("PASS F2 time order, empty folder, scale, file metadata, temporary PNG and file type filter");
    }
}
