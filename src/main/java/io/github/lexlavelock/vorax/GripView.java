package io.github.lexlavelock.vorax;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Render-time turn for the one local player selected at the start of a grip. */
final class GripView {
    private static int owner=-1,stamp;
    private static float last,age,yaw,pitch,startYaw,startPitch,goalYaw,goalPitch;
    private static boolean active;
    private static double eyeHeight;
    private static int sampled,step;
    private static Vec3 prior,current;

    // STUN zeroes movement speed. Vanilla folds that into the player's
    // FOV multiplier, effectively zooming in 2x just as the hand closes.
    // Divide out only that speed factor, respecting the configured FOV,
    // effect scale, item-use modifiers and any other multiplicative zoom.
    static void fieldOfView(net.neoforged.neoforge.client.event.ComputeFovModifierEvent event){
        var p=event.getPlayer();
        var mc=Minecraft.getInstance();
        if(p!=mc.player||!p.hasEffect(Vorax.stun())||p.isScoping()||p.getAbilities().getWalkingSpeed()<=0||
            p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)>1.e-6)return;
        float scale=mc.options.fovEffectScale().get().floatValue();
        float raw=event.getFovModifier();
        if(raw<=0||raw>.55f)return;
        event.setNewFovModifier(event.getNewFovModifier()*
            Mth.lerp(scale,1f,2*raw)/Mth.lerp(scale,1f,raw));
    }

    static void track(Hunter h){
        var p=Minecraft.getInstance().player;
        if(p!=null&&h.captive()==p.getId()&&(h.action()==Hunter.HOLD||h.action()==Hunter.BITE)){
            if(owner!=h.getId()||stamp!=h.strikeTick()){
                owner=h.getId();stamp=h.strikeTick();active=false;sampled=-100;
            }
        }else if(owner==h.getId())owner=-1;
    }

    static void eyes(Hunter h,double height){
        if(h.getId()==owner){eyeHeight=height;sampled=h.tickCount;}
    }

    static void camera(ViewportEvent.ComputeCameraAngles event){
        if(owner<0)return;
        var mc=Minecraft.getInstance();
        var p=mc.player;
        if(p==null||mc.level==null||!p.isAlive()||p.isSpectator()||
            !(mc.level.getEntity(owner) instanceof Hunter h)||!h.isAlive()||h.captive()!=p.getId()||
            h.strikeTick()!=stamp||(h.action()!=Hunter.HOLD&&h.action()!=Hunter.BITE)||
            stamp-(int)mc.level.getGameTime() < -1){
            owner=-1;active=false;return;
        }
        if(event.getCamera().getEntity()!=p||!mc.options.getCameraType().isFirstPerson()){
            active=false;return;
        }
        float partial=(float)event.getPartialTick(),now=p.tickCount+partial;
        // The position packet resets both ends of vanilla camera interpolation
        // to the same spot. Restore the previous end of a short lift step.
        // Only the render history changes, never the physical/sent position.
        if(!active||p.tickCount-step>1){
            prior=current=p.position();
        }else if(step!=p.tickCount)prior=current;
        step=p.tickCount;
        current=p.position();
        if(prior.distanceToSqr(current)<.6*.6){
            p.xo=prior.x;p.yo=prior.y;p.zo=prior.z;
        }else prior=current;
        Vec3 d=h.getPosition(partial).subtract(p.getEyePosition(partial));
        double height=h.tickCount-sampled<=2?eyeHeight:2.68;
        float aim=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        float tilt=h.action()==Hunter.BITE?-6:
            (float)-Math.toDegrees(Math.atan2(d.y+height,Math.max(.48,d.horizontalDistance()-.45)));
        if(!active){
            last=now;age=0;active=true;
            yaw=startYaw=event.getYaw();pitch=startPitch=event.getPitch();
            goalYaw=yaw+Mth.wrapDegrees(aim-yaw);goalPitch=tilt;
        }
        float dt=Mth.clamp(now-last,0,1.5f);
        last=now;age+=dt;
        // Unwrap the goal relative to its previous bearing. Input during the
        // lift cannot reverse the chosen arc at the +/-180 degree boundary.
        float follow=1-(float)Math.exp(-.61*dt);
        goalYaw+=Mth.wrapDegrees(aim-goalYaw)*follow;
        // At arm's length a hand can raise the camera by a quarter of a
        // block in one tick. Let pitch settle faster than the horizontal arc.
        float rise=Mth.clamp((float)Math.abs(current.y-prior.y)*12,0,1);
        goalPitch=Mth.lerp(1-(float)Math.exp(-(.38+1.27*rise)*dt),goalPitch,tilt);
        float blend=Stride.ease(age/10);
        yaw=Mth.approach(yaw,Mth.lerp(blend,startYaw,goalYaw),27*dt);
        pitch=Mth.approach(pitch,Mth.lerp(blend,startPitch,goalPitch),13*dt);
        // Release exactly where the view ended. Never change sensitivity,
        // perspective or options, or replay mouse deltas after the throw.
        p.setYRot(yaw);p.yRotO=yaw;
        p.setXRot(pitch);p.xRotO=pitch;
        event.setYaw(yaw);event.setPitch(pitch);
    }
}
