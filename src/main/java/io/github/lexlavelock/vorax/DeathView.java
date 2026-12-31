package io.github.lexlavelock.vorax;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/** The victim stays at their own eyes. The server tells only that player about a fatal head bite. */
final class DeathView {
    private static LocalPlayer victim;
    private static Hunter feeding;
    private static int pending;
    private static boolean blackout,silent;
    private static SoundInstance crunch;
    private static int crunchTicks;
    private static volatile SoundEngine engine;
    private static volatile boolean reload;
    private static float yaw,pitch,roll,last;
    private static boolean following;
    private static boolean allowTurn;
    private static net.minecraft.world.phys.Vec3 face;
    private static int sample;

    static void soundReady(SoundEngine current){
        engine=current;
        reload=true;
    }

    static void feeding(Hunter hunter){
        var mc=Minecraft.getInstance();
        var p=mc.player;
        if(p!=null&&p.isDeadOrDying()&&hunter.remainsId()==p.getId()&&hunter.level()==mc.level){
            if(feeding!=hunter){
                following=false;
                allowTurn=deathCameraEnabled();
            }
            feeding=hunter;
            victim=p;
        }
    }

    private static boolean deathCameraEnabled(){
        // Only consulted once per meal. Leave disabled or unavailable death cameras alone.
        try{
            var type=Class.forName("com.raiiiden.ragdollified.config.RagdollifiedConfig");
            var flag=type.getField("ENABLE_DEATH_CAMERA").get(null);
            return Boolean.TRUE.equals(flag.getClass().getMethod("get").invoke(flag));
        }catch(ReflectiveOperationException|LinkageError|RuntimeException ignored){return false;}
    }

    static void headEaten(Hunter hunter){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level!=hunter.level()||mc.player.isSpectator())return;
        if(victim==mc.player&&(blackout||pending>0))return;
        victim=mc.player;
        silent=hunter.isSilent();
        // A direct bite can arrive just before the health update.
        pending=10;
        tick();
    }

    private static void gain(float volume){
        var current=engine;
        if(current!=null)current.updateCategoryVolume(SoundSource.MASTER,volume);
        else Minecraft.getInstance().getSoundManager().updateSourceVolume(SoundSource.MASTER,volume);
    }

    // The victim hears one close bite. The world sound still goes to witnesses.
    // Pause existing channels and keep new ones out until that bite finishes.
    static void filter(PlaySoundEvent event){
        if(crunch!=null&&event.getOriginalSound()!=crunch)event.setSound(null);
    }

    private static void beginBlackout(Minecraft mc){
        pending=0;
        blackout=true;
        reload=false;
        if(silent||mc.options.getSoundSourceVolume(SoundSource.MASTER)<=0||
            mc.options.getSoundSourceVolume(SoundSource.HOSTILE)<=0){
            gain(0);
            return;
        }
        var sounds=mc.getSoundManager();
        crunch=new SimpleSoundInstance(Vorax.BITE.get().getLocation(),SoundSource.HOSTILE,2.65f,.74f,
            SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        crunchTicks=0;
        sounds.pause();
        sounds.play(crunch);
    }

    private static void finishCrunch(Minecraft mc){
        if(crunch==null)return;
        var sounds=mc.getSoundManager();
        sounds.stop(crunch);
        crunch=null;
        if(!mc.isPaused())sounds.resume();
    }

    static void clear(){
        var mc=Minecraft.getInstance();
        finishCrunch(mc);
        if(blackout)gain(mc.options.getSoundSourceVolume(SoundSource.MASTER));
        victim=null;
        feeding=null;
        pending=0;
        blackout=false;
        following=false;
        face=null;
    }

    static void tick(){
        if(victim==null)return;
        var mc=Minecraft.getInstance();
        // Identity matters. Respawns can reuse the same entity ID.
        if(mc.player!=victim||mc.level!=victim.level()||victim.isSpectator()){
            clear();return;
        }
        if(!victim.isDeadOrDying()){
            if(pending<=0||--pending==0)clear();
            return;
        }
        if(pending>0)beginBlackout(mc);
        // Follow playback, including replacement resource packs. Bound a stalled channel.
        if(blackout&&(reload||crunch!=null&&(!mc.getSoundManager().isActive(crunch)||++crunchTicks>=100))){
            reload=false;
            gain(0);
            finishCrunch(mc);
        }
        if(feeding!=null&&(!feeding.isAlive()||feeding.action()!=Hunter.DEVOUR||
            feeding.remainsId()!=victim.getId()))feeding=null;
        if(!blackout&&feeding==null)clear();
    }

    static boolean dark(){
        return blackout&&victim==Minecraft.getInstance().player&&victim.isDeadOrDying();
    }

    private static boolean watching(){
        return feeding!=null&&!blackout&&victim==Minecraft.getInstance().player&&victim.isDeadOrDying();
    }

    static void face(Hunter h,net.minecraft.world.phys.Vec3 origin,org.joml.Matrix4f pose){
        if(h!=feeding||blackout||!allowTurn)return;
        sample=h.tickCount;
        face=origin.add(pose.m30()+.21*pose.m20(),pose.m31()+.21*pose.m21(),pose.m32()+.21*pose.m22());
    }
    // A ragdoll can land face down. Only rotate at its eyes. The position,
    // collision correction, camera type and mouse input remain untouched.
    static void turn(ViewportEvent.ComputeCameraAngles event){
        if(!allowTurn||!watching())return;
        var camera=event.getCamera();
        float partial=(float)event.getPartialTick(),initialRoll=event.getRoll();
        var mc=Minecraft.getInstance();
        if(!(mc.screen instanceof DeathScreen)||camera.getEntity()!=victim||!mc.options.getCameraType().isFirstPerson()||
            feeding.level()!=mc.level||feeding.action()!=Hunter.DEVOUR)return;
        float time=feeding.mealAge()+partial;
        if(!following||time<last-1){
            yaw=event.getYaw();pitch=event.getPitch();roll=Mth.wrapDegrees(initialRoll);
            following=true;last=time;
        }
        float dt=Mth.clamp(time-last,0,3);
        last=time;
        var contact=feeding.morsel();
        var focus=feeding.getPosition(partial).add(contact.x*.4,1.34+.8*contact.y,contact.z*.4);
        // Use a stable fallback if the hunter has not rendered this tick.
        if(face!=null&&feeding.tickCount-sample<=2)focus=focus.lerp(face,.62);
        var delta=focus.subtract(camera.getPosition());
        float aim=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        float tilt=6-(float)Math.toDegrees(Math.atan2(delta.y,Math.max(.18,delta.horizontalDistance())));
        float follow=1-(float)Math.exp(-dt*.32);
        float release=Stride.ease((time-LastMeal.END+16)/16);
        yaw+=Mth.clamp(Mth.wrapDegrees(Mth.rotLerp(release,aim,event.getYaw())-yaw)*follow,-15*dt,15*dt);
        pitch+=Mth.clamp((Mth.lerp(release,tilt,event.getPitch())-pitch)*follow,-12*dt,12*dt);
        roll+=Mth.clamp(Mth.wrapDegrees(Mth.rotLerp(release,Mth.clamp(roll,-13,13),initialRoll)-roll)*follow,-14*dt,14*dt);
        float blend=Stride.ease((release-.45f)/.55f);
        event.setYaw(Mth.rotLerp(blend,yaw,event.getYaw()));
        event.setPitch(Mth.lerp(blend,pitch,event.getPitch()));
        event.setRoll(Mth.rotLerp(blend,roll,initialRoll));
    }
}
