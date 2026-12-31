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
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Server only. One clock per caver, one active encounter per local party. */
public final class Encounter {
    static final Map<ServerLevel,Encounter> LEVELS=new IdentityHashMap<>();
    static Encounter of(ServerLevel l){return LEVELS.computeIfAbsent(l,k->new Encounter());}
    static final class Clock {
        int remaining,warnings,misses,outside;
        BlockPos lastMiss;
        int travelRetries;
        long echoUntil;
        boolean fast;
        Clock(int seconds){remaining=seconds;}
        static int delay(RandomSource random,int base,boolean repeat){
            if(!repeat)return base+random.nextInt(base+1);
            // Reroll once per encounter. Keep the existing two-base
            // average without making the next warning predictable.
            int jitter=base/2;
            return base*2-jitter+random.nextInt(2*jitter+1);
        }
        // Choose once. Neither the kind nor the distance of the sound
        // tells a caver how much time is left. Retries remain silent.
        static int arrival(RandomSource random,boolean fast){
            return random.nextInt(3)==0?0:fast?1+random.nextInt(7):3+random.nextInt(34);
        }

    }
    record Plug(BlockState block,long expiry,UUID owner){}
    final LinkedHashMap<BlockPos,Plug> plugs=new LinkedHashMap<>();
    final Map<UUID,Clock> clocks=new HashMap<>();
    final Set<Hunter> active=new HashSet<>();
    record Noise(Vec3 point,long time,int range,boolean digging,boolean placed){
        Noise(Vec3 point,long time,int range){this(point,time,range,false,false);}
        boolean edit(){return digging||placed;}
    }
    record Scent(Vec3 point,long time){}
    static final int MAX_PRINTS=128, WALK_RANGE=40, SPRINT_RANGE=56;
    // Keep only recent changes near an active encounter. This is physical
    // evidence, separate from the sound, including for a silent player.
    record Edit(BlockPos pos,BlockState state,boolean placed,long time){}
    static final class Trail {
        Vec3 prev;
        Noise sound,step,work;
        final Deque<Edit> edits=new ArrayDeque<>();
        final Deque<Scent> marks=new ArrayDeque<>();
        long sampled;
    }
    final Map<UUID,Trail> trails=new HashMap<>();
    static void startDig(LeftClickBlock e){
        if(e.getAction()!=LeftClickBlock.Action.START||e.isCanceled()||
            !(e.getEntity() instanceof ServerPlayer p)||!(p.level() instanceof ServerLevel l))return;
        var state=LEVELS.get(l);
        if(state==null||state.active.isEmpty())return;
        var pos=e.getPos();
        if(!GameAccess.canReach(p,pos)||l.getBlockState(pos).isAir())return;
        // The first blow comes from the exposed face. Do not count it as
        // another completed block in the pickaxe rhythm.
        var face=e.getFace();
        noise(l,p,face==null?pos.getCenter():pos.getCenter().relative(face,.51),42);
    }
    private void recordEdit(ServerPlayer p,BlockPos pos,BlockState state,boolean placed,long now){
        var trail=trails.computeIfAbsent(p.getUUID(),k->new Trail());
        if(trail.edits.size()>=48)trail.edits.removeFirst();
        trail.edits.addLast(new Edit(pos.immutable(),state,placed,now));
    }
    static void dig(BlockEvent.BreakEvent e){
        if(e.isCanceled()||!(e.getPlayer() instanceof ServerPlayer p)||!(p.level() instanceof ServerLevel l))return;
        var state=LEVELS.get(l);
        if(state==null||state.active.isEmpty()||!eligible(p)||
            state.active.stream().noneMatch(h->h.distanceToSqr(p)<72*72))return;
        state.recordEdit(p,e.getPos(),e.getState(),false,l.getGameTime());
        noise(l,p,new Noise(e.getPos().getCenter(),l.getGameTime(),60,true,false));
    }
    static void activity(VanillaGameEvent event){
        if(!(event.getCause() instanceof ServerPlayer p)||!(event.getLevel() instanceof ServerLevel l))return;
        var type=event.getVanillaEvent();
        int range;
        if(type==GameEvent.PROJECTILE_SHOOT||type==GameEvent.SPLASH)range=36;
        else if(type==GameEvent.CONTAINER_OPEN||type==GameEvent.CONTAINER_CLOSE||
                type==GameEvent.BLOCK_OPEN||type==GameEvent.BLOCK_CLOSE)range=30;
        else if(type==GameEvent.HIT_GROUND&&!p.isCrouching())range=28;
        else if(type==GameEvent.EAT||type==GameEvent.DRINK)range=16;
        else return;
        Vec3 point=event.getEventPosition();
        if(type==GameEvent.HIT_GROUND)point=p.position().add(0,.4,0);
        noise(l,p,point,range);
    }
    private static void noise(ServerLevel l,ServerPlayer p,Vec3 point,int radius){
        noise(l,p,new Noise(point,l.getGameTime(),radius));
    }
    private static void noise(ServerLevel l,ServerPlayer p,Noise event){
        Encounter state=LEVELS.get(l);
        if(state==null||state.active.isEmpty()||p.isSilent()||!eligible(p))return;
        Trail t=state.trails.computeIfAbsent(p.getUUID(),k->new Trail());
        // A step, a pick strike and a completed edit can share a tick.
        // Retain the edit even if a louder, unrelated event arrives.
        if(event.edit())t.work=event;
        if(t.sound==null||t.sound.range()<=event.range()||event.time()-t.sound.time()>5)t.sound=event;
    }
    void sample(ServerLevel l){
        if(active.isEmpty()){trails.clear();return;}
        long now=l.getGameTime();
        for(ServerPlayer p:l.players()){
            if(!eligible(p)||active.stream().noneMatch(h->h.distanceToSqr(p)<88*88))continue;
            Trail t=trails.computeIfAbsent(p.getUUID(),k->new Trail());
            t.sampled=now;
            // Teleports and stair descents can leave the network ground flag
            // one tick behind the actual contact. Probe just below the soles.
            boolean grounded=p.onGround()||!GameAccess.clear(l,p,p.getBoundingBox().deflate(.02,0,.02).move(0,-.045,0));
            if(t.prev!=null&&!p.isCrouching()&&!p.isSilent()&&(grounded||p.isInWater())){
                double step=p.position().subtract(t.prev).horizontalDistanceSqr();
                if(step>.025&&step<25)
                    t.step=new Noise(p.position().add(0,.4,0),now,p.isSprinting()?SPRINT_RANGE:p.isInWater()?38:WALK_RANGE);
            }
            t.prev=p.position();
            int lifetime=20*Vorax.MEMORY.get();
            while(!t.edits.isEmpty()&&now-t.edits.getFirst().time()>Math.min(600,lifetime))t.edits.removeFirst();
            while(!t.marks.isEmpty()&&now-t.marks.getFirst().time()>lifetime)t.marks.removeFirst();
            // Quiet movement leaves no new trail. Sample each ordinary ground
            // contact densely enough to preserve a one-block switchback.
            if(grounded&&!p.isInWater()&&!p.isCrouching()&&!p.isSilent()&&
                (t.marks.isEmpty()||p.distanceToSqr(t.marks.getLast().point())>.80)){
                if(t.marks.size()>=MAX_PRINTS)t.marks.removeFirst();
                t.marks.addLast(new Scent(p.position(),now));
            }
        }
        if(now%80==0)trails.values().removeIf(t->now-t.sampled>20L*Vorax.MEMORY.get());
    }

