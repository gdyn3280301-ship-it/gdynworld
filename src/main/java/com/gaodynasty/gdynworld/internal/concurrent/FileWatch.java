package com.gaodynasty.gdynworld.internal.concurrent;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.stream.Stream;

/**
 * 盯着一个目录树（含子目录）：文件有增删改时由操作系统通知（Windows 的目录变更通知、Linux 的 inotify），后台线程收到后记一个标记。
 * 主线程只读这个标记（{@link #changed()}，一次 volatile 读），不再每秒遍历目录。目录还不存在时后台每 5 秒看一眼它建出来没有。
 * 一次改动通常连着来好几条通知，等安静 {@value #SETTLE_MS} 毫秒才算一次。
 */
public final class FileWatch {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long SETTLE_MS = 200;

    private final Path root;
    private volatile boolean changed;
    private Thread thread;

    private FileWatch(Path root) {
        this.root = root;
    }

    /** 开始盯（起一个守护线程，整个进程一直在）。 */
    public static FileWatch of(String name, Path root) {
        FileWatch w = new FileWatch(root.toAbsolutePath().normalize());
        Thread t = new Thread(w::run, "Lordera watch " + name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        w.thread = t;
        t.start();
        return w;
    }

    /** 不再盯（换世界时撤掉存档目录的监听）。 */
    public void close() {
        thread.interrupt();
    }

    /** 上次问以来有没有变过（问了就清掉）。 */
    public boolean changed() {
        if (!changed) {
            return false;
        }
        changed = false;
        return true;
    }

    private void run() {
        while (true) {
            try {
                while (!Files.isDirectory(root)) {
                    Thread.sleep(5000);
                }
                changed = true;   // 目录刚出现（或重新开始盯）：当成变过
                try (WatchService ws = FileSystems.getDefault().newWatchService()) {
                    registerTree(ws, root);
                    while (Files.isDirectory(root)) {
                        WatchKey key = ws.take();
                        boolean any = drain(ws, key);
                        long quiet = System.currentTimeMillis() + SETTLE_MS;
                        while (System.currentTimeMillis() < quiet) {
                            WatchKey more = ws.poll(SETTLE_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                            if (more == null) {
                                break;
                            }
                            any |= drain(ws, more);
                            quiet = System.currentTimeMillis() + SETTLE_MS;
                        }
                        if (any) {
                            changed = true;
                        }
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (ClosedWatchServiceException | IOException e) {
                LOGGER.debug("File watch on {} restarted: {}", root, e.toString());
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    /** 读完这个键的通知；新建的子目录也盯上。 */
    private boolean drain(WatchService ws, WatchKey key) throws IOException {
        boolean any = false;
        Path dir = (Path) key.watchable();
        for (var ev : key.pollEvents()) {
            any = true;
            if (ev.kind() == StandardWatchEventKinds.ENTRY_CREATE && ev.context() instanceof Path name) {
                Path p = dir.resolve(name);
                if (Files.isDirectory(p)) {
                    registerTree(ws, p);
                }
            }
        }
        key.reset();
        return any;
    }

    private static void registerTree(WatchService ws, Path start) throws IOException {
        try (Stream<Path> walk = Files.walk(start)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (Files.isDirectory(p)) {
                    p.register(ws, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE, StandardWatchEventKinds.ENTRY_MODIFY);
                }
            }
        }
    }
}
