package io.github.lexlavelock.checks;
import io.github.lexlavelock.vorax.*;
import java.util.*;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.network.syncher.EntityDataAccessor;
import java.lang.reflect.*;
import java.nio.file.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Mth;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
@Mod(value="vorax_checks",dist=Dist.CLIENT)
public final class Check {
 static volatile boolean done,ready,working;
 static volatile int grips;
 static int bounds,handCount,footCount;
 static volatile int clutches,knuckles,lastSlope;
 static volatile double wallReach,roofReach,leapReach,boundReach;
 static volatile int asymmetric;
 static volatile double worstHold,lowestPad=99;
 static int[] strokes=new int[3];
 static int lastMark,lastLoad=-1;
 static double lastDrawZ,slowest[]={0,99,99},fastest[]=new double[3];
 static int removedAt;
 static volatile double[] padError=new double[3];
 static volatile int[] padCount=new int[3];
 static volatile double palmError,furthest,allGap,maxLag;
 static volatile int joints,wraps,edgeHolds,headFrames;
 static boolean blockedGrip;
 static net.minecraft.world.entity.monster.Zombie meal;
 static int foundMeal;
 static Remains remains;
 static int lowSteps;
 static volatile String shot;
 static volatile int stage;
 static int age,wait,passed,failed,snapStart;
 static Hunter h;
 static ServerPlayer p;static ServerLevel l;
 static List<String> log=new ArrayList<>();
 static boolean rag,low,bent,held,wall,ceiling,wet,bank,stun;
 static int maxHeight,min,first,second,third,fourth,scans;
 static double far;
 static float wallDamage,groundDamage;
 static int wallHits,groundHits,wallTick,landed;
 static float loss;
 static volatile int looks,pushes;
 static volatile float prevYaw,prevPitch,turnSpike,missYaw=180;
 static volatile boolean looking;
 static void armor(boolean on){
    p.setItemSlot(EquipmentSlot.HEAD,on?new ItemStack(Items.NETHERITE_HELMET):ItemStack.EMPTY);
    p.setItemSlot(EquipmentSlot.CHEST,on?new ItemStack(Items.NETHERITE_CHESTPLATE):ItemStack.EMPTY);
    p.setItemSlot(EquipmentSlot.LEGS,on?new ItemStack(Items.NETHERITE_LEGGINGS):ItemStack.EMPTY);
    p.setItemSlot(EquipmentSlot.FEET,on?new ItemStack(Items.NETHERITE_BOOTS):ItemStack.EMPTY);
 }
 static volatile double closestView=180;
 static volatile int lenses;
 void fov(ViewportEvent.ComputeFov e){
    if(stage==34&&age>=25&&age<=45&&e.usedConfiguredFov()){
        closestView=Math.min(closestView,e.getFOV());lenses++;
    }
 }
 void resist(RenderFrameEvent.Pre ev){
    if(stage==34&&looking&&mc.player!=null){
        // Force alternating, large attempts to look away at render frequency.
        mc.player.turn((++pushes&1)==0?180:-143,(pushes&1)==0?-126:147);
    }
 }
 static boolean outward,unforced;
 static int rampFrames,stopped,flights;
 static boolean sprung,grounded,coiled;
 static volatile boolean pfChecked,pfOff;
 static Vec3 before;
 static double highest;
 static final int Y=16;
 static final Minecraft mc=Minecraft.getInstance();
 public Check(){
    System.setProperty("vorax.verifyGeometry","true");
    var bus=NeoForge.EVENT_BUS;
    if(Boolean.getBoolean("vorax.stealthTrial"))bus.addListener(
        net.neoforged.bus.api.EventPriority.HIGHEST,StealthChecks::veto);
    if(Boolean.getBoolean("vorax.cornerTrial"))bus.addListener(
        net.neoforged.bus.api.EventPriority.HIGHEST,CornerChecks::veto);
    bus.addListener(this::fov);bus.addListener(this::resist);bus.addListener(this::sounds);bus.addListener(this::client);bus.addListener(this::server);bus.addListener(this::render);bus.addListener(this::impact);
 }
 void impact(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post event){
    if(event.getEntity()!=p||event.getSource().getEntity()!=h)return;
    if(stage==21||stage==32||stage==33||Boolean.getBoolean("vorax.encounterTrial")||
        Boolean.getBoolean("vorax.duelTrial")||Boolean.getBoolean("vorax.playTrial")||
        Boolean.getBoolean("vorax.perceptionTrial")||Boolean.getBoolean("vorax.stealthTrial")){landed++;loss+=event.getNewDamage();return;}
    if(stage<7||stage>8)return;
    note("Impact event stage "+stage+" damage "+event.getNewDamage()+" original "+event.getOriginalDamage());
    if(stage==7){wallTick=age;wallDamage+=event.getNewDamage();wallHits++;}else {groundDamage+=event.getNewDamage();groundHits++;}
 }
 static void note(String s){log.add(s);System.out.println("VORAX "+s);}
 static void check(boolean ok,String s){if(ok)passed++;else failed++;note((ok?"PASS ":"FAIL ")+s);}
 static void finish(Throwable t){
    if(done)return;
    if(t!=null){t.printStackTrace();note("ERROR "+t);failed++;}
    note("TOTAL "+passed+" passed, "+failed+" failed");
    try{Files.write(Path.of("result.txt"),log);}catch(Throwable e){e.printStackTrace();}
    done=true;
 }
 static Object field(Object target,String key,Object... value)throws Exception{
    Class<?> type=target instanceof Class c?c:target.getClass();
    var f=type.getDeclaredField(key);f.setAccessible(true);if(value.length>0)f.set(target,value[0]);return f.get(target);
 }
 static Object call(Object obj,String name,Object... args)throws Exception{
    for(Method m:(obj instanceof Class c?c:obj.getClass()).getDeclaredMethods())if(m.getName().equals(name)&&m.getParameterCount()==args.length){
        m.setAccessible(true);return m.invoke(obj,args);
    }
    throw new IllegalStateException(name);
 }
 static WorldDimensions dimensions(WorldDimensions d){
    var out=new LinkedHashMap<>(d.dimensions());
    var nether=net.minecraft.world.level.dimension.LevelStem.NETHER;
    var overworld=net.minecraft.world.level.dimension.LevelStem.OVERWORLD;
    out.put(nether,new net.minecraft.world.level.dimension.LevelStem(out.get(nether).type(),out.get(overworld).generator()));
    return new WorldDimensions(out);
 }
 static volatile int breaths;
 void sounds(net.neoforged.neoforge.client.event.sound.PlaySoundEvent e){
    var s=e.getSound();
    if(stage==400&&s!=null&&s.getLocation().getNamespace().equals("vorax"))WatchChecks.heard(s.getLocation().getPath());
    if(stage==12&&s!=null&&s.getLocation().toString().equals("vorax:sniff"))breaths++;
 }
 void client(ClientTickEvent.Post ev){
  try{
    if(done){mc.stop();return;}
    if(!working&&mc.screen instanceof TitleScreen){
        working=true;note("Loaded "+ModList.get().size()+" mods, Ragdollified "+ModList.get().isLoaded("ragdollified"));
        var rules=new GameRules();rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false,null);
        rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(0,null);
        rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(false,null);
        mc.createWorldOpenFlows().createFreshLevel("Lab"+System.nanoTime(),new LevelSettings("Vorax Lab",GameType.SURVIVAL,false,Difficulty.NORMAL,true,rules,WorldDataConfiguration.DEFAULT),new WorldOptions(92323,false,false),r->dimensions(r.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions()),mc.screen);
    }
    if(mc.level!=null&&mc.player!=null){
        if(!pfChecked&&h!=null&&ModList.get().isLoaded("presencefootsteps")&&mc.level.getEntity(h.getId()) instanceof Hunter client){
            var pf=Class.forName("eu.ha3.presencefootsteps.PresenceFootsteps");
            Object engine=pf.getField("engine").get(pf.getMethod("getInstance").invoke(null));
            var source=Class.forName("eu.ha3.presencefootsteps.sound.StepSoundSource");
            if(engine!=null&&source.isInstance(client)){
                pfOff=((Optional<?>)source.getMethod("getStepGenerator",engine.getClass()).invoke(client,engine)).isEmpty();pfChecked=true;
            }
        }
        mc.options.pauseOnLostFocus=false;mc.options.hideGui=true;
        if(Boolean.getBoolean("vorax.perceptionTrial"))mc.options.keyShift.setDown(stage>=300&&stage<=302);
        if(Boolean.getBoolean("vorax.stealthTrial"))StealthChecks.keys();
        if(Boolean.getBoolean("vorax.playTrial")){
            mc.options.keyUp.setDown(EncounterChecks.walk);
            mc.options.keySprint.setDown(EncounterChecks.walk&&stage==111);
        }
        if(stage==35&&!stealth())mc.options.keyUse.setDown(age>=4&&age<=42);
        mc.getToasts().clear(); if(++wait>34)ready=true;
    }
  }catch(Throwable e){finish(e);}
 }
 static class Sink implements VertexConsumer{
    public VertexConsumer addVertex(float x,float y,float z){return this;}
    public VertexConsumer setColor(int r,int g,int b,int a){return this;}
    public VertexConsumer setUv(float u,float v){return this;}
    public VertexConsumer setUv1(int a,int b){return this;}
    public VertexConsumer setUv2(int a,int b){return this;}
    public VertexConsumer setNormal(float x,float y,float z){return this;}
 }
 // Capture the real cutout pass in pad coordinates. Work in half-pixels
 // so an odd-width toe edge can be checked as exactly as an even palm.
 static final class NailMesh extends Sink{
    final java.util.List<int[]> points=new java.util.ArrayList<>();
    final java.util.List<int[]> uv=new java.util.ArrayList<>();
    public VertexConsumer setUv(float u,float v){
        uv.add(new int[]{Math.round(128*u),Math.round(64*v)});
        return this;
    }
    boolean snapped=true;
    public VertexConsumer addVertex(float x,float y,float z){
        int[] xyz={Math.round(24*x),Math.round(24*y),Math.round(24*z)};
        snapped&=Math.abs(x*24-xyz[0])+Math.abs(y*24-xyz[1])+Math.abs(z*24-xyz[2])<.0001;
        points.add(xyz);
        return this;
    }
    boolean box(int start,int count,int x0,int x1,int y0,int y1,int z0,int z1){
        int[] low={x0,y0,z0},high={x1,y1,z1};
        int seen=0;
        for(int k=start;k<start+count;k++){
            int[] p=points.get(k);
            int corner=0;
            for(int a=0;a<3;a++){
                if(p[a]==low[a])continue;
                if(p[a]!=high[a])return false;
                corner|=1<<a;
            }
            seen|=1<<corner;
        }
        return Integer.bitCount(seen)==(count==24?8:4);
    }
 }
 static void nailGeometry(Object skin)throws Exception{
    Object outer=field(skin,"outer"),buffer=field(skin,"buffer");
    try{
        field(skin,"outer",new PoseStack());
        for(int i=0;i<4;i++){
            NailMesh mesh=new NailMesh();
            field(skin,"buffer",mesh);
            call(skin,"digits",i,false);
            // Each cap and each side would add at least four vertices.
            // Use independent expected dimensions, in half-texels.
            int width=i<2?3:4,front=i<2?5:4;
            boolean ok=mesh.snapped&&mesh.points.size()==36&&mesh.uv.size()==36&&
                       mesh.box(0,24,-width,width,-3,3,-front,front);
            for(int digit=0;digit<3&&ok;digit++){
                int centre=digit==1?(i<2?0:(i==2?-1:1)):(digit-1)*(width-1);
                int length=digit==1?3:2,start=24+4*digit;
                ok=mesh.box(start,4,centre-1,centre+1,3,3,front,front+length*2);
                for(int v=start;v<start+4;v++){
                    int[] tex=mesh.uv.get(v);
                    boolean root=mesh.points.get(v)[2]==front;
                    int u=digit==1?56:57;
                    ok&=tex[0]>=u&&tex[0]<=u+1&&tex[1]==(root?40+length:40);
                }
            }
            if(Boolean.getBoolean("vorax.poses")&&ok){
                int roots=0;
                for(int k=0;k<24;k+=4){
                    boolean end=true;
                    for(int t=k;t<k+4;t++)end&=mesh.points.get(t)[2]==front;
                    if(!end)continue;
                    for(int t=k;t<k+4;t++){
                        if(mesh.points.get(t)[1]!=3)continue;
                        int[] tex=mesh.uv.get(t);
                        if(tex[1]==(i<2?56:48)&&(tex[0]==(i<2?57:3)||tex[0]==(i<2?60:7)))roots++;
                    }
                }
                ok=roots==2;
            }
            if(!ok)note("digit mesh "+i+" positions "+java.util.Arrays.deepToString(mesh.points.toArray())+
                         " atlas "+java.util.Arrays.deepToString(mesh.uv.toArray()));
            check(ok,"three single-plane claws on top edge of "+(i<2?"foot ":"hand ")+(i%2)+" vertices "+mesh.points.size());
        }
    }finally{
        field(skin,"outer",outer);
        field(skin,"buffer",buffer);
    }
 }
 static void data(Hunter actor,String key,int value)throws Exception{
    actor.getEntityData().set((EntityDataAccessor<Integer>)field(Hunter.class,key),value);
 }
 static void stress()throws Exception{
    var rig=Class.forName("io.github.lexlavelock.vorax.Rig");
    var sink=new Sink();
    var stack=new PoseStack();
    int serial=0;
    // Test both walking and chasing under high and three-block roofs.
    for(int mode=0;mode<6;mode++){
        int body=switch(mode){case 0,1->Hunter.LOOM;case 2,3->Hunter.TALL;case 4->Hunter.BENT;default->Hunter.LOW;};
        boolean run=mode==1||mode==3;
        int r=switch(body){case Hunter.LOW->1;case Hunter.BENT->2;case Hunter.TALL->3;default->4;};
        for(float yaw:new float[]{0,32,71,110,160,-107,-54,-12}){
            var actor=Vorax.TYPE.get().create(mc.level);
            actor.moveTo(.5,Y,(4-r)*4+.5,yaw,0);actor.setOldPosAndRot();
            data(actor,"BODY",body);data(actor,"GAZE",mc.player.getId());data(actor,"MOOD",Hunter.Phase.HUNT.ordinal());
            var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
            if(serial==0)nailGeometry(renderer);
            var gait=call(Class.forName("io.github.lexlavelock.vorax.Stride"),"of",actor);
            for(int i=0;i<(body==Hunter.LOOM?124:54);i++){
                actor.tickCount=i+1;
                field(gait,"phase",i/(run?13f:26f));field(gait,"old",i/(run?13f:26f));field(gait,"speed",1f);
                if(run){field(gait,"sprint",1f);field(gait,"oldSprint",1f);}
                data(actor,"ACT",i<20?Hunter.IDLE:i<42?Hunter.ROARING:i<54?Hunter.SNIFF:Hunter.BITE);
                if(i>=54){
                    data(actor,"STRIKE_TICK",(int)mc.level.getGameTime()+Hunter.CHOMP-(i-54));
                    field(gait,"speed",0f);field(gait,"sprint",0f);field(gait,"oldSprint",0f);
                }
                long old=(long)field(rig,"detached")+(long)field(rig,"missing");
                renderer.render(actor,yaw,.5f,stack,t->sink,0xf000f0);
                if((long)field(rig,"detached")+(long)field(rig,"missing")>old&&old<24)
                    note("Stress fault body "+body+" yaw "+yaw+" frame "+i);
                serial++;
            }
            note("Sweep "+body+" sprint "+run+" "+yaw+" faults "+field(rig,"detached")+" missing "+field(rig,"missing"));
        }
    }
    // Replay a fresh wall arriving before the final interpolation packets.
    // The current feet are inside the wall. The endpoint is either already
    // known behind it or still pending. In both cases all pieces must fit.
    int rescued=0,redraws=0;
    long clips=(long)field(Class.forName("io.github.lexlavelock.vorax.Clearance"),"overlaps");
    for(int k=0;k<64;k++){
        var actor=Vorax.TYPE.get().create(mc.level);
        float yaw=k*43;
        actor.moveTo(-.88,Y,-4.01-.03*(k%32),yaw,0);actor.setOldPosAndRot();
        data(actor,"BODY",Hunter.LOOM);data(actor,"ACT",Hunter.LISTEN);
        data(actor,"MOOD",Hunter.Phase.RETREAT.ordinal());
        if(k<32)actor.lerpTo(-1.5,Y,-7.41,yaw,0,3);
        var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
        renderer.render(actor,yaw,.5f,stack,t->sink,0xf000f0);
        var state=((Map)field(renderer,"states")).get(actor);
        Vec3 visual=(Vec3)field(state,"pos");
        if((visual.z<=-5.48||visual.z>=-3.52)&&actor.getZ()>-5&&actor.getZ()< -4)rescued++;
        else if(k%8==0)note("Blocked "+k+" at "+actor.position()+" lerp "+actor.lerpTargetZ()+" rendered "+visual+
            " size "+actor.getDimensions(actor.getPose())+" overlaps "+field(Class.forName("io.github.lexlavelock.vorax.Clearance"),"overlaps"));
        var head=(org.joml.Matrix4f)field(state,"solvedHead");
        var first=new org.joml.Matrix4f(head);
        renderer.render(actor,yaw,.5f,stack,t->sink,0xf000f0);
        if(visual==field(state,"pos")&&first.equals(head,.00001f))redraws++;
        serial+=2;
    }
    check(redraws==64,"repeat draws after retreat wall correction "+redraws+"/64");
    check(rescued==64&&(long)field(Class.forName("io.github.lexlavelock.vorax.Clearance"),"overlaps")==clips,"late retreat wall, clear whole body "+rescued+"/64");
    check((long)field(rig,"frames")==serial&&serial==3776+64,"yaw and gait sweep with repeated draws "+serial);
    check((long)field(rig,"detached")==0,"chain sweep links "+field(rig,"links")+" gaps "+field(rig,"detached"));
    check((long)field(rig,"missing")==0&&(long)field(rig,"jawHits")==0,"swept jaw clear, missing "+field(rig,"missing")+" collisions "+field(rig,"jawHits"));
    // Exercise the actual renderer across lock, loss, a short interruption
    // and reacquisition. Measure the rigid skull, not the requested neck pose.
    for(int samples:new int[]{1,3,6}){
        var actor=Vorax.TYPE.get().create(mc.level);
        actor.setUUID(new UUID(981,317));
        actor.moveTo(-3.5,Y,1.5,-172,0);actor.setOldPosAndRot();
        data(actor,"BODY",Hunter.LOOM);data(actor,"MOOD",Hunter.Phase.HUNT.ordinal());
        var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
        var gait=call(Class.forName("io.github.lexlavelock.vorax.Stride"),"of",actor);
        org.joml.Quaternionf prev=null;
        Vec3 prevPos=null;
        double peak=0,peakDelta=0,err=0,travel=0,pitchMin=99,pitchMax=-99;
        for(int frame=0;frame<100*samples;frame++){
            int tick=frame/samples;
            float part=(frame%samples)/(float)samples;
            actor.tickCount=tick+1;
            boolean lock=tick>=18&&tick<47||tick>=55&&tick!=80;
            data(actor,"GAZE",lock?mc.player.getId():-1);
            boolean run=tick>=55;
            field(gait,"phase",(tick+1)/14f);field(gait,"old",tick/14f);field(gait,"speed",run?1f:0f);
            field(gait,"sprint",run?1f:0f);field(gait,"oldSprint",run?1f:0f);
            renderer.render(actor,-172,part,stack,t->sink,0xf000f0);
            Object pose=((Map)field(renderer,"states")).get(actor);
            var mtx=(org.joml.Matrix4f)field(field(field(pose,"rig"),"skull"),"pose");
            var now=mtx.getNormalizedRotation(new org.joml.Quaternionf()).normalize();
            Vec3 point=new Vec3(mtx.m30(),mtx.m31(),mtx.m32());
            if(prev!=null&&tick>=8){
                double degrees=2*Math.toDegrees(Math.acos(Math.min(1,Math.abs(prev.dot(now)))));
                if(point.distanceTo(prevPos)*samples>.25||degrees*samples>14)
                    note("Outlier "+samples+" t="+(tick+part)+" step="+point.distanceTo(prevPos)+" deg="+degrees+" from "+prevPos+" to "+point+" rawY="+field(pose,"rawLevel")+" renderY="+field(pose,"renderLevel")+" neck="+field(pose,"neckYaw")+" yaw="+field(pose,"headYaw"));
                peak=Math.max(peak,degrees*samples);peakDelta=Math.max(peakDelta,point.distanceTo(prevPos)*samples);
                if(tick>=67&&tick<80)travel+=degrees;
            }
            if(tick>=34&&tick<47)err=Math.max(err,(float)field(pose,"aimError"));
            if(tick>=67&&tick<80){pitchMin=Math.min(pitchMin,mtx.m21());pitchMax=Math.max(pitchMax,mtx.m21());}
            prev=now;prevPos=point;
        }
        note("Head "+20*samples+" fps, peak deg/tick "+peak+", peak blocks/tick "+peakDelta+", settled error "+err+", stride rotation "+travel+", pitch range "+(pitchMax-pitchMin));
        check(peak<19&&peakDelta<.29&&err<3&&travel>3&&pitchMax-pitchMin>.012,"smooth tracking and moving gaze at "+20*samples+" fps");
    }
    check((long)field(rig,"throatHits")==0,"open mouth clear of neck geometry through all yaw and gaze samples");
    check((long)field(rig,"frames")==serial+1000&&(long)field(rig,"detached")==0&&(long)field(rig,"missing")==0&&(long)field(rig,"jawHits")==0,"head motion geometry 1000 additional samples");
    armTravel(stack,sink,rig);
    strikeTravel(stack,sink,rig);
    check((long)field(rig,"throatHits")==0,"throat clearance through strikes and arm swings");
    finish(null);
 }
 static void strikeTravel(PoseStack stack,Sink sink,Class<?> rig)throws Exception{
    Class<?> bounds=Class.forName("io.github.lexlavelock.vorax.Clearance");
    int samples=0;
    long start=(long)field(bounds,"overlaps");
    for(int move:new int[]{Hunter.SWIPE,Hunter.RAKE,Hunter.REEL,Hunter.MAUL}){
        int draw=(int)call(Hunter.class,"windup",move),recover=(int)call(Hunter.class,"recovery",move);
        for(int body:new int[]{Hunter.LOOM,Hunter.TALL})for(int side:new int[]{-1,1})for(float yaw:new float[]{-157,-50,0,36,110,180}){
            var actor=Vorax.TYPE.get().create(mc.level);
            actor.setUUID(new UUID(1822,849));
            actor.moveTo(.5,Y,body==Hunter.LOOM?.5:4.5,yaw,0);actor.setOldPosAndRot();
            data(actor,"BODY",body);data(actor,"GAZE",mc.player.getId());data(actor,"MOOD",Hunter.Phase.HUNT.ordinal());
            data(actor,"ARM",side);
            var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
            long before=(long)field(rig,"detached")+(long)field(rig,"jawHits")+(long)field(rig,"missing");
            for(int t=-3;t<=draw+recover;t++){
                actor.tickCount=t+50;
                data(actor,"ACT",t<0||t>=draw+recover?Hunter.IDLE:move);
                data(actor,"STRIKE_TICK",(int)mc.level.getGameTime()+draw-t);
                for(int k=0;k<2;k++){
                    renderer.render(actor,yaw,k*.5f,stack,key->sink,0xf000f0);
                    if(k==0&&(move==Hunter.SWIPE||move==Hunter.RAKE)&&
                       (t==draw||t==draw-(move==Hunter.SWIPE?3:4)||t==draw+2)){
                        Object pose=((Map)field(renderer,"states")).get(actor);
                        Vec3[] palms=(Vec3[])field(pose,"palms");
                        Vec3 claw=palms[side>0?1:0],free=palms[side>0?0:1];
                        if(yaw==0)note("Claw "+move+" posture "+body+" arm "+side+" tick "+(t-draw)+" hand "+claw+" free "+free);
                        boolean aligned=t<draw?claw.x*side>.78:t>draw?claw.x*side<.12:
                            Math.abs(claw.x)<.46&&claw.z>1.46&&claw.z>free.z+.68&&claw.y>.8&&claw.y<2.02;
                        if(!aligned)throw new AssertionError("claw trajectory "+move+" "+body+" "+side+" "+yaw+
                            " tick "+(t-draw)+" hand "+claw+" free "+free);
                    }
                    samples++;
                }
            }
            if((long)field(rig,"detached")+(long)field(rig,"jawHits")+(long)field(rig,"missing")>before)
                note("Strike fault "+move+" posture "+body+" side "+side+" yaw "+yaw);
        }
    }
    check((long)field(rig,"detached")==0&&(long)field(rig,"missing")==0&&(long)field(rig,"jawHits")==0,
        "strike geometry "+samples+" poses, gaps "+field(rig,"detached")+" missing "+field(rig,"missing")+" jaw overlaps "+field(rig,"jawHits"));
    check((long)field(bounds,"overlaps")==start,"strike clearance, overlaps "+((long)field(bounds,"overlaps")-start));
 }
 // Move the same seeded, upright actor along the straight part of the test
 // hall. Advance the actual client distance clock once per tick. Both palms
 // are sampled after all articulation, smoothing and collision corrections.
 static void armTravel(PoseStack stack,Sink sink,Class<?> rig)throws Exception{
    int count=0;
    for(int samples:new int[]{1,3}){
        double previous=0;
        boolean growing=true;
        for(double pace:new double[]{.078,.107,.157,.207,.26,.315}){
            var actor=Vorax.TYPE.get().create(mc.level);
            actor.setUUID(new UUID(312,7497));
            actor.moveTo(.5,Y,-21.5,0,0);
            actor.setOldPosAndRot();
            data(actor,"BODY",Hunter.LOOM);
            data(actor,"MOOD",(pace<.2?Hunter.Phase.STALK:Hunter.Phase.HUNT).ordinal());
            var gait=call(Class.forName("io.github.lexlavelock.vorax.Stride"),"of",actor);
            var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
            double[] low={99,99}, high={-99,-99},last={0,0};
            double jump=0,peakY=-99,floor=99,wide=0;
            int measured=0;
            for(int tick=0;tick*pace<=14;tick++){
                actor.tickCount=tick+1;
                actor.setOldPosAndRot();
                actor.setPos(.5,Y,-21.5+tick*pace);
                call(gait,"advance",actor);
                for(int frame=0;frame<samples;frame++){
                    renderer.render(actor,0,frame/(float)samples,stack,t->sink,0xf000f0);
                    count++;
                    if(tick*pace<4.6)continue;
                    var state=((Map)field(renderer,"states")).get(actor);
                    var hands=(org.joml.Matrix4f[])field(state,"pad");
                    for(int side=0;side<2;side++){
                        var hand=hands[side];
                        double z=hand.m32();
                        low[side]=Math.min(low[side],z);high[side]=Math.max(high[side],z);
                        floor=Math.min(floor,hand.m31());peakY=Math.max(peakY,hand.m31());
                        wide=Math.max(wide,Math.abs(hand.m30()));
                        if(measured>0)jump=Math.max(jump,Math.abs(z-last[side])*samples);
                        last[side]=z;
                    }
                    measured++;
                }
            }
            double excursion=(high[0]-low[0]+high[1]-low[1])*.5;
            note(String.format(Locale.ROOT,"Arm %d fps, speed %.3f, left %.4f, right %.4f, mean %.4f, peak/tick %.4f, lowest %.4f, highest %.4f, side %.4f, phase %.4f",
                20*samples,pace,high[0]-low[0],high[1]-low[1],excursion,jump,floor,peakY,wide,field(gait,"phase")));
            growing&=excursion>previous&&floor>.24;
            previous=excursion;
        }
        check(growing,"free hands clear floor and travel increases with pace at "+20*samples+" fps");
    }
    check((long)field(rig,"detached")==0&&(long)field(rig,"missing")==0&&(long)field(rig,"jawHits")==0,"arm travel geometry "+count+" poses");
 }
 static int offscreen;
 static boolean clearLane;
 static final Sink offscreenSink=new Sink();
 static final boolean limbTest=Boolean.getBoolean("vorax.limbTrial");
 static int routeSteps,collisions,reversed,wetSteps;
 static boolean detoured;
 static int exits,climbs;
 static Direction oldSide;
 static class Contact {
    int samples,miss;
    double sum,peak;
    synchronized void add(double gap,String key,Vec3 center){
        samples++;sum+=Math.max(gap,0);
        if(gap>.04){
            miss++;
            if(gap>peak+.02)System.out.println("LIMB "+key+" gap "+gap+" center "+center+" t="+age);
        }
        peak=Math.max(peak,gap);
    }
 }
 static final Map<String,Contact> padsTest=new java.util.concurrent.ConcurrentHashMap<>();
 // Project the actual post-IK wrist or ankle box onto the support normal.
 // A face only counts if it overlaps the footprint on BOTH other axes.
 static double surfaceGap(Hunter actor,Vec3 c,Object box)throws Exception{
    var m=(org.joml.Matrix4f)field(box,"pose");
    float x=(float)field(box,"x"),y=(float)field(box,"y"),z=(float)field(box,"z");
    double w=x*Math.abs(m.m00())+y*Math.abs(m.m10())+z*Math.abs(m.m20());
    double h=y*Math.abs(m.m11())+x*Math.abs(m.m01())+z*Math.abs(m.m21());
    double d=z*Math.abs(m.m22())+x*Math.abs(m.m02())+y*Math.abs(m.m12());
    AABB pad=new AABB(c,c).inflate(w,h,d);
    Direction dir=actor.side();
    var n=Vec3.atLowerCornerOf(dir.getNormal());
    AABB sweep=pad.deflate(.004).expandTowards(n.scale(1.5));
    double gap=1.5;
    for(var shape:actor.level().getBlockCollisions(actor,sweep)){
        for(var b:shape.toAabbs())if(b.intersects(sweep)){
            double dist=switch(dir){
                case DOWN->pad.minY-b.maxY;case UP->b.minY-pad.maxY;
                case EAST->b.minX-pad.maxX;case WEST->pad.minX-b.maxX;
                case NORTH->pad.minZ-b.maxZ;case SOUTH->b.minZ-pad.maxZ;
            };
            if(dist>-.005)gap=Math.min(gap,dist);
        }
    }
    return gap;
 }
 static final boolean slideTest=Boolean.getBoolean("vorax.slideTrial");
 static class Plant {
    double clock=-1,peak,travel,drift;
    int id,samples;
    Vec3 last,root;
    void track(Hunter h,double t,Vec3 center,Vec3 pos){
        if(id==h.getId()&&t>clock&&t-clock<.18&&root.distanceTo(pos)<.4){
            double moved=root.distanceTo(pos);
            if(moved>.001){
                samples++;travel+=moved;
                double slip=last.distanceTo(center);
                peak=Math.max(peak,slip);drift+=slip;
            }
        }
        id=h.getId();clock=t;last=center;root=pos;
    }
 }
 static final Map<String,Plant> tracking=new java.util.concurrent.ConcurrentHashMap<>();
 static int pullFrames,coast;
 static void recordPads(Hunter actor,Object pose)throws Exception{
    if(actor.action()!=Hunter.IDLE||actor.tickCount<6||actor.bracing()||actor.entry()!=0||
        (float)field(pose,"bound")>.05||(float)field(pose,"move")<.25)return;
    var up=new org.joml.Vector3f(0,1,0).rotate((org.joml.Quaternionf)field(pose,"rotation"));
    Direction normal=actor.side();
    if(up.dot(normal.getStepX(),normal.getStepY(),normal.getStepZ())>-.985)return;
    Vec3 pos=(Vec3)field(pose,"pos");
    float phase=(float)field(pose,"phase");
    var rig=field(pose,"rig");
    for(int n=0;n<4;n++){
        boolean hand=n>=2;
        boolean pull=(int)call(actor,"pullMark")!=0;
        if(!slideTest&&hand&&normal==Direction.DOWN&&(!pull||(float)field(pose,"drawLoad")<.95))continue;
        float t=phase-(n==0?0:n==1?.51f:n==2?.71f:pull?.21f:.19f);
        t-=Mth.floor(t);
        if(t<.08||t>(hand?.43:.30))continue;
        String group=stage==41?"low":stage==42?"crouch":stage==13?"rise":stage==14?"drop":
            normal==Direction.UP?"ceiling":normal==Direction.DOWN?"flat":"wall";
        if((stage==41||stage==42)&&(pos.z< -7||pos.z>6))continue;
        if((stage==13||stage==14)&&(pos.z< -3.4||pos.z>2.1))continue;
        var box=((Object[])field(rig,hand?"palm":"foot"))[n%2];
        var m=(org.joml.Matrix4f)field(box,"pose");
        var center=pos.add(m.m30(),m.m31(),m.m32());
        if(slideTest){
            if(pos.z>=-6&&pos.z<=5.5&&stage>=51&&stage<=54){
                String name=stage+" "+n;
                tracking.computeIfAbsent(name,k->new Plant()).track(actor,t,center,pos);
            }
            continue;
        }
        String key=group+(hand?"-palm":"-foot");
        padsTest.computeIfAbsent(key,k->new Contact()).add(surfaceGap(actor,center,box),key+n,center);
    }
 }
 static void finishLimbs()throws Exception{
    var rig=Class.forName("io.github.lexlavelock.vorax.Rig");
    var c=Class.forName("io.github.lexlavelock.vorax.Clearance");
    check((long)field(rig,"detached")==0&&(long)field(rig,"missing")==0&&(long)field(rig,"jawHits")==0,
        "links "+field(rig,"links")+" separated "+field(rig,"detached")+" missing "+field(rig,"missing")+" jaw "+field(rig,"jawHits"));
    check((long)field(c,"overlaps")==0,"clearance checks "+field(c,"measured")+" overlaps "+field(c,"overlaps"));
    check(routeSteps>100&&collisions==0&&reversed==0,"path ticks "+routeSteps+" collisions "+collisions+" face reversals "+reversed);
    for(String key:java.util.List.of("low-foot","low-palm","crouch-foot","crouch-palm","wall-foot","wall-palm",
        "ceiling-foot","ceiling-palm","rise-foot","drop-foot","flat-foot")){
        Contact data=padsTest.get(key);
        check(data!=null&&data.samples>=5&&data.miss==0,"loaded "+key+" within 0.04 blocks");
    }
    for(var key:new TreeSet<>(padsTest.keySet())){
        var r=padsTest.get(key);
        note("CONTACT "+key+" samples "+r.samples+" miss "+r.miss+" mean "+r.sum/r.samples+" peak "+r.peak);
    }
    finish(null);
 }
 static void slideTrial()throws Exception{
    if(stage==0){hall();stage=51;age=0;return;}
    if(stage==55){
        for(String name:new TreeSet<>(tracking.keySet())){
            var r=tracking.get(name);
            check(r.samples>=5&&r.travel>.3&&r.drift<.035*r.travel&&r.peak<.04,"no skating "+name);
            note("DRIFT "+name+" frames "+r.samples+" peak "+r.peak+" drift "+r.drift+" travel "+r.travel);
        }
        check(pullFrames>100&&coast==0,"pull ticks "+pullFrames+" unpowered "+coast);
        check(tracking.size()==16,"all four limbs in four passages");
        var rig=Class.forName("io.github.lexlavelock.vorax.Rig");
        check((long)field(rig,"detached")==0,"separated "+field(rig,"detached"));
        finish(null);return;
    }
    if(age==1){
        fill(-5,0,-16,5,4,15,Blocks.AIR);
        int half=stage<53?0:3;
        fill(-half-1,0,-12,-half-1,4,9,Blocks.STONE);
        fill(half+1,0,-12,half+1,4,9,Blocks.STONE);
        fill(-half,stage%2==1?1:2,-12,half,4,9,Blocks.STONE);
        teleport(.5,13.5,180,5);
    }
    if(age==10){spawn(-11,Hunter.Phase.HUNT);field(h,"nextBound",999);field(h,"attackAt",999);}
    if(h!=null){
        if(h.getZ()>-6&&h.getZ()<6){pullFrames++;if((int)call(h,"pullMark")==0)coast++;}
        if(h.getZ()>10||age>=230){
            check(h.getZ()>10,"passage "+stage+" in "+(age-10)+" ticks");
            clear();next();
        }
    }
 }
 static void limbTrial()throws Exception{
    if(stage==0){hall();stage=41;age=0;return;}
    if(h!=null&&h.isAlive()){
        routeSteps++;
        if(!l.noBlockCollision(h,h.getBoundingBox().deflate(.001)))collisions++;
        if(oldSide!=null&&oldSide.getAxis().isHorizontal()&&oldSide==h.side().getOpposite())reversed++;
        oldSide=h.side();
    }
    if(stage==41||stage==42){
        if(age==1){
            fill(-4,0,-16,4,4,15,Blocks.AIR);fill(-4,5,-16,4,5,15,Blocks.STONE);
            fill(-1,0,-12,-1,4,9,Blocks.STONE);fill(1,0,-12,1,4,9,Blocks.STONE);
            fill(0,stage==41?1:2,-12,0,4,9,Blocks.STONE);
            teleport(.5,13.5,180,5);
        }
        if(age==10){spawn(-11,Hunter.Phase.HUNT);field(h,"nextBound",999);field(h,"attackAt",999);}
        if(h!=null){
            if(age%30==0)watch();
            if(h.getZ()>10||age>=230){
                check(h.getZ()>10,"cleared "+(stage-40)+" high passage in "+(age-10)+" ticks");
                clear();oldSide=null;
                // Different sub-tick samples can catch a single-frame seam at the lip.
                if(stage==42&&++exits<4)age=0;else next();
            }
        }
        return;
    }
    if(stage==43){
        if(age==1){
            fill(-4,0,-16,4,12,16,Blocks.AIR);fill(-4,13,-16,4,13,16,Blocks.STONE);
            fill(-2,0,-12,-2,12,-6,Blocks.STONE);
            teleport(.5,13.5,180,-34);
        }
        if(age==10){
            spawn(-9,Hunter.Phase.HUNT);
            field(h,"cling",true);field(h,"ambush",at(0,12,9));field(h,"nextLeap",999);
            field(h,"attackAt",999);field(h,"nextBound",999);
        }
        if(h!=null){
            if(age%20==0)watch();
            wall|=h.side().getAxis().isHorizontal()&&h.getY()>Y+3;
            ceiling|=h.side()==Direction.UP&&h.getY()>Y+11;
            if(h.getZ()>8&&ceiling||age>=220){
                check(wall&&ceiling&&h.getZ()>8,"wall and ceiling traverse "+h.report());
                clear();oldSide=null;wall=ceiling=false;
                if(++climbs<3)age=0;else next();
            }
        }
        return;
    }
    if(stage==44){
        if(age==1){
            fill(-5,0,-16,5,12,16,Blocks.AIR);fill(-5,5,-16,5,5,16,Blocks.STONE);
            fill(-3,-2,-3,2,-2,3,Blocks.STONE);fill(-3,-1,-3,2,-1,3,Blocks.WATER);
            teleport(.5,12.5,180,-5);
        }
        if(age==10){
            spawn(-11,Hunter.Phase.HUNT);field(h,"attackAt",999);field(h,"nextBound",999);field(h,"nextLeap",999);
        }
        if(age==18)fill(3,0,-4,5,4,4,Blocks.STONE);
        if(age==35)teleport(-2.5,12.5,180,-5);
        if(h!=null){
            if(age%15==0)watch();
            if(l.containsAnyLiquid(h.getBoundingBox())||h.side()==Direction.DOWN&&!h.onGround()&&
                !l.getFluidState(h.blockPosition().below()).isEmpty()){
                wetSteps++;note("water check "+h.position()+" "+h.side()+" collision "+l.containsAnyLiquid(h.getBoundingBox()));
            }
            detoured|=(h.getX()< -3||h.side()!=Direction.DOWN)&&Math.abs(h.getZ())<2;
            if(h.distanceTo(p)<3||age>=180){
                check(detoured&&wetSteps==0&&h.distanceTo(p)<3,"reroute after closure and target shift, detour "+detoured+" wet ticks "+wetSteps+" distance "+h.distanceTo(p)+" time "+(age-10));
                clear();oldSide=null;next();
                fill(-5,0,-16,5,4,16,Blocks.AIR);fill(-5,-1,-16,5,-1,16,Blocks.STONE);
            }
        }
        return;
    }
    if(stage==45){
        if(age==1){teleport(.5,12.5,180,-5);detoured=false;wetSteps=0;}
        if(age==10){
            spawn(-11,Hunter.Phase.HUNT);field(h,"attackAt",999);field(h,"nextBound",999);field(h,"nextLeap",999);
        }
        // Invalidate the middle of a cached straight path without moving the target.
        if(age==18)fill(-2,-2,-3,2,-1,3,Blocks.WATER);
        if(h!=null){
            if(l.containsAnyLiquid(h.getBoundingBox())||!l.getFluidState(h.blockPosition().below()).isEmpty())wetSteps++;
            detoured|=(h.getX()< -2||h.getX()>=3)&&Math.abs(h.getZ())<2;
            if(h.distanceTo(p)<3||age>=180){
                check(detoured&&wetSteps==0&&h.distanceTo(p)<3,"floor removed after planning, bank reached "+detoured+" wet ticks "+wetSteps+" time "+(age-10)+" "+h.report());
                clear();oldSide=null;next();
                fill(-5,-1,-16,5,-1,16,Blocks.STONE);
            }
        }
        return;
    }
    if(stage==46){
        // Recreate the offset approach to the lava corner in seed 622624.
        if(age==1){
            fill(-1,0,0,-1,0,1,Blocks.LAVA);fill(0,0,1,0,0,1,Blocks.LAVA);
            fill(1,0,-2,3,0,10,Blocks.STONE);fill(0,0,2,0,0,10,Blocks.STONE);
            p.connection.teleport(1.5,Y+1,7.5,180,0);
        }
        if(age==10){
            spawn(-1,Hunter.Phase.HUNT);field(h,"nextBound",999);field(h,"attackAt",999);
            field(h,"nextLeap",999);h.moveTo(.325156,Y+.011476,-.412924,0,0);
            // Freshly spawned hunters default to the tall hull. At the
            // recorded offset the live hunter had already fitted to BENT.
            note("corner before fit width "+h.getBbWidth()+" liquid "+l.containsAnyLiquid(h.getBoundingBox()));
            call(h,"fit",Vec3.ZERO,Direction.DOWN);
            check(!l.containsAnyLiquid(h.getBoundingBox()),"dry starting hull at lava corner "+h.getBbWidth());
            wetSteps=0;
        }
        if(h!=null){
            if(l.containsAnyLiquid(h.getBoundingBox())){
                note("corner liquid at "+age+" "+h.position()+" "+h.getBbWidth());
                wetSteps++;
            }
            if(h.getZ()>4||age>=84){
                check(wetSteps==0&&h.getZ()>4,"lava corner wet ticks "+wetSteps+" time "+(age-10)+" "+h.position());
                clear();oldSide=null;stage=13;age=0;
                fill(-5,0,-16,5,4,16,Blocks.AIR);
            }
        }
    }
 }
 void render(RenderFrameEvent.Post ev){
    if(done||mc.level==null)return;
    if(Boolean.getBoolean("vorax.poses")&&stage==99&&age>=22){
        try{
            if(Boolean.getBoolean("vorax.headTrial")){HeadContactChecks.run();finish(null);}
            else stress();
        }catch(Throwable failure){finish(failure);}
        return;
    }
    Hunter current=h;
    if(current!=null&&mc.level.getEntity(current.getId()) instanceof Hunter hunter){
        try{
            if(stage==34&&hunter.action()==Hunter.HOLD){
                var cam=mc.gameRenderer.getMainCamera();
                float yaw=cam.getYRot(),pitch=cam.getXRot();
                if(looking){
                    float spike=Math.max(Math.abs(Mth.wrapDegrees(yaw-prevYaw)),Math.abs(pitch-prevPitch));
                    turnSpike=Math.max(turnSpike,spike);
                    Vec3 d=hunter.position().subtract(mc.player.position());
                    missYaw=Math.abs(Mth.wrapDegrees(yaw-(float)Math.toDegrees(Math.atan2(-d.x,d.z))));
                    looks++;
                }
                prevYaw=yaw;prevPitch=pitch;
                if(age>16&&age<35)looking=true;
                if(age>=35)looking=false;
            }
            var skin=mc.getEntityRenderDispatcher().getRenderer(hunter);
            var pose=((Map)field(skin,"states")).get(hunter);
            if(Boolean.getBoolean("vorax.cornerTrial")&&pose!=null)CornerChecks.frame(hunter,pose);
            if(Boolean.getBoolean("vorax.caveTrial")||limbTest||slideTest||stage>=404&&stage<=407||stage==3||(stage==15||stage==16||stage==21)&&hunter.action()==Hunter.LEAP){
                // EntityCulling can skip the far end of the corridor and
                // a spring that starts off camera. Never compare a cached frame to a
                // new server position. Exercise the renderer into a sink.
                float partial=ev.getPartialTick().getGameTimeDeltaPartialTick(false);
                if(pose==null||Math.abs((float)field(pose,"clock")-hunter.tickCount-partial)>.01){
                    skin.render(hunter,hunter.getYRot(),partial,new PoseStack(),t->offscreenSink,0xf000f0);
                    pose=((Map)field(skin,"states")).get(hunter);
                    if(stage==3)offscreen++;
                }
            }
            if(pose!=null){
                if(stage>=404&&stage<=407)WatchChecks.frame(hunter,pose);
                if(stage==102&&hunter.action()==Hunter.MAUL&&Boolean.getBoolean("vorax.encounterTrial"))
                    EncounterChecks.measureBite(pose);
                if(Boolean.getBoolean("vorax.caveTrial"))recordHead(hunter,pose);
                if(limbTest||slideTest)recordPads(hunter,pose);
                var pads=(org.joml.Matrix4f[])field(pose,"pad");
                if(stage==3&&hunter.getZ()<4.7&&(float)field(pose,"drawLoad")>.99f){
                    int mark=(int)call(hunter,"pullMark");
                    if(mark!=0){
                        int type=(mark&4)!=0?Hunter.LOW:Hunter.BENT;
                        Vec3 base=(Vec3)field(pose,"pos");
                        double ph=(double)call(Class.forName("io.github.lexlavelock.vorax.TunnelPull"),"cycle",mark,base);
                        double progress=(ph*2)%1;
                        // Score full support in the straight stretch. Entry
                        // and the hand-over to the exit jamb have other targets.
                        boolean set=(float)field(pose,type==Hunter.LOW?"slot":"brace")>.99f&&
                            (float)field(pose,"settling")<.01f&&(float)field(pose,"emerge")<.01f;
                        if(set&&progress>.12&&progress<.88){
                            int side=ph<.5?0:1;
                            double expected=type==Hunter.LOW?2.16-.75*progress:2.01-progress;
                            padError[type]=Math.max(padError[type],Math.abs(pads[side].m32()-expected));
                            if(Math.abs(pads[side].m32()-expected)>.033)
                                note("Pull test "+age+" height "+(3-type)+" z "+base.z+" phase "+ph+" draw "+field(pose,"phase")+" actual "+pads[side].m32()+" goal "+expected+" slot "+field(pose,"slot")+" rail "+field(pose,"brace"));
                            padCount[type]++;
                        }
                    }
                }
                if(stage==34&&age>=29&&age<=36&&hunter.action()==Hunter.HOLD){
                    Vec3 at=(Vec3)field(pose,"pos");
                    Vec3[] wanted=(Vec3[])field(pose,"heldPalm");
                    if(wanted[0]!=null&&wanted[1]!=null){
                        Vec3 a=at.add(pads[0].m30(),pads[0].m31(),pads[0].m32());
                        Vec3 b=at.add(pads[1].m30(),pads[1].m31(),pads[1].m32());
                        double span=a.distanceTo(b);
                        double error=a.lerp(b,.5).distanceTo(mc.player.position().add(0,1.17,0));
                        worstHold=Math.max(worstHold,Math.max(error,Math.abs(span-.68)));
                        clutches++;
                    }
                }
                // The three test corridors all face positive Z. Sample
                // both actual palm meshes after fitting against the blocks.
                if((stage==15||stage==16||stage==21)&&hunter.action()==Hunter.LEAP){
                    float left=pads[0].m32(),right=pads[1].m32();
                    float z=Math.min(left,right);
                    if(stage==15)wallReach=Math.max(wallReach,z);
                    if(stage==16)roofReach=Math.max(roofReach,z);
                    if(stage==21){
                        leapReach=Math.max(leapReach,z);
                        if(z>1.26&&Math.abs(left-right)>.09)asymmetric++;
                    }
                }
                if(stage==38&&hunter.bounding()&&(float)field(pose,"bound")>.85){
                    if(knuckles==0)nailGeometry(skin);
                    if(Math.min(pads[0].m31(),pads[1].m31())>.4)
                        boundReach=Math.max(boundReach,Math.max(pads[0].m32(),pads[1].m32()));
                    lowestPad=Math.min(lowestPad,Math.min(pads[0].m31(),pads[1].m31()));knuckles++;
                }
                var bones=(org.joml.Matrix4f[])field(pose,"fore");
                for(int i=0;i<2;i++){
                    double gap=(double)call(skin,"wristDistance",bones[i],pads[i]);
                    if(!((boolean[])field(pose,"fitted"))[i])gap=Double.POSITIVE_INFINITY;
                    if(gap>allGap){allGap=gap;if(gap>.121){
                        var bounds=field(pose,"contacts");
                        System.out.println("WRIST "+stage+" "+age+" "+gap+" pos "+field(pose,"pos")+" hand "+i+" seated "+((boolean[])field(pose,"fitted"))[i]+" limits "+field(bounds,"bottom")+" "+field(bounds,"top")+" pad "+pads[i]+" / "+bones[i]);
                    }}
                    if(stage==26)furthest=Math.max(furthest,gap);
                    joints++;
                }
                if((stage==13||stage==14)&&hunter.grade()!=0){
                    double lag=(double)field(pose,"rawLevel")-(double)field(pose,"renderLevel");
                    if((stage==13?lag:-lag)>.035)headFrames++;
                    maxLag=Math.max(maxLag,Math.abs(lag));
                    if(age%3==0&&hunter.grade()!=0&&age!=lastSlope){
                        lastSlope=age;
                        note("Stairs "+stage+" age="+age+" h="+hunter.getY()+" state="+hunter.action()+" frame="+field(pose,"clock")+" weight="+field(pose,"stepWeight")+" lag="+lag);
                    }
                }
                if(stage==26&&hunter.peekSide()!=0&&Math.abs((float)field(pose,"catchWall"))>.72f){
                    var pad=pads[hunter.peekSide()>0?1:0];
                    Vec3 actual=((Vec3)field(pose,"pos")).add(pad.m30(),pad.m31(),pad.m32());
                    double slip=actual.distanceTo(hunter.wallGrip());
                    if(slip>.035&&slip>palmError)note("WALL_SLIP "+stage+" age "+age+" wrapped "+hunter.wrapsCorner()+" catch "+field(pose,"catchWall")+" gap "+slip+" pos "+field(pose,"pos")+" target "+hunter.wallGrip()+" pad "+actual+" matrix "+pad+" fore "+bones[hunter.peekSide()>0?1:0]);
                    palmError=Math.max(palmError,slip);grips++;
                    if(hunter.wrapsCorner())wraps++;else edgeHolds++;
                }
            }
        }catch(Exception problem){finish(problem);return;}
    }
    if(shot==null)return;
    try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
        image.writeToFile(Path.of("frames/"+shot+".png"));shot=null;
    }catch(Throwable e){finish(e);}
 }
 static BlockPos at(int x,int y,int z){return new BlockPos(x,Y+y,z);}
 static void fill(int x,int y,int z,int a,int b,int c,Block block){
    for(BlockPos q:BlockPos.betweenClosed(at(x,y,z),at(a,b,c)))l.setBlock(q,block.defaultBlockState(),18);
 }
 static void teleport(double x,double z,float yaw,float pitch){
    p.connection.teleport(x,Y,z,yaw,pitch);p.setDeltaMovement(0,0,0);p.resetFallDistance();
 }
 static void next(){stage++;age=0;}
 static void clear(){if(h!=null&&!h.isRemoved())h.discard();h=null;}
 static boolean stealth(){return ModList.get().isLoaded("hackersandslashers");}
 static void meter(ServerPlayer who,double amount)throws Exception{
    if(!stealth())return;
    Class.forName("net.dndats.hackersandslashers.utils.helper.EntityHelper")
        .getMethod("setSightLevel",net.minecraft.world.entity.player.Player.class,net.minecraft.world.entity.Mob.class,double.class)
        .invoke(null,who,h,amount);
 }
 static void spawn(int z,Hunter.Phase phase)throws Exception{
    clear();h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,z+.5f,0,0);
    l.addFreshEntity(h);meter(p,100);call(h,"prepare",p);call(h,"stage",phase);
    if(phase==Hunter.Phase.HUNT)field(h,"lastKnown",p.position());
    field(h,"styleUntil",9999);field(h,"nextGrab",9999);
 }
 // Seed only the test entity immediately before the ordinary attack roll.
 static void exerciseCast(int variant)throws Exception{
    field(h,"nextGrab",0);
    for(long seed=1;seed<1000;seed++){
        var rng=net.minecraft.util.RandomSource.create(seed);
        rng.nextInt(100);
        if(rng.nextInt(4)==variant){
            h.getRandom().setSeed(seed);
            call(h,"attack");
            String actual=String.valueOf(field(field(h,"choice"),"style"));
            String expected=new String[]{"WALL","ARC","LEFT","RIGHT"}[variant];
            check(h.action()==Hunter.HOLD&&expected.equals(actual),"space permits "+expected+" selected "+actual);
            field(h,"attackAt",9999);return;
        }
    }
    throw new AssertionError("seed");
 }
 static void watch(){note("t="+age+" "+h.position()+" "+h.report());}
 static double suspicion()throws Exception{
    return (double)call(Class.forName("io.github.lexlavelock.vorax.Awareness"),"alert",h,p);
 }
 static void checkRegistries(){
    check(ModList.get().isLoaded("vorax"),"Vorax mod loaded");
    check(ResourceLocation.parse("vorax:vorax").equals(BuiltInRegistries.ENTITY_TYPE.getKey(Vorax.TYPE.get())),"predator registry key");
    check(BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse("vorax:remains")),"remains registry key");
    check(BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.parse("vorax:stunned")),"stun registry key");
    check(mc.getResourceManager().getResource(ResourceLocation.parse("vorax:textures/entity/hide.png")).isPresent(),"Vorax skin resolves");
    check("Vorax".equals(Vorax.TYPE.get().getDescription().getString()),"entity name resolves");
    int entries=0,events=0;
    for(String event:List.of("scrape","breath","grip","hurt","cry","rage","blow","pounce","sniff","echo","rattle","snap","cast","death","hunt","bite","rumble","snarl","lurking","scream","growling","mutter","warning","nearby")){
        var loc=ResourceLocation.fromNamespaceAndPath(Vorax.ID,event);
        var sound=mc.getSoundManager().getSoundEvent(loc);
        if(sound!=null&&sound.getWeight()>0&&BuiltInRegistries.SOUND_EVENT.containsKey(loc)){
            events++;
            entries+=sound.getWeight();
        }
    }
    check(Boolean.getBoolean("vorax.baseline")?events==23&&entries==35:events==24&&entries==37,
        events+" in-game audio events resolve "+entries+" sound entries");
 }
 // An alternate run with an unmodified HnS meter on the networked local player.
 static void fieldTrial()throws Exception{
    if(age==1){
        hall();teleport(.5,9.5,180,0);
        fill(-5,0,4,5,4,4,Blocks.DEEPSLATE);
    }
    if(age==10){
        h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,.5,0,0);
        l.addFreshEntity(h);call(h,"prepare",p);
        field(h,"nextChoice",999);field(h,"watchFor",50);field(h,"nextGrab",999);
        check((boolean)call(Class.forName("io.github.lexlavelock.vorax.Awareness"),"integrated"),"HnS active in unforced trial");
    }
    if(age>=10&&age%10==0)note("Native meter t="+age+" visibility "+suspicion()+" "+h.report());
    if(age==54){
        check(suspicion()<90&&h.getTarget()==null&&h.gazeId()==-1,"stone cover prevents targeting and eye tracking");
    }
    if(age==68){
        check(h.phase()==Hunter.Phase.STALK&&h.getTarget()==null,"a timer alone cannot start a hunt through stone");
        // Reset the observation point. Random searching can take the hunter past the
        // reveal point and even beyond the second wall. Keep the actual meter untouched.
        h.moveTo(.5,Y,.5,0,0);h.setYHeadRot(0);
        call(h,"clearPath");field(h,"nextPlan",999);field(h,"styleUntil",999);
        field(h,"attackAt",999);field(h,"nextLeap",999);
        fill(-5,0,4,5,4,4,Blocks.AIR);
        fill(1,0,3,1,0,3,Blocks.TORCH);
        teleport(.5,3.75,180,0);
    }
    if(age>68&&stage==0&&h.phase()==Hunter.Phase.ROAR){
        check(h.phase()==Hunter.Phase.ROAR&&(boolean)call(h,"see",p),"clear close sight triggers a roar at meter "+suspicion());
        stage=1;first=age;
    }
    if(age==170&&stage==0)throw new IllegalStateException("No native detection in front of stationary hunter");
    if(stage==1&&age==first+23){
        check(h.getTarget()==p&&h.gazeId()==p.getId(),"target and eye tracking acquired with native stealth active");
        teleport(.5,11.5,180,0);fill(-5,0,6,5,4,6,Blocks.DEEPSLATE);
        field(h,"nextPlan",999);
    }
    if(stage==1&&age==first+45){
        check(h.getTarget()==null&&h.gazeId()==-1&&((Vec3)field(h,"lastKnown")).z<7,"lost sight clears target and eye tracking, conceals the new player position");
        clear();finish(null);
    }
 }
 static int bendPass;
 static volatile int headSamples,headSkips;
 static final Set<Float> hurtPitch=java.util.concurrent.ConcurrentHashMap.newKeySet();
 static volatile double maxTurn,maxShift,maxNeck;
 static int priorHunter;
 static float priorTime;
 static final org.joml.Matrix4f priorHead=new org.joml.Matrix4f();
 static void recordHead(Hunter hunter,Object pose)throws Exception{
    if(stage==3&&(int)field(field(pose,"gait"),"hitOnset")>=0)hurtPitch.add((float)field(field(pose,"gait"),"hitPitch"));
    if(stage!=1||age<4||!(boolean)field(pose,"headValid"))return;
    var now=(org.joml.Matrix4f)field(pose,"solvedHead");
    var chest=(org.joml.Matrix4f)field(field(field(pose,"rig"),"chest"),"pose");
    maxNeck=Math.max(maxNeck,now.m31()-chest.m31());
    float time=(float)field(pose,"clock"),dt=time-priorTime;
    if(hunter.getId()==priorHunter&&dt>0&&dt<1.5){
        var a=now.getNormalizedRotation(new org.joml.Quaternionf());
        var b=priorHead.getNormalizedRotation(new org.joml.Quaternionf());
        double turn=Math.toDegrees(2*Math.acos(Math.min(1,Math.abs(a.dot(b)))));
        double shift=new Vec3(now.m30(),now.m31(),now.m32()).distanceTo(new Vec3(priorHead.m30(),priorHead.m31(),priorHead.m32()));
        maxTurn=Math.max(maxTurn,turn);maxShift=Math.max(maxShift,shift);headSamples++;
        if(turn>40||shift>.55){
            if(++headSkips<=10)note("Head jump "+age+" dt "+dt+" angle "+turn+" shift "+shift+" at "+hunter.position()+" from "+priorHead.m30()+","+priorHead.m31()+","+priorHead.m32()+" to "+now.m30()+","+now.m31()+","+now.m32());
        }
    }
    priorHunter=hunter.getId();priorTime=time;priorHead.set(now);
 }
 static int chargeAt;
 static void caveTrial()throws Exception{
    if(stage==0){
        if(age==1){
            hall();fill(-5,0,-20,5,4,20,Blocks.AIR);
            teleport(.5,18.5,180,0);spawn(-18,Hunter.Phase.STALK);
            field(h,"nextScan",999);field(h,"nextCover",999);
            field(h,"hasSeen",false);
            check(!(boolean)call(h,"recognizes",p,0d),"distant glimpse at zero suspicion");
            h.tickCount+=8;call(h,"recognizes",p,0d);h.tickCount+=8;
            check((boolean)call(h,"recognizes",p,0d),"acquires exposed player at 36 blocks");
            p.setShiftKeyDown(true);p.setPose(net.minecraft.world.entity.Pose.CROUCHING);
            check(!(boolean)call(h,"recognizes",p,0d),"distant crouching player stays concealed");
            p.setShiftKeyDown(false);p.setPose(net.minecraft.world.entity.Pose.STANDING);
            fill(-5,0,-1,5,4,1,Blocks.STONE);
            check(!(boolean)call(h,"see",p),"no sight through rock");
            var noise=Class.forName("io.github.lexlavelock.vorax.Encounter$Noise").getDeclaredConstructor(Vec3.class,long.class,int.class);
            noise.setAccessible(true);
            var sound=noise.newInstance(new Vec3(.5,Y+.4,3.5),l.getGameTime(),48);
            check(!(boolean)call(h,"audible",sound),"no direct sound across sealed rock");
            fill(-5,0,-1,5,4,1,Blocks.AIR);
            fill(-5,0,0,5,4,0,Blocks.STONE);
            teleport(.5,4.5,180,0);spawn(-5,Hunter.Phase.HUNT);
            field(h,"lost",310);field(h,"lastEvidence",h.tickCount-310);
            field(h,"lastKnown",new Vec3(.5,Y,-1.5));
        }
        if(age==10){
            check(h.phase()==Hunter.Phase.HUNT,"search lasts beyond old timeout");
            var tag=new net.minecraft.nbt.CompoundTag();
            h.addAdditionalSaveData(tag);
            check(tag.hasUUID("Quarry")&&p.getUUID().equals(tag.getUUID("Quarry")),"serializes the current player");
            var pos=h.position();clear();h=Vorax.TYPE.get().create(l);
            h.moveTo(pos.x,pos.y,pos.z,0,0);h.readAdditionalSaveData(tag);l.addFreshEntity(h);
        }
        if(age==15){
            note("Restored "+h.report()+" tick "+h.tickCount+" pending "+field(h,"savedPrey")+" gaze "+h.gazeId());
            check(field(h,"prey")==p&&h.phase()==Hunter.Phase.HUNT&&h.gazeId()<0,"reload remembers track without wall lock");
            int before=(int)field(h,"voiceBusy");
            call(h,"stage",Hunter.Phase.FLEE);
            check((int)field(h,"voiceBusy")==before&&h.action()!=Hunter.ROARING,"losing the trail is silent");
            field(h,"nextChoice",999);
        }
        if(age==78){
            check(h.isAlive()&&h.phase()==Hunter.Phase.FLEE,"still present behind stone after old despawn");
            call(Encounter.class,"dig",new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(l,at(0,0,2),Blocks.STONE.defaultBlockState(),p));
        }
        if(age==90){
            note("Return "+h.position()+" "+h.report()+" clue "+field(h,"lastKnown")+" heard "+field(h,"heardAt")+" now "+l.getGameTime());
            check(h.phase()==Hunter.Phase.HUNT&&h.getTarget()==null&&h.gazeId()<0,"mining through thin wall revives pursuit without targeting through stone");
            fill(-5,0,0,5,4,0,Blocks.AIR);
        }
        if(age==100){
            check(h.phase()==Hunter.Phase.ROAR||h.phase()==Hunter.Phase.HUNT&&h.gazeId()==p.getId(),"reacquires on emerging");
            clear();next();
        }
        return;
    }
    if(stage==1){
        if(age==1){
            fill(-5,0,-16,5,4,16,Blocks.DEEPSLATE);
            fill(-1,0,-14,1,3,14,Blocks.AIR);
            for(int i=0;i<4;i++){
                int z=-10+5*i,x=i%2==0?-1:1;
                for(int side:new int[]{x,0}){
                    l.setBlock(at(side,0,z),Blocks.POINTED_DRIPSTONE.defaultBlockState(),18);
                    fill(side,2,z,side,3,z,Blocks.DRIPSTONE_BLOCK);
                    l.setBlock(at(side,1,z),Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION,Direction.DOWN),18);
                }
                fill(-x,3,z,-x,3,z,Blocks.DRIPSTONE_BLOCK);
                l.setBlock(at(-x,2,z),Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION,Direction.DOWN),18);
            }
            teleport(.5,12.5,180,0);spawn(-13,Hunter.Phase.HUNT);
            field(h,"attackAt",999);field(h,"nextLeap",999);
            field(h,"lastKnown",p.position());lowSteps=0;
        }
        if(h.side()!=Direction.DOWN)lowSteps++;
        if(age%25==0)watch();
        if(h.getZ()>9||age==255){
            check(h.getZ()>9,"crosses four alternating tight dripstone gaps in "+age+" ticks");
            check(lowSteps==0,"no unwanted wall mounting in dripstone lane "+lowSteps);
            check(maxNeck<1.2,"skull stays near ribcage, peak height over chest center "+maxNeck);
            check(headSamples>20&&headSkips==0,"head continuity, "+headSamples+" pairs, jumps "+headSkips+" peak degrees "+maxTurn+" shift "+maxShift);
            clear();next();
        }
        return;
    }
    if(stage==2){
        if(age==1){
            fill(-5,0,-16,5,4,16,Blocks.AIR);
            fill(-1,0,-4,-1,4,5,Blocks.STONE);
            teleport(.5,1.5,180,0);spawn(0,Hunter.Phase.HUNT);
            h.moveTo(.5,Y+1,.5,0,0);call(h,"fit",Vec3.ZERO,Direction.WEST);
            field(h,"nextLeap",999);
        }
        if(age==22){
            check(h.getY()<Y+.1&&h.side()==Direction.DOWN,"disengages wall at melee range");
            clear();next();
        }
        return;
    }
    if(stage==3){
        if(age==1){
            teleport(.5,9.5,180,0);spawn(-5,Hunter.Phase.STALK);field(h,"nextChoice",999);field(h,"nextCover",999);
        }
        if(age==6||age==17||age==29)check(h.hurt(p.damageSources().playerAttack(p),1f),"hurt accepted "+age);
        if(age==40){
            check(hurtPitch.size()>=2&&hurtPitch.stream().allMatch(q->q>=.81f&&q<=1.04f),"hurt pitches "+hurtPitch);
            clear();next();
        }
        return;
    }
    if(stage==4){
        if(age==1){
            // A four-high slot is tall enough for a standing sprint but used to
            // offer a false ceiling ambush. Leave the normal style roll enabled.
            fill(-5,0,-21,5,4,21,Blocks.DEEPSLATE);
            fill(0,0,-20,0,3,20,Blocks.AIR);
            teleport(.5,16.5,180,0);spawn(-17,Hunter.Phase.HUNT);
            field(h,"styleUntil",0);field(h,"attackAt",999);field(h,"nextLeap",999);
            check(!(boolean)call(h,"canAmbush"),"no overhead ambush in a narrow slot");
            lowSteps=0;
        }
        if(h.side()!=Direction.DOWN||field(h,"ambush")!=null)lowSteps++;
        if(h.distanceTo(p)<3||age>=210){
            check(lowSteps==0&&h.distanceTo(p)<3,"direct floor pursuit in tall slot "+age+"t, mounted "+lowSteps+"t");
            clear();next();
        }
        return;
    }
    if(stage==5){
        if(age==1){
            fill(-5,0,-21,5,4,21,Blocks.STONE);
            fill(0,0,-19,0,1,-6,Blocks.AIR);
            fill(0,0,-6,4,1,-6,Blocks.AIR);
            fill(4,0,-6,4,1,1,Blocks.AIR);
            fill(-2,0,1,4,1,1,Blocks.AIR);
            fill(-2,0,1,-2,1,10,Blocks.AIR);
            teleport(.5,-9.5,180,0);spawn(-18,Hunter.Phase.HUNT);
            field(h,"styleUntil",0);field(h,"attackAt",999);field(h,"nextLeap",999);
            lowSteps=0;
        }
        // Move the Survival player through four blind elbows. The last-known
        // position is never injected after first contact.
        if(age>1&&age<=61){
            double d=age*.5;
            if(d<=4)teleport(.5,-9.5+d,180,0);
            else if(d<=8)teleport(.5+d-4,-5.5,180,0);
            else if(d<=15)teleport(4.5,-5.5+d-8,180,0);
            else if(d<=21)teleport(4.5-d+15,1.5,180,0);
            else teleport(-1.5,1.5+Math.min(8,d-21),180,0);
        }
        if(h.side()!=Direction.DOWN)lowSteps++;
        if(age%40==0)watch();
        if(h.distanceTo(p)<3||age>=258){
            check(h.gazeId()==p.getId()&&h.distanceTo(p)<3&&lowSteps==0,
                "moving target in a 1x2 switchback "+age+"t, mounted "+lowSteps+"t");
            clear();finish(null);
        }
    }
 }
 // Exercise the decision to breach during a hunt. A static Surface path
 // alone does not test what happens when the player places the last block.
 static final String[] passages={"left","right","two high","corner","dead end","opens after one hit"};
 static boolean usedSide,startedBlow,openedSide;
 static void passageTrial()throws Exception{
    int side=stage==0?-1:1;
    if(age==1){
        if(stage==0){
            l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(true,l.getServer());
            fill(-5,-1,-10,5,4,10,Blocks.BEDROCK);
            fill(-3,0,-9,3,2,-1,Blocks.AIR);
        }
        fill(-3,0,0,3,2,9,Blocks.BEDROCK);
        fill(0,0,0,0,1,8,Blocks.AIR);
        if(stage==3){
            fill(2,0,0,2,0,3,Blocks.AIR);
            fill(1,0,3,1,0,3,Blocks.AIR);
        }else{
            fill(side,0,0,side,stage==2?1:0,0,Blocks.AIR);
            if(stage!=4)fill(side,0,1,side,1,stage==2?1:3,Blocks.AIR);
            if(stage==5)fill(side,0,0,side,0,0,Blocks.STONE);
        }
        usedSide=startedBlow=openedSide=false;
        teleport(.5,5.5f,180,0);
        spawn(-6,Hunter.Phase.HUNT);
    }
    if(age==6)for(int y=0;y<2;y++){
        var pos=at(0,y,0);
        var snap=net.neoforged.neoforge.common.util.BlockSnapshot.create(l.dimension(),l,pos);
        l.setBlock(pos,Blocks.COBBLESTONE.defaultBlockState(),18);
        call(Encounter.class,"place",new net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent(snap,Blocks.STONE.defaultBlockState(),p));
    }
    if(age<=6)return;
    startedBlow|=h.action()==Hunter.POUND;
    usedSide|=h.blockPosition().getZ()==0&&h.blockPosition().getX()!=0;
    if(stage==5&&!openedSide&&(int)field(h,"strikes")>=1){
        openedSide=p.gameMode.destroyBlock(at(side,0,0));
    }
    if(h.getZ()>=2.2||age>=255){
        boolean intact=l.getBlockState(at(0,0,0)).is(Blocks.COBBLESTONE)&&
                       l.getBlockState(at(0,1,0)).is(Blocks.COBBLESTONE);
        boolean correct=stage==4?startedBlow&&!intact&&!usedSide:
            usedSide&&intact&&(stage==5?openedSide:!startedBlow);
        check(h.getZ()>=2.2&&correct,"barricade "+passages[stage]+" at "+age+
              " ticks, side="+usedSide+", intact="+intact+", swung="+startedBlow);
        clear();next();
        if(stage==passages.length)finish(null);
    }
 }
 static void pursuitTrial()throws Exception{
    if(stage==0){
        if(age==1){
            hall();p.setGameMode(GameType.SPECTATOR);teleport(.5,7.5,180,0);
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-6.5,0,0);l.addFreshEntity(h);
        }
        if(age==5){field(h,"noPrey",190);h.tickCount=6050;}
        if(age==20){
            check(h.isAlive()&&h.phase()==Hunter.Phase.STALK,"summon waits in spectator beyond old lifetime");
            p.setGameMode(GameType.SURVIVAL);
        }
        if(age==52){
            check(field(h,"prey")==p&&h.gazeId()==p.getId(),"acquires survival player without /summon target");
            call(h,"stage",Hunter.Phase.HUNT);field(h,"phaseAge",2450);
        }
        if(age==57){
            check(h.phase()==Hunter.Phase.HUNT,"pursuit survives old hunt and lifetime limits");
            call(h,"fit",new Vec3(0,-.3,0),Direction.DOWN);
            check(h.body()!=Hunter.LOW,"downward contact cannot initiate crawl");
            clear();teleport(.5,7.5,180,0);spawn(-5,Hunter.Phase.HUNT);
            call(h,"stage",Hunter.Phase.FLEE);field(h,"phaseAge",89);
        }
        if(age==62){
            check(h.isAlive(),"retreat cannot vanish in full view");
            clear();spawn(-5,Hunter.Phase.HUNT);
            fill(-5,0,0,5,4,0,Blocks.STONE);call(h,"stage",Hunter.Phase.FLEE);
        }
        if(age==125){
            check(h.isAlive()&&h.phase()==Hunter.Phase.FLEE,"hidden retreat still listening at three seconds");
            field(h,"phaseAge",239);field(h,"hiddenTicks",232);call(h,"customServerAiStep");
            check(h.isRemoved(),"unseen natural retreat cleans up after grace");
            clear();teleport(.5,9.5,180,0);
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-7.5,0,0);l.addFreshEntity(h);
            // Detection is sampled manually. An idle patrol would cross
            // the 32-block threshold in the middle of the long-range test.
            h.setNoAi(true);
        }
        // At zero suspicion, a standing target inside 32 blocks is obvious
        // on the first clear view. A distant silhouette needs a second scan.
        if(age==130){
            check(!(boolean)call(h,"recognizes",p,0d),"stone hides a standing player at 17 blocks");
            fill(-5,0,0,5,4,0,Blocks.AIR);
            check((boolean)call(h,"recognizes",p,0d),"immediate recognition in the open at 17 blocks");
            fill(-5,0,0,5,4,0,Blocks.STONE);
            teleport(.5,18.5,180,0);h.moveTo(.5,Y,-17.5,0,0);
        }
        if(age==136||age==144||age==152||age==160||age==168){
            if(age==144)fill(-5,0,0,5,4,0,Blocks.AIR);
            check((boolean)call(h,"recognizes",p,0d)==(age>=152),
                "sustained exposure after cover at 36 blocks, sample "+age);
        }
        // Interrupt while the previous exposure would still count.
        if(age==171){
            check(Math.abs(h.distanceTo(p)-36)<.1,"exposure check stays at 36 blocks");
            fill(-5,0,0,5,4,0,Blocks.STONE);
            check(!(boolean)call(h,"recognizes",p,0d),"stone immediately conceals the target");
            fill(-5,0,0,5,4,0,Blocks.AIR);
            check(!(boolean)call(h,"recognizes",p,0d),"a new glimpse cannot reuse exposure through stone");
        }
        if(age==179)check((boolean)call(h,"recognizes",p,0d),"clear second view restores recognition");
        if(age==187){
            clear();teleport(.5,9.5,0,0);spawn(-5,Hunter.Phase.STALK);
            field(h,"nextChoice",999);field(h,"nextCover",999);field(h,"nextSense",999);
            field(h,"watchFor",360);field(h,"observing",335);
        }
        if(age==210){
            check(h.phase()==Hunter.Phase.STALK&&h.getTarget()==null,"an exposed back cannot skip the configured stalking minimum");
            fill(-5,0,0,5,4,0,Blocks.STONE);
        }
        if(age==216){
            check(h.phase()==Hunter.Phase.STALK&&(int)field(h,"openingTicks")==0,"solid cover interrupts an ambush");
            fill(-5,0,0,5,4,0,Blocks.AIR);
        }
        if(age==249)check(h.phase()==Hunter.Phase.STALK,"a brief opening after cover does not trigger an ambush");
        if(age>=249&&chargeAt==0&&h.phase()==Hunter.Phase.ROAR){
            chargeAt=age;
            check(age>=289,"the quarry must leave its back exposed long enough after cover");
            Object voice=field(h,"calls");
            int until=(int)field(voice,"end");
            check(until>h.tickCount+50&&(int)field(voice,"priority")>=3&&
                (int)field(h,"voiceBusy")>=until,"opening scream has time to finish");
            check(!(boolean)call(h,"hasRunway",2.4d)&&(boolean)call(h,"hasRunway",12d),
                "repeat screams wait for pursuit distance outside melee");
            clear();teleport(.5,9.5,180,0);
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-5.5,0,0);l.addFreshEntity(h);
            check(h.hurt(p.damageSources().playerAttack(p),2),"player provokes an unassigned hunter");
        }
        if(chargeAt>0&&age==chargeAt+4){
            check(field(h,"prey")==p&&h.phase()==Hunter.Phase.ROAR,"hunter challenges its attacker before the next scan");
            clear();
            // Staggered opposite pillars, with an unbroken dry path underneath.
            fill(-2,0,-6,2,4,6,Blocks.AIR);
            for(int z=-5;z<=5;z++){
                int x=z%2==0?1:-1;
                fill(x,0,z,x,3,z,Blocks.STONE);
            }
            var route=new Surface(l).find(at(0,1,-5),at(0,1,5),false,256);
            boolean supported=route.reached();
            Direction previous=Direction.WEST;
            for(var step:route.steps()){
                if(previous.getAxis().isHorizontal()&&step.face()==previous.getOpposite())supported=false;
                previous=step.face();
            }
            check(supported,"staggered pillars do not flip the body between opposite walls");
            clear();next();
        }
        return;
    }
    if(stage==1){
        if(age==1){
            // A winding seam with four right angle bends and a low throat.
            fill(-5,0,-12,5,4,12,Blocks.STONE);
            fill(0,0,-10,0,3,-6,Blocks.AIR);fill(0,0,-6,3,1,-6,Blocks.AIR);
            fill(3,0,-6,3,1,-2,Blocks.AIR);fill(-2,0,-2,3,0,-2,Blocks.AIR);
            fill(-2,0,-1,-2,1,5,Blocks.AIR);fill(-2,0,5,1,3,8,Blocks.AIR);
            teleport(-1.5,6.5,180,0);
            var route=new Surface(l).find(at(0,0,-10),at(-2,0,6),false,256);
            check(route.reached()&&route.steps().stream().allMatch(q->q.face()==Direction.DOWN),"route around four bends through mixed heights in "+route.expanded()+" cells");
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-9.5,0,0);l.addFreshEntity(h);
            lowSteps=0;stopped=0;
        }
        if(age==5){
            var hit=new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(l,at(-2,0,6),Blocks.STONE.defaultBlockState(),p);
            call(Encounter.class,"dig",hit);
        }
        if(age==20){
            check(field(h,"prey")==p&&!(boolean)call(h,"see",p),"heard player through bend before sight");
            call(h,"stage",Hunter.Phase.HUNT);field(h,"styleUntil",9999);
            field(h,"attackAt",9999);field(h,"nextLeap",9999);
        }
        if(age>20){
            if(h.body()==Hunter.LOW)lowSteps++;
            if(h.body()==Hunter.BENT)stopped++;
            if(age%20==0)watch();
            if(h.getZ()>4||age==255){
                check(lowSteps>0&&stopped>0,"both crouch and crawl used only along covered path");
                check(h.isAlive()&&h.getZ()>4&&h.phase()==Hunter.Phase.HUNT,"tracked through winding passage in "+(age-20)+" ticks");
                clear();fill(-5,0,-12,5,4,12,Blocks.AIR);next();
            }
        }
        return;
    }
    if(stage==2){
        if(age==1){
            // Chase around offset rock spurs while the player changes direction.
            fill(-5,0,-12,5,7,13,Blocks.AIR);fill(-5,8,-12,5,8,13,Blocks.STONE);
            fill(-5,0,-3,0,7,-2,Blocks.STONE);fill(-5,0,-2,1,7,-2,Blocks.STONE);
            fill(0,0,3,5,7,4,Blocks.STONE);fill(-1,0,3,5,7,3,Blocks.STONE);
            fill(-5,0,0,5,0,1,Blocks.STONE);
            teleport(2.5,-4.5,180,0);
            spawn(-11,Hunter.Phase.HUNT);field(h,"attackAt",999);field(h,"nextLeap",999);
            lowSteps=0;
        }
        if(age==5)teleport(2.5,-1.5,180,0);
        if(age==10)p.connection.teleport(2.5,Y+1,.5,180,0);
        if(age==15)p.connection.teleport(.5,Y+1,1.5,180,0);
        if(age==20)teleport(-1.5,2.5,180,0);
        if(age==25)teleport(-2.5,4.5,180,0);
        if(age==30)teleport(-2.5,6.5,180,0);
        if(age==35)teleport(-.5,7.5,180,0);
        if(age==40)teleport(.5,9.5,180,0);
        if(h.body()==Hunter.LOW||h.entry()!=0||h.side()!=Direction.DOWN)lowSteps++;
        if(age%20==0){
            watch();
            note("Bend "+bendPass+" player="+p.position()+" last="+field(h,"lastKnown")+" exit="+field(h,"exit"));
        }
        if(h.getZ()>7||age==160){
            check(h.getZ()>7&&h.gazeId()==p.getId(),"reacquired moving target across stepped S bend in "+age+" ticks");
            check(lowSteps==0,"no tunnel or climb over open bend, low frames "+lowSteps);
            clear();fill(-5,0,-12,5,7,13,Blocks.AIR);
            if(++bendPass>=6)stage=13;
            age=0;
        }
    }
 }
 static void hall(){
    Random r=new Random(61);
    for(int x=-6;x<=6;x++)for(int y=-1;y<=5;y++)for(int z=-24;z<=24;z++){
        if(y!=-1&&y!=5&&Math.abs(x)!=6&&Math.abs(z)!=24)continue;
        Block b=switch(r.nextInt(6)){case 0->Blocks.TUFF;case 1->Blocks.COBBLED_DEEPSLATE;case 2->Blocks.ANDESITE;default->Blocks.DEEPSLATE;};
        l.setBlock(at(x,y,z),b.defaultBlockState(),18);
    }
    for(int side:new int[]{-1,1}){
        for(int z=-21;z<22;z+=4){
            int a=side*(4+r.nextInt(2));fill(a,0,z,a,r.nextInt(3),z+1,Blocks.TUFF);
            fill(a,4,z,a,4,z+1,Blocks.DEEPSLATE);
        }
        fill(side*3,0,3,side*3,0,3,Blocks.TORCH);
        fill(side*3,0,-2,side*3,0,-2,Blocks.TORCH);
    }
 }
 void server(ServerTickEvent.Post e){
    if(!ready||done||e.getServer().getPlayerList().getPlayers().isEmpty())return;
    try{
    p=e.getServer().getPlayerList().getPlayers().getFirst();l=p.serverLevel();
    // A new server player gets 60 ticks of spawn protection. A short
    // counter or tunnel bite can otherwise land during that grace period.
    if(stage==0&&p.tickCount<65&&(Boolean.getBoolean("vorax.playTrial")||
        Boolean.getBoolean("vorax.strikeTrial")||Boolean.getBoolean("vorax.duelTrial")))return;
    if(stage==0&&age==0){
        checkRegistries();
        if(Boolean.getBoolean("vorax.registryTrial")){finish(null);return;}
        if(Boolean.getBoolean("vorax.routeTrial")){
            RouteChecks.run(l);
            finish(null);
            return;
        }
    }
    if(Boolean.getBoolean("vorax.encounterTrial")){EncounterChecks.tick();return;}
    if(Boolean.getBoolean("vorax.duelTrial")){EncounterChecks.duel();return;}
    if(Boolean.getBoolean("vorax.playTrial")){EncounterChecks.play();return;}
    if(Boolean.getBoolean("vorax.watchTrial")){WatchChecks.tick();return;}
    if(Boolean.getBoolean("vorax.perceptionTrial")){PerceptionChecks.tick();return;}
    if(Boolean.getBoolean("vorax.stealthTrial")){StealthChecks.tick();return;}
    if(Boolean.getBoolean("vorax.cornerTrial")){CornerChecks.tick();return;}
    // The patient stalk in pursuitTrial cannot open before tick 289.
    int timeout=stage==0&&Boolean.getBoolean("vorax.pursuitTrial")?420:
        stage==4||stage==0&&Boolean.getBoolean("vorax.caveTrial")?365:265;
    if(++age>timeout){if(h!=null)watch();throw new IllegalStateException("timeout "+stage);}
    if(Boolean.getBoolean("vorax.poses")){
        if(stage==0){
            hall();
            if(Boolean.getBoolean("vorax.headTrial"))HeadContactChecks.prepare();
            else{
                teleport(.5,-.75f,0,0);
                fill(-5,0,-5,5,4,-5,Blocks.DEEPSLATE);
                for(int k=1;k<=3;k++)fill(-4,4-k,k*4-1,4,4,k*4+1,Blocks.DEEPSLATE);
            }
            stage=99;
        }
        return;
    }
    if(Boolean.getBoolean("vorax.passageTrial")){passageTrial();return;}
    if(Boolean.getBoolean("vorax.caveTrial")){caveTrial();return;}
    if(slideTest){slideTrial();return;}
    if(limbTest&&(stage==0||stage>=41)){limbTrial();return;}
    if(limbTest&&stage==15){finishLimbs();return;}
    if(Boolean.getBoolean("vorax.pursuitTrial")&&stage<13){pursuitTrial();return;}
    if(unforced||Boolean.getBoolean("vorax.fieldTrial")){fieldTrial();return;}
    if(Boolean.getBoolean("vorax.boundTrial")&&stage==0){stage=36;hall();}
    if(Boolean.getBoolean("vorax.strikeTrial")&&stage==0){stage=27;age=1;hall();armor(true);}
    if(Boolean.getBoolean("vorax.combatTrial")&&stage==0){stage=32;hall();}
    if(Boolean.getBoolean("vorax.feedTrial")&&stage==0){stage=30;hall();}
    if(Boolean.getBoolean("vorax.wrapTrial")&&stage==0){stage=13;hall();}
    if(Boolean.getBoolean("vorax.warpTrial")&&stage==0){stage=14;hall();}
    if(Boolean.getBoolean("vorax.stareTrial")&&stage==0){stage=20;hall();}
    if(stage>=20&&age%10==0&&h!=null)note("Contact "+stage+" t="+age+" gap="+h.distanceTo(p)+" eyes="+field(h,"eyeTicks")+" hits="+field(h,"hits")+" "+h.position()+" "+h.report());
    switch(stage){
    case 0:{
        hall();teleport(.5,3.85,180,3);next();break;
    }
    case 1:{
        if(age==12){
            // Daylight propagation in a freshly built chamber can take several ticks.
            if(!(boolean)call(Encounter.class,"underground",p)){
                if(++scans>180)throw new IllegalStateException("chamber lighting did not settle at "+p.position());
                age--;break;
            }
            Object encounter=call(Encounter.class,"of",l);
            l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,e.getServer());
            e.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4),"vorax omen");
            Map clocks=(Map)field(encounter,"clocks");Object c=clocks.get(p.getUUID());
            if(c==null)throw new IllegalStateException("omen failed at "+p.position());
            call(encounter,"advance",l);
            check((int)field(c,"warnings")==1,"one warning, including a same-tick arrival");
            for(int i=0;i<16&&((Set)field(encounter,"active")).isEmpty();i++)call(encounter,"advance",l);
            check((int)field(c,"warnings")==1,"no repeated warning during delay or placement retries");
            Set active=(Set)field(encounter,"active");
            check(active.size()==1,"one dark connected spawn");
            if(!active.isEmpty())h=(Hunter)active.iterator().next();
            l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,e.getServer());
        }
        if(age==39){
            check(h!=null&&h.phase()==Hunter.Phase.STALK&&h.distanceTo(p)>7,"stalk before pursuit");
            clear();spawn(0,Hunter.Phase.STALK);h.setNoAi(true);h.setYRot(0);field(h,"hesitate",9999);field(h,"nextChoice",9999);next();
        }break;
    }
    case 2:{
        if(age==10){teleport(3.42,3.42,135,-8);}
        if(age==17)shot="profile";
        if(age==18){teleport(.5,4.32,180,-7);}
        if(age==25)shot="watch";
        // The pose trial has no armour. Give the player enough distance
        // to observe the roar and transition before the next fixture.
        if(age==28){teleport(.5,13.5,180,0);h.setNoAi(false);call(h,"stage",Hunter.Phase.ROAR);check(h.action()==Hunter.ROARING,"roar animation triggered");}
        if(age==41)shot="roar";
        if(age==51){
            check(h.phase()==Hunter.Phase.HUNT,"roar to hunt");
            clear();teleport(.5,8.5f,180,5);spawn(-8,Hunter.Phase.HUNT);
            var fake=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l);fake.setPos(.5,Y,-3.5);
            note("Factory player eligible "+call(h,"valid",fake)+" alive "+fake.isAlive()+" creative "+fake.isCreative()+" removed "+fake.isRemoved());
            var f=new ServerPlayer(l.getServer(),l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"SecondCaver"),ClientInformation.createDefault());
            f.setPos(.5,Y,-3.5);
            if(stealth()){
                check((boolean)call(Class.forName("io.github.lexlavelock.vorax.Awareness"),"integrated"),"native HnS stealth enabled");
                meter(f,0);call(h,"choose",l,List.of(p,f));
                check(!(boolean)call(h,"see",f)&&h.getTarget()==p,"hidden nearer player keeps stealth");
                meter(f,72);call(h,"choose",l,List.of(p,f));
                check(!(boolean)call(h,"see",f)&&h.getTarget()==p,"HnS suspicion alone cannot trigger attack");
                meter(f,100);
            }
            note("Second player eligible "+call(h,"valid",f)+" visible "+call(h,"see",f)+" ranges "+h.distanceTo(p)+" / "+h.distanceTo(f));
            call(h,"choose",l,List.of(p,f));
            note("Chosen "+h.report()+" vanilla target "+(h.getTarget()==f));
            check(field(h,"prey")==f&&h.getTarget()==f&&h.gazeId()==f.getId(),"retarget and move gaze to closer reachable second player");
            clear();fill(-1,0,-10,-1,3,6,Blocks.STONE);fill(1,0,-10,1,3,6,Blocks.STONE);
            fill(0,2,-10,0,3,6,Blocks.STONE);fill(0,1,-2,0,1,1,Blocks.STONE);
            spawn(-8,Hunter.Phase.HUNT);next();
        }break;
    }
    case 3:{
        if(h.body()==Hunter.BENT&&h.hands()==3)bent=true;
        int mark=(int)call(h,"pullMark");
        if(mark!=0){
            int type=(mark&4)!=0?Hunter.LOW:Hunter.BENT;
            double ph=(double)call(Class.forName("io.github.lexlavelock.vorax.TunnelPull"),"cycle",mark,h.position());
            int side=ph<.5?0:1;
            double step=h.getZ()-lastDrawZ;
            if(lastMark==mark&&step>.003){
                if(side!=lastLoad)strokes[type]++;
                slowest[type]=Math.min(slowest[type],step);
                fastest[type]=Math.max(fastest[type],step);
            }
            lastLoad=side;
        }
        lastDrawZ=h.getZ();lastMark=mark;
        if(h.body()==Hunter.LOW&&h.getZ()>-2.1&&h.getZ()<2)low=true;
        if(age%25==0)watch();
        if(age==29)shot="crawl";
        if(age==36)shot="tunnel";
        if(age==39)shot="brace";
        if(h.getZ()>5||age>178){
            if(stealth()&&!clearLane){
                // The low section can hide the first few pulls from a client
                // with EntityCulling. Keep that mixed trial's measurements,
                // then give the camera an unobstructed two-high pass too.
                check(h.getZ()>5&&low&&bent,"mixed passage exit before second approach");
                note("Mixed passage support samples "+padCount[Hunter.BENT]+" / "+padCount[Hunter.LOW]);
                clear();fill(0,1,-2,0,1,1,Blocks.AIR);
                spawn(-8,Hunter.Phase.HUNT);clearLane=true;age=0;lastMark=0;break;
            }
            note("Offscreen tunnel renders "+offscreen);
            for(int type:new int[]{Hunter.BENT,Hunter.LOW}){
                check(strokes[type]>=2&&fastest[type]>slowest[type]*2.0,"alternating pulls height "+(3-type)+" changes "+strokes[type]+" steps "+slowest[type]+" to "+fastest[type]);
                check(padCount[type]>=2&&padError[type]<.035,"Palm support height "+(3-type)+" samples "+padCount[type]+" peak "+padError[type]);
            }
            check(bent,"two block crouch between both walls");check(low,"one block crawl");check(h.getZ()>5,"cleared low tunnel");
            clear();fill(0,1,-2,0,1,1,Blocks.AIR);spawn(-4,Hunter.Phase.HUNT);next();
        }break;
    }
    case 4:{
        if(age==3){
            var ctx=call(Encounter.class,"of",l);
            for(int z=0;z<2;z++)for(int y=0;y<2;y++){
                var q=at(0,y,z);
                var snap=net.neoforged.neoforge.common.util.BlockSnapshot.create(l.dimension(),l,q);
                l.setBlock(q,Blocks.COBBLESTONE.defaultBlockState(),18);
                call(Encounter.class,"place",new net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent(snap,Blocks.STONE.defaultBlockState(),p));
            }
            note("Recorded barricades "+field(ctx,"plugs"));
        }
        if(age%25==0||removedAt>0&&age%5==0)watch();
        if((int)field(h,"strikes")==1&&first==0)first=age;
        if((int)field(h,"strikes")==2&&second==0)second=age;
        if((int)field(h,"strikes")==3&&third==0)third=age;
        if(l.getBlockState(at(0,0,0)).isAir()&&age>3&&fourth==0){
            fourth=age;check(l.getBlockState(at(0,1,0)).is(Blocks.COBBLESTONE)&&l.getBlockState(at(0,0,1)).is(Blocks.COBBLESTONE),"only one block removed");
        }
        if(age>3&&!l.getBlockState(at(0,0,1)).isAir()&&(int)field(h,"breachCries")!=0)
            throw new AssertionError("premature scream through a closed second plug");
        if(age>3&&l.getBlockState(at(0,0,1)).isAir()&&removedAt==0)removedAt=age;
        boolean loud=(boolean)field(h,"loudBreach");
        if(age>360||(int)field(h,"breachCries")==1||!loud&&removedAt>0&&h.getZ()>2.2){
            check(removedAt>0&&age>=removedAt+4&&h.getZ()>=1.62&&h.getZ()<=2.5,
                "crossed the far lip after the last break, removed "+removedAt+" crossing "+age+" z "+h.getZ());
            if(loud){
                check((int)field(h,"breachCries")==1&&h.action()==Hunter.ROARING&&h.gazeId()==p.getId(),"loud breach faces the player");
                Object voice=field(h,"calls");
                check((int)field(h,"blockedUntil")-h.tickCount>=63&&
                    field(voice,"previous").equals(field(Hunter.class,"BREACH_CUE"))&&
                    (int)field(voice,"end")-h.tickCount>=126&&(int)field(h,"voiceBusy")>=(int)field(voice,"end"),
                    "extended breach posture and six second voice reservation");
            }else check((int)field(h,"breachCries")==0&&h.action()!=Hunter.ROARING,"quiet breach keeps moving");
            check((int)field(h,"frustrations")== (loud?1:0),"one decision across consecutive plugs");
            Class<?> fx=Class.forName("io.github.lexlavelock.vorax.Tremor");
            int hits=(int)field(fx,"impulses"),fronts=(int)field(fx,"sprays"),chips=(int)field(fx,"chips");
            check(hits==8&&fronts==4&&chips>=70,"debris from exposed player face only "+hits+" impacts, "+fronts+" sprays, "+chips+" chips");
            float kick=(float)field(fx,"peakKick"),tremor=(float)field(fx,"peakVoice");
            check(kick>.18&&kick<=1.66&&(!loud||tremor>.005)&&tremor<.4,"impact and vocal camera degrees "+kick+" / "+tremor);
            check((float)call(fx,"fade",2.0,18f)==1f&&(float)call(fx,"fade",11.0,18f)<.5f&&(float)call(fx,"fade",19.0,18f)==0f&&(float)call(fx,"fade",25.0,24f)==0f,"distance falloff and zero shake outside radius");
            check(first>0&&second-first==21&&third-second==21&&fourth-third==21,"four hits at "+first+", "+second+", "+third+", "+fourth);
            check(l.getBlockState(at(0,0,1)).isAir(),"second barricade requires new strikes");
            clear();fill(-1,0,-10,1,3,6,Blocks.AIR);
            teleport(.5,.5,180,5);fill(-2,-3,-2,2,-3,2,Blocks.STONE);fill(-2,-2,-2,2,-1,2,Blocks.WATER);next();
        }break;
    }
    case 5:{
        if(age==4){spawn(-6,Hunter.Phase.HUNT);field(h,"patience",280);}
        if(h!=null){
            bank|=h.phase()==Hunter.Phase.BANK;wet|=h.isInWater()||l.containsAnyLiquid(h.getBoundingBox());
            far=Math.max(far,Math.abs(h.getX()-.5));
            if(age%22==0)watch();
            if(age>100||h.phase()==Hunter.Phase.FLEE){
                check(bank&&!wet&&far>1,"tracked dry shore, lateral motion "+far);check(h.phase()==Hunter.Phase.FLEE,"angry water timeout");
                clear();fill(-2,-2,-2,2,-1,2,Blocks.DEEPSLATE);teleport(.5,6.5,180,-15);
                fill(-2,0,-7,-2,4,4,Blocks.STONE);next();
            }
        }break;
    }
    case 6:{
        if(age<6)break;
        if(age==6){
            spawn(-6,Hunter.Phase.HUNT);
            // Track the whole climb and landing without letting the player
            // die between this check and the independent throw scenarios.
            field(h,"attackAt",9999);
            field(h,"cling",true);field(h,"ambush",call(h,"highRoute"));
            note("Climbing goal "+field(h,"ambush"));
        }
        if(age==10)note("Next "+field(h,"goal")+" path "+field(h,"path"));
        if(age%15==0)watch();
        if(h.side().getAxis().isHorizontal()&&h.getY()>Y+1){if(!wall)shot="wall";wall=true;}
        if(h.side()==Direction.UP&&h.getY()>Y+3.8){if(!ceiling)shot="ceiling";ceiling=true;}
        if(age>82){
            check(wall&&ceiling,"wall to ceiling transition");
            clear();fill(-2,0,-7,-2,4,4,Blocks.AIR);fill(-3,0,4,3,3,4,Blocks.STONE);
            teleport(.5,2.4,180,0);p.setHealth(20);p.invulnerableTime=0;
            spawn(0,Hunter.Phase.HUNT);
            field(h,"attackAt",9999);((net.neoforged.neoforge.common.ModConfigSpec.IntValue)field(Vorax.class,"GRABS")).set(100);next();
        }break;
    }
    case 7:{
        if(age==6)exerciseCast(0);
        held|=h.action()==Hunter.HOLD;
        if(p.getHealth()<20&&p.hasEffect((net.minecraft.core.Holder)field(Vorax.class,"STUN")))stun=true;
        if(ModList.get().isLoaded("ragdollified"))rag|=(boolean)call(Class.forName("com.raiiiden.ragdollified.api.RagdollifiedServerApi"),"isLiveRagdoll",p.getId());
        if(age%10==0)note("throw t="+age+" "+p.position()+" HP "+p.getHealth()+" action "+h.action());
        if(age>78||wallTick>0&&age>=wallTick+24){
            check(held&&stun,"grab and impact stun");check(wallHits==1&&Math.abs(wallDamage-18)<.01,"single 18 damage impact");
            if(ModList.get().isLoaded("ragdollified"))check(rag&&!(boolean)call(Class.forName("com.raiiiden.ragdollified.api.RagdollifiedServerApi"),"isLiveRagdoll",p.getId()),"Ragdollified live and released");
            check(!p.hasEffect((net.minecraft.core.Holder)field(Vorax.class,"STUN")),"stun ends by tick "+(age-wallTick)+" after impact");clear();
            long[] times=new long[120];int most=0;
            for(int j=0;j<times.length;j++){
                long begin=System.nanoTime();var route=new Surface(l).find(at(0,0,-13),at(0,0,8),j%2==0,256);
                times[j]=System.nanoTime()-begin;most=Math.max(route.expanded(),most);
            }
            Arrays.sort(times);check(most<=256,"search bound "+most+" cells, median "+times[60]/1000+" us, p95 "+times[114]/1000+" us");
            fill(-3,0,3,3,3,3,Blocks.AIR);
            teleport(.5,2.4,180,0);p.setHealth(20);p.invulnerableTime=0;next();
        }break;
    }
    case 8:{
        // Separate the two throws by the normal cooldown and allow physics recovery to finish.
        if(age==151){
            // The lateral rays can find side walls too. Clear the entire forward arc.
            fill(-6,0,1,6,4,10,Blocks.AIR);
            teleport(.5,2.4,180,0);p.setHealth(20);p.invulnerableTime=0;
        }
        if(age==157){
            spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);
        }
        if(age<157)break;
        if(age==162)exerciseCast(1);
        if(age==184)check(p.getY()>Y+.75&&h.action()==Hunter.HOLD,"lift before throwing away");
        if(h.action()==Hunter.RELEASE){
            var map=(Map)field(Class.forName("io.github.lexlavelock.vorax.Impact"),"flying");
            Object flight=map.get(p.getUUID());
            if(flight!=null){
                var vel=(Vec3)field(flight,"velocity");
                if(vel.y>=0&&vel.horizontalDistanceSqr()>.3)outward=true;
            }
        }
        if(age%5==0)note("Ground t="+age+" player "+p.position()+" HP "+p.getHealth()+" action "+h.action()+" "+h.report());
        if(age==159){
            var q=at(4,0,1);
            var snap=net.neoforged.neoforge.common.util.BlockSnapshot.create(l.dimension(),l,q);
            l.setBlock(q,Blocks.STONE.defaultBlockState(),18);
            call(Encounter.class,"place",new net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent(snap,Blocks.STONE.defaultBlockState(),p));
            l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(false,e.getServer());
            check(!(boolean)call(h,"breakable",l,q,l.getBlockState(q)),"mobGriefing off protects placed stone");
            l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(true,e.getServer());
            check((boolean)call(h,"breakable",l,q,l.getBlockState(q)),"recent placed stone eligible");
            check(!(boolean)call(h,"breakable",l,at(0,-1,0),l.getBlockState(at(0,-1,0))),"natural stone protected");
            check(!(boolean)call(h,"breakable",l,q,Blocks.CHEST.defaultBlockState()),"block entity protected");
            l.setBlock(q,Blocks.AIR.defaultBlockState(),18);
        }
        if(age==223){
            check(outward,"outward launch with no wall in reach");
            check(groundHits==1&&groundDamage==wallDamage,"arc landing uses same damage as wall impact");
            clear();teleport(.5,6.5,180,0);p.setHealth(20);p.invulnerableTime=0;
            spawn(-4,Hunter.Phase.HUNT);next();
        }break;
    }
    case 9:{
        if(age==4){
            fill(-5,0,1,5,4,1,Blocks.DEEPSLATE);
            int expiry=20*((net.neoforged.neoforge.common.ModConfigSpec.IntValue)field(Vorax.class,"MEMORY")).get()-3;
            field(h,"lost",expiry);field(h,"lastEvidence",h.tickCount-expiry);
        }
        if(age==12){
            check(h.phase()==Hunter.Phase.FLEE,"lost trail ends hunt behind a solid barrier");
            field(h,"hiddenTicks",192);
        }
        if(age>=64){
            check(h.isRemoved(),"angry retreat ends encounter");clear();
            fill(-5,0,1,5,4,1,Blocks.AIR);teleport(.5,.5,180,0);
            fill(-2,-2,-2,2,-1,2,Blocks.WATER);next();
        }break;
    }
    case 10:{
        if(age==8)spawn(-5,Hunter.Phase.HUNT);
        if(age==16){
            check(h.phase()==Hunter.Phase.BANK,"switch to shoreline patrol");
            fill(-5,-1,-2,5,4,-2,Blocks.STONE);
        }
        if(age>=17&&age%10==0)watch();
        if(age==124){
            check(h.phase()==Hunter.Phase.FLEE,"lost sight at shore triggers early exit");
            clear();fill(-5,0,-2,5,4,-2,Blocks.AIR);fill(-2,-2,-2,2,-1,2,Blocks.WATER);next();
        }break;
    }
    case 11:{
        if(age==3)spawn(-6,Hunter.Phase.HUNT);
        if(age==11)teleport(.5,5.5,180,0);
        if(age==20){
            check(h.phase()==Hunter.Phase.HUNT,"resumes hunt on dry land");clear();
            fill(-2,-2,-2,2,-1,2,Blocks.DEEPSLATE);
            fill(6,0,1,6,4,10,Blocks.DEEPSLATE);fill(-6,0,1,-6,4,10,Blocks.DEEPSLATE);
            fill(3,0,2,3,0,2,Blocks.TORCH);fill(-3,0,3,-3,0,3,Blocks.TORCH);
            // An observer staring straight at the eyes would demand a
            // standoff and preempt both senses. Face the work instead.
            teleport(.5,13.5,0,2);next();
        }
        break;
    }
    case 12:{
        if(age==6){
            spawn(0,Hunter.Phase.STALK);field(h,"nextChoice",9999);
            field(h,"nextSense",h.tickCount+3);field(h,"watchFor",900);
        }
        if(age==14)check(h.action()==Hunter.SNIFF,"stationary prey prompts sniff");
        if(age==17)shot="sniff";
        if(age==55)fill(-5,0,5,5,4,5,Blocks.STONE);
        if(age==58){
            check(breaths==3,"three audible sniff events in one sense action ("+breaths+")");
            var hit=new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(l,at(2,0,9),Blocks.STONE.defaultBlockState(),p);
            call(Encounter.class,"dig",hit);field(h,"nextSense",h.tickCount);
        }
        if(age==64)check(h.action()==Hunter.LISTEN,"nearby digging prompts directional listening");
        if(age==66){fill(-5,0,5,5,4,5,Blocks.AIR);teleport(2.85,4.21,150,-9);h.setNoAi(true);}
        if(age==72)shot="listen";
        if(age==82){call(h,"sniff",new Object[]{null});}
        if(age==97)shot="snout";
        if(age==110){h.setNoAi(false);call(h,"stage",Hunter.Phase.ROAR);}
        if(age==121)shot="call";
        if(age==132){clear();next();}
        break;
    }
    case 13:case 14:{
        if(age==1){
            clear();fill(-3,0,-11,3,7,9,Blocks.AIR);fill(-3,8,-11,3,8,9,Blocks.STONE);
            fill(-3,-1,-11,3,-1,9,Blocks.DEEPSLATE);
            for(int i=1;i<=3;i++)fill(-3,i-1,i-3,3,i-1,9,Blocks.STONE);
            p.connection.teleport(.5,Y+3,6.5,180,15);p.setHealth(20);
            if(stage==14)teleport(.5,-8.5f,0,-14);
            highest=0;rampFrames=stopped=lowSteps=headFrames=0;maxLag=0;
        }
        if(age==6){
            spawn(-8,Hunter.Phase.HUNT);
            if(stage==14){
                h.moveTo(.5,Y+3,5.5,180,0);call(h,"fit",Vec3.ZERO,Direction.DOWN);
                field(h,"lastKnown",p.position());field(h,"cling",true);
            }
            field(h,"attackAt",999);field(h,"nextBound",999);
            before=h.position();
        }
        if(h!=null){
            // As in the gaze trials, hold the HnS meter at full sight for
            // the movement-only fixture. Native acquisition is tested in the field.
            meter(p,100);
            Vec3 delta=h.position().subtract(before);before=h.position();
            if(h.body()==Hunter.LOW||h.body()==Hunter.BENT||h.side()!=Direction.DOWN)lowSteps++;
            if(Math.abs(delta.y)>.04&&delta.horizontalDistance()>.04)rampFrames++;
            if(h.getZ()>-4&&h.getZ()<1.65&&delta.length()<.02)stopped++;
            highest=Math.max(highest,Math.abs(delta.y));
            if(age==25)shot=stage==13?"incline":"descent";
            boolean crossed=stage==13?h.getZ()>2.4&&h.getY()>Y+2.92:h.getZ()< -5.5&&h.getY()<Y+.08;
            if(crossed||age>70){
                note("Rise "+stage+" diagonal "+rampFrames+" peak "+highest+" stalled "+stopped+" "+h.position());
                check(rampFrames>=6&&stopped==0&&highest<.52&&crossed,
                    (stage==13?"ascending":"descending")+" three ledges continuously");
                check(lowSteps==0,"upright over open treads, low frames "+lowSteps);
                check(headFrames>0,"head trails vertical travel on stairs "+stage+" samples "+headFrames+" peak lag "+maxLag);
                clear();next();
                if(Boolean.getBoolean("vorax.warpTrial")){
                    if(++scans<6){age=0;stage=14;}else{
                        check(joints>100&&allGap<.125,"palm contact through repeated long corrections "+allGap);finish(null);
                    }
                    return;
                }
                if(stage==15&&Boolean.getBoolean("vorax.pursuitTrial")){finish(null);return;}
                if(stage==15&&Boolean.getBoolean("vorax.wrapTrial")){stage=26;fill(-5,0,-22,5,6,22,Blocks.AIR);fill(-5,5,-22,5,5,22,Blocks.STONE);}
            }
        }
        break;
    }
    case 15:case 16:case 17:{
        if(age==1){
            clear();fill(-4,0,-10,4,7,10,Blocks.AIR);fill(-5,5,-9,5,5,10,Blocks.STONE);
            fill(-1,0,-3,-1,4,1,Blocks.STONE);
            teleport(.5,4.5,180,-22);p.setHealth(20);p.invulnerableTime=0;coiled=sprung=grounded=false;
        }
        if(age==7){
            spawn(0,Hunter.Phase.HUNT);h.setPos(.5,Y+(stage==15?3:4),.5);
            call(h,"fit",Vec3.ZERO,stage==15?Direction.WEST:Direction.UP);
            field(h,"attackAt",999);field(h,"nextPlan",9999);
        }
        if(h!=null){
            if(h.action()==Hunter.COIL&&!coiled){coiled=true;if(stage==17)fill(-3,0,2,3,4,2,Blocks.STONE);}
            if(h.action()==Hunter.LEAP&&!sprung){sprung=true;flights++;shot=stage==15?"leap-wall":"leap-roof";}
            if(h.action()==Hunter.LAND&&h.getZ()>2.3&&h.getY()<Y+.1)grounded=true;
            if(age==40){
                if(stage==15)check(wallReach>1.15,"both arms reach ahead off wall "+wallReach);
                if(stage==16)check(roofReach>1.15,"both arms reach ahead off ceiling "+roofReach);
                if(stage==17)check(coiled&&!sprung&&(int)field(h,"leaps")==0,"late barricade cancels pounce before launch");
                else check(coiled&&sprung&&grounded&&(int)field(h,"leaps")==1,(stage==15?"wall":"ceiling")+" windup, targeted flight, dry landing");
                clear();next();
            }
        }
        break;
    }
    case 18:{
        if(age==1){
            fill(-4,0,-10,4,4,10,Blocks.AIR);fill(-2,-2,2,2,-1,6,Blocks.WATER);
            teleport(.5,4.5,180,-22);
        }
        if(age==8){
            spawn(0,Hunter.Phase.HUNT);h.setPos(.5,Y+4,.5);
            call(h,"fit",Vec3.ZERO,Direction.UP);field(h,"attackAt",999);
            var type=Class.forName("io.github.lexlavelock.vorax.Pounce");
            check(call(type,"find",h,new Vec3(.5,Y,4.5),Vec3.ZERO)==null,"leap planner refuses water");
            h.setPos(.5,Y,.5);call(h,"fit",Vec3.ZERO,Direction.DOWN);
            check(call(type,"spring",h,new Vec3(.5,Y,4.5))==null,"no standing leap toward a pool");
        }
        if(age==19){
            clear();fill(-2,-1,2,2,-1,6,Blocks.STONE);teleport(.5,5.5,180,0);
            var audio=Class.forName("io.github.lexlavelock.vorax.Stride");
            int feet=(int)field(audio,"feet"),hands=(int)field(audio,"hands"),pf=(int)field(audio,"presence"),vanilla=(int)field(audio,"vanilla");
            check(feet>2&&hands>2&&feet+hands==pf+vanilla,"contact events, feet "+feet+" hands "+hands+" vanilla "+vanilla+" Presence "+pf);
            check((int)field(audio,"cries")>=flights&&(int)field(audio,"airSounds")==0,"launch screams and no airborne footsteps");
            if(ModList.get().isLoaded("presencefootsteps")){
                check(pf>2,"Presence Footsteps material lookup and playback");
                check(pfChecked&&pfOff,"Presence automatic biped loop suppressed for Vorax only");
            }
            else check(vanilla>2&&pf==0,"vanilla block step fallback");
            int drops=(int)field(Class.forName("io.github.lexlavelock.vorax.ClientEffects"),"drips");
            check(ModList.get().isLoaded("simpleblood")?drops>0:drops==0,"client mouth drips with Simple Blood "+ModList.get().isLoaded("simpleblood")+" count "+drops);
            var type=Class.forName("io.github.lexlavelock.vorax.Clearance");
            long checked=(long)field(type,"measured"),hits=(long)field(type,"overlaps");
            check(checked>100&&hits==0,"rendered body contacts checked "+checked+", overlaps "+hits);
            spawn(0,Hunter.Phase.STALK);h.setNoAi(true);
            for(int high:new int[]{4,3,2,1,4}){
                fill(0,1,0,0,4,0,Blocks.AIR);fill(0,high,0,0,high,0,Blocks.STONE);
                call(h,"fit",Vec3.ZERO,Direction.DOWN);
                check(h.getBbHeight()>high-.26&&h.getBbHeight()<high&&l.noBlockCollision(h,h.getBoundingBox()),
                    "clearance "+high+" blocks, body "+h.getBbHeight()+" eye "+h.getEyeHeight());
            }
            fill(0,1,0,0,4,0,Blocks.AIR);
            clear();next();
        }
        break;
    }
    case 19:{
        if(age==1){p.setHealth(20);teleport(.5,2.1,180,0);}
        if(age==6){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(age==10)call(h,"beginStrike",Hunter.SWIPE);
        if(age==14){
            check(h.action()==Hunter.SWIPE&&p.getHealth()==20,"swipe telegraphs before damage");
            teleport(.5,7.5,180,0);
        }
        if(age==27){
            check(p.getHealth()==20,"dodging the swipe prevents its hit");
            clear();next();
        }
        break;
    }
    case 20:{
        if(age==1){
            fill(-5,0,-22,5,4,22,Blocks.AIR);fill(-5,-1,-22,5,-1,22,Blocks.DEEPSLATE);
            fill(-5,5,-22,5,5,22,Blocks.DEEPSLATE);fill(3,0,3,3,0,3,Blocks.TORCH);
            teleport(.5,18.5,180,-9);
        }
        if(age==6){
            spawn(0,Hunter.Phase.STALK);field(h,"watchFor",420);field(h,"nextSense",999);
            before=h.position();
        }
        if(age>=6){meter(p,100);if(age<55&&h.distanceTo(p)<11.5)throw new AssertionError("stalk radius violated");}
        if(age==15)check(h.phase()==Hunter.Phase.STALK,"fleeting eye contact is not a challenge");
        if(age==36){
            check(h.phase()==Hunter.Phase.STANDOFF&&h.getTarget()==null&&h.gazeId()==p.getId(),"sustained mutual gaze starts a noncombat standoff");
            first=(int)field(h,"watchFor")-(int)field(h,"observing");shot="standoff";
        }
        if(age==55){
            field(h,"rushOnBreak",false);
            check(h.position().distanceTo(before)<.15&&h.searches==0,"holding eye contact plants the feet without replanning");shot="cant";
            teleport(.5,18.5,0,2);
        }
        if(age==79){
            check(h.phase()==Hunter.Phase.STANDOFF&&h.position().distanceTo(before)>5&&h.distanceTo(p)<12&&h.getTarget()==null,"looking away lets it physically close distance, gap "+h.distanceTo(p));
            int remaining=(int)field(h,"watchFor")-(int)field(h,"observing");
            check(remaining>0&&remaining<=first&&first<420,"stare preserves only unspent stalking time");
            Vec3 r=h.getEyePosition().subtract(p.getEyePosition());
            teleport(.5,18.5,(float)Math.toDegrees(Math.atan2(-r.x,r.z)),(float)-Math.toDegrees(Math.atan2(r.y,r.horizontalDistance())));
        }
        if(age==83)before=h.position();
        if(age==92){
            check(before.distanceTo(h.position())<.1&&h.phase()==Hunter.Phase.STANDOFF,"looking back halts the approach without resetting the encounter");
            shot="caught";
        }
        if(age==96){clear();teleport(.5,14.5,180,-7);next();}
        break;
    }
    case 21:{
        if(age==5){
            spawn(0,Hunter.Phase.STALK);field(h,"watchFor",400);field(h,"nextSense",999);
        }
        if(age>=5)meter(p,100);
        if(age==32){
            armor(true);p.setHealth(20);p.invulnerableTime=0;
            landed=0;loss=0;teleport(.5,6.61,180,-12);
        }
        if(age==37){
            check(h.phase()==Hunter.Phase.STANDOFF,"standoff holds just outside six blocks");
            field(h,"attackAt",999);teleport(.5,6.5,180,-15);
        }
        if(age==42)check(h.phase()==Hunter.Phase.HUNT&&h.action()==Hunter.COIL,"advancing during the stare winds up a leap");
        if(age==49)check(h.action()==Hunter.LEAP&&h.getY()>Y+.45&&landed==0,"airborne before the jaw closes");
        if(age==63){
            check(h.phase()==Hunter.Phase.HUNT&&h.getTarget()==p&&(int)field(h,"leaps")==1&&(int)field(h,"springHits")==1&&landed==1&&p.isAlive()&&loss>5,"standoff leap bites once at six blocks, loss "+loss+" gap "+h.distanceTo(p));
            check(leapReach>1.52&&asymmetric>0,"staggered airborne reach "+leapReach+" asymmetric frames "+asymmetric);
            armor(false);p.setHealth(20);
            field(h,"attackAt",999);field(h,"styleUntil",999);
        }
        if(age==64||age==78||age==92){
            h.hurt(p.damageSources().playerAttack(p),2f);
            if(age==92)before=h.position();
        }
        if(age==90)check(h.phase()==Hunter.Phase.HUNT&&(int)field(h,"hits")==2,"two hits alone do not force a retreat");
        if(age==98)check(h.phase()==Hunter.Phase.RETREAT&&h.gazeId()<0&&h.getTarget()==null,"third actual hit breaks combat lock and starts retreat");
        if(age>98&&age<172&&(int)field(h,"listenUntil")>0){
            check(h.position().distanceTo(before)>4&&h.phase()==Hunter.Phase.RETREAT,"Vorax reaches a dry listening spot on foot, moved "+h.position().distanceTo(before));
            shot="feint";
            // Conceal the miner behind a new wall, then make a noise near its opposite face.
            int z=(int)Math.floor(h.getZ())+3;
            fill(-5,0,z,5,4,z,Blocks.DEEPSLATE);teleport(.5,z+6.5,180,0);
            next();
        }else if(age==172)throw new AssertionError("no listening spot "+h.report());
        break;
    }
    case 22:{
        if(age==9){
            check(h.phase()==Hunter.Phase.RETREAT&&h.getTarget()==null&&h.gazeId()==-1,"no detection through stone");
            int z=h.blockPosition().getZ()+4;
            var hit=new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(l,at(h.blockPosition().getX(),0,z),Blocks.STONE.defaultBlockState(),p);
            call(Encounter.class,"dig",hit);before=h.position();
        }
        if(age==13){
            Vec3 clue=(Vec3)field(h,"lastKnown");
            check(h.phase()==Hunter.Phase.HUNT&&h.getTarget()==null&&h.gazeId()==-1&&clue.distanceTo(p.position())>2.5,"new mining behind cover triggers investigation of a clue, no wall lock");
        }
        if(age==20){
            check(h.position().distanceTo(before)>.5,"the return uses movement toward the sound");
            fill(-5,0,-16,5,4,16,Blocks.AIR);meter(p,100);
        }
        if(age==24){
            check(h.phase()==Hunter.Phase.ROAR,"return requires renewed sight before screaming");
            check(!(boolean)call(h,"beginRetreat",8d),"no second feint in one encounter");
            clear();teleport(.5,14.5,180,-7);next();
        }
        break;
    }
    case 23:{
        if(age==6){spawn(0,Hunter.Phase.STALK);field(h,"nextSense",999);field(h,"watchFor",400);}
        if(age>=6)meter(p,100);
        // Exercise the bluff outcome without depending on unrelated entity random draws.
        if(age==35&&h.phase()==Hunter.Phase.STANDOFF)field(h,"bluff",true);
        if(age>=30&&h.phase()==Hunter.Phase.RETREAT){
            check(h.getTarget()==null&&h.gazeId()<0,"holding the stare can provoke a bluff");
            next();
        }else if(age==130)throw new AssertionError("expected a bluff "+h.report());
        break;
    }
    case 24:{
        if(age==3){
            var hit=new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(l,at(0,0,6),Blocks.STONE.defaultBlockState(),p);
            call(Encounter.class,"dig",hit);
        }
        if((int)field(h,"listenUntil")>0){
            check(h.phase()==Hunter.Phase.RETREAT&&h.getTarget()==null,"reached listening phase after early noise");
            next();
        }else if(age==90)throw new AssertionError("failed to reach cover");
        break;
    }
    case 25:{
        if(age==31)check(h.phase()==Hunter.Phase.RETREAT,"noise from before settling cannot re-trigger pursuit");
        if(h.phase()!=Hunter.Phase.RETREAT||age==160){
            check(age>90&&h.phase()==Hunter.Phase.STALK&&h.getTarget()==null,
                "after a quiet feint a fresh trail returns to stalking without a combat lock");
            clear();next();
        }
        break;
    }
    case 26:{
        if(age==1){
            fill(-5,0,2,0,4,2,Blocks.DEEPSLATE);
            if(blockedGrip)fill(0,0,3,0,4,3,Blocks.DEEPSLATE);
            fill(3,0,4,3,0,4,Blocks.TORCH);
            teleport(.5,14.5,208,-7);
        }
        if(age==5){
            spawn(0,Hunter.Phase.STALK);field(h,"lastKnown",new Vec3(.5,Y,14.5));field(h,"watchFor",500);
            before=h.position();
        }
        if(age>=5)meter(p,100);
        if(age==10)check(h.gazeId()==-1&&h.getTarget()==null&&h.peekSide()==0,"stays hidden behind corner while settling");
        if(age==49){
            check(h.peekSide()==1&&h.body()==Hunter.LOOM&&h.getTarget()==null&&h.distanceTo(p)>12,"upright lean from cover stays outside twelve blocks");
            check(h.position().distanceTo(before)<.12&&!p.hasLineOfSight(h),"body and feet remain screened during peek");
            check((boolean)call(Encounter.class,"clear",l,(Vec3)call(h,"watchEyes"),p.getEyePosition(),h),"only exposed socket has a clear ray");
            shot=blockedGrip?"peek-edge":"peek";
        }
        if(age==74){
            check(h.peekSide()==1&&h.phase()==Hunter.Phase.STALK&&h.gazeId()==p.getId(),"Vorax watches from cover until noticed");
            check(blockedGrip?!h.wrapsCorner():h.wrapsCorner(),"select grip according to player-facing clearance, blocked "+blockedGrip);
            shot=blockedGrip?"peek-blocked":"peek-held";
            teleport(.5,14.5,180,-7);
        }
        if(age==94){
            check(grips>2&&palmError<.035,"corner grip matches the exposed face in "+grips+" rendered samples, max error "+palmError);
            check(h.peekSide()==0&&h.gazeId()==-1&&h.getTarget()==null&&h.phase()==Hunter.Phase.RETREAT,"eye contact causes withdrawal behind the wall");
            check(furthest<.124,"forearms overlap palms through reach, peek, release "+furthest);
            clear();fill(-5,0,2,0,4,2,Blocks.AIR);
            if(!blockedGrip){blockedGrip=true;age=0;break;}
            check(wraps>2&&edgeHolds>2,"far and side grips sampled "+wraps+" / "+edgeHolds);
            fill(0,0,3,0,4,3,Blocks.AIR);
            if(Boolean.getBoolean("vorax.wrapTrial")){
                if(++scans<4){age=0;blockedGrip=false;palmError=0;break;}
                finish(null);return;
            }
            next();
        }
        break;
    }
    case 27:case 28:case 29:{
        if(age==1){
            snapStart=0;p.setHealth(20);p.invulnerableTime=0;teleport(.5,1.93,180,32);
            fill(-1,stage==28?2:1,-3,1,4,0,Blocks.DEEPSLATE);
        }
        if(age==6){
            spawn(0,Hunter.Phase.HUNT);
            call(h,"fit",Vec3.ZERO,Direction.DOWN);
            field(h,"nextGrab",0);field(h,"attackAt",2);
        }
        if(age>=6)meter(p,100);
        if(age<7)break;
        if(snapStart==0){
            if(h.action()!=Hunter.SNAP){
                if(age>12)throw new AssertionError("no prompt jaw attack "+stage);
                break;
            }
            snapStart=age;
            field(h,"attackAt",9999); // Isolate one bite even after recovery.
            check(h.body()==(stage==28?Hunter.BENT:Hunter.LOW)&&p.getHealth()==20,"low jaw wind-up, no swipe, grab or execution in setup "+stage);
        }
        int elapsed=age-snapStart;
        if(elapsed==Hunter.BITE_CONTACT-2&&stage!=27)teleport(.5,4.5,180,2);
        if(elapsed==Hunter.BITE_CONTACT-1)shot="low-jaw-"+stage;
        if(elapsed<Hunter.BITE_CONTACT&&p.getHealth()<20)throw new AssertionError("early jaw damage");
        if(elapsed<Hunter.SNAP_TIME&&h.action()!=Hunter.SNAP)throw new AssertionError("low attack changed to "+h.action());
        if(elapsed==Hunter.BITE_CONTACT){
            note("Jaw "+stage+" lifetime="+p.tickCount+" windup="+elapsed+" hp="+p.getHealth()+" gap="+h.distanceTo(p));
            check(stage==27?p.getHealth()>0&&p.getHealth()<20:p.getHealth()==20,"jaw contact respects range and gives ordinary damage in setup "+stage);
        }
        if(age==37){
            clear();fill(-1,1,-3,1,4,0,Blocks.AIR);
            if(stage==29&&Boolean.getBoolean("vorax.strikeTrial")){stage=32;age=0;}
            else next();
        }
        break;
    }
    case 30:case 31:{
        if(age==1){
            foundMeal=0;
            clear();
            fill(-3,0,-21,3,4,-8,Blocks.AIR);fill(-3,-1,-21,3,-1,-8,Blocks.DEEPSLATE);
            teleport(.5,2.5,0,0);p.setHealth(20);
            meal=net.minecraft.world.entity.EntityType.ZOMBIE.create(l);
            meal.moveTo(.5,Y,-12.5,0,0);meal.setNoAi(true);
            meal.setOnGround(true);l.addFreshEntity(meal);
            meal.setCanPickUpLoot(false);
        }
        if(age==12){
            Class<?> foraging=Class.forName("io.github.lexlavelock.vorax.Forage");
            note("Feeding light "+l.getBrightness(LightLayer.BLOCK,meal.blockPosition())+" sky "+l.getBrightness(LightLayer.SKY,meal.blockPosition()));
            // A pack spawn handler can equip a newly created zombie. This
            // fixture explicitly calls for an unarmed, grounded adult.
            for(var slot:EquipmentSlot.values()){
                if(!meal.getItemBySlot(slot).isEmpty()){
                    note("Fixture clearing "+meal.getItemBySlot(slot));
                    meal.setItemSlot(slot,ItemStack.EMPTY);
                }
            }
            meal.setOnGround(!l.noBlockCollision(meal,meal.getBoundingBox().move(0,-.04,0)));
            note("Fixture ground="+meal.onGround()+" persist="+meal.isPersistenceRequired()+" invisible="+meal.isInvisible()+" baby="+meal.isBaby()+" name="+meal.hasCustomName()+" pos="+meal.position());
            check((boolean)call(foraging,"edible",l,meal),"adult zombie in darkness eligible");
            meal.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.STICK));
            check(!(boolean)call(foraging,"edible",l,meal),"equipped zombie protected");
            meal.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
            meal.setBaby(true);check(!(boolean)call(foraging,"edible",l,meal),"baby zombie protected");meal.setBaby(false);
            meal.setCustomName(net.minecraft.network.chat.Component.literal("Keeper"));
            check(!(boolean)call(foraging,"edible",l,meal),"named zombie protected");meal.setCustomName(null);
            spawn(-17,Hunter.Phase.STALK);field(h,"watchFor",560);
            call(h,"beginRoam");
        }
        if(age>=12&&h!=null){
            meter(p,100);
            if(age%15==0)note("Meal "+age+" "+h.report()+" "+h.position()+" action "+h.action()+" alive "+meal.isAlive());
            if(h.action()==Hunter.FEED&&foundMeal==0){
                foundMeal=age;
                check(h.getZ()>-15&&meal.isAlive()&&h.getTarget()==null&&h.gazeId()==meal.getId(),"real approach before bite, looking at zombie");
            }
        }
        if(age==100&&foundMeal==0)throw new AssertionError("did not reach meal");
        if(foundMeal==0)break;
        int dt=age-foundMeal;
        if(dt>9&&dt<=39){
            var handling=field(h,"roaming");
            boolean contact=handling!=null&&field(handling,"meal")!=null&&(boolean)call(handling,"contact",h,l);
            if(dt%4==0||!contact)
                note("Lift "+dt+" h="+meal.position()+" contact="+contact+" persist="+meal.isPersistenceRequired()+" grounded="+meal.onGround()+" invisible="+meal.isInvisible()+" equipment="+meal.getArmorSlots()+" held="+meal.getHandSlots()+" stable="+call(h,"stable")+" action="+h.action());
        }
        if(stage==31){
            if(dt==15){
                var barrier=Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN,true).setValue(TrapDoorBlock.FACING,Direction.SOUTH);
                l.setBlock(at(0,1,-13),barrier,18);
            }
            if(dt==34){
                check(meal.isAlive()&&h.action()!=Hunter.FEED&&l.getEntitiesOfClass(Remains.class,h.getBoundingBox().inflate(7)).isEmpty(),
                    "blocked bite spares zombie and leaves no remains");
                clear();meal.discard();fill(0,1,-13,0,1,-13,Blocks.AIR);next();
            }
            break;
        }
        if(dt==11)meal.setNoAi(false);
        if(dt==14)check(meal.isAlive()&&h.action()==Hunter.FEED,"windup precedes feeding");
        if(dt==31)check(meal.isAlive()&&meal.getY()>Y+.55&&h.action()==Hunter.FEED&&h.gazeId()==meal.getId(),"zombie held aloft before bite, height "+(meal.getY()-Y));
        if(dt==44){
            var bodies=l.getEntitiesOfClass(Remains.class,h.getBoundingBox().inflate(6));
            check(!meal.isAlive()&&bodies.size()==1&&h.gazeId()==-1,"one headless body, no instant lock");
            if(bodies.isEmpty()){clear();meal.discard();next();break;}
            remains=bodies.getFirst();shot="remains";
        }
        if(dt==77)check(h.gazeId()==p.getId()&&h.getTarget()==null&&h.action()==Hunter.FEED,"delayed glance without combat lock");
        if(dt==133){
            check(field(h,"roaming")==null&&h.action()!=Hunter.FEED&&p.getHealth()==20,"feeding resolves without attacking witness");
            clear();
            var tag=new net.minecraft.nbt.CompoundTag();remains.saveWithoutId(tag);
            check(remains.isAlive()&&tag.contains("Born"),"remains survive hunter departure and serialize expiry");
            tag.putLong("Born",l.getGameTime()-2400);remains.load(tag);
        }
        if(dt==137){
            check(remains.isRemoved(),"temporary remains expire on world clock");
            next();
        }
        break;
    }
    case 32:{
        if(Boolean.getBoolean("vorax.feedTrial")){finish(null);break;}
        int which=(age-1)/51,dt=(age-1)%51;
        int move=new int[]{Hunter.SWIPE,Hunter.REEL,Hunter.MAUL,Hunter.RAKE}[which];
        String name=new String[]{"swipe","hook","maul","rake"}[which];
        if(dt==0){
            if(which==0){clear();fill(-5,0,-6,5,4,8,Blocks.AIR);hall();}
            armor(true);p.setHealth(20);p.invulnerableTime=0;
            teleport(.5,1.97,180,-7);landed=0;loss=0;
        }
        if(dt==5){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(dt>=5)meter(p,100);
        if(dt==10){
            check(p.getArmorValue()>=20&&p.isAlive()&&p.getHealth()==20,"full Netherite "+name+" armor "+p.getArmorValue());
            call(h,"beginStrike",move);field(h,"attackAt",9999);
        }
        int contact=10+(int)call(Hunter.class,"windup",move);
        if(move==Hunter.REEL&&dt==contact-4)teleport(.5,2.56,180,-7);
        if(dt==contact-1)check(h.action()==move&&landed==0&&p.getHealth()==20,"visible windup "+name);
        if(dt==contact)check(landed==1&&p.isAlive(),"single scheduled "+name+" contact at "+(contact-10)+" ticks");
        if(dt==contact+5){
            if(move==Hunter.REEL)check(p.getZ()<2.56&&h.distanceTo(p)>=1.79,"hook pulls target inward without crowding "+p.getZ());
            if(move==Hunter.MAUL)check(Math.abs(p.getX()-.5)>.15,"maul displaces sideways "+p.getX());
        }
        if(dt==50){
            check(landed==1&&loss>=(which==3?9:which==2?7:5)&&p.isAlive(),
                "Netherite Normal "+name+" damage "+loss+" hp left "+p.getHealth()+" events "+landed);
            clear();if(which==3)next();
        }
        break;
    }
    case 33:{
        int dt=(age-1)%47,n=(age-1)/47;
        if(dt==0){
            clear();fill(0,0,1,0,4,1,Blocks.AIR);
            p.setHealth(20);p.invulnerableTime=0;teleport(.5,2.28,180,0);loss=0;landed=0;
        }
        if(dt==4){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(dt>=4)meter(p,100);
        if(dt==15&&n==0){
            check((int)field(h,"stationary")>=7,"observed player holding ground");
            int last=0;boolean repeats=false;Set<Integer> moves=new TreeSet<>();
            for(int i=0;i<100;i++){
                int id=(int)call(h,"selectStrike");moves.add(id);repeats|=last==id;
                last=id;field(h,"lastStrike",id);
            }
            check(!repeats&&moves.equals(Set.of(Hunter.SWIPE,Hunter.REEL,Hunter.RAKE,Hunter.MAUL)),"standing target 100 draws include claws without repeats "+moves);
            field(h,"nextGrab",9999);call(h,"attack");check(moves.contains(h.action()),"real attack chooses a strike for stationary target "+h.action());
            check((int)call(h,"captive")==-1,"ordinary attacks never take the camera");
        }
        if(dt==15&&n>0)call(h,"beginStrike",n==1?Hunter.RAKE:Hunter.MAUL);
        if(dt==15)field(h,"attackAt",9999);
        if(dt==16&&n==0)teleport(.5,5.75,180,0);
        if(n==1&&dt==15+(int)call(Hunter.class,"windup",Hunter.RAKE)-5)teleport(1.62,2.08,180,0);
        if(n==2&&dt==15+(int)call(Hunter.class,"windup",Hunter.MAUL)-4)fill(0,0,1,0,4,1,Blocks.DEEPSLATE);
        if(dt==46){
            check(landed==0&&p.getHealth()==20,new String[]{"retreat out of reach","sidestep committed rake within range","solid wall cuts off maul"}[n]);
            if(n==0){
                call(h,"beginStrike",Hunter.SWIPE);
                int first=h.swingSide();
                call(h,"beginStrike",Hunter.MAUL);
                call(h,"beginStrike",Hunter.RAKE);
                int second=h.swingSide();
                call(h,"beginStrike",Hunter.REEL);
                call(h,"beginStrike",Hunter.SWIPE);
                check(Math.abs(first)==1&&first==-second&&h.swingSide()==first&&
                    (int)call(h,"captive")==-1,"left and right alternate across hooks and bites without camera capture");
            }
            clear();
            if(n==2){
                fill(0,0,1,0,4,1,Blocks.AIR);
                if(Boolean.getBoolean("vorax.strikeTrial")){finish(null);return;}
                next();
            }
        }
        break;
    }
    case 34:{
        var percent=(net.neoforged.neoforge.common.ModConfigSpec.IntValue)field(Vorax.class,"FOCUS");
        if(age==1){p.setHealth(20);teleport(.5,1.94,8,22);percent.set(100);}
        if(age==7){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(h!=null)meter(p,100);
        if(age==12){
            var options=Class.forName("io.github.lexlavelock.vorax.Impact$Style").getEnumConstants();
            check(Arrays.toString(options).equals("[WALL, ARC, LEFT, RIGHT]"),"only outward throws "+Arrays.toString(options));
            check((boolean)call(h,"lift",1)&&(int)call(h,"captive")==p.getId(),"arc picks only the lifted viewer");
        }
        if(age>=13&&age<=36&&p.position().subtract(h.position()).horizontalDistance()<1.79)throw new AssertionError("crowded pickup");
        if(age==34)check(h.action()==Hunter.HOLD&&p.position().subtract(h.position()).horizontalDistance()>2.14&&p.getY()>Y+.78,"raised grip stays at arm length, horizontal gap "+p.position().subtract(h.position()).horizontalDistance());
        if(age==36){
            looking=false;
            check(lenses>4&&closestView>=mc.options.fov().get()*.94,"pickup maintains configured FOV, minimum "+closestView+" at setting "+mc.options.fov().get());
            check(looks>5&&pushes>4&&turnSpike<42&&missYaw<7,
                "camera resists "+pushes+" mouse attempts over "+looks+" frames, max delta "+turnSpike+" degrees, end error "+missYaw);
        }
        if(age==40)check(clutches>3&&worstHold<.36,"both palms flank the elevated player, midpoint or span deviation "+worstHold+" samples "+clutches);
        if(age==12+Hunter.LIFT+4)check((int)call(h,"captive")==-1&&h.action()==Hunter.RELEASE,"camera released on throw");
        if(age==67)check(h.getTarget()==p&&h.getZ()>1.5,"lone thrown player pursued after release "+h.position());
        if(age==92){clear();teleport(.5,1.83,32,8);p.setHealth(20);percent.set(0);}
        if(age==102){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(age==110)check((boolean)call(h,"lift",1)&&(int)call(h,"captive")==-1,"zero chance leaves pickup view free");
        if(age==125)check(Math.abs(Mth.wrapDegrees(mc.player.getYRot()-32))<1,"no view correction during free grip");
        if(age==188){clear();p.setHealth(20);armor(false);percent.set(60);next();}
        break;
    }
    case 35:{
        // Verify the vanilla shield separately from modded guarding systems.
        if(stealth()){next();break;}
        if(age==1){teleport(.5,1.98,180,0);p.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));}
        if(age==8){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(age==16){
            check(p.isBlocking()&&(int)call(h,"selectStrike")==Hunter.RAKE,"raised shield draws a lateral rake");
            call(h,"beginStrike",Hunter.RAKE);field(h,"attackAt",9999);
        }
        if(age==37)check(p.getHealth()==20&&p.getCooldowns().isOnCooldown(Items.SHIELD),"shield takes the hit and goes on cooldown");
        if(age==49){
            clear();p.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);teleport(.5,1.98,25,12);
        }
        if(age==58){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(age==66)check((boolean)call(h,"windBite")&&(int)call(h,"captive")==-1,"no execution camera before contact");
        if(age==94){
            check((int)call(h,"captive")==p.getId()&&p.getY()>Y+.07,"two-handed lift holds the intended viewer");
            teleport(.5,6.5,41,15);
        }
        if(age==99)check((int)call(h,"captive")==-1&&h.action()!=Hunter.BITE&&p.getHealth()==20&&
            !p.hasEffect((net.minecraft.core.Holder)field(Vorax.class,"STUN")),"interrupted execution frees camera and stun");
        if(age==100){clear();next();}
        break;
    }
    case 36:{
        if(age==1){
            clear();hall();p.setHealth(20);teleport(.5,8.5,180,-8);
        }
        if(age==6){
            spawn(0,Hunter.Phase.STALK);field(h,"watchFor",444);field(h,"nextSense",999);
            field(h,"nextChoice",999);field(h,"nextCover",999);field(h,"attackAt",999);
        }
        if(age>=6)meter(p,100);
        if(age==44){
            check(h.phase()==Hunter.Phase.STANDOFF&&h.getTarget()==null,"near standoff in an open chamber");
            teleport(h.getX(),h.getZ()+4.92,180,-10);
        }
        if(age==49){
            check(h.action()==Hunter.COIL,"near standoff provoked a coil");
            // Seal the hall. A short wall permits a valid ground route around
            // the end before this assertion samples the hunter's position.
            fill(-5,0,2,5,4,2,Blocks.DEEPSLATE);
        }
        if(age==67){
            int leaps=(int)field(h,"leaps");
            check(leaps==0&&h.getZ()<2&&p.getHealth()==20,"new obstruction interrupts standoff leap, launches "+leaps+" at "+h.position());
            clear();fill(-5,0,2,5,4,2,Blocks.AIR);next();
        }
        break;
    }
    case 37:{
        if(age==1){clear();teleport(.5,8.5,180,-9);p.setHealth(20);p.invulnerableTime=0;}
        if(age==6){spawn(0,Hunter.Phase.STALK);field(h,"watchFor",444);field(h,"nextCover",999);field(h,"nextSense",999);field(h,"attackAt",999);}
        if(age>=6)meter(p,100);
        if(age==36)teleport(.5,6.5,180,-12);
        if(age==47){
            check(h.action()==Hunter.LEAP,"sidestep test waits for takeoff");
            teleport(2.25,6.5,180,-10);
        }
        if(age==66){
            check((int)field(h,"leaps")==1&&(int)field(h,"springHits")==0&&p.getHealth()==20,"committed bite misses a sidestep");
            clear();next();
        }
        break;
    }
    case 38:{
        var sound=Class.forName("io.github.lexlavelock.vorax.Stride");
        if(age==1){
            clear();fill(-2,0,-21,2,4,21,Blocks.AIR);fill(-2,-1,-21,2,-1,21,Blocks.DEEPSLATE);
            teleport(.5,16.5,180,-3);bounds=0;
        }
        if(age==7){
            spawn(-19,Hunter.Phase.HUNT);field(h,"attackAt",1000);field(h,"nextBound",1000);
            handCount=(int)field(sound,"hands");footCount=(int)field(sound,"feet");
        }
        if(age>=7){meter(p,100);if(h.bounding())bounds++;}
        if(age==17)before=h.position();
        if(age==37){
            check(h.getZ()-before.z>7.55&&!h.bounding(),"straight pursuit blocks per second "+(h.getZ()-before.z));
            before=h.position();field(h,"untilBound",h.tickCount+31);
        }
        if(age==62){
            int hands=(int)field(sound,"hands")-handCount,feet=(int)field(sound,"feet")-footCount;
            check(bounds>=20&&h.getZ()-before.z>12.35&&h.body()==Hunter.LOOM,"fast knuckle run travels "+(h.getZ()-before.z)+" blocks in 25 ticks, bound "+bounds);
            check(boundReach>1.68,"forward swing before knuckle contact "+boundReach);
            check(hands>=2&&feet>=4&&knuckles>3&&lowestPad>=.124&&lowestPad<.15,"paired knuckle plants "+hands+" feet "+feet+" height "+lowestPad);
        }
        if(age==86){
            check(!h.bounding(),"ends gallop on approach");
            clear();next();
        }
        break;
    }
    case 39:{
        if(age==1){
            if(Boolean.getBoolean("vorax.combatTrial")){finish(null);break;}
            check(joints>100&&allGap<.125,"rendered hand and forearm contact across "+joints+" samples, max distance "+allGap);
            var rig=Class.forName("io.github.lexlavelock.vorax.Rig");
            long frames=(long)field(rig,"frames"),links=(long)field(rig,"links"),detached=(long)field(rig,"detached"),
                jawHits=(long)field(rig,"jawHits"),missing=(long)field(rig,"missing");
            check(links>100&&detached==0,"connected skeleton "+links+" links, gaps "+detached+" max "+field(rig,"maxGap"));
            check(frames>100&&jawHits==0&&missing==0,"jaw and torso clearance "+frames+" frames, overlaps "+jawHits+", missing skulls "+missing);
            if(stealth()){unforced=true;age=stage=first=0;p.setHealth(20);}
            else finish(null);
        }
        break;
    }
    }
    }catch(Throwable ex){finish(ex);}
 }
}
