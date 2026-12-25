import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

/**
 * 截图和基准图比较，由 shots.py 调用，一次比完一整轮。
 * 参数：任务文件，每行 {@code 模式 \t 新图 \t 基准图或 - \t 差异图}；结果按行的顺序打印 {@code 状态 \t 说明 \t 框}。
 * 模式 ui：逐像素比；scene：每格 16×16 比平均颜色，云、水、粒子动一点不算。
 */
public class ShotDiff {
    /** 界面：一个通道差过这么多才算这个像素变了；变了的像素过这么多才算这张图变了。 */
    static final int PIXEL = 24, PIXELS = 12;
    /** 画面：一格的平均颜色差过这么多算变了；变了的格子过这个比例、或者整张图平均差过这么多，才算这张图变了。 */
    static final double BLOCK = 24, BLOCKS = 0.02, WHOLE = 8;
    static final double BLANK = 0.995;

    record Shot(int w, int h, int[] rgb, BufferedImage image) {
        static Shot read(String file) throws Exception {
            BufferedImage i = ImageIO.read(new File(file));
            if (i == null) {
                throw new IllegalArgumentException("不是图片 " + file);
            }
            return new Shot(i.getWidth(), i.getHeight(), i.getRGB(0, 0, i.getWidth(), i.getHeight(), null, 0, i.getWidth()), i);
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        ImageIO.setUseCache(false);
        List<String> jobs = Files.readAllLines(Path.of(args[0]));
        List<String> out = IntStream.range(0, jobs.size()).parallel().mapToObj(i -> {
            try {
                String[] j = jobs.get(i).split("\t");
                return run(j[0].equals("ui"), j[1], j[2], j[3]);
            } catch (Exception e) {
                return "error\t" + e + "\t";
            }
        }).toList();
        Files.write(Path.of(args[1]), out);
    }

    static String run(boolean ui, String shot, String golden, String diff) throws Exception {
        Shot now = Shot.read(shot);
        String blank = blank(now.rgb);
        if (golden.equals("-")) {
            return blank != null ? "blank\t" + blank + "\t" : "none\t\t";
        }
        Shot old = Shot.read(golden);
        if (now.w != old.w || now.h != old.h) {
            draw(old, now, List.of(), diff);
            return (blank != null ? "blank\t" + blank + "，" : "different\t") + "大小从 " + old.w + "×" + old.h + " 变成 " + now.w + "×" + now.h + "\t";
        }
        int size = ui ? 8 : 16, cw = (now.w + size - 1) / size, ch = (now.h + size - 1) / size;
        boolean[] cells = new boolean[cw * ch];
        String text;
        boolean changed;
        if (ui) {
            int count = 0;
            for (int i = 0; i < now.rgb.length; i++) {
                if (apart(now.rgb[i], old.rgb[i]) > PIXEL) {
                    count++;
                    cells[i / now.w / size * cw + i % now.w / size] = true;
                }
            }
            changed = count > PIXELS;
            text = count + " 个像素不一样";
        } else {
            double[] a = means(now, size, cw, ch), b = means(old, size, cw, ch);
            int count = 0;
            double whole = 0;
            for (int c = 0; c < cells.length; c++) {
                double d = 0;
                for (int k = 0; k < 3; k++) {
                    d = Math.max(d, Math.abs(a[c * 3 + k] - b[c * 3 + k]));
                }
                cells[c] = d > BLOCK;
                count += cells[c] ? 1 : 0;
            }
            for (int k = 0; k < 3; k++) {
                double sum = 0;
                for (int c = 0; c < cells.length; c++) {
                    sum += a[c * 3 + k] - b[c * 3 + k];
                }
                whole = Math.max(whole, Math.abs(sum / cells.length));
            }
            double part = (double) count / cells.length;
            changed = part > BLOCKS || whole > WHOLE;
            text = String.format("%.1f%% 的画面不一样，整张平均差 %.1f", part * 100, whole);
        }
        List<Rectangle> boxes = changed ? boxes(cells, cw, ch, size, now.w, now.h) : List.of();
        if (changed) {
            draw(old, now, boxes, diff);
        }
        return (blank != null ? "blank\t" + blank + "，" : changed ? "different\t" : "same\t") + text + "\t"
                + String.join(" ", boxes.stream().map(r -> r.x + "," + r.y + "," + r.width + "," + r.height).toList());
    }

