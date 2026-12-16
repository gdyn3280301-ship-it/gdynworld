package visuals;

/** Optional two-child layout. Parents occupy the first third of the stream.
 * Positive b.w is parent lifetime; negative b.w identifies a live child; zero means idle. */
public final class FxEvents {
    private FxEvents() {}

    public static final String UPDATE = """
        #moj_import <gdynworld:stream_history.glsl>
        const float BIRTH = 1.0, IMPACT = 2.0, EXPIRE = 3.0;

        // One event per parent per step. Prefer the stronger impact, and expiry over both.
        void signalEvent(float kind, vec3 impulse) {
            if (kind > StreamSignal.w ||
                (kind == StreamSignal.w && dot(impulse,impulse) > dot(StreamSignal.xyz,StreamSignal.xyz)))
                StreamSignal = vec4(impulse,kind);
        }

        bool updateChild(inout vec4 a, inout vec4 b) {
            int parents = streamCount()/3;
            if (gl_VertexID < parents) return false;
            int index = gl_VertexID - parents;
            int parent = index/2;
            vec4 eventData = previousSignal(parent);
            if (eventData.w > 0.0) {
                vec3 velocity = previousB(parent).xyz;
                float angle = float(parent)*2.399963 + Time*4.0;
                vec3 side = vec3(cos(angle), .3, sin(angle));
                side *= (index%2==0) ? 1.0 : -1.0;
                a = vec4(previousA(parent).xyz,0.0);
                vec3 launch = .14*velocity + .8*side;
                if (eventData.w == IMPACT) {
                    vec3 n = normalize(eventData.xyz);
                    launch = .25*velocity + n*1.1 + (side-n*dot(side,n))*1.45;
                } else if (eventData.w == EXPIRE) launch = side*.55 + vec3(0,.55,0);
                b = vec4(launch,-eventData.w);
            }
            if (b.w < 0.0) {
                float life = b.w == -IMPACT ? .32 : .21;
                a.w += Dt/life;
                if (a.w >= 1.0) { a = vec4(0); b = vec4(0); return true; }
                b.y -= (b.w == -IMPACT ? 4.5 : .5)*Dt;
                a.xyz += b.xyz*Dt;
            }
            return true;
        }
        """;

    public static final String POINT = """
        bool drawChild(vec4 a, vec4 b) {
            if (b.w > 0.0) return false;
            if (b.w == 0.0) {
                gl_Position=vec4(2,2,2,1); gl_PointSize=1.0; Tint=vec4(0); return true;
            }
            gl_Position = ViewProjection * vec4(Origin+a.xyz,1);
            gl_PointSize = clamp(17.0/max(.1,gl_Position.w),1.0,10.0);
            vec3 color = b.w == -2.0 ? vec3(1,.66,.18) :
                         b.w == -3.0 ? vec3(.8,.42,1) : vec3(.5,1,1);
            Tint = vec4(color,Control.w*.85*(1.0-a.w));
            return true;
        }
        """;
}
