package io.github.lexlavelock.vorax;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static io.github.lexlavelock.vorax.Skin.*;

/**
 * Contact constraints for the actual rotated mesh, after voxel clearance.
 * The matrices here are the matrices submitted to the vertex buffer. Work
 * in world axes relative to the feet, with no model scaling or UV changes.
 */
final class Rig {
    static final boolean VERIFY=Boolean.getBoolean("vorax.verifyGeometry");
    static long frames,links,detached,jawHits,missing,braced,throatHits,guarded;
    final Box nape=new Box(NECK),collar=new Box(NECK);
    final Box snout=VERIFY?new Box(MUZZLE):null,hinge=VERIFY?new Box(MOUTH):null,mandible=VERIFY?new Box(JAW):null;
    boolean extended,braceNeck;
    static double maxGap;
    static final class Box {
        final Part part;
        final Matrix4f pose;
        final Vector3f[] axis={new Vector3f(),new Vector3f(),new Vector3f()};
        final float x,y,z;
        Box(Part p){this(p,new Matrix4f());}
        Box(Part p,Matrix4f m){this(p,m,p.w(),p.h(),p.d());}
        Box(Part p,Matrix4f m,double w,double h,double d){
            part=p;pose=m;x=(float)(w*.5);y=(float)(h*.5);z=(float)(d*.5);
        }
        void axes(){
            axis[0].set(pose.m00(),pose.m01(),pose.m02());
            axis[1].set(pose.m10(),pose.m11(),pose.m12());
            axis[2].set(pose.m20(),pose.m21(),pose.m22());
        }
        void set(Matrix4f m){pose.set(m);axes();}
        void move(Vector3f direction,float amount){
            pose.translateLocal(amount*direction.x,amount*direction.y,amount*direction.z);
        }
        float extent(Vector3f n){
            return x*Math.abs(axis[0].dot(n))+y*Math.abs(axis[1].dot(n))+z*Math.abs(axis[2].dot(n));
        }
        void fit(Clearance c){
            // The ends already belong to the ribs and skull. Independently
            // fitting this short link to a wall twists it out of its socket.
            if(part==NECK){axes();return;}
            c.bone(pose,part.w(),part.h(),part.d());
            axes();
        }
    }
    final Box hips=new Box(WAIST),chest=new Box(BODY),neck=new Box(NECK),skull=new Box(HEAD);
    // Include the full upper reach of the lower teeth in the protected volume.
    final Box jaw=new Box(JAW,new Matrix4f(),JAW.w()+.004,JAW.h()+2*TEXEL,JAW.d()+.004);
    // Clear space directly in front of the moving throat texture.
    // Keep the collar behind the gums even when the head looks down.
    private final Box cavity=new Box(MOUTH,new Matrix4f(),MOUTH.w()+.035,MOUTH.h()+.022,8*TEXEL);
    final Box[] thigh={new Box(THIGH),new Box(THIGH)},shin={new Box(SHIN),new Box(SHIN)},
        foot={new Box(FOOT),new Box(FOOT)},upper={new Box(ARM),new Box(ARM)},fore,palm;
    private final Vector3f delta=new Vector3f(),cross=new Vector3f(),normal=new Vector3f();
    private final Quaternionf rotation=new Quaternionf();
    private final Matrix4f chestBase=new Matrix4f(),hipBase=new Matrix4f(),saved=new Matrix4f();
    private final Vector3f direction=new Vector3f();
    private float gap;
    Rig(Matrix4f[] arms,Matrix4f[] hands){
        fore=new Box[]{new Box(FOREARM,arms[0]),new Box(FOREARM,arms[1])};
        // Same wrist frame as Skin.digits after the hand's quarter turn.
        palm=new Box[]{new Box(PALM,hands[0],PALM.w(),PALM.d(),PALM.h()),
                       new Box(PALM,hands[1],PALM.w(),PALM.d(),PALM.h())};
    }

    private void axis(Box a,Box b,Vector3f n){
        float projection=delta.dot(n);
        float d=Math.abs(projection)-a.extent(n)-b.extent(n);
        if(d>gap){
            normal.set(n);
            if(projection<0)normal.negate();
            gap=d;
        }
    }
    // Use all 15 separating axes, including the edge pairs. A bounding
    // sphere misses the back corner of the rotating lower jaw.
    private float gap(Box a,Box b){
        delta.set(b.pose.m30()-a.pose.m30(),b.pose.m31()-a.pose.m31(),b.pose.m32()-a.pose.m32());
        gap=-Float.MAX_VALUE;
        for(int k=0;k<3;k++){
            axis(a,b,a.axis[k]);
            axis(a,b,b.axis[k]);
        }
        for(int i=0;i<3;i++)for(int k=0;k<3;k++){
            a.axis[i].cross(b.axis[k],cross);
            if(cross.lengthSquared()>.000001f)axis(a,b,cross.normalize());
        }
        return gap;
    }