    static int apart(int a, int b) {
        return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)), Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255))));
    }

    static double[] means(Shot s, int size, int cw, int ch) {
        double[] sum = new double[cw * ch * 3];
        int[] n = new int[cw * ch];
        for (int i = 0; i < s.rgb.length; i++) {
            int c = i / s.w / size * cw + i % s.w / size, p = s.rgb[i];
            sum[c * 3] += p >> 16 & 255;
            sum[c * 3 + 1] += p >> 8 & 255;
            sum[c * 3 + 2] += p & 255;
            n[c]++;
        }
        for (int k = 0; k < sum.length; k++) {
            sum[k] /= n[k / 3];
        }
        return sum;
    }

    /** 几乎全黑、几乎只有一种颜色。 */
    static String blank(int[] rgb) {
        Map<Integer, int[]> seen = new HashMap<>();
        int dark = 0;
        for (int p : rgb) {
            dark += apart(p, 0) < 8 ? 1 : 0;
            seen.computeIfAbsent(p & 0xFFFFFF, k -> new int[1])[0]++;
        }
        if (dark >= BLANK * rgb.length) {
            return "整张是黑的";
        }
        int most = seen.entrySet().stream().max(Comparator.comparingInt(e -> e.getValue()[0])).orElseThrow().getKey(), same = 0;
        for (int p : rgb) {
            same += apart(p, most) <= 4 ? 1 : 0;
        }
        return same >= BLANK * rgb.length ? String.format("整张只有一种颜色 #%06X", most) : null;
    }

    /** 挨着的（隔一格也算）并成一个框，大的在前。 */
    static List<Rectangle> boxes(boolean[] cells, int cw, int ch, int size, int w, int h) {
        List<Rectangle> out = new ArrayList<>();
        ArrayDeque<Integer> open = new ArrayDeque<>();
        for (int c = 0; c < cells.length; c++) {
            if (!cells[c]) {
                continue;
            }
            Rectangle box = null;
            cells[c] = false;
            open.add(c);
            while (!open.isEmpty()) {
                int o = open.poll(), x = o % cw, y = o / cw;
                Rectangle one = new Rectangle(x * size, y * size, size, size);
                box = box == null ? one : box.union(one);
                for (int v = Math.max(0, y - 2); v <= Math.min(ch - 1, y + 2); v++) {
                    for (int u = Math.max(0, x - 2); u <= Math.min(cw - 1, x + 2); u++) {
                        if (cells[v * cw + u]) {
                            cells[v * cw + u] = false;
                            open.add(v * cw + u);
                        }
                    }
                }
            }
            out.add(box.intersection(new Rectangle(w, h)));
        }
        out.sort(Comparator.comparingInt(r -> -r.width * r.height));
        return out.subList(0, Math.min(12, out.size()));
    }

    /** 旧 | 新 | 新图上画红框。 */
    static void draw(Shot old, Shot now, List<Rectangle> boxes, String file) throws Exception {
        int gap = 8;
        BufferedImage out = new BufferedImage(old.w + now.w * 2 + gap * 2, Math.max(old.h, now.h), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(old.image, 0, 0, null);
        g.drawImage(now.image, old.w + gap, 0, null);
        g.translate(old.w + now.w + gap * 2, 0);
        g.drawImage(now.image, 0, 0, null);
        g.setColor(Color.RED);
        g.setStroke(new BasicStroke(3));
        for (Rectangle r : boxes) {
            g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
        }
        g.dispose();
        ImageIO.write(out, "png", new File(file));
    }
}
