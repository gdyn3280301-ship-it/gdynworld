package com.gaodynasty.gdynworld.internal.client.asset;

// Prefer a resident neighbouring tier while the requested one is downloading.
final class GlbLod {
    private final String[] near,medium,far;

    GlbLod(String path) {
        String stem=path.substring(0,path.length()-4);
        String m=stem+"_lod1.glb",f=stem+"_lod2.glb";
        near=new String[]{path,m,f};
        medium=new String[]{m,path,f};
        far=new String[]{f,m,path};
    }

    String[] order(double distanceSquared,double scale,int middle,int distant) {
        double distance=distanceSquared/(scale*scale);
        if(distance>=(double)distant*distant) return far;
        if(distance>=(double)middle*middle) return medium;
        return near;
    }

    String[] order(int tier) {
        return switch(tier) {
            case 0 -> near;
            case 1 -> medium;
            case 2 -> far;
            default -> throw new IllegalArgumentException("Invalid GLB tier");
        };
    }

    int tier(String path) {
        return path.equals(near[0])?0:path.equals(medium[0])?1:2;
    }
}
