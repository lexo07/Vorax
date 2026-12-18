package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** Stand back from a return wall. The torso stays screened while the eyes clear the edge. */
record Corner(BlockPos feet, Direction forward, int side) {
    Direction openSide(){return side>0?forward.getCounterClockWise():forward.getClockWise();}
    Vec3 eyes(Vec3 center){
        return center.relative(openSide(),.86).relative(forward,.41).add(0,-.12,0);
    }
    boolean intact(Surface s){
        var wall=feet.relative(forward,2);
        var open=wall.relative(openSide());
        return s.floor(feet)&&s.open(feet.above())&&s.open(feet.above(2))
            && s.cell(wall.above())==Surface.SOLID&&s.cell(wall.above(2))==Surface.SOLID
            && s.level.getBlockState(wall.above()).isFaceSturdy(s.level,wall.above(),openSide())
            && s.level.getBlockState(wall.above(2)).isFaceSturdy(s.level,wall.above(2),openSide())
            && s.open(open.above())&&s.open(open.above(2))
            && s.open(open.relative(forward).above())&&s.open(open.relative(forward).above(2));
    }

    // Called only on a change of stalking destination. The 13 x 13 neighborhood
    // uses cached block masks. Ray-check at most ten plausible edges.
    static Corner find(Hunter h,Surface s,Vec3 anchor,BlockPos previous,int orbit,boolean uncertain){
        BlockPos origin=h.blockPosition();
        Corner pick=null;
        double best=-Double.MAX_VALUE;
        int rays=0;
        Vec3 focus=anchor.add(0,1.54,0);
        for(int r=0;r<=6;r++)for(int i=-r;i<=r;i++)for(int j=-r;j<=r;j++){
            if(Math.max(Math.abs(i),Math.abs(j))!=r)continue;
            BlockPos base=origin.offset(i,0,j);
            double dx=focus.x-base.getX()-.5,dz=focus.z-base.getZ()-.5;
            double distance=Math.sqrt(dx*dx+dz*dz);
            // When already screened, an approximate clue can be three cells short.
            if(distance<(uncertain&&r==0?10.8:12.4)||distance>20.25||previous!=null&&previous.distManhattan(base)<4)continue;
            Direction front=Direction.getNearest(dx,0,dz);
            BlockPos wall=base.relative(front,2);
            if(s.open(wall.above(2))&&s.open(wall.above()))continue;
            BlockPos q=s.nearFloor(base,2);
            if(q==null||h.level().canSeeSky(q)||!s.open(q.above(2))||!s.open(q.above()))continue;
            boolean tall=s.open(q.above(3));
            Vec3 center=Vec3.atBottomCenterOf(q).add(0,tall?3.42:2.44,0);
            for(int sign=-1;sign<=1;sign+=2){
                var candidate=new Corner(q,front,sign);
                if(!candidate.intact(s))continue;
                var side=candidate.openSide();
                BlockPos outside=q.relative(side),lip=outside.relative(front);
                if(!s.open(outside.above())||!s.open(outside.above(2))||
                    !s.open(lip.above(2))||!s.open(q.relative(front).above(2))||
                    tall&&(!s.open(outside.above(3))||!s.open(lip.above(3))||!s.open(q.relative(front).above(3))))continue;
                if(++rays>10)return pick;
                if(Encounter.clear(h.level(),center,focus,h))continue;
                Vec3 eye=candidate.eyes(center);
                if(!Encounter.clear(h.level(),eye,focus,h)){
                    // Sample a second bearing on the open side of the remembered
                    // area. The actual eye ray still gates detection after leaning.
                    if(!uncertain||!Encounter.clear(h.level(),eye,focus.relative(side,3),h))continue;
                }
                double score=-r*.66-1.15*h.level().getBrightness(LightLayer.BLOCK,q)
                    -.32*Math.abs(distance-15)+(sign==orbit?.36:0);
                if(score>best){best=score;pick=candidate;}
            }
        }
        return pick;
    }
}
