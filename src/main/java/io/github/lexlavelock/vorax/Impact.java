package io.github.lexlavelock.vorax;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.core.particles.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** One pending impact per player. The holder never changes gravity, mounting or game mode. */
final class Impact {
    private record Flight(Hunter owner,ServerLevel level,Vec3 start,Vec3 velocity,long startTick,long until){}
    private record Doll(int serial,long until){}
    private static final Map<UUID,Flight> flying=new HashMap<>();
    private static final Map<UUID,Doll> dolls=new HashMap<>();
    static void clear(){flying.clear();dolls.clear();}
    static void attack(AttackEntityEvent e){
        if(e.getEntity().hasEffect(Vorax.STUN))e.setCanceled(true);
    }
    static void use(PlayerInteractEvent.RightClickItem e){
        if(e.getEntity().hasEffect(Vorax.STUN))e.setCanceled(true);
    }

    private static final class Bridge {
        static Method start,live,serial,stop,knocked;
        static {
            if(ModList.get().isLoaded("ragdollified"))try{
                Class<?> api=Class.forName("com.raiiiden.ragdollified.api.RagdollifiedServerApi");
                live=api.getMethod("isLiveRagdoll",int.class);
                serial=api.getMethod("liveRagdollSerial",int.class);
                stop=api.getMethod("stopRagdoll",int.class);
                start=api.getMethod("startPlayerRagdoll",ServerPlayer.class,Vec3.class,float.class,float.class,Vec3.class,int.class);
            }catch(ReflectiveOperationException|LinkageError ignored){}
            if(ModList.get().isLoaded("ragdollifiedpr"))try{
                knocked=Class.forName("com.raiiiden.ragdollifiedpr.DownedManager").getMethod("handsBlocked",UUID.class);
            }catch(ReflectiveOperationException|LinkageError ignored){}
        }
    }
    static boolean downed(ServerPlayer p){
        return downedClient(p.getUUID());
    }
    static boolean downedClient(UUID id){
        try{return Bridge.knocked!=null&&(boolean)Bridge.knocked.invoke(null,id);}
        catch(ReflectiveOperationException|LinkageError e){return false;}
    }
    static boolean busy(ServerPlayer p){
        if(flying.containsKey(p.getUUID())||p.hasEffect(Vorax.STUN)||p.isPassenger()||p.isSleeping()||p.isFallFlying()||p.isBlocking()||downed(p))return true;
        try{return Bridge.live!=null&&(boolean)Bridge.live.invoke(null,p.getId());}
        catch(ReflectiveOperationException|LinkageError e){return true;}
    }
    private static boolean tumble(ServerPlayer p,Vec3 force){
        if(Bridge.start==null||!Vorax.DOLL.get()||!p.isAlive()||downed(p))return false;
        try{
            if((boolean)Bridge.live.invoke(null,p.getId()))return false;
            Bridge.start.invoke(null,p,p.position(),p.getYRot(),p.getXRot(),force.scale(.45),18);
            if(!(boolean)Bridge.live.invoke(null,p.getId()))return false;
            dolls.put(p.getUUID(),new Doll((int)Bridge.serial.invoke(null,p.getId()),p.level().getGameTime()+18));
            return true;
        }catch(ReflectiveOperationException|LinkageError e){Bridge.start=null;com.mojang.logging.LogUtils.getLogger().warn("Vorax impact physics unavailable",e);return false;}
    }
    static void endDoll(ServerPlayer p){
        Doll d=dolls.remove(p.getUUID());
        if(d==null||downed(p)||!p.isAlive())return;
        try{
            if((int)Bridge.serial.invoke(null,p.getId())==d.serial&&(boolean)Bridge.live.invoke(null,p.getId()))Bridge.stop.invoke(null,p.getId());
        }catch(ReflectiveOperationException|LinkageError ignored){}
    }
    static void exit(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p){flying.remove(p.getUUID());endDoll(p);}
    }
    static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p){flying.remove(p.getUUID());dolls.remove(p.getUUID());}
    }
    static void fall(LivingFallEvent e){
        if(e.getEntity() instanceof ServerPlayer p && flying.containsKey(p.getUUID()))e.setCanceled(true);
    }
    static void stun(ServerPlayer p,int ticks){
        stun(p,ticks,false);
    }
    // The ambient flag marks an impact with a confirmed live physics body.
    private static void stun(ServerPlayer p,int ticks,boolean physics){
        p.stopUsingItem();
        p.addEffect(new MobEffectInstance(Vorax.STUN,ticks,0,physics,false,false));
    }
    enum Style { WALL, SLAM, ARC, LEFT, RIGHT }
    record Cast(Style style,Vec3 velocity){}
    private static final Style[] OPTIONS=Style.values();
    private static final Vec3 DOWN=new Vec3(0,-2.65,0);
    // Validate at the grip and again at release. Only a grab pays for the
    // bounded sweep, never the pathfinder or the normal movement tick.
    static Cast choose(ServerPlayer p,Vec3 start,Vec3 forward,int first){
        for(int i=0;i<OPTIONS.length;i++){
            Style style=OPTIONS[(first+i)%OPTIONS.length];
            Vec3 velocity=switch(style){
                case SLAM -> DOWN;
                case WALL -> wall(p,start,forward);
                case LEFT,RIGHT -> forward.yRot(style==Style.LEFT?1.5707963f:-1.5707963f).scale(.94).add(0,.32,0);
                case ARC -> forward.scale(.65).add(0,.50,0);
            };
            if(velocity==null)continue;
            if(style==Style.SLAM||clearThrow(p,start,velocity))return new Cast(style,velocity);
            if(style==Style.ARC){
                Vec3 low=new Vec3(velocity.x,.34,velocity.z);
                if(clearThrow(p,start,low))return new Cast(style,low);
            }
        }
        return new Cast(Style.SLAM,DOWN);
    }
    private static Vec3 wall(ServerPlayer p,Vec3 start,Vec3 forward){
        Vec3 center=start.add(0,.92,0);
        for(float angle:new float[]{0,.56f,-.56f}){
            Vec3 v=forward.yRot(angle);
            var hit=p.level().clip(new ClipContext(center,center.add(v.scale(6)),ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,p));
            if(hit.getType()==HitResult.Type.BLOCK&&center.distanceTo(hit.getLocation())>=.9&&
                p.level().getFluidState(hit.getBlockPos()).isEmpty())return v.scale(1.38).add(0,.075,0);
        }
        return null;
    }
    private static boolean clearThrow(ServerPlayer p,Vec3 start,Vec3 velocity){
        AABB box=p.getBoundingBox().move(start.subtract(p.position())).deflate(.004);
        Vec3 d=velocity;
        for(int tick=0;tick<34;tick++){
            var sweep=box.expandTowards(d);
            if(p.level().containsAnyLiquid(sweep))return false;
            if(!p.level().noBlockCollision(p,sweep)){
                // Reject a blocked launch or a head strike. A later dry wall
                // or floor is a valid backstop, provided it has dry footing.
                if(tick<1&&velocity.horizontalDistanceSqr()<1.4||d.y>0&&!p.level().noBlockCollision(p,box.move(0,d.y,0)))return false;
                var foot=box.getCenter().with(net.minecraft.core.Direction.Axis.Y,box.minY+.06);
                var floor=p.level().clip(new ClipContext(foot,foot.add(0,-4.6,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,p));
                return floor.getType()==HitResult.Type.BLOCK&&p.level().getFluidState(floor.getBlockPos()).isEmpty();
            }
            box=box.move(d);
            d=new Vec3(d.x*.91,(d.y-.08)*.98,d.z*.91);
        }
        return false;
    }
    static Vec3 throwPlayer(Hunter h,ServerPlayer p,Cast cast){
        Vec3 speed=cast.velocity;
        if(cast.style!=Style.SLAM&&!clearThrow(p,p.position(),speed))speed=DOWN;
        p.resetFallDistance();p.setOnGround(false);p.setDeltaMovement(speed);p.hurtMarked=true;
        p.connection.send(new ClientboundSetEntityMotionPacket(p));
        long now=p.level().getGameTime();
        flying.put(p.getUUID(),new Flight(h,p.serverLevel(),p.position(),speed,now,now+42));
        return speed;
    }
    // Mark the head as absent before the death ragdoll snapshots the mask.
    // Unlike severPart, this leaves no loose head in the world.
    static void consumeHead(ServerPlayer p){
        if(!ModList.get().isLoaded("ragdollifiedamp"))return;
        try{
            Class<?> config=Class.forName("com.raiiiden.ragdollifiedamp.config.AmputationConfig");
            for(String key:new String[]{"ENABLE_ON_DEATH","ENABLE_FOR_PLAYERS","HEADSHOTS_DECAPITATE"}){
                Object flag=config.getField(key).get(null);
                if(!Boolean.TRUE.equals(flag.getClass().getMethod("get").invoke(flag)))return;
            }
            Class<?> part=Class.forName("com.raiiiden.ragdollified.RagdollPart");
            Object head=part.getField("HEAD").get(null);
            Class<?> state=Class.forName("com.raiiiden.ragdollifiedamp.AmputationState");
            if(Boolean.TRUE.equals(state.getMethod("markLost",LivingEntity.class,part).invoke(null,p,head)))
                Class.forName("com.raiiiden.ragdollifiedamp.network.AmpNetwork")
                    .getMethod("syncToTrackers",LivingEntity.class).invoke(null,p);
        }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){
            com.mojang.logging.LogUtils.getLogger().warn("Vorax head mask unavailable",ex);
        }
    }
    static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        UUID id=p.getUUID();long time=p.level().getGameTime();
        Doll d=dolls.get(id);
        if(d!=null&&(time>=d.until||downed(p)))endDoll(p);
        Flight f=flying.get(id);
        if(f==null)return;
        if(f.level!=p.level()||!Encounter.eligible(p)||p.isPassenger()||p.distanceToSqr(f.start)>144||!f.owner.isAlive()){
            flying.remove(id);return;
        }
        p.resetFallDistance();
        if(time<=f.startTick)return;
        // Movement packets can carry pre-grab collision flags during flight.
        // Require a block under the feet or at the leading face. A vertical
        // slam has no horizontal component and probes only beneath the feet.
        // Restrict the query to blocks so a nearby entity cannot fake a wall.
        var box=p.getBoundingBox().deflate(.002,0,.002);
        var contact=box.expandTowards(f.velocity.x*.018,-.025,f.velocity.z*.018);
        boolean hit=f.level.getBlockCollisions(p,contact).iterator().hasNext();
        if(!hit){
            if(time>=f.until||p.isInWater())flying.remove(id);
            return;
        }
        flying.remove(id);
        // Exactly one damage roll, with the same armor/shield/hooks as a claw strike.
        if(f.owner.doHurtTarget(p)){
            f.level.sendParticles(ParticleTypes.POOF,p.getX(),p.getY()+.35,p.getZ(),10,.35,.22,.35,.06);
            p.level().playSound(null,p.getX(),p.getY(),p.getZ(),Vorax.CRACK.get(),net.minecraft.sounds.SoundSource.HOSTILE,1.8f,.84f);
            boolean heavy=f.velocity.y< -1||f.velocity.y>.52;
            if(heavy){
                var floor=p.getOnPos();
                var material=f.level.getBlockState(floor);
                if(!material.isAir())f.level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,material),
                    p.getX(),p.getY()+.07,p.getZ(),20,.41,.10,.41,.155);
                if(!f.owner.isSilent())f.level.playSound(null,p.getX(),p.getY(),p.getZ(),
                    net.minecraft.sounds.SoundEvents.MACE_SMASH_GROUND_HEAVY,net.minecraft.sounds.SoundSource.HOSTILE,2.3f,.78f);
            }
            if(p.isAlive()&&!downed(p)){
                double down=f.velocity.y>.52?-f.velocity.y:Math.min(-.18,f.velocity.y);
                stun(p,22,tumble(p,new Vec3(f.velocity.x,down,f.velocity.z)));
            }
        }
    }
}
