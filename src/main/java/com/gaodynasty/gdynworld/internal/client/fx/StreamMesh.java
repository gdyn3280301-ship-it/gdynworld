package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.script.client.Mesh;
import java.util.Arrays;
import static org.lwjgl.opengl.GL32C.*;

/** Static template; GL 3.2 fetches instance attributes from the current feedback buffer. */
final class StreamMesh implements AutoCloseable {
    private final int vertices;
    final boolean opaque;
    /** 留着：让出渲染时显存会放掉，回来要重传。 */
    private final float[] data;
    private int vao, buffer, sampler;

    StreamMesh(Mesh shape, int count, boolean opaque) {
        this.opaque = opaque;
        vertices = shape.vertices();
        if (vertices < 3 || vertices%3 != 0 || vertices > 65535 || (long)vertices*count > 2097152)
            throw new IllegalArgumentException("GPU stream mesh limits");
        data = Arrays.copyOf(shape.raw(),vertices*6);
        for (int i=0; i<data.length; i++)
            if (i%6 != 5 && !Float.isFinite(data[i]))
                throw new IllegalArgumentException("Nonfinite GPU mesh vertex");
    }

    void allocate(int program) {
        sampler = glGetUniformLocation(program,"StreamRecords");
        glBindVertexArray(vao = glGenVertexArrays());
        glBindBuffer(GL_ARRAY_BUFFER,buffer = glGenBuffers());
        glBufferData(GL_ARRAY_BUFFER,data,GL_STATIC_DRAW);
        if (glGetBufferParameteri(GL_ARRAY_BUFFER,GL_BUFFER_SIZE) != data.length*4)
            throw new IllegalStateException("GPU mesh allocation failed");
        for (int i=0; i<3; i++) glEnableVertexAttribArray(i);
        glVertexAttribPointer(0,3,GL_FLOAT,false,24,0L);
        glVertexAttribPointer(1,2,GL_FLOAT,false,24,12L);
        glVertexAttribIPointer(2,1,GL_UNSIGNED_INT,24,20L);
    }

    void draw(int records, int count) {
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_BUFFER,records);
        glActiveTexture(GL_TEXTURE0);
        glUniform1i(sampler,3);
        glBindVertexArray(vao);
        glDrawArraysInstanced(GL_TRIANGLES,0,vertices,count);
    }

    @Override public void close() {
        if (vao != 0) glDeleteVertexArrays(vao);
        if (buffer != 0) glDeleteBuffers(buffer);
        vao = buffer = 0;
    }
}
