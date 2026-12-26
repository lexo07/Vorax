package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** A patrol or a short detour during a stalk. Only a stalk has a player trail. */
final class Forage {
    final int until;
    int nextLook, wait, biteAt, stillAt, leaveAt, noticedAt;
    Zombie meal;
    Vec3 start,point;
    private double rise;
    Forage(Hunter h){until=h.tickCount+150+h.getRandom().nextInt(121);}

    static boolean dark(ServerLevel l,BlockPos at){
        return l.hasChunkAt(at)&&l.getBrightness(LightLayer.BLOCK,at)<=Vorax.DARK.get()
            &&l.getBrightness(LightLayer.SKY,at)<=4&&!l.canSeeSky(at);
    }
    static boolean edible(ServerLevel l,Zombie z){return z.onGround()&&eligible(l,z);}
    private static boolean eligible(ServerLevel l,Zombie z){
        if(z.getType()!=EntityType.ZOMBIE||!z.isAlive()||z.isBaby()||z.level()!=l||
            z.isInvulnerable()||z.isInvisible()||z.isPassenger()||z.isVehicle()||
            z.isPersistenceRequired()||z.hasCustomName()||z.isInWater()||z.isOnFire()||
            !dark(l,z.blockPosition()))return false;
        for(var slot:z.getAllSlots())if(!slot.isEmpty())return false;
        return true;
    }
    static Zombie find(Hunter h,ServerLevel l,Vec3 last){
        if(!h.hungry())return null;
        Zombie best=null;
        double range=15*15;
        for(Zombie z:l.getEntitiesOfClass(Zombie.class,h.getBoundingBox().inflate(15,3,15))){
            double d=h.distanceToSqr(z);
            if(d>=range||last!=null&&z.position().distanceToSqr(last)<81||!edible(l,z)||h.isAlliedTo(z))continue;
            if(!Encounter.clear(l,h.getEyePosition(),z.getEyePosition(),h))continue;
            best=z;range=d;
        }
        return best;
    }
    // A small fan of pockets. Only one candidate gets a route search.
    BlockPos choose(Hunter h,ServerLevel l,Vec3 last,BlockPos patrolGoal){
        // Keep pursuing a moving meal. Do not rescan the whole chamber
        // or switch to a different zombie at every new path node.
        if(meal==null)meal=find(h,l,last);
        nextLook=h.tickCount+(meal!=null?8:last==null?22:32);
        if(meal!=null)return meal.blockPosition();
        if(patrolGoal!=null)return patrolGoal;
        var map=new Surface(l);
        var rng=h.getRandom();
        BlockPos choice=null;
        double best=-100,angle=rng.nextDouble()*6.283;
        for(int i=0;i<12;i++,angle+=2.4){
            int reach=4+rng.nextInt(5);
            var q=map.nearFloor(BlockPos.containing(h.position().add(Math.sin(angle)*reach,0,Math.cos(angle)*reach)),1);
            if(q==null||!map.open(q.above(2))||!map.open(q.above()))continue;
            Vec3 pos=Vec3.atBottomCenterOf(q);
            double score=-2*l.getBrightness(LightLayer.BLOCK,q)+rng.nextDouble();
            if(last==null){
                // An egg can be used anywhere. Prefer cover but still move in daylight.
                if(dark(l,q))score+=35;
            }else{
                double gap=pos.distanceTo(last);
                if(gap<13||gap>25||!dark(l,q))continue;
                score-=.4*Math.abs(gap-17);
                if(!Encounter.clear(l,pos.add(0,1.7,0),last.add(0,1.4,0),h))score+=4;
            }
            if(score>best){best=score;choice=q;}
        }
        return choice;
    }
    boolean pursuing(Hunter h,ServerLevel l){
        return eligible(l,meal)&&!h.isAlliedTo(meal)&&h.distanceToSqr(meal)<=16*16
            &&Encounter.clear(l,h.getEyePosition(),meal.getEyePosition(),h);
    }
    boolean contact(Hunter h,ServerLevel l){
        if(!eligible(l,meal)||h.isAlliedTo(meal)||!dark(l,h.blockPosition()))return false;
        Vec3 foot=start==null?meal.position():start;
        if(start==null?!meal.onGround():meal.position().distanceToSqr(point)>.24*.24)return false;
        return h.position().distanceToSqr(foot)<=1.68*1.68&&Math.abs(foot.y-h.getY())<.39
            &&Encounter.clear(l,h.position().add(0,1.35,0),foot.add(0,1.25,0),h)
            &&Encounter.clear(l,h.position().add(0,1.8,0),meal.getEyePosition(),h);
    }
    private boolean clear(ServerLevel l,Vec3 to){
        var volume=meal.getBoundingBox().expandTowards(to.subtract(meal.position()));
        return l.hasChunkAt(meal.blockPosition())&&l.getWorldBorder().isWithinBounds(volume)
            &&l.noBlockCollision(meal,volume)&&!l.containsAnyLiquid(volume);
    }
    // No passengers, gravity or AI flags to restore if the hunt interrupts the lift.
    boolean lift(ServerLevel l,int age){
        if(start==null){
            start=meal.position();
            for(double height:new double[]{1.02,.82,.62}){
                if(clear(l,start.add(0,height,0))){rise=height;break;}
            }
            if(rise==0)return false;
        }
        // Keep the initial grip steady through the windup. A walking zombie
        // can otherwise leave the hand during the ten ticks before the lift.
        double t=Math.clamp((age-10)/19.,0,1);
        point=start.add(0,rise*t*t*(3-2*t),0);
        if(!clear(l,point))return false;
        meal.setDeltaMovement(Vec3.ZERO);
        meal.resetFallDistance();
        meal.setPos(point.x,point.y,point.z);
        return true;
    }
    boolean raised(){
        return start!=null&&meal.getY()-start.y>=rise-.13;
    }
}
