"""C++ 求解核和 Java 的对照。python test/physics-bench/native/run.py [轮数]，约 2 分钟一轮，插着电跑。要装 gcc。
正式代码不动：复制一份求解器到 build/physics-bench/native，只在复制件里把求解循环接到 C++。"""
import json, os, re, shutil, statistics, subprocess, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent.parent
OUT = ROOT / "build/physics-bench/native"
SRC = ROOT / "src/main/java/com/gaodynasty/gdynworld/internal/physics/solver"
JAVA = Path(os.environ["JAVA_HOME"])
MODES = {
    "A 标量": ["-Dlordera.physics.scalar=true"],
    "B SIMD": [],
    "C 拷贝": ["-Dmode=copy", "-Ddll=fast.dll"],
    "D 零拷贝": ["-Dmode=direct", "-Ddll=fast.dll"],
    "D 严格": ["-Dmode=direct", "-Ddll=exact.dll"],
}


def build():
    shutil.rmtree(OUT, ignore_errors=True)
    (OUT / "src").mkdir(parents=True)
    for f in SRC.glob("*.java"):
        shutil.copy(f, OUT / "src")
    for f in ("Native.java", "NativeBench.java"):
        shutil.copy(HERE / f, OUT / "src")
    w = OUT / "src/World.java"
    s = w.read_text("utf8").replace("\r\n", "\n")

    def sub(a, b, n=1):
        nonlocal s
        assert s.count(a) == n, (a, s.count(a))
        s = s.replace(a, b)
    sub("            pass(crew, b -> kernel.warm(blocks, blockBody, b, vel));\n",
        "            if (Native.ON) {\n                Native.to(vel, dlt, size);\n                batch(crew, inv, 0);\n                if (jointColors.length > 0 || !rolling.isEmpty()) Native.back(vel, size);\n            } else pass(crew, b -> kernel.warm(blocks, blockBody, b, vel));\n")
    for flag, mode in (("true", 1), ("false", 2)):
        a = f"            pass(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, {flag}));\n            for (int n = 0; n < extra; n++) hardPass(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, {flag}));\n"
        copy = "                Native.to(vel, dlt, size);\n" if mode == 2 else "                if (jointColors.length > 0 || !rolling.isEmpty()) Native.to(vel, dlt, size);\n"
        sub(a, "            if (Native.ON) {\n" + copy + f"                batch(crew, inv, {mode});\n"
            f"                for (int n = 0; n < extra; n++) hardPass(crew, b -> Native.run(blocks, blockBody, b, 1, vel, dlt, inv, {mode}));\n"
            "                Native.back(vel, size);\n            } else {\n" + a + "            }\n")
    sub("        for (int s = 0; s < substeps; s++) {\n            crew.run(bodies, c -> {\n                for (int k = c * 128; k < Math.min(awakeCount, c * 128 + 128); k++) push(",
        "        if (Native.ON) Native.begin(blocks, blockBody, blockCount, size);\n        for (int s = 0; s < substeps; s++) {\n            crew.run(bodies, c -> {\n                for (int k = c * 128; k < Math.min(awakeCount, c * 128 + 128); k++) push(")
    sub("    /**\n     * 高速撞上来时一遍解不完", """    /** 一种颜色一次调用，几个线程时分成段。 */
    private void batch(Crew crew, float inv, int mode) {
        for (int c = 0; c < COLORS; c++) {
            int from = colorStart[c], n = colorStart[c + 1] - from;
            if (n == 0) break;
            if (TEAM == 1) Native.run(blocks, blockBody, from, n, vel, dlt, inv, mode);
            else crew.run((n + 7) / 8, t -> Native.run(blocks, blockBody, from + t * 8, Math.min(8, n - t * 8), vel, dlt, inv, mode));
        }
        int from = colorStart[COLORS];
        // 颜色不够的会共用物体，但一条占一块，一块接一块做没问题
        if (from < blockCount) Native.run(blocks, blockBody, from, blockCount - from, vel, dlt, inv, mode);
    }

    static int TEAM = 1;

    /**
     * 高速撞上来时一遍解不完""")
    i = s.index("    private int hard() {")
    end = s.rindex("        }\n    }\n", 0, i)
    s = s[:end] + "        }\n        if (Native.ON) Native.end(blocks, blockCount);\n    }\n" + s[end + len("        }\n    }\n"):]
    w.write_text(s, "utf8")
    b = OUT / "src/NativeBench.java"
    b.write_text(b.read_text("utf8").replace("        World w = pile(n);\n", "        World.TEAM = threads;\n        World w = pile(n);\n", 1), "utf8")
    subprocess.run([JAVA / "bin/javac", "-nowarn", "-encoding", "UTF-8", "--release", "21", "--enable-preview", "--add-modules", "jdk.incubator.vector", "-d", OUT, *map(str, (OUT / "src").glob("*.java"))], check=True)
    # -muse-unaligned-vector-move：gcc 在 Windows 上不保证栈按 32 字节对齐
    base = ["g++", "-O3", "-march=native", "-shared", "-static", "-Wa,-muse-unaligned-vector-move", f"-I{JAVA / 'include'}", f"-I{JAVA / 'include/win32'}", HERE / "kernel.cpp", "-o"]
    subprocess.run(base + [OUT / "fast.dll", "-ffast-math"], check=True)
    subprocess.run(base + [OUT / "exact.dll", "-ffp-contract=off"], check=True)