    boolean connected(Box a,Box b){return gap(a,b)<-.003f;}
    private static final float SEAM=.012f;
    private boolean join(Box parent,Box child,Clearance c){
        for(int i=0;i<4;i++){
            float d=gap(parent,child);
            if(d<=-.004f)return true;
            child.move(normal,-d-SEAM);
            child.fit(c);
        }
        return gap(parent,child)<=0;
    }

    // A planted pad owns its world contact. Move the proximal segment first.
    // Only if it cannot span both joints are the distal links drawn inward.
    void chain(Box base,Box upper,Box lower,Box pad,Clearance c){
        lower.axes();pad.axes();
        if(gap(base,upper)<-.005f&&gap(upper,lower)<-.005f&&gap(lower,pad)<-.005f)return;
        // Terrain can displace the shaft after the contact was solved.
        // Keep the planted end fixed while taking up slack at the knee/elbow.
        if(gap(lower,pad)>-.004f)join(pad,lower,c);
        for(int pass=0;pass<3;pass++){
            join(base,upper,c);
            if(gap(upper,lower)>-.004f)join(lower,upper,c);
            if(gap(base,upper)<=0&&gap(upper,lower)<=0)break;
        }
        if(gap(base,upper)>0||gap(upper,lower)>0){
            // Re-aim from the shoulder/hip to the near end of the next bone.
            bridge(base,upper,lower,c);
            join(base,upper,c);
            if(gap(upper,lower)>0)join(upper,lower,c);
        }
        // A steep drop can put the entire fitted arm on the far side
        // of a ledge. Fold back toward the shoulder before moving the
        // wrist. Refit each solid so the recovery cannot enter the wall.
        if(gap(base,upper)>0){
            saved.set(upper.pose);
            for(int i=1;i<=4;i++){
                float t=.25f*i;
                upper.pose.set(saved).setTranslation(
                    saved.m30()+(base.pose.m30()-saved.m30())*t,
                    saved.m31()+(base.pose.m31()-saved.m31())*t,
                    saved.m32()+(base.pose.m32()-saved.m32())*t);
                if(i==4)upper.pose.set(base.pose);
                upper.fit(c);
                if(gap(base,upper)<=-.004f)break;
            }
            // At a one-block elbow the torso can clear the corner while
            // its longer thigh still projects through the previous wall.
            // Center the limb on the hip along a free axis before refitting
            // the shin. Keep the closest valid orientation if all are tight.
            if(gap(base,upper)>0)fold(base,upper,c);
            join(upper,lower,c);
        }
        if(gap(upper,lower)>0)fold(upper,lower,c);
    }
    private void fold(Box parent,Box child,Clearance c){
        float best=gap(parent,child);
        saved.set(child.pose);
        for(int axis=0;axis<3;axis++){
            child.pose.identity();
            if(axis==0)child.pose.rotateX(1.5707963f);
            if(axis==1)child.pose.rotateZ(1.5707963f);
            child.pose.setTranslation(parent.pose.m30(),parent.pose.m31(),parent.pose.m32());
            c.beginRigid();c.include(child.pose,child.part.w(),child.part.h(),child.part.d());
            if(!c.fitHead(child.pose))continue;
            child.axes();
            float distance=gap(parent,child);
            if(distance<best){best=distance;saved.set(child.pose);}
            if(best<-.004f)break;
        }
        child.set(saved);
    }

