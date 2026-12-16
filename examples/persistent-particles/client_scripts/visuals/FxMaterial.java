package visuals;

import com.gaodynasty.gdynworld.api.script.client.Mesh;
import net.minecraft.world.phys.Vec3;

/** Shared point-sprite snippets. Negative progress selects a procedural glow. */
public final class FxMaterial {
    private FxMaterial() {}

    public static Mesh crystal() {
        Mesh shape = new Mesh();
        Vec3 top = new Vec3(0,1.7,0), bottom = new Vec3(0,-1,0);
        Vec3 a = new Vec3(.60,0,0);
        for (int i=0; i<4; i++) {
            Vec3 b = new Vec3(-a.z,0,a.x);
            shape.triangle(top,.5f,0,b,0,1,a,1,1,0xffc9faff);
            shape.triangle(bottom,.5f,0,a,0,1,b,1,1,0xff9587ff);
            a = b;
        }
        return shape;
    }

    public static final String CRYSTAL = """
        out vec3 Facet;
        void vertex(vec4 a, vec4 b, vec3 pos, vec2 uv, vec4 color) {
            bool child = b.w < 0.0;
            float age = child ? a.w : a.w/max(.001,b.w);
            if (b.w == 0.0 || age <= 0.0 || age >= 1.0) {
                gl_Position=vec4(2,2,2,1); Tint=vec4(0); Facet=vec3(0); return;
            }
            float size = (child ? .026 : .053)*Control.w*smoothstep(0.0,.1,age)
                         *(1.0-smoothstep(.72,1.0,age));
            float angle = float(gl_InstanceID)*2.4+Time*(child ? 8.0 : 3.0);
            float c = cos(angle), s = sin(angle);
            pos.xy = mat2(c,s,-s,c)*pos.xy;
            pos.xz = mat2(s,c,-c,s)*pos.xz;
            Facet = a.xyz+pos*size;
            gl_Position = ViewProjection*vec4(Origin+Facet,1);
            vec3 tone = b.w == -2.0 ? vec3(1,.55,.15) : color.rgb;
            Tint = vec4(tone*particleLight(a.xyz,child ? 1.2 : .38),1);
        }
        """;

    public static final String FACET = """
        in vec3 Facet;
        vec4 shade(vec4 tint, vec2 uv) {
            vec3 n = normalize(cross(dFdx(Facet),dFdy(Facet)));
            float light = abs(dot(n,normalize(vec3(.3,1,.55))));
            return vec4(tint.rgb*(.36+.69*light)+.55*pow(light,18.0),1);
        }
        """;

    public static final String LIGHT = """
        #moj_import <gdynworld:stream_light.glsl>
        vec3 particleLight(vec3 local, float emission) {
            vec2 levels = streamLight(local);
            float sky = max(0.0,levels.y-SkyDarken)/15.0;
            vec3 ambient = max(vec3(1,.72,.46)*levels.x/15.0,vec3(.76,.88,1)*sky);
            return mix(vec3(.12)+.88*ambient,vec3(1),min(emission,1.0))
                   + max(0.0,emission-1.0);
        }
        """;

    public static final String HEAT = """
        #moj_import <gdynworld:stream_scene.glsl>
        #moj_import <gdynworld:stream_depth.glsl>
        vec3 heatHaze(vec3 base, vec2 shift, float weight) {
            if (!HasScene || !HasDepth) return base;
            vec2 size = vec2(textureSize(StreamDepth,0));
            vec2 target = gl_FragCoord.xy+shift;
            if (any(lessThan(target,vec2(.5))) || any(greaterThan(target,size-.5))) return base;
            // Reject the whole linear-filter footprint at foreground edges.
            ivec2 lo = ivec2(floor(target-.5)), hi = ivec2(ceil(target-.5));
            float z = min(min(texelFetch(StreamDepth,lo,0).r,texelFetch(StreamDepth,hi,0).r),
                          min(texelFetch(StreamDepth,ivec2(lo.x,hi.y),0).r,
                              texelFetch(StreamDepth,ivec2(hi.x,lo.y),0).r));
            if (z <= gl_FragCoord.z) return base;
            return mix(base,streamScene(shift),weight);
        }
        """;

    public static final String POINT = """
        flat out vec4 Sprite;
        void sprite(vec3 velocity, float exposure, float progress) {
            Sprite = vec4(1,0,1,progress);
            if (gl_Position.w <= .001 || exposure <= 0.0) return;
            vec4 v = ViewProjection * vec4(velocity,0);
            vec2 pixels = (v.xy-gl_Position.xy*(v.w/gl_Position.w)) * (.5/gl_Position.w) * ViewSize;
            pixels.y = -pixels.y;
            float speed = length(pixels);
            if (speed < .001) return;
            Sprite.xy = pixels/speed;
            Sprite.z += min(3.0,speed*exposure/max(1.0,gl_PointSize));
            gl_PointSize *= Sprite.z;
        }
        """;

    public static final String SHADE = """
        flat in vec4 Sprite;
        vec4 spriteFrame(int frame, ivec2 grid, vec2 uv) {
            vec2 tile = vec2(frame%grid.x, frame/grid.x);
            vec2 size = vec2(textureSize(StreamTexture,0));
            vec2 cell = floor(size/vec2(grid));
            return textureLod(StreamTexture,(tile*cell+.5+uv*(cell-1.0))/size,0.0);
        }
        vec4 spriteColor(vec2 uv, ivec2 grid) {
            vec2 p = 2.0*uv-1.0;
            p = vec2(dot(p,Sprite.xy),dot(p,vec2(-Sprite.y,Sprite.x))*Sprite.z);
            if (max(abs(p.x),abs(p.y)) > 1.0) return vec4(0);
            if (!HasTexture || Sprite.w < 0.0 || any(lessThan(textureSize(StreamTexture,0),grid)))
                return vec4(vec3(1),1.0-smoothstep(.03,1.0,dot(p,p)));
            int last = grid.x*grid.y-1;
            float t = clamp(Sprite.w,0.0,1.0)*float(last);
            int i = int(t);
            vec4 a = spriteFrame(i,grid,p*.5+.5);
            vec4 b = spriteFrame(min(last,i+1),grid,p*.5+.5);
            float alpha = mix(a.a,b.a,fract(t));
            return vec4(mix(a.rgb*a.a,b.rgb*b.a,fract(t))/max(alpha,.0001),alpha);
        }
        """;
}
