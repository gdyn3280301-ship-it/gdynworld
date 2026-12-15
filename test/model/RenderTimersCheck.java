package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;
import static com.gaodynasty.gdynworld.internal.client.fx.RenderTimers.Stage;

public final class RenderTimersCheck {
    public static void main(String[] args) {
        check(false);
        if(!glfwInit()) throw new AssertionError();
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
        long window=glfwCreateWindow(64,64,"Timing",0,0);
        if(window==0) throw new AssertionError();
        glfwMakeContextCurrent(window);
        org.lwjgl.opengl.GL.createCapabilities();
        System.out.println(glGetString(GL_RENDERER));
        if(RenderTimers.supported()) {
            check(true);
            check(true);
        } else System.out.println("GPU timestamps unavailable");
        assert glGetError()==GL_NO_ERROR;
        glfwDestroyWindow(window);
        glfwTerminate();
    }

    private static void check(boolean gpu) {
        try(var timer=new RenderTimers(gpu)) {
            assert timer.gpu()==gpu;
            for(int i=0;i<24;i++) {
                timer.next();
                timer.begin(Stage.EFFECTS);
                if(gpu) {
                    for(int j=0;j<24;j++) {
                        glClearColor(j/24f,0,0,1);
                        glClear(GL_COLOR_BUFFER_BIT);
                    }
                }
                timer.end(Stage.EFFECTS);
                timer.finish();
                if(gpu) glFinish(); // deterministic for tests only
            }
            if(gpu) timer.next();
            assert timer.samples==24:timer.samples;
            assert timer.skipped==0;
            assert timer.sum[Stage.WORLD.ordinal()]>=timer.sum[Stage.EFFECTS.ordinal()];
            assert timer.sum[Stage.EFFECTS.ordinal()]>0;
            assert timer.peak[Stage.VIEW.ordinal()]==0;
            assert timer.peak[0]>0 && timer.peak[0]<=timer.sum[0];
            timer.reset();
            assert timer.samples==0 && timer.sum[0]==0 && timer.peak[0]==0;
            if(gpu) {
                for(int i=0;i<128;i++) { timer.next(); timer.finish(); }
                glFinish();
                timer.next();
                assert timer.samples+timer.skipped==129:timer.samples+"/"+timer.skipped;
            }
            System.out.println("PASS "+(gpu?"timestamp ring":"CPU fallback")+" / nested stages / reset");
        }
    }
}