def run(args):
    p = subprocess.run([JAVA / "bin/java", "-Xmx2g", "--enable-preview", "--enable-native-access=ALL-UNNAMED", "--add-modules", "jdk.incubator.vector", *args, "-cp", ".",
                        "com.gaodynasty.gdynworld.internal.physics.solver.NativeBench"], cwd=OUT, capture_output=True, text=True)
    if p.returncode:
        print(p.stdout[-300:], p.stderr[-2000:])
        raise SystemExit(1)
    rows, states = {}, {}
    for l in p.stdout.splitlines():
        if l.startswith("{"):
            r = json.loads(l)
            rows[r["n"], r["threads"]] = r
        elif l.startswith("STATE"):
            v = l.split()
            states[int(v[1]), int(v[2])] = list(map(float, v[3:]))
    return rows, states


def main():
    sys.stdout.reconfigure(encoding="utf8")
    build()
    rounds = int(sys.argv[1]) if len(sys.argv) > 1 else 5
    all_, state = {m: [] for m in MODES}, {}
    for r in range(rounds):
        # 每轮换个先后，发热对谁都一样
        names = list(MODES)
        for m in names[r % 5:] + names[:r % 5]:
            rows, state[m] = run(MODES[m])
            all_[m].append(rows)
        print("第", r + 1, "轮完", flush=True)
    (OUT / "result.json").write_text(json.dumps({m: [list(x.values()) for x in v] for m, v in all_.items()}, ensure_ascii=False), "utf8")
    mid = lambda m, k, f: statistics.median(x[k][f] for x in all_[m])
    for k in all_["A 标量"][0]:
        print(f"\n{k[0]} 个物体 {k[1]} 线程，接触组 {all_['A 标量'][0][k]['contacts']}")
        for m in MODES:
            w = [x[k]["whole"] for x in all_[m]]
            err = max(abs(a - b) for a, b in zip(state[m][k], state["A 标量"][k]))
            print(f"  {m:6} 整刻 {statistics.median(w):7.3f} ({min(w):.3f}~{max(w):.3f}) P95 {mid(m, k, 'whole95'):7.3f}  求解 {mid(m, k, 'solve'):7.3f} 其中拷贝 {mid(m, k, 'copy'):.3f}"
                  f"  整刻比B {100 * (mid('B SIMD', k, 'whole') / mid(m, k, 'whole') - 1):+4.0f}% 求解比B {mid('B SIMD', k, 'solve') / mid(m, k, 'solve'):.2f}倍"
                  f"  分配 {mid(m, k, 'kb'):.0f}KB GC {mid(m, k, 'gc'):.0f}  一秒后误差 {err:.1e} 逐位{'同' if all_[m][0][k]['hash'] == all_['A 标量'][0][k]['hash'] else '不同'} 平均高 {all_[m][0][k]['height']:.3f} 最低 {all_[m][0][k]['low']:.3f}")


main()
