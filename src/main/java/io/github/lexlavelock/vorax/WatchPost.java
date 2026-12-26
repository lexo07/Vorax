package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** An actual sightline over a lip, through an opening or under a rock shelf.
 * Holds no chunk, level or entity references between decisions. */
record WatchPost(BlockPos feet, Vec3 base, Vec3 toward, double eye, boolean hanging) {
    static final int LOOK=1, DUCK=2, HANG=3;
    static final double DIP=.46;
    Vec3 eyes(Vec3 feetNow,double drop){
        return feetNow.add(toward.scale(hanging?.87:.63)).add(0,eye-drop,0);
    }
    boolean intact(Hunter h){
        var s=new Surface(h.level());
        if(hanging)return (s.support(feet)&(Surface.FLOOR|Surface.ROOF))==Surface.ROOF
            &&s.open(feet.below())&&!s.spikes(feet);
        return s.floor(feet)&&Math.abs(s.footY(feet)-base.y)<.02&&s.open(feet.above())
            &&(eye<2||s.open(feet.above(2)))&&(eye<3||s.open(feet.above(3)));
    }
    private static boolean screened(Hunter h,Vec3 from,Vec3 to,double range){
        Vec3 d=to.subtract(from);
        var hit=h.level().clip(new ClipContext(from,from.add(d.normalize().scale(range)),
            ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,h));
        return hit.getType()==HitResult.Type.BLOCK;
    }
    private boolean suitable(Hunter h,Vec3 target){
        Vec3 socket=eyes(base,0);
        if(!Encounter.clear(h.level(),base.add(0,eye,0),socket,h)||
            !Encounter.clear(h.level(),socket,target,h))return false;
        return hanging||conceals(h,target);
    }
    boolean conceals(Hunter h,Vec3 target){
        // A ridge can be slanted, interrupted, or made of partial collision shapes.
        // Reject a distant wall which happens to obscure the same ray.
        return screened(h,eyes(base,DIP),target,3.6)&&
            screened(h,base.add(0,eye-.57,0),target,4)&&
            screened(h,base.add(0,.35,0),target,4);
    }

    static WatchPost find(Hunter h,Surface s,Vec3 focus,BlockPos previous,int orbit){
        // A ring at a time. Test the most promising handful of real shapes
        // after a cheap mask check. Never do a route search per sightline.
        var origin=s.feetCell(h.blockPosition());
        var l=h.level();
        int tested=0;
        WatchPost best=null;
        double score=-1e9;
        for(int r=0;r<=6;r++)for(int i=-r;i<=r;i++)for(int j=-r;j<=r;j++){
            if(Math.max(Math.abs(i),Math.abs(j))!=r)continue;
            BlockPos at=origin.offset(i*orbit,0,j*orbit);
            double dx=focus.x-at.getX()-.5,dz=focus.z-at.getZ()-.5;
            double dist=dx*dx+dz*dz;
            if(dist<10.9*10.9||dist>21.5*21.5||previous!=null&&previous.distManhattan(at)<3)continue;
            BlockPos floor=s.nearFloor(at,2);
            if(floor==null||!s.open(floor.above()))continue;
            int rooms=!s.open(floor.above(2))?2:s.open(floor.above(3))?4:3;
            double height=rooms==4?3.30:rooms==3?2.32:1.44;
            Vec3 base=s.feet(floor);
            double len=Math.sqrt(dist);
            Vec3 bearing=new Vec3(dx/len,0,dz/len);
            Vec3 scout=base.add(0,height-DIP,0).add(bearing.scale(.63));
            // Broad phase only. The final test clips against collision shapes.
            boolean stone=false;
            for(int n=1;n<=5;n++){
                var probe=BlockPos.containing(scout.lerp(focus,.72*n/len));
                if(!s.open(probe)){stone=true;break;}
            }
            if(!stone||!l.hasChunkAt(floor)||l.canSeeSky(floor))continue;
            int light=l.getBrightness(LightLayer.BLOCK,floor);
            if(light>Vorax.DARK.get())continue;
            double value=-r*.44-light*.65-Math.abs(len-15)*.43-Math.abs(base.y-h.getY())*.56;
            if(value<=score)continue;
            if(++tested>12)return best;
            var trial=new WatchPost(floor,base,bearing,height,false);
            if(!trial.suitable(h,focus))continue;
            best=trial;score=value;
        }
        return best;
    }

    // Only look below a genuine overhang. There must be a drop, stone
    // overhead, space for the extended body, and a visible edge toward the miner.
    static WatchPost underLip(Hunter h,Surface s,Vec3 target,int orbit){
        BlockPos origin=h.blockPosition();
        Vec3 to=target.subtract(h.position()).multiply(1,0,1);
        if(to.horizontalDistanceSqr()<12*12)return null;
        Direction front=Direction.getNearest(to.x,0,to.z);
        Direction side=front.getClockWise();
        int checks=0;
        for(int off:new int[]{0,2,-2,4,-4})for(int f=0;f<=5;f++){
            var at=origin.relative(front,f).relative(side,off*orbit);
            for(int y=-3;y<=5;y++){
                var q=at.above(y);
                if(!s.open(q)||s.open(q.above())||!s.open(q.below())||!s.open(q.below(2))||
                   !s.open(q.relative(front))||!s.open(q.relative(front).above())||
                   !s.open(q.relative(front.getOpposite()))||s.spikes(q)||
                   (s.support(q)&(Surface.ROOF|Surface.FLOOR))!=Surface.ROOF)continue;
                Vec3 base=Vec3.atBottomCenterOf(q);
                if(base.y<target.y+.6||base.distanceToSqr(target)<11*11||base.distanceToSqr(target)>22*22||
                    h.level().canSeeSky(q)||h.level().getBrightness(LightLayer.BLOCK,q)>Vorax.DARK.get())continue;
                if(++checks>4)return null;
                var trial=new WatchPost(q,base,target.subtract(base).multiply(1,0,1).normalize(),.47,true);
                if(trial.suitable(h,target))return trial;
            }
        }
        return null;
    }
}