    private void bridge(Box base,Box mid,Box end,Clearance c){
        // Project onto the proximal ends of both shapes. This avoids
        // pulling shoulders toward the centre line when a hand is planted.
        float ax=base.pose.m30(),ay=base.pose.m31(),az=base.pose.m32();
        float bx=end.pose.m30(),by=end.pose.m31(),bz=end.pose.m32();
        if(mid!=neck){
            float side=Math.signum((ax-bx)*end.pose.m10()+(ay-by)*end.pose.m11()+(az-bz)*end.pose.m12());
            bx+=side*end.y*end.pose.m10();by+=side*end.y*end.pose.m11();bz+=side*end.y*end.pose.m12();
        }
        delta.set(bx-ax,by-ay,bz-az);
        if(delta.lengthSquared()<.0001f)return;
        delta.normalize();
        float a=base.extent(delta),b=mid==neck?end.extent(delta):.04f;
        mid.pose.rotation(rotation.rotationTo(0,1,0,delta.x,delta.y,delta.z)).setTranslation(
            (ax+bx+delta.x*(a-b))*.5f,(ay+by+delta.y*(a-b))*.5f,(az+bz+delta.z*(a-b))*.5f);
        mid.fit(c);
    }
    void core(Clearance c){
        // If a jamb pins the pelvis, take the last fraction of the
        // weight shift at the ribs before positioning the arms and head.
        if(!join(chest,hips,c))join(hips,chest,c);
    }
    private boolean inMouth(Box bone){
        delta.set(bone.pose.m30()-cavity.pose.m30(),bone.pose.m31()-cavity.pose.m31(),bone.pose.m32()-cavity.pose.m32());
        if(delta.dot(cavity.axis[2])+bone.extent(cavity.axis[2])<=-cavity.z)return false;
        // The void between the palate and the mandible is a wedge.
        // Material above the palate or below the jaw is outside it.
        // Treating a closed mouth as a box pushes the neck up through
        // the back of the skull when the hunter looks down.
        if(abovePalate(bone)<=0||belowJaw(bone)<=0)return false;
        return gap(cavity,bone)<-.0001f;
    }
    private float abovePalate(Box bone){
        Vector3f up=skull.axis[1];
        return bone.extent(up)-skull.y-(bone.pose.m30()-skull.pose.m30())*up.x
            -(bone.pose.m31()-skull.pose.m31())*up.y-(bone.pose.m32()-skull.pose.m32())*up.z;
    }
    private float belowJaw(Box bone){
        Vector3f up=jaw.axis[1];
        return bone.extent(up)+(bone.pose.m30()-jaw.pose.m30())*up.x
            +(bone.pose.m31()-jaw.pose.m31())*up.y+(bone.pose.m32()-jaw.pose.m32())*up.z;
    }
    private void behindThroat(Box bone,Clearance c){
        if(!inMouth(bone))return;
        if(VERIFY)guarded++;
        Vector3f front=cavity.axis[2];
        float depth=delta.dot(front)+bone.extent(front)+cavity.z;
        // When an overhang pushes the skull back past the shoulder,
        // the neck can be beside the mouth. Clear that side directly.
        // Pushing all the way back would separate it from the ribs.
        float up=abovePalate(bone),down=belowJaw(bone);
        float lateral=normal.dot(front)<.25f?-gap:Float.MAX_VALUE;
        if(Math.min(up,down)<Math.min(depth,lateral)+.01f){
            if(up<=down)bone.move(skull.axis[1],up+.006f);
            else bone.move(jaw.axis[1],-down-.006f);
        }else if(depth>.036f+lateral)bone.move(normal,lateral+.009f);
        else bone.move(front,-depth-.009f);
        bone.fit(c);
    }

