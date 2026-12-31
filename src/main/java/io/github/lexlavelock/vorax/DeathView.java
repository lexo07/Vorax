package io.github.lexlavelock.vorax;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.minecraft.util.Mth;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;

/** The victim stays at their own eyes. The server tells only that player about a fatal head bite. */
final class DeathView {
    private static LocalPlayer victim;
    private static Hunter feeding;
    private static int pending;
    private static boolean blackout;
    private static volatile SoundEngine engine;
    private static volatile boolean reload;
    private static float yaw,pitch,roll,last;
    private static boolean following;
    private static boolean allowTurn;
    private static net.minecraft.world.phys.Vec3 face;
    private static int sample;
    private static Action respawn,quit;

    private record Action(Button button,int x,int y,int width) {
        Action(Button button){this(button,button.getX(),button.getY(),button.getWidth());}
        void move(int left,int top,int size){
            button.setX(left);button.setY(top);button.setWidth(size);
        }
        void restore(){move(x,y,width);}
    }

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
        victim=mc.player;
        // A direct bite can arrive just before the health update.
        pending=10;
        tick();
    }

    private static void gain(float volume){
        var current=engine;
        if(current!=null)current.updateCategoryVolume(SoundSource.MASTER,volume);
        else Minecraft.getInstance().getSoundManager().updateSourceVolume(SoundSource.MASTER,volume);
    }

    static void clear(){
        if(blackout)gain(Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.MASTER));
        restoreButtons();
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
        if(pending>0||blackout&&reload){
            pending=0;
            blackout=true;
            reload=false;
            gain(0);
        }
        if(feeding!=null&&(!feeding.isAlive()||feeding.action()!=Hunter.DEVOUR||
            feeding.remainsId()!=victim.getId()))feeding=null;
        if(!blackout&&feeding==null)clear();
    }

    static boolean dark(){
        return blackout&&victim==Minecraft.getInstance().player&&victim.isDeadOrDying();
    }

    static boolean watching(){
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

    private static void restoreButtons(){
        if(respawn==null)return;
        respawn.restore();quit.restore();
        respawn=quit=null;
    }
    // Put the two vanilla actions below the face. Move the actual widgets
    // so mouse, keyboard, narrator and hardcore spectate keep working.
    // Leave custom death screen layouts from other mods alone.
    private static void actions(Screen screen){
        var children=screen.children();
        if(respawn!=null&&children.size()==2&&children.get(0)==respawn.button&&children.get(1)==quit.button)return;
        restoreButtons();
        if(children.size()!=2||!(children.get(0) instanceof Button first)||!(children.get(1) instanceof Button second)
            ||first.getX()!=second.getX()||first.getWidth()!=200||second.getWidth()!=200
            ||first.getY()>=second.getY()||screen.width<280)return;
        respawn=new Action(first);quit=new Action(second);
        int width=Math.min(160,(screen.width-24)/2),top=screen.height-30;
        respawn.move(screen.width/2-width-3,top,width);
        quit.move(screen.width/2+3,top,width);
    }

    // The normal red wash and death text obscure a first-person feeding.
    static boolean draw(Screen screen,GuiGraphics graphics,int x,int y,float partial){
        if(!(screen instanceof DeathScreen)||victim==null||victim!=Minecraft.getInstance().player||
            !victim.isDeadOrDying()||!blackout&&feeding==null)return false;
        if(blackout)graphics.fill(0,0,screen.width,screen.height,0xff000000);
        actions(screen);
        for(var child:screen.children())if(child instanceof Renderable widget)widget.render(graphics,x,y,partial);
        return true;
    }
}
