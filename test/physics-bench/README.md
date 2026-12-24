# 接触求解内层循环基准

只测速度，不是物理引擎。结论见 [PHYSICS-RESEARCH](../../docs/PHYSICS-RESEARCH.md)。每个约半分钟，生成的 `.class` 和 `.exe` 放到别处。

```powershell
javac -encoding UTF-8 -d build/physics-bench test/physics-bench/Bench.java
java -cp build/physics-bench Bench
javac -encoding UTF-8 --add-modules jdk.incubator.vector -d build/physics-bench test/physics-bench/BenchV.java
java --add-modules jdk.incubator.vector -cp build/physics-bench BenchV
g++ -O3 -march=haswell -ffast-math test/physics-bench/bench.cpp -o build/physics-bench/bench.exe
```

「成批算」的小批量数据是把 `Bench.java` 里的 `LB` 从 256 改成 64 得到的。
