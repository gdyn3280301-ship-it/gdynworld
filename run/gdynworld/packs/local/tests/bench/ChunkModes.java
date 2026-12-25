package bench;

import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;

/** 跑分里切换区块的各个开关：{@code vanilla}，或者 {@code n16+par+io+ahead+noise} 这样写要开哪些。 */
final class ChunkModes {
    /** 比哪几种：{@code build/test-server/chunk-modes.txt} 里逗号隔开，没有这个文件就用默认的。 */
    static String[] wanted(String usual) {
        try {
            return java.nio.file.Files.readString(com.gaodynasty.gdynworld.internal.testing.TestMode.DIR.resolve("chunk-modes.txt")).strip().split(",");
        } catch (java.io.IOException e) {
            return usual.split(",");
        }
    }

    /** 马上生效，不等下一刻。 */
    static void apply() {
        ChunkConfig.refresh();
    }

    static void set(String mode) {
        int n = 4, threads = 0;
        for (String s : mode.split("\\+")) {
            if (s.matches("n\\d+")) n = Integer.parseInt(s.substring(1));
            if (s.matches("t\\d+")) threads = Integer.parseInt(s.substring(1));
        }
        ChunkConfig.IN_FLIGHT.set(n);
        ChunkConfig.THREADS.set(threads);
        ChunkConfig.PARALLEL.set(mode.contains("par"));
        ChunkConfig.STORAGE.set(mode.contains("io"));
        ChunkConfig.AHEAD.set(mode.contains("ahead"));
        ChunkConfig.NOISE.set(mode.contains("noise"));
    }
}