    void throat(Clearance c){
        extended=braceNeck=false;
        behindThroat(neck,c);
        if(gap(chest,neck)<-.005f&&gap(neck,skull)<-.005f&&!inMouth(neck))return;
        // Take up small gaps along the existing line of the neck before
        // rebuilding the joint around a different axis.
        join(chest,neck,c);
        join(skull,neck,c);
        behindThroat(neck,c);
        if(gap(chest,neck)<=0&&gap(neck,skull)<=0&&!inMouth(neck))return;
        bridge(chest,neck,skull,c);
        for(int i=0;i<3;i++){
            join(chest,neck,c);
            behindThroat(neck,c);
            if(gap(neck,skull)<-.002f&&gap(chest,neck)<=0&&!inMouth(neck))return;
            join(skull,neck,c);
        }
        behindThroat(neck,c);
        if(gap(neck,skull)>0||inMouth(neck)){
            // Anchor inside the already cleared skull. The existing collar
            // takes up any distance back to the ribs without moving the head.
            neck.set(skull.pose);
            // Come out behind the hinge. Looking down puts the back
            // of the cranium *above* the neck, so use its lower edge.
            neck.pose.translate(0,-.218f,-.202f);
            neck.fit(c);
            if(gap(neck,skull)>-.003f||inMouth(neck)){
                neck.pose.set(skull.pose).translate(0,-.032f,-2*TEXEL);
                neck.axes();
            }
        }
        if(gap(chest,neck)<=0)return;
        // A deep lunge or a hard landing exposes the base of the nape.
        // Bring a second overlapping collar out of the chest as needed.
        extended=true;
        nape.set(neck.pose);
        join(chest,nape,c);
        behindThroat(nape,c);
        if(gap(nape,neck)>0||gap(chest,nape)>0){
            bridge(chest,nape,neck,c);
            join(chest,nape,c);
            join(neck,nape,c);
            behindThroat(nape,c);
            // At maximum extension seat the base on the breastbone.
            // Slide an overlapping section out without stretching the UVs.
            if(gap(chest,nape)>0){
                collar.set(nape.pose);
                join(chest,collar,c);
                behindThroat(collar,c);
                braceNeck=true;
            }
        }
        // If fitting an extreme downward look displaced the middle
        // link, bridge to the breastbone from the head end. Spread
        // any excess reach across two rigid overlapping pieces.
        if(gap(nape,neck)>0||(!braceNeck?gap(chest,nape)>0:gap(chest,collar)>0||gap(collar,nape)>0)){
            braceNeck=true;
            for(int pass=0;pass<3;pass++){
                join(neck,nape,c);behindThroat(nape,c);
                bridge(chest,collar,nape,c);
                join(chest,collar,c);join(nape,collar,c);behindThroat(collar,c);
                if(gap(chest,collar)<=0&&gap(collar,nape)<=0&&gap(nape,neck)<=0)break;
                join(collar,nape,c);
            }
            if(gap(nape,neck)>0){
                // Take up residual play on the shorter skull link. A
                // jaw correction can have left it entirely inside the
                // cranium, with plenty of room to slide toward the nape.
                saved.set(neck.pose);
                join(nape,neck,c);
                if(inMouth(neck)||gap(neck,skull)>0)neck.set(saved);
            }
        }
    }
    // A wall can use spare space in front of the ribs, never push them
    // back or lever the jaw through them. gap gives the outward normal.
    float jawSpace(){
        return Math.min(gap(chest,jaw),gap(hips,jaw));
    }
    void limitNudge(Vector3f shift){
        if(shift.lengthSquared()<1e-12f)return;
        limitNudge(chest,shift);
        limitNudge(hips,shift);
    }
    private void limitNudge(Box part,Vector3f shift){
        float room=Math.max(0,gap(part,jaw)-.004f);
        float inward=-shift.dot(normal);
        if(inward>room)shift.fma(inward-room,normal);
    }
    // When a wall stops the muzzle, yield at the spine. Resolve the chest
    // first, then the waist, and refit the shoulders to the new ribs.
    private boolean yieldFromJaw(Box part,Clearance c){
        if(gap(jaw,part)>.002f)return true;
        saved.set(part.pose);
        direction.set(normal);
        for(int k=0;k<7;k++){
            if(k>0){
                part.set(saved);
                direction.set(k<=3?jaw.axis[k-1]:part.axis[k-4]);
                if(delta.set(saved.m30()-jaw.pose.m30(),saved.m31()-jaw.pose.m31(),saved.m32()-jaw.pose.m32()).dot(direction)<0)
                    direction.negate();
            }
            float depth=jaw.extent(direction)+part.extent(direction)-delta.dot(direction);
            part.move(direction,depth+.012f);
            part.fit(c);
            if(gap(jaw,part)>.002f)return true;
        }
        part.set(saved);
        return false;
    }
    boolean makeRoom(Clearance c){
        chestBase.set(chest.pose);hipBase.set(hips.pose);
        if(!yieldFromJaw(chest,c))return false;
        join(chest,hips,c);
        if(yieldFromJaw(hips,c)&&gap(chest,hips)<=0&&clearJaw()){
            if(VERIFY)braced++;
            return true;
        }
        chest.set(chestBase);hips.set(hipBase);
        return false;
    }
    // Match the hierarchy in Skin.head, including the two half rotations.
    void mouth(Matrix4f head,float angle){
        skull.set(head);
        cavity.pose.set(head).translate(0,-3*TEXEL,-2*TEXEL).rotateX(angle*.5f)
            .translate(0,0,(2+.49f*angle)*TEXEL+cavity.z);
        cavity.axes();
        jaw.pose.set(head).translate(0,-3*TEXEL,-2*TEXEL).rotateX(angle)
            .translate(0,0,5.5f*TEXEL);
        jaw.axes();
    }
    boolean clearJaw(){return gap(chest,jaw)>.002f&&gap(hips,jaw)>.002f;}
    // Switching minimum-penetration axes every frame makes a turning
    // mandible pop between a sideways and an upward correction. For a free
    // neck, separate along one direction, taking the shortest valid lift
    // across all face normals and edge pairs. delta points from ribs to jaw.
    private float clearanceAlong(Box part,Vector3f axis){
        float projection=direction.dot(axis);
        if(Math.abs(projection)<.001f)return Float.POSITIVE_INFINITY;
        float radius=part.extent(axis)+jaw.extent(axis);
        return (radius+.007f-Math.copySign(1,projection)*delta.dot(axis))/Math.abs(projection);
    }
    private float chinLift(Box part){
        float lift=Float.POSITIVE_INFINITY;
        for(int i=0;i<3;i++){
            lift=Math.min(lift,clearanceAlong(part,part.axis[i]));
            lift=Math.min(lift,clearanceAlong(part,jaw.axis[i]));
            for(int k=0;k<3;k++){
                part.axis[i].cross(jaw.axis[k],cross);
                if(cross.lengthSquared()>.000001f)lift=Math.min(lift,clearanceAlong(part,cross.normalize()));
            }
        }
        return lift;
    }
    boolean liftOverLip(Matrix4f head,net.minecraft.core.Direction to){
        Box part=chest;
        if(gap(part,jaw)>.002f){part=hips;if(gap(part,jaw)>.002f)return true;}
        // A single push axis in the ledge frame avoids the contact normal
        // switching from the shoulder to the chin halfway through a lift.
        direction.set(to.getStepX()*.86f,.51f,to.getStepZ()*.86f);
        float amount=chinLift(part);
        if(amount>.40f)return false;
        head.translateLocal(amount*direction.x,amount*direction.y,amount*direction.z);
        return true;
    }
    void liftJaw(Matrix4f head,Quaternionf upright,boolean walking){
        Box part=chest;
        float d=gap(part,jaw);
        if(d>.002f){part=hips;d=gap(part,jaw);}
        if(d>.002f)return;
        if(upright!=null){
            // Slide out as well as up. The projecting chin clears the front
            // of the breastbone without levering the skull above the neck.
            if(walking){
                // Separate toward the turned chin. Pushing along the spine's
                // forward axis instead would jack up a sideways-looking head.
                direction.set(delta.x,.18f,delta.z).normalize();
            }else direction.set(0,.72f,.694f).rotate(upright);
            float amount=chinLift(part);
            if(amount<.42f){
                head.translateLocal(amount*direction.x,amount*direction.y,amount*direction.z);
                return;
            }
        }
        float lift=.010f-d;
        head.translateLocal(normal.x*lift,normal.y*lift,normal.z*lift);
    }

