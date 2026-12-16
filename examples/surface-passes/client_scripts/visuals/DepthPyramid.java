package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;

/** RG32F nearest/farthest device depth. Level one covers 2x2 full-resolution pixels. */
public final class DepthPyramid {
    private final String prefix;
    private final int levels;

    public DepthPyramid(String prefix,int levels) {
        if (levels<1 || levels>12 || !prefix.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || prefix.length()>124)
            throw new IllegalArgumentException("Invalid pyramid name or levels");
        this.prefix=prefix;
        this.levels=levels;
    }

    public String level(int index) {
        if (index<1 || index>levels) throw new IllegalArgumentException("Invalid depth level");
        return prefix+"/"+index;
    }

    /** Register once in a group. A level stays live through its last named consumer. */
    public void build(PassGroup group,SceneInputs.Stage stage,int order) {
        if (order< -32768 || order>32768-levels) throw new IllegalArgumentException("Invalid pyramid order");
        for(int i=1;i<=levels;i++) {
            var look=SceneInputs.at(stage);
            if (i>1) SurfacePass.input(look,"SourceDepth",level(i-1));
            var spec=TargetSpec.scale(1f/(1<<i),TargetSpec.Format.RG32F);
            group.open(order+i-1,i==1?"server:hiz_first":"server:hiz_reduce",spec.temporary(look,level(i)));
        }
    }

    public Shaders.Look input(Shaders.Look look,String sampler,int index) {
        return SurfacePass.input(look,sampler,level(index));
    }
}
