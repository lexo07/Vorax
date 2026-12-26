package io.github.lexlavelock.vorax;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static io.github.lexlavelock.vorax.Mantle.blend;

/** Coordinates on a vertical rock face and on the actual upper tread.
 * Positive depth is over the edge. Height zero is the top of the stone. */
final class ClimbPose {
    private final Quaternionf body=new Quaternionf();
    private final Vector3f tmp=new Vector3f();
    private Vec3 origin;
    private Direction front;
    private int lead;
    private boolean left,right;
    float time,wall,weight,haul,cross,knee,tilt,pull,push,load,settle,stand;
    private float attach,spaceBack;

    Quaternionf aim(Hunter h,float partial,float dt,boolean initial,Vec3 pos,Quaternionf normal){
        int age=h.mantleAge();
        boolean active=age>=0&&age<Mantle.FINISH&&h.action()==Hunter.IDLE&&h.isAlive();
        boolean ascent=h.side().getAxis().isHorizontal()&&h.aim()!=0&&h.action()==Hunter.IDLE;
        attach=initial?(ascent?1:0):Mth.approach(attach,ascent?1:0,dt*(ascent?.205f:.133f));
        weight=0;
        if(active){
            time=age+partial;lead=h.mantleLead();front=h.mantleFace();
            left=h.spread(-1);right=h.spread(1);
            origin=h.mantleLip().subtract(pos);
            pull=Mantle.pull(time);
            push=Mantle.push(time);
            haul=Mantle.rise(time);
            load=Mantle.load(time);
            settle=blend(time,Mantle.KNEE+1,Mantle.HEEL+1)*(1-blend(time,Mantle.RELEASE,Mantle.FINISH-1));
            stand=blend(time,Mantle.RELEASE,Mantle.FINISH);
            cross=blend(time,Mantle.CLEAR-2,Mantle.ACROSS);
            knee=blend(time,Mantle.CLEAR,Mantle.HEEL);
            tilt=Mth.HALF_PI*(1-Mantle.pitch(time));
            // Never drag a recovering limb back to the ledge after a
            // knockback, a quick turn or a sprint away from the landing.
            double drift=origin.relative(front,.5).horizontalDistance();
            weight=blend(time,0,Mantle.FIRST)*(1-stand)*
                (1-blend((float)drift,1.03f,1.86f));
            if(weight>0){
                body.rotationY((float)Math.atan2(front.getStepX(),front.getStepZ())).rotateX(-tilt);
                normal.slerp(body,weight);
            }
        }
        wall=Stride.ease(attach)*(1-weight);
        return normal;
    }