    void measuredJaw(Matrix4f rendered){
        mandible.set(rendered);
        jaw.pose.set(rendered).translate(0,TEXEL,0);
        jaw.axes();
    }
    private void check(Box a,Box b){
        float d=gap(a,b);
        links++;
        if(d>.0001f){
            detached++;
            if(detached<=16||d>maxGap)System.out.println("VORAX SEAM "+label(a)+"-"+label(b)+" "+d);
            maxGap=Math.max(maxGap,d);
        }
    }
    private String label(Box a){
        return a==snout?"snout":a==hinge?"throat":a==mandible?"jaw":a==hips?"hips":a==chest?"ribs":a==skull?"head":a==neck?"neck":a==nape?"nape":a==collar?"collar":
            a.part==THIGH?"thigh":a.part==SHIN?"shin":a.part==ARM?"arm":a.part==FOREARM?"forearm":a.part==FOOT?"foot":"palm";
    }
    void verify(boolean drawn){
        frames++;
        if(!drawn)missing++;
        if(!clearJaw())jawHits++;
        if(inMouth(neck)||extended&&inMouth(nape)||braceNeck&&inMouth(collar))throatHits++;
        check(skull,snout);check(skull,hinge);check(hinge,mandible);
        check(chest,hips);
        if(extended){
            if(braceNeck){check(chest,collar);check(collar,nape);}else check(chest,nape);
            check(nape,neck);
        }else check(chest,neck);
        check(neck,skull);
        for(int i=0;i<2;i++){
            check(hips,thigh[i]);check(thigh[i],shin[i]);check(shin[i],foot[i]);
            check(chest,upper[i]);check(upper[i],fore[i]);check(fore[i],palm[i]);
        }
    }
}
