package com.gaodynasty.gdynworld.internal.gpu;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Dedicated server only. One owner thread, in-order queue, persistent buffers. No native library shipped. */
public final class OpenClKernel implements AutoCloseable {
    private interface CL extends Library {
        int clGetPlatformIDs(int max, Pointer[] ids, IntByReference count);
        int clGetDeviceIDs(Pointer platform, long kind, int max, Pointer[] ids, IntByReference count);
        int clGetDeviceInfo(Pointer device, int key, long bytes, Pointer out, Pointer size);
        Pointer clCreateContext(Pointer props, int n, Pointer[] devices, Pointer notify, Pointer data, IntByReference err);
        Pointer clCreateCommandQueue(Pointer context, Pointer device, long flags, IntByReference err);
        Pointer clCreateProgramWithSource(Pointer context, int count, Pointer[] sources, Pointer sizes, IntByReference err);
        int clBuildProgram(Pointer program, int count, Pointer[] devices, String flags, Pointer notify, Pointer data);
        int clGetProgramBuildInfo(Pointer program, Pointer device, int key, long bytes, Pointer out, Pointer size);
        Pointer clCreateKernel(Pointer program, String name, IntByReference err);
        Pointer clCreateBuffer(Pointer context, long flags, long bytes, Pointer host, IntByReference err);
        int clSetKernelArg(Pointer kernel, int index, long size, Pointer value);
        int clEnqueueWriteBuffer(Pointer queue, Pointer buf, int blocking, long offset, long size, Pointer src, int n, Pointer list, Pointer event);
        int clEnqueueNDRangeKernel(Pointer queue, Pointer kernel, int dim, Pointer offset, long[] global, long[] local, int n, Pointer list, Pointer event);
        int clEnqueueReadBuffer(Pointer queue, Pointer buf, int blocking, long offset, long size, Pointer dst, int n, Pointer list, Pointer event);
        int clReleaseMemObject(Pointer buf);
        int clReleaseKernel(Pointer kernel);
        int clReleaseProgram(Pointer program);
        int clReleaseCommandQueue(Pointer queue);
        int clReleaseContext(Pointer context);
    }

    private final CL cl;
    private Pointer context, queue, program, kernel, input, output;
    private final long[] group = {256};
    private final String nameKey;
    private final int inBytes, outBytes, capacity;
    private final ByteBuffer result;

    public OpenClKernel(String name, int inBytes, int outBytes) throws IOException {
        this(name,inBytes,outBytes,1);
    }

    public OpenClKernel(String name, int inBytes, int outBytes, int capacity) throws IOException {
        this.capacity = capacity;
        this.nameKey = name;
        this.inBytes = inBytes;
        this.outBytes = outBytes;
        result = GpuJob.buffer(Math.multiplyExact(outBytes,capacity));
        if (Native.SIZE_T_SIZE != 8 || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN)
            throw new UnsupportedOperationException("OpenCL requires 64-bit little endian");
        cl = Native.load("OpenCL", CL.class);
        boolean ready = false;
        try {
            init();
            ready = true;
        } finally {
            if (!ready) close();
        }
    }

    private void init() throws IOException {
        var count = new IntByReference();
        check(cl.clGetPlatformIDs(0, null, count));
        if (count.getValue() < 1) throw new IllegalStateException("No OpenCL platform");
        Pointer[] platforms = new Pointer[count.getValue()];
        check(cl.clGetPlatformIDs(platforms.length, platforms, null));
        Pointer[] device = new Pointer[1];
        boolean found = false;
        for (Pointer platform : platforms) {
            if (cl.clGetDeviceIDs(platform, 4L, 1, device, null) == 0) { // CL_DEVICE_TYPE_GPU
                found = true;
                break;
            }
        }
        if (!found) throw new IllegalStateException("No OpenCL GPU");
        var err = new IntByReference();
        context = cl.clCreateContext(null, 1, device, null, null, err);
        check(err.getValue());
        queue = cl.clCreateCommandQueue(context, device[0], 0, err);
        check(err.getValue());
        try (var stream = OpenClKernel.class.getResourceAsStream("/assets/gdynworld/shaders/compute/" + nameKey + ".comp")) {
            if (stream == null) throw new IOException("Missing kernel " + nameKey);
            String source = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("#version 430", "#define " + nameKey.toUpperCase(java.util.Locale.ROOT) + "_CL 1");
            byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
            try (Memory text = new Memory(bytes.length + 1L)) {
                text.write(0, bytes, 0, bytes.length);
                text.setByte(bytes.length, (byte)0);
                program = cl.clCreateProgramWithSource(context, 1, new Pointer[]{text}, null, err);
                check(err.getValue());
            }
        }
        int status = cl.clBuildProgram(program, 1, device, null, null, null);
        if (status != 0) {
            try (Memory log = new Memory(16384)) {
                log.clear();
                cl.clGetProgramBuildInfo(program, device[0], 0x1183, log.size()-1, log, null);
                throw new IOException("OpenCL build " + status + " " + log.getString(0));
            }
        }
        kernel = cl.clCreateKernel(program, nameKey, err);
        check(err.getValue());
        input = cl.clCreateBuffer(context, 4, (long)inBytes*capacity, null, err);
        check(err.getValue());
        output = cl.clCreateBuffer(context, 1, (long)outBytes*capacity, null, err);
        check(err.getValue());
        try (Memory arg = new Memory(Native.POINTER_SIZE)) {
            arg.setPointer(0, input);
            check(cl.clSetKernelArg(kernel, 0, arg.size(), arg));
            arg.setPointer(0, output);
            check(cl.clSetKernelArg(kernel, 1, arg.size(), arg));
        }
        try (Memory name = new Memory(512)) {
            name.clear();
            cl.clGetDeviceInfo(device[0], 0x102B, name.size()-1, name, null);
            com.mojang.logging.LogUtils.getLogger().info("Experimental OpenCL {} on {}", nameKey, name.getString(0));
        }
    }

    /** Result is borrowed until the next dispatch. One 256-lane workgroup per record. */
    public ByteBuffer compute(ByteBuffer mask, int groups) {
        if (groups < 1 || groups>capacity || !mask.isDirect() || mask.position()!=0 || mask.remaining()!=inBytes*groups)
            throw new IllegalArgumentException("Invalid OpenCL input");
        check(cl.clEnqueueWriteBuffer(queue, input, 1, 0, (long)inBytes*groups, Native.getDirectBufferPointer(mask), 0, null, null));
        check(cl.clEnqueueNDRangeKernel(queue, kernel, 1, null, new long[]{256L*groups}, group, 0, null, null));
        check(cl.clEnqueueReadBuffer(queue, output, 1, 0, (long)outBytes*groups, Native.getDirectBufferPointer(result), 0, null, null));
        return result.duplicate().order(ByteOrder.LITTLE_ENDIAN).clear().limit(outBytes*groups);
    }

    private static void check(int status) {
        if (status != 0) throw new IllegalStateException("OpenCL error " + status);
    }

    @Override public void close() {
        if (output != null) cl.clReleaseMemObject(output);
        if (input != null) cl.clReleaseMemObject(input);
        if (kernel != null) cl.clReleaseKernel(kernel);
        if (program != null) cl.clReleaseProgram(program);
        if (queue != null) cl.clReleaseCommandQueue(queue);
        if (context != null) cl.clReleaseContext(context);
    }
}
