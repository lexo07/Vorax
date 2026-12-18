package io.github.lexlavelock.vorax;

import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.*;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Server only. One clock per caver, one active encounter per local party. */
public final class Encounter {
    static final Map<ServerLevel,Encounter> LEVELS=new IdentityHashMap<>();
    static Encounter of(ServerLevel l){return LEVELS.computeIfAbsent(l,k->new Encounter());}
    static final class Clock {
        int remaining,warnings,misses,outside;
        BlockPos lastMiss;
        int travelRetries;
        boolean fast;
        Clock(int seconds){remaining=seconds;}
    }
    record Plug(BlockState block,long expiry,UUID owner){}
    final LinkedHashMap<BlockPos,Plug> plugs=new LinkedHashMap<>();
    final Map<UUID,Clock> clocks=new HashMap<>();
    final Set<Hunter> active=new HashSet<>();
    record Noise(Vec3 point,long time,int range){}
    record Scent(Vec3 point,long time){}
    static final class Trail {
        Vec3 prev;
        Noise sound;
        final Deque<Scent> marks=new ArrayDeque<>();
        long sampled;
    }
    final Map<UUID,Trail> trails=new HashMap<>();
    static void dig(BlockEvent.BreakEvent e){
        if(e.getPlayer() instanceof ServerPlayer p&&p.level() instanceof ServerLevel l)noise(l,p,e.getPos(),34);
    }
    private static void noise(ServerLevel l,ServerPlayer p,BlockPos pos,int radius){
        Encounter state=LEVELS.get(l);
        if(state==null||state.active.isEmpty()||p.isSpectator()||p.isCreative())return;
        state.trails.computeIfAbsent(p.getUUID(),k->new Trail()).sound=new Noise(pos.getCenter(),l.getGameTime(),radius);
    }
    void sample(ServerLevel l){
        if(active.isEmpty()){trails.clear();return;}
        long now=l.getGameTime();
        for(ServerPlayer p:l.players()){
            if(!eligible(p)||active.stream().noneMatch(h->h.distanceToSqr(p)<62*62))continue;
            Trail t=trails.computeIfAbsent(p.getUUID(),k->new Trail());
            t.sampled=now;
            if(t.prev!=null&&!p.isCrouching()&&!p.isSilent()&&(p.onGround()||p.isInWater())){
                double step=p.position().subtract(t.prev).horizontalDistanceSqr();
                if(step>.045&&step<16&&(t.sound==null||now-t.sound.time()>=5))
                    t.sound=new Noise(p.position().add(0,.4,0),now,p.isSprinting()?34:p.isInWater()?25:18);
            }
            t.prev=p.position();
            while(!t.marks.isEmpty()&&now-t.marks.getFirst().time()>160)t.marks.removeFirst();
            if(p.onGround()&&!p.isInWater()&&(t.marks.isEmpty()||p.distanceToSqr(t.marks.getLast().point())>3)){
                if(t.marks.size()>=12)t.marks.removeFirst();
                t.marks.addLast(new Scent(p.position(),now));
            }
        }
        if(now%80==0)trails.values().removeIf(t->now-t.sampled>180);
    }

