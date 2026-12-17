package com.gaodynasty.gdynworld.internal.gpu;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 一次 GPU 批处理：一个计算核（{@code assets/gdynworld/packs/local/shaders/compute/<kernel>.comp}）、{@code groups} 个工作组（每组大小写在着色器里），
 * 4 个整数参数（着色器里 {@code layout(location = 0) uniform ivec4 Params}），和按 {@code binding} 号绑定的 SSBO：
 * <ul>
 *   <li>{@link #input}：这一次上传的数据，用完就删；</li>
 *   <li>{@link #output}：算完取回（结果按声明顺序返回）；</li>
 *   <li>{@link #resident}：常驻显存的缓冲（按名字），这一次只上传改了的几段（{@link Patch}）。大块、少变的数据（方块）放这里，省掉每次整块传。</li>
 * </ul>
 * 缓冲都是主线程（或准备数据的线程）事先做好的直接缓冲（小端），提交后不要再改。{@link #cpu} 是同一件事的 CPU 版本：
 * 没有 GPU、GPU 关着或出错时用它（在计算线程上跑），返回和输出一样多、一样格式的缓冲。
 * <p>
 * 一批要「宽」：几千到几百万份一样的计算一起交。一份一份地交，传输开销会把 GPU 的好处吃光。
 */
public final class GpuJob {
    public record Patch(long offset, ByteBuffer data) {}

    public sealed interface Binding permits In, Out, Res {}

    public record In(int index, ByteBuffer data) implements Binding {}

    public record Out(int index, int bytes) implements Binding {}

    public record Res(int index, String name, long capacity, List<Patch> patches) implements Binding {}

    final String kernel;
    final int groups;
    final int[] params;
    final List<Binding> bindings = new ArrayList<>();
    final List<In> inputs = new ArrayList<>();
    final List<Out> outputs = new ArrayList<>();
    Function<GpuJob, ByteBuffer[]> cpu = j -> {
        throw new UnsupportedOperationException("No CPU version for " + j.kernel);
    };

    public GpuJob(String kernel, int groups, int... params) {
        if (params.length > 4) {
            throw new IllegalArgumentException("At most 4 params");
        }
        this.kernel = kernel;
        this.groups = Math.max(1, groups);
        this.params = java.util.Arrays.copyOf(params, 4);
    }

    public GpuJob input(int binding, ByteBuffer data) {
        In in = new In(binding, data);
        bindings.add(in);
        inputs.add(in);
        return this;
    }

    public GpuJob output(int binding, int bytes) {
        Out out = new Out(binding, bytes);
        bindings.add(out);
        outputs.add(out);
        return this;
    }

    public GpuJob resident(int binding, String name, long capacity, List<Patch> patches) {
        bindings.add(new Res(binding, name, capacity, patches));
        return this;
    }

    public GpuJob cpu(Function<GpuJob, ByteBuffer[]> cpu) {
        this.cpu = cpu;
        return this;
    }

    /** 后端按顺序绑定。 */
    public List<Binding> bindings() {
        return bindings;
    }

    public String kernel() {
        return kernel;
    }

    public int groups() {
        return groups;
    }

    public int param(int i) {
        return params[i];
    }

    /** 第 i 个输入（按声明顺序），从头读。 */
    public ByteBuffer input(int i) {
        return inputs.get(i).data().duplicate().order(ByteOrder.LITTLE_ENDIAN).rewind();
    }

    public int outputs() {
        return outputs.size();
    }

    public int outputBytes(int i) {
        return outputs.get(i).bytes();
    }

    /** 新的直接缓冲（小端）。 */
    public static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
}
