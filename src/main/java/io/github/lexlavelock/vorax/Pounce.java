package io.github.lexlavelock.vorax;

import net.minecraft.core.*;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.*;

/** A committed ballistic arc. A sidestep after takeoff really does evade the landing. */
record Pounce(Vec3 start, Vec3 end, int ticks, double lift) {
    Vec3 at(int t){
        double f=Math.min(1.,(double)t/ticks);
        return start.lerp(end,f).add(0,lift*f*(1-f),0);
    }
    static boolean clear(Hunter h,Vec3 a,Vec3 b){
        var l=h.level();
        AABB sweep=new AABB(a.x-.38,a.y,a.z-.38,a.x+.38,a.y+.82,a.z+.38)
            .expandTowards(b.subtract(a)).deflate(.0002);
        return l.hasChunkAt(BlockPos.containing(b))&&l.getWorldBorder().isWithinBounds(sweep)
            &&l.noBlockCollision(h,sweep)&&!l.containsAnyLiquid(sweep);
    }
    static boolean headRoom(Hunter h,Vec3 a,Vec3 b){
        // A lunging neck needs more than the tucked travel collider.
        var sweep=new AABB(a.x-.33,a.y+.8,a.z-.33,a.x+.33,a.y+2.01,a.z+.33)
            .expandTowards(b.subtract(a));
        return h.level().noBlockCollision(h,sweep)&&!h.level().containsAnyLiquid(sweep);
    }
    private static boolean overWater(Hunter h,Vec3 target){
        // Reaching the edge of a pool should always switch to shore behavior.
        return h.level().containsAnyLiquid(new AABB(target.x-.29,target.y-.1,target.z-.29,
            target.x+.29,target.y+.5,target.z+.29));
    }
    // Commit at takeoff and leave a clear block between the bodies.
    static Pounce spring(Hunter h,Vec3 target){
        if(overWater(h,target))return null;
        Vec3 from=h.position(),d=target.subtract(from).multiply(1,0,1);
        double run=d.length()-Hunter.BUFFER;
        if(run<.44||run>Hunter.STARE_RANGE-Hunter.BUFFER+.001||Math.abs(from.y-target.y)>.75)return null;
        Vec3 end=from.add(d.normalize().scale(run)).with(Direction.Axis.Y,target.y);
        AABB foot=new AABB(end.x-.33,end.y-.09,end.z-.33,end.x+.33,end.y,end.z+.33);
        if(h.level().noBlockCollision(h,foot)||h.level().containsAnyLiquid(foot))return null;
        int ticks=Mth.clamp((int)Math.ceil(run/.48),6,9);
        var arc=new Pounce(from,end,ticks,.051*ticks*ticks);
        for(int i=1;i<=ticks;i++)if(!clear(h,arc.at(i-1),arc.at(i))||!headRoom(h,arc.at(i-1),arc.at(i)))return null;
        return arc;
    }
    static Pounce find(Hunter h,Vec3 target,Vec3 motion){
        if(overWater(h,target))return null;
        var from=h.position();
        int ticks=Mth.clamp((int)Math.ceil(Math.sqrt(2*(from.y-target.y)/.079)),7,15);
        Vec3 lead=motion.multiply(1,0,1).scale(ticks*.65);
        if(lead.lengthSqr()>1.44)lead=lead.normalize().scale(1.2);
        Vec3 approach=from.subtract(target).multiply(1,0,1).normalize();
        var terrain=new Surface(h.level());
        for(int mode=0;mode<4;mode++){
            Vec3 aim=target.add(mode<2?lead:Vec3.ZERO).add(approach.scale(mode%2==0?Hunter.REACH:2.55));
            BlockPos base=terrain.nearFloor(BlockPos.containing(aim),1);
            if(base==null)continue;
            Vec3 landing=Vec3.atBottomCenterOf(base);
            if(landing.subtract(target).horizontalDistanceSqr()<Hunter.BUFFER*Hunter.BUFFER)continue;
            double drop=from.y-landing.y;
            if(drop<1.1||drop>9||landing.subtract(from).horizontalDistanceSqr()>ticks*ticks*.45)continue;
            double lift=drop+(h.side()==Direction.UP?-.055:.095)*ticks;
            var plan=new Pounce(from,landing,ticks,lift);
            int j=1;
            for(;j<=ticks;j++)if(!clear(h,plan.at(j-1),plan.at(j)))break;
            if(j>ticks)return plan;
        }
        return null;
    }
}