    static void join(EntityJoinLevelEvent e){
        if(e.getLevel() instanceof ServerLevel l && e.getEntity() instanceof Hunter h)of(l).active.add(h);
    }
    static void leave(EntityLeaveLevelEvent e){
        if(e.getLevel() instanceof ServerLevel l && e.getEntity() instanceof Hunter h)of(l).active.remove(h);
    }
    static void stop(ServerStoppedEvent e){LEVELS.clear();Impact.clear();}
    static void place(BlockEvent.EntityPlaceEvent e){
        if(e.getEntity() instanceof ServerPlayer p && e.getLevel() instanceof ServerLevel l){
            Encounter state=of(l);
            if(state.active.isEmpty())return;
            if(state.active.stream().noneMatch(h->h.distanceToSqr(p)<64*64))return;
            noise(l,p,e.getPos(),24);
            var m=state.plugs;
            if(m.size()>=512)m.remove(m.keySet().iterator().next());
            m.put(e.getPos().immutable(),new Plug(e.getPlacedBlock(),l.getGameTime()+1000,p.getUUID()));
        }
    }
    static void commands(RegisterCommandsEvent e){
        var root=e.getDispatcher().register(Commands.literal("vorax").requires(s->s.hasPermission(2))
          .then(Commands.literal("omen").executes(ctx->{
            var p=ctx.getSource().getPlayerOrException();
            if(!eligible(p)||p.level().dimension()!=Level.OVERWORLD||!underground(p)||!enabled(p.serverLevel())){
                ctx.getSource().sendFailure(Component.literal("Enter a covered Overworld cave in Survival below the height limit with hostile spawning on."));return 0;
            }
            var s=of(p.serverLevel());
            if(s.crowded(p)){ctx.getSource().sendFailure(Component.literal("A hunter is already nearby or the cap is full."));return 0;}
            var c=new Clock(1);c.fast=true;s.clocks.put(p.getUUID(),c);
            ctx.getSource().sendSuccess(()->Component.literal("Three warnings will sound. Stay underground near a dark passage."),false);return 1;
          })).then(Commands.literal("status").executes(ctx->{
            var p=ctx.getSource().getPlayerOrException();var s=of(p.serverLevel());
            var c=s.clocks.get(p.getUUID());
            ctx.getSource().sendSuccess(()->Component.literal("Vorax | loaded "+s.active.size()+" | cave "+underground(p)+" | "+
                (c==null?"no countdown":"warnings "+c.warnings+"/3, next check in "+c.remaining+"s")),false);
            for(Hunter h:s.active)ctx.getSource().sendSuccess(()->Component.literal(h.report()),false);
            return 1;
          })));
        // Keep command blocks and existing operator shortcuts working.
        e.getDispatcher().register(Commands.literal("maw").requires(s->s.hasPermission(2)).redirect(root));
    }
    static boolean eligible(ServerPlayer p){
        return p.isAlive()&&!p.isSpectator()&&!p.isCreative()&&!p.isRemoved()&&!Impact.downed(p);
    }
    static boolean underground(ServerPlayer p){
        return p.getY()<=Vorax.HEIGHT.get() && !p.level().canSeeSky(p.blockPosition()) && p.level().getBrightness(LightLayer.SKY,p.blockPosition())<=8;
    }
    static boolean enabled(ServerLevel l){
        return l.getDifficulty()!=Difficulty.PEACEFUL&&l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)&&Vorax.MAX.get()>0;
    }
    boolean crowded(ServerPlayer p){
        return active.size()>=Vorax.MAX.get()||active.stream().anyMatch(h->h.distanceToSqr(p)<88*88);
    }
    static void tick(LevelTickEvent.Post e){
        if(!(e.getLevel() instanceof ServerLevel l)||l.getGameTime()%5!=0)return;
        var s=LEVELS.get(l);
        if(s!=null)s.sample(l);
        if(l.getGameTime()%20!=0)return;
        if(s!=null&&!s.plugs.isEmpty())s.plugs.values().removeIf(b->b.expiry()<l.getGameTime());
        if(l.dimension()!=Level.OVERWORLD||!enabled(l))return;
        of(l).advance(l);
    }
    void advance(ServerLevel l){
        RandomSource r=l.random;
        if(l.getGameTime()%1200==0)clocks.keySet().removeIf(id->l.getPlayerByUUID(id)==null);
        active.removeIf(Hunter::isRemoved);
        for(ServerPlayer p:l.players()){
            if(!eligible(p)||!underground(p)){
                Clock c=clocks.get(p.getUUID());
                if(c!=null&&++c.outside>30)clocks.remove(p.getUUID());
                continue;
            }
            var c=clocks.computeIfAbsent(p.getUUID(),id->new Clock(Vorax.DELAY.get()+r.nextInt(Vorax.DELAY.get()+1)));
            c.outside=0;
            if(crowded(p)){
                c.warnings=0;c.remaining=Math.max(c.remaining,Vorax.DELAY.get());c.fast=false;continue;
            }
            if(--c.remaining>0)continue;
            if(c.warnings<3){
                double a=Math.toRadians(p.getYRot()+r.nextInt(110)-55);
                int d=14-c.warnings*4;
                // The accelerated test clock only has four seconds per cue.
                var warning=switch(c.warnings){
                    case 0 -> c.fast||r.nextInt(3)==0 ? Vorax.SCRAPE : Vorax.LURKING;
                    case 1 -> !c.fast&&r.nextBoolean() ? Vorax.WARNING : Vorax.RUMBLE;
                    default -> r.nextBoolean() ? Vorax.RATTLE : Vorax.BREATH;
                };
                l.playSound(null,p.getX()+Math.sin(a)*d,p.getY()+1,p.getZ()-Math.cos(a)*d,
                    warning.get(),SoundSource.HOSTILE,2.1f+c.warnings*.24f,1f);
                c.warnings++;c.remaining=c.fast?4:9+r.nextInt(10);continue;
            }
            if(spawn(l,p,r,(c.misses&1)!=0)){
                clocks.put(p.getUUID(),new Clock(Vorax.DELAY.get()*2));
            }else{
                // A current can carry a player past several disconnected
                // pockets before reaching a real bank. Allow extra tries
                // only as the player changes location, never every tick.
                if(p.isInWater()&&c.travelRetries<10&&
                    (c.lastMiss==null||c.lastMiss.distSqr(p.blockPosition())>=9)){
                    c.lastMiss=p.blockPosition();
                    c.travelRetries++;
                }
                if(++c.misses>=10+c.travelRetries){
                    clocks.remove(p.getUUID());
                    if(c.fast)p.sendSystemMessage(Component.literal("No connected dark passage found within 10–24 blocks."));
                }else c.remaining=3;
            }
        }
    }
    static boolean spawn(ServerLevel l,ServerPlayer p,RandomSource r,boolean followFloor){
        Surface map=new Surface(l);
        // A player wading in a stream cannot be the dry graph's endpoint.
        // Keep Vorax on land and route to the closest usable bank.
        BlockPos origin=p.blockPosition();
        if(!map.floor(origin)){
            BlockPos dry=map.nearFloor(origin,2);
            for(int radius=1;dry==null&&radius<=6;radius++){
                for(int i=0;i<8&&dry==null;i++){
                    double a=i*Math.PI/4;
                    dry=map.nearFloor(origin.offset((int)Math.round(radius*Math.cos(a)),0,(int)Math.round(radius*Math.sin(a))),2);
                }
            }
            if(dry==null)return false;
            origin=dry;
        }
        if(followFloor){
            BlockPos start=passage(map,p,origin);
            return start!=null&&arrive(l,p,map,start,null,origin);
        }
        var look=p.getLookAngle();BlockPos best=null,second=null;double score=-999,runner=-999;
        double start=r.nextDouble()*6.283;
        for(int i=0;i<46;i++){
            double a=i<8?i*Math.PI/4:start+i*2.399963,d=11+r.nextInt(13);
            var q=map.nearFloor(origin.offset((int)Math.round(Math.cos(a)*d),0,(int)Math.round(Math.sin(a)*d)),4);
            if(q==null||q.getY()>Vorax.HEIGHT.get()||l.canSeeSky(q)||l.getBrightness(LightLayer.SKY,q)>8)continue;
            int light=l.getBrightness(LightLayer.BLOCK,q);
            if(light>Vorax.DARK.get())continue;
            boolean bent=map.open(q.above()),standing=bent&&map.open(q.above(2));
            Vec3 eye=Vec3.atBottomCenterOf(q).add(0,standing?(map.open(q.above(3))?3.42:2.44):bent?1.48:.49,0);
            double dot=eye.subtract(p.getEyePosition()).normalize().dot(look);
            boolean view=clear(l,p.getEyePosition(),eye,p);
            if(dot>.10&&(view||clear(l,p.getEyePosition(),Vec3.atCenterOf(q),p)))continue;
            // A dark shelf across the chamber lets the player discover
            // the hunter by looking back. Avoid starting under their feet.
            double value=-light*2-dot*3-Math.abs(d-15)*.4+r.nextFloat()
                +(standing?6:0)+(standing&&view?22:0)-Math.abs(q.getY()-origin.getY())*.9;
            if(value>score){second=best;runner=score;score=value;best=q;}
            else if(value>runner&&!q.equals(best)){second=q;runner=value;}
        }
        // A winding passage may offer no view from behind the player.
        // Look for an unseen pocket leading onto a visible stretch of cave.
        if(score<12){
            BlockPos pocket=overlook(map,p,origin,look);
            if(pocket!=null&&!pocket.equals(best)){second=best;best=pocket;}
        }
        return best!=null&&arrive(l,p,map,best,second,origin);
    }
    // A ring of samples misses steep, twisting galleries. On alternate
    // retries follow dry steps outwards, bounded by the same search budget.
    private static BlockPos passage(Surface map,ServerPlayer p,BlockPos origin){
        var queue=new ArrayDeque<BlockPos>();
        var seen=new HashSet<BlockPos>();
        queue.add(origin);seen.add(origin);
        Vec3 eye=p.getEyePosition(),look=p.getLookAngle();
        int remaining=Math.min(256,Vorax.BUDGET.get());
        BlockPos best=null;double score=-1e9;
        while(!queue.isEmpty()&&remaining-->0){
            BlockPos q=queue.removeFirst();
            double d=q.distSqr(origin);
            if(d>24*24)continue;
            if(d>=100&&q.getY()<=Vorax.HEIGHT.get()&&!map.level.canSeeSky(q)&&
                map.level.getBrightness(LightLayer.SKY,q)<=8&&map.level.getBrightness(LightLayer.BLOCK,q)<=Vorax.DARK.get()){
                boolean tall=map.open(q.above())&&map.open(q.above(2));
                double value=(tall?6:map.open(q.above())?2:0)-Math.abs(Math.sqrt(d)-15);
                if(value>score){
                    Vec3 feet=Vec3.atBottomCenterOf(q);
                    double height=tall?(map.open(q.above(3))?3.42:2.44):map.open(q.above())?1.48:.49;
                    if(feet.subtract(eye).normalize().dot(look)<-.1||
                        !clear(map.level,eye,feet.add(0,.3,0),p)&&
                        !clear(map.level,eye,feet.add(0,height*.6,0),p)&&
                        !clear(map.level,eye,feet.add(0,height,0),p)){
                        best=q;score=value;
                    }
                }
            }
            for(var dir:Surface.SIDES){
                var step=q.relative(dir);
                if(!map.open(step)){
                    if(!map.open(q.above()))continue;
                    step=step.above();
                }else if(!map.floor(step))step=step.below();
                if(map.floor(step)&&seen.add(step))queue.addLast(step);
            }
        }
        return best;
    }
    private static boolean arrive(ServerLevel l,ServerPlayer p,Surface map,BlockPos best,BlockPos second,BlockPos origin){
        Surface.Route route=map.find(best,origin,false,Vorax.BUDGET.get());
        if(!route.reached()){
            if(second==null)return false;
            route=map.find(second,origin,false,Vorax.BUDGET.get());
            if(!route.reached())return false;
            best=second;
        }
        Hunter h=Vorax.TYPE.get().create(l);
        if(h==null)return false;
        h.moveTo(best.getX()+.5,best.getY(),best.getZ()+.5,p.getYRot()+180,0);
        h.prepare(p);
        h.approach(route);
        return l.noCollision(h,h.getBoundingBox())&&l.addFreshEntity(h);
    }
    private static BlockPos overlook(Surface map,ServerPlayer p,BlockPos origin,Vec3 look){
        Vec3 eye=p.getEyePosition();
        double yaw=Math.atan2(look.z,look.x);
        int probes=0;
        for(int i=0;i<24;i++){
            double a=yaw+((i%8+1)/2)*(i%2==0?1:-1)*.24;
            int d=14-i/8*2;
            BlockPos view=map.nearFloor(origin.offset((int)Math.round(d*Math.cos(a)),0,(int)Math.round(d*Math.sin(a))),3);
            if(view==null||!map.open(view.above())||!map.open(view.above(2)))continue;
            Vec3 center=Vec3.atBottomCenterOf(view);
            if(!clear(map.level,eye,center.add(0,map.open(view.above(3))?3.42:2.44,0),p))continue;
            for(int n=0;n<12;n++){
                if(++probes>48)return null;
                double angle=a+(n%2==0?1:-1)*((n%6)/2)*.65;
                int radius=4+n/6*4;
                BlockPos q=map.nearFloor(view.offset((int)Math.round(radius*Math.cos(angle)),0,(int)Math.round(radius*Math.sin(angle))),2);
                if(q==null||!map.open(q.above())||!map.open(q.above(2))||q.getY()>Vorax.HEIGHT.get()||
                    map.level.canSeeSky(q)||map.level.getBrightness(LightLayer.SKY,q)>8||
                    map.level.getBrightness(LightLayer.BLOCK,q)>Vorax.DARK.get())continue;
                Vec3 feet=Vec3.atBottomCenterOf(q);
                if(clear(map.level,eye,feet.add(0,.3,0),p)||clear(map.level,eye,feet.add(0,1.7,0),p)||
                    clear(map.level,eye,feet.add(0,map.open(q.above(3))?3.42:2.44,0),p))continue;
                return q;
            }
        }
        return null;
    }
    static boolean clear(Level l,Vec3 from,Vec3 to,net.minecraft.world.entity.Entity actor){
        return l.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()==HitResult.Type.MISS;
    }
}