    // Transform a world-space contact back into the current, smoothed
    // torso frame, including the half-block pivot used by the renderer.
    private Vec3 at(Quaternionf q,double lateral,double height,double depth){
        double x=origin.x+front.getStepX()*depth+front.getStepZ()*lateral;
        double z=origin.z+front.getStepZ()*depth-front.getStepX()*lateral;
        q.transformInverse(tmp.set((float)x,(float)(origin.y+height-.5),(float)z));
        return new Vec3(tmp.x,tmp.y+.5,tmp.z);
    }
    Direction forward(){return front;}
    void allowRoom(Vec3 sight,float dt){
        if(weight==0){spaceBack=0;return;}
        double distance=sight==null?4:Math.hypot(sight.x-origin.x,sight.z-origin.z);
        float retreat=.64f*(1-blend((float)distance,1.70f,2.39f));
        spaceBack=Mth.approach(spaceBack,retreat,.10f*dt);
    }
    // Start by peering just over the stone. Reach forward with the
    // chin before rolling the shoulders, so the jaw clears the chest.
    Vec3 skull(Quaternionf q,Vec3 neck){
        double forward=-.219+.20*pull+.513*blend(time,Mantle.DRIVE-2,Mantle.CLEAR-2);
        double height=.425+.034*load-.083*push+.042*settle;
        q.transformInverse(tmp.set((float)(front.getStepX()*forward),(float)height,(float)(front.getStepZ()*forward)));
        return neck.add(.029*bias()+tmp.x,tmp.y,tmp.z);
    }
    Vec3 hips(Quaternionf q){
        return at(q,lead*(-.115+.135*pull-.114*push+.205*knee-.096*load-.065*settle),
            -1.09+.22*pull+.53*push+.87*cross+.34*knee-.052*load-.085*settle+.41*blend(time,Mantle.HEEL+1,Mantle.FINISH),
            -.88+.081*pull+.136*push+.45*cross+.36*knee+.06*load+.075*settle+.22*stand-.445*spaceBack*cross);
    }
    Vec3 ribs(Quaternionf q){
        // A small give on the second catch, then the shoulders pass the
        // edge before the hips. The first bent knee takes the load.
        return at(q,lead*(.139+.064*pull-.31*load-.26*push+.085*knee-.154*settle),
            -.14-.122*load+.31*pull+.49*push+.32*cross+.33*knee-.12*settle+.56*blend(time,Mantle.HEEL,Mantle.FINISH-1),
            -.72+.19*pull+.27*push+.46*cross+.322*knee+.08*load+.047*settle-.093*stand-spaceBack*cross);
    }
    boolean spread(int sign){return sign<0?left:right;}
    float plant(int sign){
        return Mantle.palm(time,sign==lead);
    }
    Vec3 hand(Quaternionf q,int sign){
        boolean first=sign==lead;
        float place=Mantle.reachTime(time,first);
        double arc=4*place*(1-place);
        boolean wide=spread(sign);
        return at(q,sign*(Mantle.width(first,wide)+.16*arc),Hunter.PAD_LIFT+.37*arc,
            Mantle.reach(first,wide)*place-.22*(1-place));
    }
    Vec3 toe(Quaternionf q,int sign){
        // Unweight the outside foot, clear the corner in the air, then
        // tuck it under the ribs. The other toe stays on the face.
        boolean first=sign!=lead;
        float t=Mantle.step(time,first);
        double rise=blend(t,0,.60f),down=blend(t,.65f,1);
        double up=first?-1.08:-1.67;
        double y=Mth.lerp(rise,up,.45)-(.45-Hunter.PAD_LIFT)*down;
        double push=blend(t,.54f,1);
        double out=-Hunter.PAD_LIFT-.29*4*t*(1-t)+(first?.64:.39)*push;
        double lane=Mth.lerp(blend(t,.29f,.67f),.26,Mantle.toeLane(first,spread(sign)));
        return at(q,sign*(lane+.25*4*t*(1-t)*(1-blend(t,.37f,.67f))),y,out);
    }
    // The torso turns through ninety degrees. Keep the loaded elbow
    // above the rock in world space instead of rotating it into stone.
    Vec3 elbowPole(Quaternionf rotation,int sign){
        double out=sign*(1.12-.31*push+.13*knee),back=.71+.34*cross;
        double up=1.19-.32*push;
        rotation.transformInverse(tmp.set((float)(front.getStepZ()*out-front.getStepX()*back),
            (float)up,(float)(-front.getStepX()*out-front.getStepZ()*back)));
        return new Vec3(tmp.x,tmp.y,tmp.z);
    }
    void seat(org.joml.Matrix4f pad,int sign){
        boolean first=sign==lead;
        boolean wide=spread(sign);
        double reach=Mantle.reach(first,wide),side=sign*Mantle.width(first,wide);
        pad.rotationY((float)Math.atan2(front.getStepX(),front.getStepZ())).setTranslation(
            (float)(origin.x+front.getStepX()*reach+front.getStepZ()*side),
            (float)(origin.y+Hunter.PAD_LIFT),
            (float)(origin.z+front.getStepZ()*reach-front.getStepX()*side));
    }
    float palmPitch(Quaternionf rotation){
        rotation.transform(tmp.set(0,0,1));
        return (float)Math.asin(Mth.clamp(tmp.y,-1,1));
    }
    float toePitch(Quaternionf rotation,int sign){
        return palmPitch(rotation)-Mth.HALF_PI*(1-blend(Mantle.step(time,sign!=lead),.25f,.7f));
    }
    double bias(){return lead*((1-2*haul-.64*load)*(1-knee)-.38*settle);}
}
