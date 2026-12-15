package com.gaodynasty.gdynworld.internal.client.fx;

public final class AdaptiveBudgetCheck {
    private static final AdaptiveBudget budget=new AdaptiveBudget();
    private static long now=1;

    private static void frames(int count,int ms,int worldMs) {
        for(int i=0;i<count;i++) budget.frame(now+=ms*1_000_000L,worldMs*1_000_000L,60);
    }

    public static void main(String[] args) {
        assert AdaptiveBudget.target(120,90,60)==60;
        assert AdaptiveBudget.target(60,30,0)==30;
        assert AdaptiveBudget.target(240,0,0)==240;
        assert AdaptiveBudget.target(60,10,144)==10;
        budget.frame(now,0,60);
        for(int i=0;i<10;i++) {
            frames(29,16,11);
            frames(1,110,86);
        }
        assert budget.level()==0;
        budget.pause();
        budget.frame(++now,0,60);
        frames(39,25,20);
        assert budget.level()==0;
        frames(1,25,20);
        assert budget.level()==1 && budget.particles(400)==300;
        frames(20,25,20);
        frames(1,900,900);
        frames(20,25,20);
        assert budget.level()==1;
        frames(80,25,20);
        assert budget.level()==3;
        assert budget.lod(48)==34 && budget.lod(96)==67 && budget.lod(8)==8;
        assert budget.particles(1)==1 && budget.particles(2048)==512;
        assert budget.taps(12)==6 && budget.taps(6)==4;
        assert budget.shadowAge()==125_000_000L;
        frames(180,17,16);
        assert budget.level()==3;
        frames(179,17,9);
        assert budget.level()==3;
        frames(1,17,9);
        assert budget.level()==2;
        frames(600,10,8);
        assert budget.level()==0;
        frames(40,25,20);
        assert budget.level()==1;
        budget.frame(++now,0,120);
        assert budget.level()==0 && budget.target()==120;
        budget.reset();
        assert budget.target()==0 && budget.particles(384)==384 && budget.lod(48)==48;
        assert budget.taps(20)==20 && budget.shadowAge()==50_000_000L;
        System.out.println("PASS caps, spikes, sustained pressure, pause, minimums, VSync recovery and reset");
    }
}
