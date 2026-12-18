package io.github.lexlavelock.vorax;

import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Client-only effects. No entity queries, extra sound sources or changes to player aim. */
final class Tremor {
    private static WeakReference<Hunter> speaker;
    private static Stride voice;
    private static int sequence,started;
    private static WeakReference<Hunter> striker;
    private static int impact;
    private static float force;
    static int sprays,chips,impulses,voiceFrames;
    static float peakKick,peakVoice;

    // The first two blocks share the peak. Both ends have zero slope.
    static float fade(double distance,float range){
        return Stride.ease((float)((range-distance)/(range-2)));
    }
    static void hit(Hunter h,BlockPos pos,Direction out,int blow){
        var mc=Minecraft.getInstance();
        var world=mc.level;
        if(world==null||world!=h.level()||mc.player==null)return;
        Vec3 camera=mc.gameRenderer.getMainCamera().getPosition();
        double gap=camera.distanceTo(h.position().add(0,1,0));
        if(gap<18){
            striker=new WeakReference<>(h);impact=h.tickCount;
            force=blow==Hunter.BLOWS?1.65f:.68f+.15f*blow;
            if(Rig.VERIFY)impulses++;
        }
        if(Rig.VERIFY)System.out.println("VORAX DEBRIS "+blow+" "+pos+" "+out+" at "+world.getBlockState(pos)+" toward "+world.getBlockState(pos.relative(out))+" setting "+mc.options.particles().get());
        if(gap>30||mc.options.particles().get()==ParticleStatus.MINIMAL||!world.hasChunkAt(pos))return;
        var state=world.getBlockState(pos);
        BlockPos exit=pos.relative(out);
        if(state.isAir()||!world.hasChunkAt(exit)||
                world.getBlockState(exit).isFaceSturdy(world,exit,out.getOpposite()))return;
        Vec3 n=Vec3.atLowerCornerOf(out.getNormal());
        Vec3 side=out.getAxis().isVertical()?new Vec3(1,0,0):new Vec3(n.z,0,-n.x);
        Vec3 up=n.cross(side);
        Vec3 origin=Vec3.atCenterOf(pos).add(n.scale(.56));
        int count=blow==Hunter.BLOWS?58:16+blow*6;
        if(mc.options.particles().get()==ParticleStatus.DECREASED)count/=2;
        if(gap>15)count/=3;
        var rand=world.random;
        if(Rig.VERIFY){sprays++;chips+=count;}
        for(int i=0;i<count;i++){
            double x=rand.nextDouble()-.5,y=rand.nextDouble()-.5;
            Vec3 start=origin.add(side.scale(.84*x)).add(up.scale(.84*y));
            double speed=(.085+.24*rand.nextDouble())*(.79+.13*blow);
            Vec3 launch=n.scale(speed).add(side.scale(.32*x)).add(up.scale(.26*y))
                .add(0,out.getAxis().isVertical()?0:.065+.16*rand.nextDouble(),0);
            var chip=new TerrainParticle(world,start.x,start.y,start.z,0,0,0,state,pos).updateSprite(state,pos);
            chip.setParticleSpeed(launch.x,launch.y,launch.z);
            chip.scale(.63f+.80f*rand.nextFloat());
            chip.setLifetime(7+rand.nextInt(11));
            mc.particleEngine.add(chip);
        }
    }
    static void shout(Hunter h,Stride source){
        var p=Minecraft.getInstance().player;
        if(p==null||h.distanceToSqr(p)>24*24)return;
        Hunter current=speaker==null?null:speaker.get();
        if(current!=null&&current!=h&&current.level()==h.level()&&current.isAlive()&&
            current.sequence==sequence&&current.tickCount-started<24&&current.distanceToSqr(p)<h.distanceToSqr(p))return;
        speaker=new WeakReference<>(h);voice=source;started=h.tickCount;sequence=h.sequence;
    }

    static void apply(ViewportEvent.ComputeCameraAngles e){
        if(striker==null&&speaker==null)return;
        Minecraft mc=Minecraft.getInstance();
        var p=mc.player;
        if(p==null||p.isSpectator()||!p.isAlive()||e.getCamera().getEntity()!=p||
                !mc.options.getCameraType().isFirstPerson())return;
        float scale=mc.options.screenEffectScale().get().floatValue();
        if(scale<=0)return;
        float partial=(float)e.getPartialTick(),pitch=0,yaw=0,roll=0;
        if(striker!=null){
            Hunter h=striker.get();
            if(h==null||h.level()!=mc.level||h.isRemoved()||h.tickCount-impact>=9)striker=null;
            else{
                float t=h.tickCount-impact+partial;
                float power=scale*force*fade(h.distanceTo(p),18)*Stride.ease(t/.65f)*Stride.ease(1-t/9);
                pitch-=power*Mth.sin(t*1.77f);
                yaw+=.42f*power*Mth.sin(t*2.16f+.37f);
                roll+=.39f*power*Mth.sin(t*1.38f-.47f);
                if(Rig.VERIFY)peakKick=Math.max(peakKick,Math.abs(pitch));
            }
        }
        if(speaker!=null){
            Hunter h=speaker.get();
            if(h==null||!h.isAlive()||h.level()!=mc.level||h.sequence!=sequence||h.tickCount-started>=132){
                speaker=null;voice=null;
            }else{
                float t=h.tickCount-started+partial;
                // Follow the actual syllables. Leave the player's mouse and
                // subsequent view alone, including during a two-handed grip.
                float level=Math.min(1,voice.mouth(h.tickCount+partial));
                float a=scale*fade(h.distanceTo(p),24)*Stride.ease(t/2)*level*(.17f+.21f*Stride.ease(1-t/21));
                pitch+=a*(.66f*Mth.sin(t*2.35f)+.34f*Mth.sin(t*1.47f+.6f));
                yaw+=a*.58f*Mth.sin(t*1.94f-.83f);
                roll+=a*.42f*Mth.sin(t*1.31f+.49f);
                if(Rig.VERIFY&&a>.001f){peakVoice=Math.max(peakVoice,a);voiceFrames++;}
            }
        }
        e.setPitch(e.getPitch()+pitch);
        e.setYaw(e.getYaw()+yaw);
        e.setRoll(e.getRoll()+roll);
    }
}
