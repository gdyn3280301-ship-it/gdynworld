package com.gaodynasty.gdynworld.internal.testing;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** 服务端这边的拍照：把机位交给测试客户端，等它拍完。期间服务端停在这一刻。 */
public final class Shots {
    public interface Camera {
        /** 镜头那个真玩家站到 from 看着 to，按住鼠标这么多刻。{@code button}：0 右键，1 左键，2 中键。 */
        void press(Vec3 from, Vec3 to, int button, int ticks);

        /** 客户端脚本装好了、这个区块也收到了没有。 */
        boolean loaded(ChunkPos chunk);

        /** 拍现在开着的界面。 */
        CompletableFuture<Void> screen(Path file);

        /** 钉在 from 看着 to 跑分。{@code toggle} 不是 null 就来回切着比。 */
        CompletableFuture<com.google.gson.JsonObject> bench(Vec3 from, Vec3 to, double seconds, @Nullable java.util.function.Consumer<Boolean> toggle);

        CompletableFuture<Void> take(Path file, ServerLevel level, Vec3 from, Vec3 to, boolean overlay);
    }

    /** 这次请求要不要跑分（{@code run.py --bench}）。 */
    public static boolean benching;

    /** 测试客户端登记的；没有画面时是 null。 */
    public static volatile @Nullable Camera camera;
    /** 测试客户端里打开过的界面，打开就记下名字再关掉。 */
    public static final List<String> screens = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** 测试客户端放过的声音。 */
    public static final List<String> sounds = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** 测界面时不自动关。 */
    public static volatile boolean keepScreens;
    /** 这次请求要不要画面。 */
    static boolean wanted;

    private Shots() {}

    public static @Nullable Path take(Path file, ServerLevel level, Vec3 from, Vec3 to, boolean overlay) {
        return take(file, c -> c.take(file, level, from, to, overlay));
    }

    public static @Nullable Path screen(Path file) {
        return take(file, c -> c.screen(file));
    }

    /** 没开画面返回 null。 */
    private static @Nullable Path take(Path file, java.util.function.Function<Camera, CompletableFuture<Void>> how) {
        Camera c = camera;
        if (c == null || !wanted) return null;
        try {
            Files.createDirectories(file.getParent());
            how.apply(c).get(20, TimeUnit.SECONDS);
            return file;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            LogUtils.getLogger().error("Screenshot {} failed", file.getFileName(), e);
            return null;
        }
    }

    /** 按先后从左到右、从上到下拼成一张，单张缩到 480 宽。 */
    public static Path strip(Path out, List<Path> frames) {
        try {
            int cols = (int) Math.ceil(Math.sqrt(frames.size())), rows = (frames.size() + cols - 1) / cols, w = 480, h = 270;
            var sheet = new BufferedImage(cols * w, rows * h, BufferedImage.TYPE_INT_RGB);
            var g = sheet.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            for (int i = 0; i < frames.size(); i++) {
                int x = i % cols * w, y = i / cols * h;
                g.drawImage(ImageIO.read(frames.get(i).toFile()), x, y, w, h, null);
                g.setColor(java.awt.Color.BLACK);
                g.fillRect(x, y, 26, 18);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(Integer.toString(i + 1), x + 6, y + 13);
                Files.delete(frames.get(i));
            }
            g.dispose();
            ImageIO.write(sheet, "png", out.toFile());
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
