package io.github.lexlavelock.vorax;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Matrix4f;
import net.minecraft.world.phys.Vec3;

/** Render-time inertia in ticks. Only free motion is filtered. The skull,
 * teeth and neck still pass through the rigid contact solver afterwards. */
final class HeadMotion {
    private static final double TURN=2*Math.PI/3;
    private static final class Axis {
        double value=Double.NaN, velocity;

        double follow(double goal,double dt,double rate,double limit,boolean reset){
            if(reset||!Double.isFinite(value)){
                value=goal;velocity=0;
            }else if(dt>0){
                // Exact critically damped response to a constant target. Bound
                // the acceleration demand when the target suddenly switches.
                double max=2*limit/rate;
                double error=Mth.clamp(value-goal,-max,max);
                double k=velocity+rate*error;
                double decay=Math.exp(-rate*dt);
                double travel=(error+k*dt)*decay-error;
                value+=Mth.clamp(travel,-limit*dt,limit*dt);
                velocity=Mth.clamp((velocity-rate*k*dt)*decay,-limit,limit);
            }
            return value;
        }
    }
    private final Axis x=new Axis(),height=new Axis(),z=new Axis();
    private final Axis pan=new Axis(),pitch=new Axis(),roll=new Axis();
    private float yawOffset,pitchOffset;
    float tilt;

    Vec3 suspend(Vec3 target,Vec3 neck,double level,float step,float dt,boolean free){
        // Horizontal movement follows the body, not a point in the cave.
        // Only height uses the world frame so a riser cannot kick the chin.
        boolean reset=!free||dt>=3||Math.abs(height.value-level)>1.65;
        double side=x.follow(target.x,dt,1.94,.20,reset);
        double forward=z.follow(target.z,dt,1.84,.20,reset);
        double y=height.follow(level,dt,Mth.lerp(step,2.05,.73),.215+.17*step,reset);
        if(reset)return target;
        // When dropping to the next tread, the ribs arrive first. Use
        // the remaining neck travel rather than hanging from the old step.
        double room=1-step;
        double offset=Mth.clamp(y-level,-.29,.13+.05*room);
        return new Vec3(Mth.clamp(side,neck.x-.35,neck.x+.35),
            Mth.clamp(target.y+offset,neck.y-.095,neck.y+.38+.03*room),
            Mth.clamp(forward,target.z-.20,Math.min(target.z+.20,neck.z+.45+.21*room)));
    }

    void turn(float yaw,float down,float lean,float dt,boolean tracking,boolean held,
              float stride,float beat,float tremor,float breath){
        float baseYaw=yaw,basePitch=down;
        // A target directly behind the spine must not alternate between
        // the opposite neck stops on successive samples of atan2.
        if(tracking&&Math.abs(yaw)>2.83&&Math.abs(pan.value)>1.65)
            yaw=(float)Math.copySign(TURN,pan.value);
        double want=Mth.clamp(yaw,-TURN,TURN);
        if(tracking){
            // The sockets follow the quarry. Leave a small amount of play
            // for the stride and a delayed roll from the loaded shoulder.
            want+=.022*stride*Math.sin(beat-1.24)+.027*tremor;
            down+=.030f*stride*(float)Math.cos(2*beat-1.73)+.011f*breath;
        }
        double a=pan.follow(Mth.clamp(want,-TURN,TURN),dt,tracking?1.45:1.12,.220,held||dt>=3);
        double b=pitch.follow(down,dt,tracking?1.52:1.25,.151,held||dt>=3);
        tilt=(float)roll.follow(lean,dt,1.19,.118,held||dt>=3);
        yawOffset=(float)a-baseYaw;
        pitchOffset=(float)b-basePitch;
    }
    // The animation keeps its own history. Only the small displacement due
    // to stone has inertia here, and it never becomes a new rest position.
    private final Axis contactX=new Axis(),contactY=new Axis(),contactZ=new Axis();
    private float nearStone;
    void contact(org.joml.Vector3f offset,float room,float dt,boolean reset){
        float weight=Stride.ease(offset.length()/.065f);
        nearStone=reset?weight:Mth.approach(nearStone,weight,.46f*dt);
        offset.mul(Stride.ease((room-.004f)/.112f));
        offset.set((float)contactX.follow(offset.x,dt,1.08,.057,reset),
                   (float)contactY.follow(offset.y,dt,1.08,.031,reset),
                   (float)contactZ.follow(offset.z,dt,1.08,.057,reset));
    }
    private final Quaternionf start=new Quaternionf(),end=new Quaternionf();
    void limit(Matrix4f next,Matrix4f last,float dt,float verticalTravel,boolean walking){
        // Take the last fitted height into the new foot frame before limiting
        // travel. Otherwise a rising tread is counted twice.
        float oldY=last.m31()-verticalTravel;
        float dx=next.m30()-last.m30(),dy=next.m31()-oldY,dz=next.m32()-last.m32();
        float length=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
        float amount=Math.min(1,(walking?.17f:.30f)*dt/Math.max(.00001f,length));
        // Soften sudden reversals on the wall side of the stride. Stop using
        // the filter in open space, and never hold a position in world space.
        if(nearStone>0)amount=Math.min(amount,1-nearStone*(float)Math.exp(-1.19f*dt));
        limitTurn(next,last,dt);
        next.setTranslation(last.m30()+dx*amount,oldY+dy*amount,last.m32()+dz*amount);
    }
    void limitTurn(Matrix4f next,Matrix4f last,float dt){
        last.getNormalizedRotation(start);next.getNormalizedRotation(end);
        float arc=2*(float)Math.acos(Math.min(1,Math.abs(start.dot(end))));
        if(arc>.205f*dt){
            float x=next.m30(),y=next.m31(),z=next.m32();
            next.rotation(start.slerp(end,.205f*dt/arc)).setTranslation(x,y,z);
        }
    }
    float yaw(float goal){
        float angle=goal+yawOffset;
        if(angle>Mth.PI)angle-=Mth.TWO_PI;
        if(angle< -Mth.PI)angle+=Mth.TWO_PI;
        // A re-aim from the corrected hinge never overrides the neck spring.
        return Mth.clamp(angle,(float)pan.value-.042f,(float)pan.value+.042f);
    }
    float down(float goal){return Mth.clamp(goal+pitchOffset,(float)pitch.value-.042f,(float)pitch.value+.042f);}
}
