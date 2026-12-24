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
        return order(tierAt(distanceSquared,scale,middle,distant));
    }

    private static int tierAt(double distanceSquared,double scale,int middle,int distant) {
        double distance=distanceSquared/(scale*scale);
        if(distance>=(double)distant*distant) return 2;
        if(distance>=(double)middle*middle) return 1;
        return 0;
    }

    // One draw submission only. Cache missing tiers too, but retry next draw.
    final class Batch<T> {
        private final int middle,distant;
        private final java.util.function.Function<String[],T> resolve;
        private final Object[] results=new Object[3];
        private int resolved;

        Batch(int middle,int distant,java.util.function.Function<String[],T> resolve) {
            this.middle=middle;
            this.distant=distant;
            this.resolve=resolve;
        }

        @SuppressWarnings("unchecked")
        T mesh(double distanceSquared) {
            int tier=tierAt(distanceSquared,1,middle,distant);
            if((resolved & (1<<tier))==0) {
                results[tier]=resolve.apply(order(tier));
                resolved|=1<<tier;
            }
            return (T)results[tier];
        }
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
