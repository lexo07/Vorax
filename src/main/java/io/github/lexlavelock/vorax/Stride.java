package io.github.lexlavelock.vorax;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.core.*;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The client clock follows travelled distance, even outside the camera frustum.
 * The renderer samples this same clock between ticks. A plant is an edge, never
 * a timer, so standing still, low frame rates and chunk visibility don't add steps. */
final class Stride {
    private static final WeakHashMap<Hunter,Stride> states=new WeakHashMap<>();
    static Stride of(Hunter h){return states.computeIfAbsent(h,k->new Stride());}
    static int feet,hands,vanilla,presence,cries,airSounds;
    private Vec3 last;
    private int sequence,prior,landingAt=-20;
    int screamingAt=-200,previousRim=-1,previousDrop=-1;
    private int onset=-200;
    private String envelope="";
    private float aperture,voicePitch=1;
    private int injury,hitOnset=-200;
    private float hitPitch=1;
    private WeakReference<SoundInstance> hitVoice;
    float mouth(float tick){
        float age=(tick-onset)*voicePitch;
        if(age<0)return 0;
        float level=envelope.isEmpty()?ease((12-age)/6):VoiceLevels.at(envelope,age);
        return Math.max(aperture*level,.68f*VoiceLevels.at(VoiceLevels.forClip("hurt0"),(tick-hitOnset)*hitPitch));
    }
    private WeakReference<SoundInstance> voice;
    float phase,old,speed,weight,sprint,oldSprint,bound,oldBound;
    private int pullMark;
    static float handCycle(float phase,int i,boolean pull){
        float u=phase-(pull&&i==1?.21f:offset(i+2));
        return u-Mth.floor(u);
    }
    private static float lead(int i){
        // Paired foot drive, flight, then two heavy knuckle contacts.
        return switch(i){case 1->.13f;case 2->.485f;case 3->.615f;default->0f;};
    }
    static float boundCycle(float phase,int i){
        float p=phase-lead(i);
        return p-Mth.floor(p);
    }
    static float boundLift(float p){
        float fly=ease((p-.31f)/.69f);
        return 4*fly*(1-fly);
    }
    static float boundReach(float p){
        return p<.31f?1-2*p/.31f:2*ease((p-.31f)/.69f)-1;
    }
    // World-space spring follows the measured displacement. It keeps its
    // direction when the hunter yaws. Integrate once per tick, never per draw.
    private double vx,vz,dx,dz;
    float surge,oldSurge,bank,oldBank,fall,oldFall;
    private void inertia(Hunter h,Vec3 pos,boolean grounded,double distance){
        oldSurge=surge;oldBank=bank;oldFall=fall;
        if(last==null||distance>=1.1||!h.isAlive()){
            vx=vz=dx=dz=0;
            oldSurge=surge=oldBank=bank=oldFall=fall=0;
            return;
        }
        double x=pos.x-last.x,z=pos.z-last.z;
        fall=Mth.lerp(.54f,fall,Mth.clamp((float)(last.y-pos.y)*1.7f,0,1));
        // Filter the tiny decelerations on arrival at grid nodes. Resist
        // changes of velocity, then settle with a single small rebound.
        double ax=.41*(x-vx),az=.41*(z-vz);
        vx+=ax;vz+=az;
        if(!grounded||h.side()!=net.minecraft.core.Direction.DOWN){
            dx=dz=0;surge=bank=0;
            return;
        }
        double yaw=Math.toRadians(h.getYRot()),sin=Math.sin(yaw),cos=Math.cos(yaw);
        double forward=(az*cos-ax*sin)*4.4;
        double inward=(ax*cos+az*sin)*4.8;
        dz=.56*dz+.28*(Mth.clamp(forward,-1,1)-surge);
        dx=.55*dx+.32*(Mth.clamp(inward,-1,1)-bank);
        surge=Mth.clamp((float)(surge+dz),-1,1);
        bank=Mth.clamp((float)(bank+dx),-1,1);
    }
    final Vec3[] contacts=new Vec3[4];
    private final Vector3f scratch=new Vector3f();
    static void tick(EntityTickEvent.Post event){
        if(event.getEntity() instanceof Hunter h&&h.level().isClientSide){
            of(h).advance(h);
            GripView.track(h);
        }
    }
    private void speak(Hunter h){
        if(h.hurtSequence!=injury||!h.isAlive()){
            injury=h.hurtSequence;
            var manager=Minecraft.getInstance().getSoundManager();
            var previous=hitVoice==null?null:hitVoice.get();
            if(previous!=null)manager.stop(previous);
            hitVoice=null;
            if(h.isAlive()&&!h.isSilent()){
                hitPitch=.81f+h.getRandom().nextFloat()*.23f;
                hitOnset=h.tickCount;
                var hit=new EntityBoundSoundInstance(Vorax.HURT.get(),SoundSource.HOSTILE,1.62f,hitPitch,h,h.getRandom().nextLong());
                manager.play(hit);hitVoice=new WeakReference<>(hit);
            }
        }
        if(sequence==h.sequence&&h.isAlive())return;
        var manager=Minecraft.getInstance().getSoundManager();
        if(voice!=null&&voice.get()!=null)manager.stop(voice.get());
        voice=null;sequence=h.sequence;aperture=0;
        if(!h.isAlive()||h.isSilent())return;
        SoundEvent cue=switch(h.cue){
            case Hunter.SNATCH->Vorax.SNAP.get();
            case Hunter.THROW->Vorax.CAST.get();
            case Hunter.INHALE->Vorax.BREATH.get();
            case Hunter.SNIFF_CUE->Vorax.SNIFF.get();
            case Hunter.ROAR_CUE->Vorax.CRY.get();
            case Hunter.ANGER->Vorax.RAGE.get();
            case Hunter.MOAN->Vorax.ECHO.get();
            case Hunter.SHRIEK->Vorax.POUNCE.get();
            case Hunter.CHASE->Vorax.HUNT.get();
            case Hunter.SCREAM,Hunter.BREACH_CUE->Vorax.SCREAM.get();
            case Hunter.NEARBY->Vorax.NEARBY.get();
            case Hunter.GROWLING->Vorax.GROWLING.get();
            case Hunter.MUTTER->Vorax.MUTTER.get();
            case Hunter.SNARL->Vorax.SNARL.get();
            default->Vorax.GRIP.get();
        };
        if(h.cue==Hunter.SHRIEK)cries++;
        screamingAt=h.cue==Hunter.CHASE?h.tickCount:-200;
        float vol=switch(h.cue){case Hunter.CHASE->3.25f;case Hunter.SHRIEK,Hunter.ROAR_CUE,Hunter.SCREAM,Hunter.BREACH_CUE->3f;
            case Hunter.ANGER,Hunter.SNARL->2.55f;case Hunter.MOAN,Hunter.GROWLING,Hunter.MUTTER->2.12f;
            case Hunter.NEARBY->.97f;default->1.62f;};
        voicePitch=switch(h.cue){
            // The same isolated 4.55 s take sustains for 6.32 s on a breach.
            case Hunter.BREACH_CUE->.72f;
            case Hunter.NEARBY->.62f;
            case Hunter.MUTTER->.87f;
            default->1f;
        };
        var sound=new EntityBoundSoundInstance(cue,SoundSource.HOSTILE,vol,voicePitch,h,h.getRandom().nextLong());
        manager.play(sound);voice=new WeakReference<>(sound);
        // SoundManager has now selected one recording from the weighted event.
        var clip=sound.getSound();
        envelope=clip==null?"":VoiceLevels.forClip(clip.getLocation().getPath());
        onset=h.tickCount;
        switch(h.cue){
            case Hunter.SCREAM,Hunter.BREACH_CUE,Hunter.ROAR_CUE,Hunter.ANGER,Hunter.SHRIEK,Hunter.CHASE ->
                Tremor.shout(h,this);
        }
        aperture=switch(h.cue){
            case Hunter.SNIFF_CUE->.32f;
            case Hunter.INHALE,Hunter.NEARBY->.43f;
            case Hunter.GROWLING,Hunter.MUTTER->.63f;
            case Hunter.SNATCH,Hunter.GROWL->.68f;
            case Hunter.THROW,Hunter.MOAN->.91f;
            default->1.22f;
        };
    }
    static float pitch(boolean hand,boolean landing){return landing?.54f:hand?.67f:.60f;}
    static float offset(int i){return switch(i){case 1->.51f;case 2->.71f;case 3->.19f;default->0f;};}
    static float cycle(float phase,int i){float p=phase-offset(i);return p-Mth.floor(p);}
    static float ease(float p){p=Mth.clamp(p,0f,1f);return p*p*(3-2*p);}
    static double catchReach(Hunter h,int sign){
        return (h.entry()==Hunter.LOW?1.79:1.54)+(sign==h.firstHand()?.19:-.19);
    }
    // An uneven recovery. The unloaded wrist drags, then darts out just
    // before the next contact. Use the same wrap point as the material sound.
    static float haul(float p,boolean lead){
        float start=lead?.57f:.51f;
        return p<start?1-2*p/start:2*ease((p-start)/(1-start))-1;
    }
    static float swing(float p){return ease((p-.53f)/.47f);}
    static float reach(float p){return p<.53f?1-2*p/.53f:2*swing(p)-1;}
    static float lift(float p){float a=swing(p);return 4*a*(1-a);}
    private void advance(Hunter h){
        speak(h);
        Vec3 pos=h.position();
        double d=last==null?0:pos.distanceTo(last);
        old=phase;
        boolean grounded=h.action()!=Hunter.LEAP&&h.action()!=Hunter.COIL&&h.action()!=Hunter.LAND;
        inertia(h,pos,grounded,d);last=pos;
        boolean low=h.body()==Hunter.LOW||h.side()!=Direction.DOWN;
        boolean drive=low||h.body()==Hunter.BENT;
        float rate=drive?.21f:.135f;
        weight=Mth.approach(weight,drive?1:0,rate);
        speed=Mth.lerp(.32f,speed,grounded&&d<1.1?Mth.clamp((float)d/.315f,0,1):0);
        oldSprint=sprint;
        boolean pursuit=grounded&&h.phase()==Hunter.Phase.HUNT&&h.side()==Direction.DOWN
            &&!low&&h.body()!=Hunter.BENT&&h.action()==Hunter.IDLE&&h.entry()==0&&!h.bracing();
        sprint=Mth.approach(sprint,pursuit?ease((speed-.37f)/.46f):0,pursuit?.18f:.24f);
        oldBound=bound;
        bound=Mth.approach(bound,pursuit&&h.bounding()?1:0,pursuit?.154f:.26f);
        if(h.action()==Hunter.LAND&&prior!=Hunter.LAND)landingAt=h.tickCount;
        int landingFrame=h.tickCount-landingAt;
        boolean touchdown=h.action()==Hunter.LAND&&landingFrame<4;
        prior=h.action();
        if(!h.isAlive()||d>=1.1||(!grounded&&!touchdown)){
            java.util.Arrays.fill(contacts,null);return;
        }
        int down=h.entryAge();
        if(down<previousDrop)previousDrop=-1;
        if(down>=0&&d<.035&&h.action()==Hunter.IDLE){
            for(int i=2;i<4;i++){
                int sign=i==2?-1:1,beat=h.catchTick(sign);
                if(previousDrop<beat&&down>=beat&&down<beat+2)
                    plant(h,i,h.entry()==Hunter.LOW,false);
            }
        }
        previousDrop=down;
        int time=h.bracing()?h.rimAge():-1;
        if(time>=0&&time<previousRim)previousRim=-1;
        if(time>=0)for(int index=2;index<=3;index++){
            int sign=index==2?-1:1;
            int beat=Hunter.CATCH+(sign==h.rimLead()?0:Hunter.STAGGER);
            if(previousRim<beat&&time>=beat&&time<beat+3){
                contacts[index]=null;
                sound(h,h.rimBlock(sign),h.rimPoint(sign),true,false);
            }
        }
        previousRim=time;
        if(!grounded||d<.002)java.util.Arrays.fill(contacts,null);
        if(d<.002&&!touchdown)return;
        if(touchdown){
            // Forelimbs catch the weight, then the two rear feet settle.
            plant(h,(landingFrame+2)%4,true,true);return;
        }
        float length=low?(h.hands()==3?1.70f:2.61f):h.body()==Hunter.BENT?2.08f:h.body()==Hunter.LOOM?3.15f+.61f*speed:2.68f+.58f*speed;
        if(!low&&h.body()!=Hunter.BENT)length=Mth.lerp(sprint,length,4.16f+.34f*speed);
        length=Mth.lerp(bound,length,5.12f);
        int mark=h.pullMark();
        if(mark!=0){
            // The server and the two rendered wrists share a point on the
            // floor. Position interpolation therefore also interpolates the
            // pull. Slowing or stopping against a block cannot run the hands on.
            float current=(float)TunnelPull.cycle(mark,pos)+.71f;
            if(mark!=pullMark){
                java.util.Arrays.fill(contacts,null);
                old=current-(float)(d/(2*TunnelPull.reach(TunnelPull.low(mark))))-.0001f;
            }
            phase=current+Math.round(old-current);
        }else phase+=(float)d/length;
        pullMark=mark;
        boolean driving=bound>=.54f&&pursuit;
        if(driving!=(oldBound>=.54f))java.util.Arrays.fill(contacts,null);
        for(int i=0;i<4;i++){
            boolean hand=i>=2;
            float strike=driving?lead(i):mark!=0&&i==3?.21f:offset(i);
            if(Mth.floor(old-strike)==Mth.floor(phase-strike))continue;
            if(driving){
                plant(h,i,false,false);continue;
            }
            if(hand){
                if(time>=0&&time<=Hunter.LET_GO+7)continue;
                if(weight<.52f||h.action()!=Hunter.IDLE)continue;
                if(!low&&h.body()!=Hunter.BENT)continue;
            }
            plant(h,i,low,false);
        }
    }
    private Vec3 world(Hunter h,Quaternionf q,double x,double y,double z){
        scratch.set((float)x,(float)(y-.5),(float)z).rotate(q);
        return h.position().add(scratch.x,.5+scratch.y,scratch.z);
    }
    private void plant(Hunter h,int i,boolean low,boolean landing){
        int sign=(i%2==0?-1:1);
        boolean hand=i>=2,crouch=!low&&h.body()==Hunter.BENT;
        Quaternionf q=Skin.orientation(h,1f);
        boolean tunnel=low&&h.hands()==3&&h.side()==Direction.DOWN;
        double x=sign*(tunnel?(hand?.278:.222):hand?(crouch?.266:.59):low?.43:.245);
        double z=hand?(crouch?2.01:tunnel?2.14:low?1.69:1.19):tunnel?-2.49:h.body()==Hunter.BENT?-1.27:low?-.96:h.body()==Hunter.LOOM?.73:.53;
        if(hand&&h.pullMark()!=0)z=TunnelPull.front(TunnelPull.low(h.pullMark()));
        if(!hand&&sprint>0){x=Mth.lerp(sprint,x,.181*sign);z=Mth.lerp(sprint,z,.592);}
        if(hand&&h.entryAge()>=0&&h.entryAge()<Hunter.lowerTicks(h.entry())){
            x=sign*.28;z=catchReach(h,sign);
        }
        if(bound>=.54f&&!low&&!crouch&&h.action()==Hunter.IDLE){
            x=sign*(hand?.685:.288);z=hand?1.48:.37;
        }
        if(landing)z=hand?.61:-.45;
        Vec3 start=world(h,q,x,.46,z),end=world(h,q,x,h.grade()!=0?-2.85:-.38,z);
        if(h.grade()!=0)start=world(h,q,x,hand?1.32:.58,z);
        var hit=ray(h,start,end);
        if(hit.getType()!=HitResult.Type.BLOCK){
            start=world(h,q,x*.65,.48,0);end=world(h,q,x*.65,-.34,0);
            hit=ray(h,start,end);
        }
        if(hit.getType()!=HitResult.Type.BLOCK){contacts[i]=null;return;}
        BlockPos p=hit.getBlockPos();
        Vec3 at=hit.getLocation().relative(hit.getDirection(),.035);
        // Only the sound source needs to sit outside the block.
        contacts[i]=hit.getLocation();
        sound(h,p,at,hand,landing);
    }
    private void sound(Hunter h,BlockPos p,Vec3 at,boolean hand,boolean landing){
        if(h.isSilent()||Minecraft.getInstance().player==null||Minecraft.getInstance().player.distanceToSqr(h)>56*56)return;
        var state=h.level().getBlockState(p);
        if(state.isAir()||!state.getFluidState().isEmpty())return;
        if(hand)hands++;else feet++;
        if(h.action()==Hunter.LEAP)airSounds++;
        if(Presence.play(h,p,state,speed>.6f,landing,h.side()!=Direction.DOWN,hand)){presence++;return;}
        var material=state.getSoundType(h.level(),p,h);
        float volume=(h.phase()==Hunter.Phase.STALK?.28f:landing?.80f:.49f)*(hand?.82f:1f);
        vanilla++;
        h.level().playLocalSound(at.x,at.y,at.z,material.getStepSound(),SoundSource.HOSTILE,
            volume*material.getVolume(),material.getPitch()*pitch(hand,landing),false);
    }
    private static BlockHitResult ray(Hunter h,Vec3 a,Vec3 b){
        return h.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,h));
    }
    Vec3 anchor(Vec3 ideal,Vec3 pos,Quaternionf q,int i,float clock,double blend){
        var at=contacts[i];
        if(at==null||blend<=0||clock>.58f||clock<0)return ideal;
        var p=at.subtract(pos);
        scratch.set((float)p.x,(float)(p.y-.5),(float)p.z);q.transformInverse(scratch);
        Vec3 goal=new Vec3(scratch.x,scratch.y+.5+Hunter.PAD_LIFT,scratch.z);
        double delta=goal.distanceToSqr(ideal);
        if(delta>.89)return ideal;
        // Fade a contact outside reach rather than snapping free on a turn.
        double influence=(1-ease((float)((delta-.5)/.39)))*(1-ease((clock-.42f)/.16f));
        return ideal.lerp(goal,Math.min(1,1.32*blend)*influence);
    }
}
