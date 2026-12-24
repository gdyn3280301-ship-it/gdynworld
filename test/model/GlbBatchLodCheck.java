package com.gaodynasty.gdynworld.internal.client.asset;

public final class GlbBatchLodCheck {
    public static void main(String[] args) {
        var lod=new GlbLod("cabin.glb");
        int[] calls=new int[3];
        var batch=lod.new Batch<String>(48,96,paths->{
            int tier=lod.tier(paths[0]);
            calls[tier]++;
            // Missing far mesh and a medium mesh falling back to near.
            return tier==2?null:tier==1?paths[1]:paths[0];
        });
        for(int i=0;i<1024;i++) {
            int d=i%160;
            var mesh=batch.mesh(d*d);
            assert d>=96?mesh==null:"cabin.glb".equals(mesh);
        }
        assert java.util.Arrays.equals(calls,new int[]{1,1,1});
        assert lod.order(48*48,1,48,96)[0].equals("cabin_lod1.glb");
        assert lod.order(96*96,2,48,96)[0].equals("cabin_lod1.glb");
        var next=lod.new Batch<String>(48,96,paths->paths[0]);
        assert next.mesh(96*96).equals("cabin_lod2.glb");
        assert next.mesh(48*48).equals("cabin_lod1.glb");
        assert next.mesh(47*47).equals("cabin.glb");
        System.out.println("PASS 1024 copies, 3 resolutions, fallback and next-draw recovery");
    }
}