    static void join(EntityJoinLevelEvent e){
        if(e.getLevel() instanceof ServerLevel l && e.getEntity() instanceof Hunter h)of(l).active.add(h);
    }
    static void leave(EntityLeaveLevelEvent e){
        if(e.getLevel() instanceof ServerLevel l && e.getEntity() instanceof Hunter h)of(l).active.remove(h);
    }
    static void stop(ServerStoppedEvent e){LEVELS.clear();Impact.clear();}
    static void place(BlockEvent.EntityPlaceEvent e){
        if(e.isCanceled())return;
        if(e.getEntity() instanceof ServerPlayer p && e.getLevel() instanceof ServerLevel l){
            Encounter state=of(l);
            if(state.active.isEmpty())return;
            if(state.active.stream().noneMatch(h->h.distanceToSqr(p)<64*64))return;
            if(eligible(p))state.recordEdit(p,e.getPos(),e.getPlacedBlock(),true,l.getGameTime());
            noise(l,p,new Noise(e.getPos().getCenter(),l.getGameTime(),42,false,true));
            var m=state.plugs;
            if(m.size()>=512)m.remove(m.keySet().iterator().next());
            m.put(e.getPos().immutable(),new Plug(e.getPlacedBlock(),l.getGameTime()+1000,p.getUUID()));
        }
    }
    static void commands(RegisterCommandsEvent e){
        var root=e.getDispatcher().register(Commands.literal("vorax").requires(s->s.hasPermission(2))
          .then(Commands.literal("omen").executes(ctx->{
            var p=ctx.getSource().getPlayerOrException();
            String reason=unavailable(p);
            if(reason!=null){ctx.getSource().sendFailure(Component.literal(reason));return 0;}
            var s=of(p.serverLevel());
            s.active.removeIf(Hunter::isRemoved);
            if(s.crowded(p)){ctx.getSource().sendFailure(Component.literal("A hunter is already nearby or the cap is full."));return 0;}
            Clock pending=s.clocks.get(p.getUUID());
            if(pending!=null&&pending.fast){
                ctx.getSource().sendSuccess(()->Component.literal("An omen is already underway."),false);
                return 1;
            }
            var c=new Clock(1);c.fast=true;s.clocks.put(p.getUUID(),c);
            ctx.getSource().sendSuccess(()->Component.literal("Stay near a passage. Listen carefully."+
                (p.isCreative()?" Creative preview. Switch to Survival for combat.":"")),false);return 1;
          })).then(Commands.literal("status").executes(ctx->{
            var p=ctx.getSource().getPlayerOrException();var s=of(p.serverLevel());
            var c=s.clocks.get(p.getUUID());
            ctx.getSource().sendSuccess(()->Component.literal("Vorax | loaded "+s.active.size()+" | cave "+underground(p)+" | "+
                (c==null?"no countdown":(c.warnings>0?"warned":"waiting")+", next check in "+c.remaining+"s")),false);
            for(Hunter h:s.active)ctx.getSource().sendSuccess(()->Component.literal(h.report()),false);
            return 1;
          })));
        // Keep command blocks and existing operator shortcuts working.
        e.getDispatcher().register(Commands.literal("maw").requires(s->s.hasPermission(2)).redirect(root));
    }
    // Only the operator command bypasses natural light, altitude and spawn rules.
    private static String unavailable(ServerPlayer p){
        if(p.level().dimension()!=Level.OVERWORLD)return "Use this command in the Overworld.";
        if(p.level().getDifficulty()==Difficulty.PEACEFUL)return "Vorax cannot survive on Peaceful.";
        if(Vorax.MAX.get()==0)return "Vorax is disabled by maximumHunters.";
        if(!p.isAlive()||p.isRemoved()||p.isSpectator()||Impact.downed(p))return "Leave Spectator or recover before starting an omen.";
        return null;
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
    static void tick(net.minecraft.world.level.Level level){
        if(!(level instanceof ServerLevel l)||l.getGameTime()%5!=0)return;
        var s=LEVELS.get(l);
        if(s!=null)s.sample(l);
        if(l.getGameTime()%20!=0)return;
        if(s!=null&&!s.plugs.isEmpty())s.plugs.values().removeIf(b->b.expiry()<l.getGameTime());
        if(l.dimension()!=Level.OVERWORLD)return;
        if(!enabled(l)&&(s==null||s.clocks.values().stream().noneMatch(c->c.fast)))return;
        of(l).advance(l);
    }
    void advance(ServerLevel l){
        RandomSource r=l.random;
        if(l.getGameTime()%1200==0)clocks.keySet().removeIf(id->l.getPlayerByUUID(id)==null);
        active.removeIf(Hunter::isRemoved);
        for(ServerPlayer p:l.players()){
            Clock pending=clocks.get(p.getUUID());
            if(pending!=null&&pending.fast){
                String reason=unavailable(p);
                if(reason!=null){
                    clocks.remove(p.getUUID());p.sendSystemMessage(Component.literal(reason));continue;
                }
            }else if(!enabled(l)||!eligible(p)||!underground(p)){
                Clock c=pending;
                if(c!=null&&++c.outside>30)clocks.remove(p.getUUID());
                continue;
            }
            var c=clocks.computeIfAbsent(p.getUUID(),id->new Clock(Clock.delay(r,Vorax.DELAY.get(),false)));
            c.outside=0;
            if(crowded(p)){
                if(c.fast)p.sendSystemMessage(Component.literal("Omen interrupted. A hunter arrived or the cap was reached."));
                // A nearby arrival can interrupt several clocks at once.
                // Avoid giving every displaced caver the same countdown.
                int base=Vorax.DELAY.get();
                if(c.fast||c.warnings!=0||c.remaining<base)c.remaining=Clock.delay(r,base,false);
                c.warnings=c.misses=c.travelRetries=0;c.lastMiss=null;
                c.fast=false;continue;
            }
            if(--c.remaining>0)continue;
            if(c.warnings==0){
                // A party sharing a cave hears one warning, even if two
                // personal clocks happen to expire in the same second.
                boolean nearby=false;
                for(var other:l.players()){
                    if(other==p||other.distanceToSqr(p)>=88*88)continue;
                    Clock pendingOther=clocks.get(other.getUUID());
                    if(pendingOther!=null&&pendingOther.warnings>0&&pendingOther.outside==0){
                        nearby=true;break;
                    }
                }
                if(nearby&&!c.fast){c.remaining=5;continue;}
                if(!nearby){
                    double a=Math.toRadians(p.getYRot()+r.nextInt(161)-80);
                    int d=7+r.nextInt(11);
                    int take=r.nextInt(6);
                    var warning=switch(take){
                        case 0 -> Vorax.SCRAPE;
                        case 1 -> Vorax.LURKING;
                        case 2 -> Vorax.WARNING;
                        case 3 -> Vorax.RUMBLE;
                        case 4 -> Vorax.RATTLE;
                        default -> Vorax.BREATH;
                    };
                    l.playSound(null,p.getX()+Math.sin(a)*d,p.getY()+1,p.getZ()-Math.cos(a)*d,
                        warning.get(),SoundSource.HOSTILE,2.67f,1f);
                    // An immediate spawn still leaves the first warning room
                    // to finish before the hunter starts breathing or sniffing.
                    c.echoUntil=l.getGameTime()+switch(take){
                        case 0->52;case 1->144;case 2->160;
                        case 3->74;case 4->57;default->33;
                    };
                }
                c.warnings=1;c.remaining=Clock.arrival(r,c.fast);
                if(c.remaining>0)continue;
            }
            if(spawn(l,p,r,(c.misses&1)!=0,c.fast)){
                clocks.put(p.getUUID(),new Clock(Clock.delay(r,Vorax.DELAY.get(),true)));
            }else{
                // A current can carry a player past several disconnected
                // pockets before reaching a real bank. Allow extra tries
                // only as the player changes location, never every tick.
                if(Wading.swimming(p)&&c.travelRetries<10&&
                    (c.lastMiss==null||c.lastMiss.distSqr(p.blockPosition())>=9)){
                    c.lastMiss=p.blockPosition();
                    c.travelRetries++;
                }
                if(++c.misses>=(c.fast?3:10+c.travelRetries)){
                    clocks.remove(p.getUUID());
                    if(c.fast)p.sendSystemMessage(Component.literal("No connected dry passage found. Stand on the ground with at least 10 blocks of room."));
                }else c.remaining=3;
            }
        }
    }
    static boolean spawn(ServerLevel l,ServerPlayer p,RandomSource r,boolean followFloor,boolean command){
        Surface map=new Surface(l);
        // Waders have a usable floor. For swimmers, find a connected
        // route to a bank without treating the pool as solid footing.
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
        // A ring can miss every bend of a connected passage. Both
        // clocks get the dry floor search on their second attempt. Only
        // the operator's command may accept a lit or exposed fallback.
        if(followFloor){
            BlockPos start=passage(map,p,origin,command);
            if(start!=null&&arrive(l,p,map,start,null,origin))return true;
            if(!command)return false;
            // A floor component may be cut by a ledge or water. A grip
            // route onto a shelf is still a valid way into the chamber.
            double yaw=Math.toRadians(p.getYRot());
            for(int i=0,paths=0;i<30&&paths<3;i++){
                double a=yaw+(i%2==0?1:-1)*((i+1)/2)*.45;
                int radius=10+r.nextInt(8);
                var feet=map.nearFloor(origin.offset((int)Math.round(Math.sin(a)*radius),0,
                    (int)Math.round(-Math.cos(a)*radius)),4);
                if(feet==null||feet.equals(start)||feet.distSqr(origin)<100)continue;
                paths++;
                if(arrive(l,p,map,feet,null,origin))return true;
            }
            return false;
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
            Vec3 base=new Vec3(q.getX()+.5,map.footY(q),q.getZ()+.5);
            Vec3 eye=base.add(0,standing?(map.open(q.above(3))?3.42:2.44):bent?1.48:.49,0);
            double dot=eye.subtract(p.getEyePosition()).normalize().dot(look);
            boolean view=clear(l,p.getEyePosition(),eye,p);
            // Prefer a walk in from concealment. A low overhang can hide
            // the crown while leaving the whole chest in the open. Inspect
            // the body only for a contender, on the existing spawn pass.
            double value=-light*2-dot*3-(command?Math.abs(d-15)*.4:Math.abs(d-17)*.55)+r.nextFloat()
                +(standing?6:0)-Math.abs(q.getY()-origin.getY())*.9;
            if(!command){
                if(value+(standing?16:8)<=runner||!map.clearPose(q,standing?4:bent?2:1))continue;
                boolean exposed=view||clear(l,p.getEyePosition(),base.lerp(eye,.55),p)
                    ||clear(l,p.getEyePosition(),base.add(0,.25,0),p);
                if(exposed){
                    if(dot>-.12)continue;
                    value-=Math.max(0,18-d)*.9;
                }else value+=standing?16:8;
            }else{
                if(dot>.1&&(view||clear(l,p.getEyePosition(),Vec3.atCenterOf(q),p)))continue;
                if(standing&&view)value+=22;
            }
            if(value>score){second=best;runner=score;score=value;best=q;}
            else if(value>runner&&!q.equals(best)){second=q;runner=value;}
        }
        // A winding passage may offer no view from behind the player.
        // Look for an unseen pocket leading onto a visible stretch of cave.
        if(score<(command?12:5)){
            BlockPos pocket=overlook(map,p,origin,look);
            if(pocket!=null&&!pocket.equals(best)){second=best;best=pocket;}
        }
        return best!=null&&arrive(l,p,map,best,second,origin);
    }
    // A ring of samples misses steep, twisting galleries. On alternate
    // retries follow dry steps outwards, bounded by the same search budget.
    private static BlockPos passage(Surface map,ServerPlayer p,BlockPos origin,boolean command){
        var queue=new ArrayDeque<BlockPos>();
        var seen=new it.unimi.dsi.fastutil.longs.LongOpenHashSet(256);
        queue.add(origin);seen.add(origin.asLong());
        Vec3 eye=p.getEyePosition(),look=p.getLookAngle();
        int remaining=Math.min(256,Vorax.BUDGET.get());
        BlockPos best=null;
        double score=-Double.MAX_VALUE;
        while(!queue.isEmpty()&&remaining-->0){
            BlockPos q=queue.removeFirst();
            double d=q.distSqr(origin);
            if(d>24*24)continue;
            if(d>=100){
                int light=map.level.getBrightness(LightLayer.BLOCK,q);
                if(command||q.getY()<=Vorax.HEIGHT.get()&&!map.level.canSeeSky(q)&&
                     map.level.getBrightness(LightLayer.SKY,q)<=8&&light<=Vorax.DARK.get()){
                    boolean tall=map.open(q.above())&&map.open(q.above(2));
                    Vec3 feet=new Vec3(q.getX()+.5,map.footY(q),q.getZ()+.5);
                    double dot=feet.subtract(eye).normalize().dot(look);
                    double value=(tall?6:map.open(q.above())?2:0)-Math.abs(Math.sqrt(d)-15)
                        -light*.44-dot*3;
                    if(value>score){
                        double height=tall?(map.open(q.above(3))?3.42:2.44):map.open(q.above())?1.48:.49;
                        boolean exposed=(!command||dot>=-.1)&&(clear(map.level,eye,feet.add(0,.3,0),p)||
                            clear(map.level,eye,feet.add(0,height*.6,0),p)||
                            clear(map.level,eye,feet.add(0,height,0),p));
                        if(exposed)value-=command?24:7;
                        if(value>score&&(command||!exposed||dot<-.12)){best=q;score=value;}
                    }
                }
            }
            for(var dir:Surface.SIDES){
                BlockPos step=map.move(q,dir,true);
                if(step!=null&&seen.add(step.asLong()))queue.addLast(step);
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
        h.moveTo(best.getX()+.5,map.footY(best),best.getZ()+.5,p.getYRot()+180,0);
        h.prepare(p);
        var clock=of(l).clocks.get(p.getUUID());
        if(clock!=null&&clock.echoUntil>l.getGameTime())
            h.waitForEcho((int)(clock.echoUntil-l.getGameTime()));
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
