package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A short look at a visible stretch of cave. This changes how willing the
 * hunter is to approach. Only navigation can say if it can actually get there.
 */
final class CaveReading {
    enum Shape { UNKNOWN, HALL, FORK, PASSAGE, POCKET, DROP }

    private Shape shape=Shape.UNKNOWN;
    private BlockPos sample;
    private int checked=-100,confirmed=-100;
    private Vec3 broad,threshold;
    private Direction exit;
    private int broadAt,enteredAt;

    Shape observe(Level level,int now,BlockPos here,Vec3 seen){
        if(now-checked<12||here.equals(sample)&&now-checked<(shape==Shape.POCKET?18:44))return shape;
        checked=now;
        sample=here.immutable();
        Surface map=new Surface(level);
        BlockPos floor=map.feetCell(sample);
        return confirm(now,seen,inspect(map,floor));
    }

    Shape confirm(int now,Vec3 seen,Shape result){
        shape=result;
        if(shape==Shape.UNKNOWN)return shape;
        confirmed=now;
        if(shape==Shape.FORK||shape==Shape.HALL){
            broad=seen;broadAt=now;threshold=null;
        }else if(shape==Shape.PASSAGE||shape==Shape.POCKET){
            if(broad!=null&&now-broadAt<=40&&broad.distanceToSqr(seen)<7*7){
                threshold=broad;enteredAt=now;
            }
            broad=null;
        }
        return shape;
    }
    Shape recent(int now){return now-confirmed<=48?shape:Shape.UNKNOWN;}
    boolean onWayOut(Vec3 hunter){
        if(shape!=Shape.POCKET||exit==null)return false;
        double dx=hunter.x-sample.getX()-.5,dz=hunter.z-sample.getZ()-.5;
        double along=dx*exit.getStepX()+dz*exit.getStepZ();
        return along>0&&along*along>.64*(dx*dx+dz*dz);
    }

    // Only an entrance that was seen just before entering the passage counts.
    Vec3 entrance(int now,Vec3 clue){
        if(threshold==null||now-enteredAt>480||now-enteredAt<25)return null;
        double span=threshold.distanceToSqr(clue);
        return span>=7*7&&span<=21*21&&Math.abs(threshold.y-clue.y)<4?threshold:null;
    }

    private Shape inspect(Surface map,BlockPos at){
        exit=null;
        if(!map.floor(at)||!map.open(at.above()))return Shape.UNKNOWN;
        int paths=0,exits=0,clear=0,drops=0;
        Direction through=null;
        boolean stub=false;
        for(Direction d:Surface.SIDES){
            BlockPos one=map.move(at,d,false);
            if(one==null){
                BlockPos lip=at.relative(d);
                if(map.open(lip)&&map.open(lip.above())&&map.open(lip.below())&&
                   map.open(lip.below(2))&&map.open(lip.below(3))&&map.open(lip.below(4)))drops++;
                // Water, a low squeeze or a gap might still be a way out.
                if(map.open(lip)||map.cell(lip)==Surface.BAD)exits++;
                continue;
            }
            exits++;
            if(!map.open(one.above()))continue;
            BlockPos two=map.move(one,d,false);
            if(two==null||!map.open(two.above())){
                // A one-step recess with no turn is the working face of
                // many strip mines. A blind elbow or crawl gap is not.
                if(two==null&&map.cell(one.relative(d))==Surface.SOLID&&
                   map.cell(one.relative(d.getClockWise()))==Surface.SOLID&&
                   map.cell(one.relative(d.getCounterClockWise()))==Surface.SOLID)
                    stub=true;
                continue;
            }
            through=d;
            paths++;
            BlockPos diagonal=two.relative(d.getClockWise(),2);
            if(map.open(diagonal)&&map.open(diagonal.above())&&map.open(one.above(2)))clear++;
        }
        if(exits==2&&stub&&paths==1)exits--;
        Shape kind=classify(exits,paths,clear,drops);
        if(kind==Shape.POCKET)exit=through;
        return kind;
    }

    static Shape classify(int exits,int paths,int clear,int drops){
        if(drops>0)return Shape.DROP;
        if(exits==1&&paths==1)return Shape.POCKET;
        if(paths>=3)return clear>=3?Shape.HALL:Shape.FORK;
        if(exits==2&&paths>=1)return Shape.PASSAGE;
        return Shape.UNKNOWN;
    }
}
