package visuals;

import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.script.client.Mesh;

/** GPU ribbons for the local-position and age convention used by FxEvents. */
public final class FxRibbon {
    private FxRibbon() {}

    public static GpuStream create(int count, int steps, String update) {
        if (steps < 2 || steps > 64) throw new IllegalArgumentException("ribbon samples");
        Mesh strip = new Mesh();
        for (int i=0;i<steps-1;i++) {
            strip.vertex(i,0,0,0,0,-1).vertex(i,0,0,0,1,-1).vertex(i,0,0,1,1,-1);
            strip.vertex(i,0,0,0,0,-1).vertex(i,0,0,1,1,-1).vertex(i,0,0,1,0,-1);
        }
        var stream = GpuStream.mesh(count,strip,false,update,VERTEX,SHADE);
        stream.samples(steps);
        return stream;
    }

    public static final String VERTEX = """
        // At birth age restarts. Reject the entire segment, including its two triangles.
        bool connected(vec4 newer, vec4 older) {
            vec3 delta = newer.xyz-older.xyz;
            return older.w>0.0 && newer.w>older.w && dot(delta,delta)<.25;
        }
        vec4 clipAt(vec4 a) { return ViewProjection*vec4(Origin+a.xyz,1); }
        vec2 direction(vec4 a, vec4 b) {
            vec2 v = (a.xy/a.w-b.xy/b.w)*ViewSize;
            return v/max(.0001,length(v));
        }
        void vertex(vec4 a, vec4 b, vec3 pos, vec2 uv, vec4 color) {
            gl_Position = vec4(2,2,2,1);
            Tint = vec4(0);
            int i = int(pos.x);
            if (i+1>=SampleCount || b.w==0.0) return;
            float life = b.w>0.0 ? 1.0 : (b.w == -2.0 ? .32 : .21);
            if (a.w*life*60.0 <= float(i+1)+.0001) return;
            vec4 n = sampleA(i), o = sampleA(i+1);
            if (!connected(n,o) || sampleB(i+1).w != b.w) return;
            vec4 p = clipAt(n), q = clipAt(o);
            if (min(p.w,q.w)<.05) return;
            vec2 tangent = direction(p,q);
            // Adjacent segments share the same averaged direction at a joint.
            if (uv.x==0.0 && i>0) {
                vec4 prev = sampleA(i-1);
                vec4 r = clipAt(prev);
                if (connected(prev,n) && r.w>=.05) tangent += direction(r,p);
            } else if (uv.x==1.0 && i+2<SampleCount && a.w*life*60.0>float(i+2)+.0001) {
                vec4 next = sampleA(i+2);
                vec4 r = clipAt(next);
                if (connected(o,next) && r.w>=.05) tangent += direction(q,r);
            }
            vec2 side = vec2(-tangent.y,tangent.x)/max(.0001,length(tangent));
            float t = (float(i)+uv.x)/float(SampleCount-1);
            gl_Position = mix(p,q,uv.x);
            float width = (b.w>0.0 ? 2.3 : 1.3)*(1.0-.85*t);
            gl_Position.xy += side*(uv.y*2.0-1.0)*width*2.0*gl_Position.w/ViewSize;
            vec3 head = b.w == -2.0 ? vec3(1,.78,.25) : vec3(.35,1,1);
            Tint = vec4(mix(head,vec3(.56,.18,1),t),Control.w*(1.0-t));
        }
        """;

    public static final String SHADE = """
        #moj_import <gdynworld:stream_depth.glsl>
        vec4 shade(vec4 tint, vec2 uv) {
            float edge = abs(uv.y*2.0-1.0);
            tint.a *= (1.0-smoothstep(.12,1.0,edge))*smoothstep(0.0,.08,streamGap());
            return tint;
        }
        """;
}
