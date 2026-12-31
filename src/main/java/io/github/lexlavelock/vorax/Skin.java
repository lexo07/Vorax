package io.github.lexlavelock.vorax;

import java.util.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;


/** Local axes: Y is the surface normal, Z faces forward. All lengths are in blocks.
 * Interpolate the contact frame; articulate the limbs between actual endpoints. */
final class Skin extends EntityRenderer<Hunter> {
    static final ResourceLocation HIDE=ResourceLocation.fromNamespaceAndPath(Vorax.ID,"textures/entity/hide.png");
    static final int[] SIDES={-1,1};
    static final class Motion {
        Quaternionf rotation;
        Vec3 pos,renderOrigin;
        final org.joml.Matrix4f inverse=new org.joml.Matrix4f();
        final org.joml.Vector3f look=new org.joml.Vector3f();
        float feeding,swallow,chewing,mealHeight,stareTime,landedAt=-100;
        float shelf,lowerHead,witness,attackStart=-100,reachOut;
        float watching,poise,guard,primed;
        Hunter.Phase lastPhase;
        Vec3 supper=v(0,0,1.32);
        final MealPose meal=new MealPose();
        float follow,force,retract,maulReach;
        float gazeX,gazeY,aimError,bite,openBite,chomp,hoist,voice,jaw,fringe,headTilt,headYaw;
        float rim=-1,drag,stepIn,firstStep,emerge;
        float twitchAt=-100,nextTwitch=12,jerk,kick,aftershock;
        int hookSide;
        Vec3 wallGrip;
        Direction gripFront;
        boolean wrap;
        final Matrix4f[] pad={new Matrix4f(),new Matrix4f()},fore={new Matrix4f(),new Matrix4f()};
        final Vec3[] loose=new Vec3[2];
        final boolean[] fitted=new boolean[2];
        final Rig rig=new Rig(fore,pad);
        final HitReaction wound=new HitReaction();
        float sprint,sprintPose,walking,armPace,shiver,echo;
        final HeadMotion head=new HeadMotion();
        final ClimbPose climb=new ClimbPose();
        final Matrix4f animatedHead=new Matrix4f(),solvedHead=new Matrix4f();
        boolean headValid;
        final RestPose rest;
        double rawLevel,renderLevel;
        float stepWeight;
        float catchWall,peel,peek,peekLean=.5f,snapOpen,snapDrive,stare,cant,tilt,unwind,shift,breathing,biteEye=1.62f;
        float freeArm,guardArm;
        final java.util.SplittableRandom rhythm;
        final float tempo,offset,restSide;
        Motion(Hunter hunter){
            rhythm=new java.util.SplittableRandom(hunter.getUUID().getLeastSignificantBits());
            rest=new RestPose(hunter.getUUID().getMostSignificantBits());
            tempo=.81f+.38f*rhythm.nextFloat();
            offset=6.28f*rhythm.nextFloat();
            restSide=rhythm.nextBoolean()?1:-1;
        }
        Vec3 sight,lastEyes,release=Vec3.ZERO;
        float lastLook=-100, drawBack;
        final Vec3[] heldPalm=new Vec3[2];
        float bound,leaping,jawDrive,fangClose;
        float gather,drive,cornerWeight;
        int outside;
        float sideRoom=1;
        final CrawlMotion crawl=new CrawlMotion();
        float tuck,duck,stand,squeeze,slot,slope;
        float lower=-1,settling,dropSide;
        float work,slam,draw,brace,heft,haul,driveOut,rising;
        double terrain;
        Vec3 workAt=Vec3.ZERO;
        float balance,bank,surge,fall,counter;
        float load,carry,strike,clock,bent,low,loom,move,phase,actionStart;
        float turn,heading,pan,nod,neckYaw,neckPitch,scan,scanPitch,twist,searchAt;
        float coil,air,impact,smell,hear,earSide,listenShift,listenCheck,shout,grade,dt,drawLoad;
        final Vec3[] palms=new Vec3[2],elbows=new Vec3[2];
        final float[] wristPitch=new float[2],room=new float[4],drawIn=new float[2];
        final float[] tuckedElbow=new float[2];
        int roomTick=-1;
        final boolean[] closeWall=new boolean[2];
        float headSpace;
        float roof=4;
        Stride gait;
        int action,nextDrop=4;
        final Clearance contacts=new Clearance();
    }
    final WeakHashMap<Hunter,Motion> states=new WeakHashMap<>();
    final Quaternionf rot=new Quaternionf();
    final PoseStack matrix=new PoseStack();
    PoseStack outer;VertexConsumer buffer;int light,overlay;
    Clearance clearance;


    Skin(EntityRendererProvider.Context c){super(c);shadowRadius=.48f;}
    public ResourceLocation getTextureLocation(Hunter h){return HIDE;}
    static float sin(double x){return (float)Math.sin(x);}
    static float cos(double x){return (float)Math.cos(x);}
    static Vec3 v(double x,double y,double z){return new Vec3(x,y,z);}
    record Part(ModelPart.Cube mesh,double w,double h,double d){
        Part(int u,int v,int w,int h,int d){
            this(new ModelPart.Cube(u,v,-w/2f,-h/2f,-d/2f,w,h,d,0,0,0,false,128,64,
                d==0?EnumSet.of(Direction.SOUTH):EnumSet.allOf(Direction.class)),w/12.,h/12.,d/12.);
        }
    }
    // The face has two 2x1 texel sockets centred two texels off the
    // midline. Leave 1/4 texel at the sides and 1/8 above and below
    // the gaze even at maximum deflection. The quad has no side faces.
    static final float TEXEL=1f/12f, PLANT=Hunter.PAD_LIFT;
    static final float EYE_RADIUS=TEXEL*.25f,SOCKET_X=2*TEXEL,SOCKET_Y=.5f*TEXEL;
    static final float PAN=.5f*TEXEL,TILT=.125f*TEXEL;
    static final Part HEAD=new Part(0,0,8,6,8), MUZZLE=new Part(0,56,5,2,6),
        BRIDGE=new Part(22,55,3,2,7),
        JAW=new Part(0,17,5,2,11), MOUTH=new Part(22,48,4,4,2),
        FRINGE=new Part(44,59,5,4,0), TUFT=new Part(55,59,3,4,0),
        WAIST=new Part(44,17,6,6,4),
        BODY=new Part(64,0,10,9,5), NECK=new Part(96,0,4,5,4),
        THIGH=new Part(64,16,4,13,4), SHIN=new Part(80,16,3,14,3),
        ARM=new Part(92,16,4,14,4), FOREARM=new Part(108,16,3,16,3),
        PALM=new Part(0,48,4,4,3), FOOT=new Part(44,48,3,3,5), CLAW=new Part(55,40,1,3,0),
        SHORT_CLAW=new Part(56,40,1,2,0),
        INNER_TOOTH=new Part(97,40,1,1,0);
    // SOUTH alone provides a two-sided cutout. Each strip covers the
    // exact columns of its gum. The lower strips travel with the jaw hinge.
    static final Part UPPER_FRONT=new Part(59,41,5,1,0), UPPER_SIDE=new Part(64,41,6,1,0),
        LOWER_FRONT=new Part(72,40,5,1,0), LOWER_SIDE=new Part(72,40,11,2,0);
    // The nail planes share the wrist or ankle frame and the pad's texel grid.
    final float[] pitches=new float[4];
    private void paw(Vec3 pos,int i,Rig.Box foot){
        matrix.pushPose();matrix.translate(pos.x,pos.y,pos.z);
        matrix.mulPose(Axis.XP.rotation(pitches[i]));
        var base=matrix.last().pose();
        clearance.beginRigid();digits(i,true);
        clearance.fitRigid(base);foot.set(base);
        matrix.popPose();
    }
    // Solve the entire hand, including the claws, *before* aiming the
    // forearm. Submit that same transform during the cutout pass.
    private Vec3 seatPalm(Motion m,int i,Vec3 pos,int sign,float wall,float curl){
        matrix.pushPose();
        matrix.translate(pos.x,pos.y,pos.z);
        var base=matrix.last().pose();
        if(wall>0){
            // Align to the block axes, independent of trailing torso yaw.
            double heading=Math.atan2(m.gripFront.getStepX(),m.gripFront.getStepZ());
            float yaw=(float)(heading-Math.atan2(base.m20(),base.m22()));
            base.rotateY(wall*Mth.wrapDegrees(yaw*Mth.RAD_TO_DEG)*Mth.DEG_TO_RAD-sign*curl*Mth.HALF_PI);
            // Lift the tips in the wall's vertical plane before the palm
            // turns. Pitching after the roll would flick them sideways.
            if(m.peel>0)base.rotateX(-.49f*m.peel*wall);
            base.rotateZ(-sign*Mth.HALF_PI*wall);
        }
        base.rotateX(pitches[i+2]);
        if(wall>0&&m.peel>0){
            // One outward roll of the wrist as the palm loses purchase.
            base.rotateZ(sign*.31f*m.peel*wall);
        }
        if(wall==1&&(!m.wrap||curl==1)&&m.peel==0){
            // Seat a held grip in block space. Body yaw or a small correction
            // to the root cannot drag the palm back through the corner.
            Vec3 pin=m.wallGrip.subtract(m.pos);
            base.rotationY((float)Math.atan2(m.gripFront.getStepX(),m.gripFront.getStepZ())-sign*curl*Mth.HALF_PI)
                .rotateZ(-sign*Mth.HALF_PI).setTranslation((float)pin.x,(float)pin.y,(float)pin.z);
        }
        if(m.climb.weight>0&&m.climb.plant(sign)==1)m.climb.seat(base,sign);
        clearance.beginRigid();digits(i+2,true);
        boolean ok=clearance.fitRigid(base);
        m.pad[i].set(base);
        if(!ok){
            // The unrolled hand and its claws fit in a single open cell.
            base.identity();
            base.setTranslation(m.pad[i].m30(),m.pad[i].m31(),m.pad[i].m32());
            clearance.beginRigid();digits(i+2,true);
            ok=clearance.fitRigid(base);
            m.pad[i].set(base);
        }
        m.fitted[i]=ok;
        matrix.popPose();
        return local(m,base.m30(),base.m31(),base.m32());
    }
    private static Vec3 local(Motion m,double x,double y,double z){
        m.look.set((float)x,(float)y-.5f,(float)z);
        m.rotation.transformInverse(m.look);
        return v(m.look.x,m.look.y+.5,m.look.z);
    }
    private void digits(int i,boolean measure){
        boolean hand=i>=2;
        // In the pad frame +Z points out of the fingertips and +Y away
        // from the ground. The hand's -Y face is still the fingertip face.
        if(hand){
            matrix.pushPose();
            matrix.mulPose(Axis.XP.rotationDegrees(-90));
            fixed(PALM,measure);
            matrix.popPose();
        }else fixed(FOOT,measure);
        double front=(hand?PALM.h:FOOT.d)*.5;
        double top=(hand?PALM.d:FOOT.h)*.5;
        // One no-cull quad per digit, starting on the upper rim of the
        // same end face. Local +Y runs back from the tip to the root.
        matrix.pushPose();
        matrix.translate(0,top,front);
        matrix.mulPose(Axis.XP.rotationDegrees(-90));
        for(int toe=-1;toe<=1;toe++){
            Part nail=toe==0?CLAW:SHORT_CLAW;
            double x=hand?(toe==0?(i==2?-.5:.5):1.5*toe):toe;
            matrix.pushPose();
            matrix.translate(x*TEXEL,-nail.h*.5,0);
            fixed(nail,measure);
            matrix.popPose();
        }
        matrix.popPose();
    }
    // All solid and cutout UVs are native integer rectangles. The mesh
    // compiler emits sixteenths, so convert units once at submission.
    private void limb(Rig.Box bone,Vec3 a,Vec3 b,float twist){
        Part part=bone.part;
        Vec3 d=b.subtract(a);float len=(float)d.length();
        if(len<.001f){d=v(0,1,0);len=1;}
        matrix.pushPose();matrix.translate((a.x+b.x)*.5,(a.y+b.y)*.5,(a.z+b.z)*.5);
        matrix.mulPose(rot.rotationTo(0,1,0,(float)d.x/len,(float)d.y/len,(float)d.z/len));
        if(twist!=0)matrix.mulPose(Axis.YP.rotation(twist));
        bone.set(matrix.last().pose());bone.fit(clearance);
        matrix.popPose();
    }
    private void draw(Rig.Box bone){
        matrix.pushPose();matrix.last().pose().set(bone.pose);
        fixed(bone.part,false);matrix.popPose();
    }
    private void drawPad(Rig.Box pad,int i){
        matrix.pushPose();matrix.last().pose().set(pad.pose);digits(i,false);matrix.popPose();
    }
    static double length(Part p){return p.h-.065;}
    private static Vec3 within(Vec3 root,Vec3 goal,double reach){
        Vec3 d=goal.subtract(root);
        return d.lengthSqr()>reach*reach?root.add(d.normalize().scale(reach)):goal;
    }
    // Two rigid links meet on a circle. If the preferred bend collides,
    // swivel around the shoulder-wrist axis before tucking the joint.
    private Vec3 joint(Vec3 root,Vec3 tip,Vec3 pole,Part upper,Part lower){
        double a=length(upper),b=length(lower);
        Vec3 axis=tip.subtract(root);
        double span=Math.max(.005,axis.length());
        Vec3 along=axis.scale(1/span);
        double reach=Mth.clamp((a*a-b*b+span*span)/(2*span),-a,a);
        Vec3 pivot=root.add(along.scale(reach));
        double radius=Math.sqrt(Math.max(.001,a*a-reach*reach));
        Vec3 bend=pole.subtract(along.scale(pole.dot(along))).normalize().scale(radius);
        Vec3 desired=pivot.add(bend),best=clearance.joint(desired,.19);
        double error=best.distanceToSqr(desired);
        if(error<.001)return best;
        Vec3 other=along.cross(bend);
        for(int i=1;i<=4;i++)for(int side:SIDES){
            double r=i*side*.53;
            Vec3 candidate=pivot.add(bend.scale(cos(r))).add(other.scale(sin(r)));
            Vec3 fit=clearance.joint(candidate,.19);
            double score=fit.distanceToSqr(candidate)+i*.005;
            if(score<error){error=score;best=fit;}
        }
        return best;
    }
    static Quaternionf orientation(Hunter h,float partial){
        Vec3 up=Vec3.atLowerCornerOf(h.side().getOpposite().getNormal());
        double angle=Math.toRadians(Mth.rotLerp(partial,h.yRotO,h.getYRot()));
        Vec3 dir=v(-Math.sin(angle),0,Math.cos(angle));
        if(h.side().getAxis().isHorizontal()&&h.aim()!=0)dir=v(0,h.aim(),0);
        if(Math.abs(up.dot(dir))>.94)dir=v(0,1,0);
        Vec3 right=up.cross(dir).normalize();dir=right.cross(up);
        return new Quaternionf().setFromNormalized(new Matrix3f((float)right.x,(float)right.y,(float)right.z,
            (float)up.x,(float)up.y,(float)up.z,(float)dir.x,(float)dir.y,(float)dir.z));
    }
    public void render(Hunter h,float yaw,float partial,PoseStack stack,MultiBufferSource source,int packed){
        if(h.isInvisible())return;
        Motion m=states.computeIfAbsent(h,Motion::new);
        float t=h.tickCount+partial,dt=Mth.clamp(t-m.clock,0,3);
        Vec3 pos=h.getPosition(partial);
        if(m.renderOrigin!=null&&m.renderOrigin.distanceToSqr(pos)>36){
            m=new Motion(h);states.put(h,m);
        }
        // A shadow pass, outline or paused redraw can ask for the same
        // instant again. Reuse the entire connected rig, but submit it
        // with this pass's view, lighting and buffers.
        if(!m.headValid||m.clock!=t||!pos.equals(m.renderOrigin)||h.action()!=m.action)
            animate(h,m,pos,partial,t,dt);
        drawPose(h,m,pos,stack,source,packed);
        super.render(h,yaw,partial,stack,source,packed);
    }
    private void animate(Hunter h,Motion m,Vec3 pos,float partial,float t,float dt){
        float smooth=m.pos==null?1:damp(dt,.265f);
        Stride gait=m.gait=Stride.of(h);
        m.dt=dt;
        boolean initial=m.pos==null;
        m.move=Mth.lerp(smooth,m.move,Mth.clamp(gait.speed*1.53f,0f,1f));
        // The legs reach a full walking pose before the hunter reaches top
        // speed. Keep the uncapped fraction of travel for the free arms.
        m.armPace=Mth.lerp(smooth,m.armPace,gait.speed);
        m.phase=Mth.lerp(partial,gait.old,gait.phase);
        if(h.pullMark()!=0){
            // Reconstruct from this draw's position even when a culling or
            // interpolation mod skipped the last animation update. Preserve
            // whole cycles so the spine and trailing knee remain continuous.
            float floorPhase=.71f+(float)TunnelPull.cycle(h.pullMark(),pos);
            m.phase=floorPhase+Math.round(m.phase-floorPhase);
        }
        if(h.side().getAxis().isHorizontal()&&h.aim()>0){
            float phase=.71f+h.wallPhase(pos.y);
            m.phase=phase+Math.round(m.phase-phase);
        }
        m.drawLoad=Mth.approach(m.drawLoad,h.pullMark()!=0?1:0,dt*(h.pullMark()!=0?.42f:.23f));
        m.surge=Mth.lerp(partial,gait.oldSurge,gait.surge);
        m.bank=Mth.lerp(partial,gait.oldBank,gait.bank);
        m.fall=Mth.lerp(partial,gait.oldFall,gait.fall);
        m.grade=Mth.lerp(smooth,m.grade,h.grade());
        if(h.action()!=m.action){m.action=h.action();m.actionStart=t;m.maulReach=0;}
        Quaternionf desired=m.climb.aim(h,partial,dt,initial,pos,orientation(h,partial));
        if(m.rotation==null){m.rotation=desired;m.heading=h.getYRot();}
        else {
            // A wall crawler at rest has no travel tangent. Keep the last
            // one until it moves instead of flipping between up and sideways.
            boolean resting=h.side().getAxis().isHorizontal()&&h.aim()==0&&
                pos.distanceToSqr(m.renderOrigin)<1e-6&&m.action!=Hunter.LEAP;
            if(!resting||m.climb.weight>0)
                m.rotation.slerp(desired,damp(dt,m.action==Hunter.LEAP?.48f:.25f+.51f*m.climb.weight));
        }
        float angle=Mth.rotLerp(partial,h.yRotO,h.getYRot());
        m.heading=Mth.rotLerp(damp(dt,.188f),m.heading,angle);
        m.turn=Mth.lerp(damp(dt,.39f),m.turn,Mth.clamp(-Mth.wrapDegrees(angle-m.heading)*.015f,-.84f,.84f));
        clearance=m.contacts;
        Vec3 visual=clearance.prepare(h,pos,m.rotation);
        // Late block updates may move the rendered body clear of a wall.
        // Other passes still arrive at the original interpolated position.
        m.clock=t;m.renderOrigin=pos;m.pos=visual;
        attention(h,m,partial,dt,t);

        posture(h,m,partial,t,initial);
        matrix.pushPose();
        matrix.translate(0,.5,0);matrix.mulPose(m.rotation);matrix.translate(0,-.5,0);
        if(h.deathTime>0)matrix.mulPose(Axis.ZP.rotation(Math.min(1,(h.deathTime+partial)/18)*1.48f));
        pose(h,m,t,partial,dt);
        matrix.popPose();clearance=null;
    }
    static float damp(float dt,float speed){return 1-(float)Math.exp(-speed*dt);}
    // Blend a sequence of load-bearing poses. Fold before reaching a lintel,
    // then let the pelvis clear the exit before bringing the shoulders up.
    private void posture(Hunter h,Motion m,float partial,float t,boolean first){
        boolean airborne=m.action==Hunter.LEAP||m.action==Hunter.COIL||m.action==Hunter.LAND;
        boolean floor=clearance.horizontal()&&!airborne;
        float dt=first?20:m.dt;
        m.crawl.advance(h,m,dt,partial,floor,first);
        boolean entering=m.lower>=0;
        boolean tunnel=floor&&(h.entry()==Hunter.LOW||h.body()==Hunter.LOW);
        boolean low=tunnel||h.body()==Hunter.LOW;
        boolean bend=low||entering||h.body()==Hunter.BENT;
        // A spring already has both hands underneath the chest. Absorb
        // the landing, straighten the elbows and drive the hips up before
        // the next attack. A low roof keeps the normal tunnel recovery.
        if(m.action==Hunter.LAND)m.landedAt=m.actionStart;
        float after=t-m.landedAt;
        if(after>3&&after<=23&&clearance.horizontal()&&
                !entering&&!tunnel&&(m.action==Hunter.LAND||h.body()==Hunter.LOOM||h.body()==Hunter.TALL)){
            m.tuck=Math.min(m.tuck,1-Stride.ease((after-3)/9));
            m.duck=Math.min(m.duck,1-Stride.ease((after-9)/12));
            if(h.body()==Hunter.LOOM)m.stand=Math.max(m.stand,Stride.ease((after-10)/12));
        }
        if(m.climb.weight>0&&!entering&&!low){
            // This recovery starts with both hands on the upper tread.
            // Carry the crouch through the first step, then drive up.
            m.tuck=Math.min(m.tuck,1-Mantle.blend(m.climb.time,Mantle.KNEE,Mantle.HEEL+2));
            // Begin rising against the last palm instead of remaining
            // folded until the wrist is already in the air.
            if(!bend)m.duck=Math.min(m.duck,1-Mantle.blend(m.climb.time,Mantle.HEEL-1,Mantle.FINISH-1));
        }
        if(h.bracing()){
            m.rim=h.rimAge()+partial;
            m.hookSide=h.rimLead();
        }else if(m.emerge<=0)m.rim=-1;
        m.drag=Stride.ease((m.rim-9)/10);
        m.stepIn=Stride.ease((m.rim-16)/12);
        m.firstStep=Stride.ease((m.rim-23)/11);
        m.emerge=Mth.approach(m.emerge,h.bracing()?Stride.ease(m.rim/6)*Stride.ease((Hunter.RECOVERED-m.rim)/7):0,dt*.16f);
        if(m.rim>0&&m.rim<Hunter.RECOVERED&&!bend){
            // Let the knees follow the lip only once the sternum is outside.
            m.tuck=Math.min(m.tuck,1-Stride.ease((m.rim-15)/10));
            m.squeeze=Math.min(m.squeeze,m.tuck);
            m.duck=Math.min(m.duck,1-Stride.ease((m.rim-22)/12));
            m.stand=Math.max(m.stand,Stride.ease((m.rim-23)/12));
        }
        // One set of pose weights, after any mantle or rim overrides.
        m.low=Stride.ease(m.tuck);
        m.slot=Math.min(Stride.ease(m.squeeze),m.low);
        m.bent=(1-m.low)*Stride.ease(m.duck);
        m.loom=(1-m.low-m.bent)*Stride.ease(m.stand);
        m.brace=floor?m.bent:0;
        m.crawl.load(m,dt,floor);
        boolean constrained=floor&&(bend||m.slot>.01f||m.brace>.01f);
        boolean flat=tunnel||m.slot>.55f;
        boolean approach=floor&&m.roof<3.58f&&m.move>.05f&&h.action()==Hunter.IDLE;
        if(constrained||approach)clearance.measurePassage(h.tickCount,flat);
        clearance.steerHands(dt,m.brace+m.slot);
        for(int i=0;i<4;i++){
            if(i<2){
                float close=approach?1-clearance.room(i):0;
                m.drawIn[i]=Mth.approach(m.drawIn[i],close,dt*(close>m.drawIn[i]?.39f:.16f));
            }
            float open=constrained?clearance.room(i):0;
            // Draw in before the pinch, then unfold more slowly on exit.
            m.room[i]=Mth.approach(m.room[i],open,dt*(open<m.room[i]?.32f:.115f));
        }
        float headSpace=constrained&&h.entry()!=Hunter.LOW?clearance.headSpace(flat):0;
        if(!flat)headSpace=Math.min(headSpace,Math.max(0,m.roof-2.04f))*(1-m.rising);
        m.headSpace=Mth.approach(m.headSpace,headSpace,dt*(headSpace<m.headSpace?.21f:.067f));
        boolean stepping=floor&&h.grade()!=0;
        double lower=stepping?Math.min(0,Math.max(clearance.floor(-.68),clearance.floor(-.43))):0;
        m.slope=Mth.approach(m.slope,stepping?1:0,dt*.135f);
        m.terrain=Mth.lerp(damp(dt,.32f),m.terrain,Math.max(-1,lower)*m.slope);
        var point=h.workPoint();
        boolean blocked=point.lengthSquared()>0;
        if(blocked){
            m.rotation.transformInverse(m.look.set(point));
            m.workAt=v(m.look.x,m.look.y,m.look.z);
        }
        // The last strike removes CONTACT. Carry the endpoint through its
        // follow-through, then release the two wrists and resume the gait.
        boolean pound=m.action==Hunter.POUND;
        m.work=Mth.approach(m.work,blocked||pound?1:0,dt*(blocked?.117f:.094f));
        float beat=(int)h.level().getGameTime()-h.strikeTick()+Hunter.DRAW+partial;
        if(beat< -2||beat>22)beat=t-m.actionStart;
        m.slam=pound?Stride.ease((beat-8.35f)/3.45f)*Stride.ease((20-beat)/6.5f):0;
        m.draw=pound?Stride.ease(beat/8.2f)*Stride.ease((12-beat)/3.35f):0;
    }

    private static void attention(Hunter h,Motion m,float partial,float dt,float t){
        float elapsed=t-m.actionStart;
        // Fold before the wall clears. The inside foot bears weight first,
        // then the outside shoulder and wrist come through the turn. Keep
        // that shape as the base of the flight until the arms have reached.
        int corner=h.cornerDrive();
        if(corner!=0)m.outside=Integer.signum(corner);
        // Stay centred behind a thin column. Keep the weight over the
        // inside foot, but avoid leaning the jaw out of the opposite side.
        if(Math.abs(corner)==1)m.sideRoom=h.behindPillar()?.095f:1;
        boolean spring=m.action==Hunter.LEAP&&h.fangTime()!=0&&m.gather>0;
        m.gather=Mth.approach(m.gather,corner!=0||spring?1:0,
            dt*(corner!=0||spring?.139f:.127f));
        boolean pushing=Math.abs(corner)==2||spring||m.action==Hunter.LAND&&m.gather>0;
        m.drive=Mth.approach(m.drive,pushing?1:0,dt*.305f);
        m.coil=Mth.lerp(damp(dt,.47f),m.coil,m.action==Hunter.COIL?.17f+.83f*Stride.ease(elapsed/6.8f):0);
        m.air=Mth.lerp(damp(dt,.59f),m.air,m.action==Hunter.LEAP?1:0);
        m.impact=Mth.lerp(damp(dt,.55f),m.impact,m.action==Hunter.LAND?Stride.ease((elapsed+1)/2.85f)*Stride.ease((10-elapsed)/7):0);
        m.smell=Mth.lerp(damp(dt,.55f),m.smell,m.action==Hunter.SNIFF?pulse(elapsed,3*Hunter.BREATH_TICKS):0);
        // The skull turns first. Weight follows through the supporting
        // hip, then a smaller correction aims the ear at the last sound.
        // Follow the cue on the render clock, including an interrupted hold.
        boolean hearing=m.action==Hunter.LISTEN;
        if(hearing){
            m.earSide=m.hear<.015f?h.listenSide():Mth.approach(m.earSide,h.listenSide(),dt*.22f);
        }
        float orient=Stride.ease((elapsed+.35f)/4.6f);
        float release=Stride.ease((26-elapsed)/6.5f);
        float check=Stride.ease((elapsed-10)/2.6f)*Stride.ease((17-elapsed)/4);
        m.hear=Mth.lerp(damp(dt,.61f),m.hear,hearing?orient*release:0);
        m.listenShift=Mth.lerp(damp(dt,.44f),m.listenShift,hearing?
            Stride.ease((elapsed-2)/6)*Stride.ease((26-elapsed)/8):0);
        m.listenCheck=Mth.lerp(damp(dt,.6f),m.listenCheck,hearing?check:0);
        m.shout=Mth.lerp(damp(dt,.63f),m.shout,m.action==Hunter.ROARING?pulse(elapsed,h.cue==Hunter.BREACH_CUE?Hunter.BREACH_HOLD:21):0);
        float opening=h.deathTime>0?VoiceLevels.at(VoiceLevels.forClip("death0"),h.deathTime+partial):m.gait.mouth(t);
        m.voice=Mth.lerp(damp(dt,opening>m.voice?1.58f:.61f),m.voice,opening);
        if(t-m.gait.screamingAt<100&&h.phase()==Hunter.Phase.HUNT)
            m.shout=Math.max(m.shout,.64f*m.voice);
        float beat=t*m.tempo+m.offset;
        m.breathing=.72f*sin(beat*.116)+.28f*sin(beat*.213-.34);
        // A brief contraction with a smaller rebound, separated by quiet
        // stretches. Only the upper chain reacts, never a planted contact.
        if(t>=m.nextTwitch){
            boolean pursuit=h.phase()==Hunter.Phase.HUNT;
            m.twitchAt=t;
            m.kick=(m.rhythm.nextBoolean()?1:-1)*(.63f+.37f*m.rhythm.nextFloat());
            m.aftershock=m.rhythm.nextInt(3)==0?-.63f:0;
            m.nextTwitch=t+(pursuit?14:21)+m.rhythm.nextInt(pursuit?22:40);
        }
        // First plant the outside hand. Lean out against it, then reverse
        // the sequence before leaving. Retain the world anchor during release.
        boolean posted=h.watchSignal()==WatchPost.LOOK||h.watchSignal()==WatchPost.DUCK;
        m.shelf=Mth.approach(m.shelf,posted?1:0,dt*(posted?.112f:.083f));
        m.lowerHead=Mth.approach(m.lowerHead,h.watchSignal()==WatchPost.DUCK?1:0,dt*.1f);
        if(h.peekSide()!=0){
            m.wallGrip=h.wallGrip();m.gripFront=h.gripFront();m.wrap=h.wrapsCorner();
            m.freeArm=-Math.signum(h.peekSide());
            m.peekLean=Mth.lerp(damp(dt,.85f),m.peekLean,(float)h.peekLean());
        }
        boolean attacking=h.phase()==Hunter.Phase.ROAR||h.phase()==Hunter.Phase.HUNT;
        // The eye can keep following the player after the fingers let go.
        // A step out starts by unhooking while the shoulder is still inside.
        CornerStep step=m.gait.corner;
        boolean leaving=step.active()||h.cornerStep()!=0;
        float rate=attacking?.18f:h.phase()==Hunter.Phase.RETREAT?.087f:leaving?.061f:.05f;
        m.peel=0;
        int releaseAge=h.unhookAge();
        m.guardArm=releaseAge>=0&&h.phase()==Hunter.Phase.RETREAT?
            m.freeArm*Stride.ease((Corner.RELEASE_TICKS+6-releaseAge-partial)/6f):0;
        if(releaseAge>=0&&releaseAge<Corner.RELEASE_TICKS&&h.phase()==Hunter.Phase.RETREAT&&m.catchWall!=0){
            // First the eye slips out of sight. Keep the world-space grip
            // for a beat, ease round the edge, then draw the fingers in.
            float a=releaseAge+partial;
            // The wrist and finger curl ease this distance separately in
            // arm(). Easing twice made the hand snap across the edge.
            float open=Mth.clamp((a-5)/12,0,1),fold=Mth.clamp((a-18)/(Corner.RELEASE_TICKS-18),0,1);
            float grip=.72f*(1-fold)+.28f*(1-open);
            m.catchWall=Math.copySign(Math.min(Math.abs(m.catchWall),grip),m.catchWall);
            m.peek=Mth.approach(m.peek,0,dt*.094f);
            m.peel=Stride.ease((a-8)/9)*Stride.ease((27-a)/8);
        }else{
            m.catchWall=Mth.approach(m.catchWall,leaving?0:h.peekSide(),dt*rate);
            float exposed=leaving||h.peekSide()==0?0:Math.signum(m.catchWall)*Mth.clamp((Math.abs(m.catchWall)-.53f)/.47f,0,1);
            m.peek=Mth.approach(m.peek,exposed,dt*(attacking?.21f:h.phase()==Hunter.Phase.RETREAT?.155f:.095f));
        }
        // During a broken stare the feet are running. Release the held
        // pose with the first step and settle back into it on eye contact.
        boolean planted=h.phase()==Hunter.Phase.STANDOFF&&m.gait.speed<.055f;
        m.stareTime=planted?m.stareTime+dt:0;
        m.stare=Mth.clamp(m.stare+(planted?dt/25:-dt/(m.gait.speed>.1f?3:9)),0,1);
        boolean guarding=h.phase()==Hunter.Phase.STALK&&(h.watchSignal()==WatchPost.GUARD||h.watchSignal()==WatchPost.READY);
        boolean returning=guarding&&h.watchSignal()==WatchPost.READY;
        m.guard=Mth.approach(m.guard,guarding?1:0,dt*(guarding?.062f:.16f));
        m.primed=Mth.approach(m.primed,returning?1:0,dt*(returning?.15f:.09f));
        boolean focused=(guarding||h.phase()==Hunter.Phase.STALK&&h.gazeId()>=0||h.phase()==Hunter.Phase.STANDOFF)
            &&h.side()==Direction.DOWN&&(h.action()==Hunter.IDLE||guarding&&h.action()==Hunter.LISTEN)&&h.peekSide()==0&&!posted&&!h.bracing();
        float intensity=focused?1-.87f*Stride.ease((m.gait.speed-.1f)/.46f):0;
        m.watching=Mth.approach(m.watching,intensity,dt*(focused?.074f:attacking?.18f:.105f));
        // A shoulder contracts, then the head recoils and the wrist catches up.
        // Use time in ticks, including partial ticks, rather than per-frame noise.
        float ageOfJolt=t-m.twitchAt;
        float strength=m.kick*(1-.88f*Math.max(m.stare,Math.abs(m.peek)));
        m.shiver=strength*(flinch(ageOfJolt)+m.aftershock*flinch(ageOfJolt-4.4f));
        m.jerk=strength*(flinch(ageOfJolt-.68f)+m.aftershock*flinch(ageOfJolt-5.08f));
        m.echo=strength*(flinch(ageOfJolt-1.32f)+m.aftershock*flinch(ageOfJolt-5.72f));
        if(h.bracing()){
            float age=h.rimAge()+partial;
            m.jerk+=h.rimLead()*(.67f*flinch(age-5)-flinch(age-11)+.53f*flinch(age-20));
        }
        m.shift=.71f*sin(beat*.047)+.29f*sin(beat*.093+1.3);
        boolean free=!guarding&&h.action()==Hunter.IDLE && h.side()==Direction.DOWN && h.onGround() && h.mantleAge()<0 && h.gazeId()<0
            && h.peekSide()==0 && h.entry()==0 && !h.bracing() && h.deathTime==0;
        m.rest.update(dt,free,m.loom*(1-m.move)*(1-Math.abs(m.catchWall))*(1-m.work));
        // Pick a point, settle, then unwind. A visible hunt target overrides the search.
        if(t>=m.searchAt){
            var random=m.rhythm;
            boolean wide=random.nextInt(4)==0;
            float side=random.nextBoolean()?1:-1;
            m.unwind=t+(wide?29:12)+random.nextInt(17);
            m.searchAt=m.unwind+(wide?22:9)+random.nextInt(23);
            m.scan=side*(wide?2.49f:.23f+.76f*random.nextFloat());
            m.scanPitch=random.nextFloat()*.43f-.17f;
            m.cant=(random.nextBoolean()?1:-1)*(random.nextInt(4)==0?.81f:.05f+.17f*random.nextFloat());
        }
        // The opening itself draws attention even after the target has
        // ducked out of sight. Stop broad idle scans before folding the neck.
        float interest=Stride.ease((m.unwind+11-t)/11);
        boolean pursuing=h.phase()==Hunter.Phase.HUNT||h.phase()==Hunter.Phase.ROAR||h.phase()==Hunter.Phase.STANDOFF;
        boolean climbing=m.climb.wall>0||m.climb.weight>0||h.mantleAge()>=0;
        if(h.entry()!=0||h.bracing()||climbing||pursuing||guarding)interest=0;
        else interest*=1-Math.max(m.slot,m.brace);
        float yaw=m.scan*interest,pitch=m.scanPitch*interest;
        var player=h.gazeId()<0?null:h.level().getEntity(h.gazeId());
        m.sight=null;m.aimError=-1;
        boolean witness=h.action()==Hunter.FEED&&player instanceof net.minecraft.world.entity.player.Player;
        m.witness=Mth.approach(m.witness,witness?1:0,dt*(witness?.041f:.092f));
        // Remember a point, never the live coordinates of a hidden player.
        // A lip briefly occluding the quarry must not trigger an idle scan.
        Vec3 eyes=null;
        if(player!=null&&player.isAlive()){
            var mc=net.minecraft.client.Minecraft.getInstance();
            var camera=mc.gameRenderer.getMainCamera();
            // A spectator or a third-person camera must never steal another player's lock.
            eyes=player==mc.player&&camera.getEntity()==player&&mc.options.getCameraType().isFirstPerson()
                ?camera.getPosition():player.getEyePosition(partial);
            if(player instanceof net.minecraft.world.entity.player.Player){
                m.lastEyes=eyes;m.lastLook=t;
            }
        }else if((pursuing||climbing||h.phase()==Hunter.Phase.STALK&&h.peekSide()!=0)
            &&t-m.lastLook<(climbing?33:13)&&h.phase()!=Hunter.Phase.RETREAT&&h.phase()!=Hunter.Phase.FLEE){
            eyes=m.lastEyes;
        }
        if(eyes!=null){
            m.sight=eyes.subtract(m.pos);
            Vec3 point=m.sight.subtract(0,.5,0);
            m.look.set((float)point.x,(float)point.y,(float)point.z);m.rotation.transformInverse(m.look);
            float horizontal=(float)Math.hypot(m.look.x,m.look.z);
            float bearing=(float)Math.atan2(m.look.x,m.look.z);
            yaw=Mth.clamp(bearing*.55f,-.79f,.79f);
            pitch=Mth.clamp((float)-Math.atan2(m.look.y-1.91-1.05*m.loom+1.96*m.low+.94*m.bent,horizontal)-.16f,-.46f,.53f);
        }
        float focus=(1-m.hear*.8f)*(1-m.smell*.62f);
        if(h.entry()!=0&&m.sight==null){
            pitch=Mth.lerp(Stride.ease((13-h.entryAge())/7f),.005f,h.entry()==Hunter.LOW?.32f:.17f);
            yaw=0;
        }
        float tilt=Mth.lerp(m.hear,(m.sight==null?m.cant*interest*(1-.72f*m.move):.045f*m.shift)+.095f*m.turn,
            (.70f+.08f*m.listenCheck)*m.earSide);
        tilt=Mth.lerp(Stride.ease(m.stare),tilt,m.restSide*(.34f+.037f*m.shift+.19f*Stride.ease((m.stareTime-30)/19)*Stride.ease((69-m.stareTime)/8)));
        if(m.sight==null)tilt+=m.rest.ear*(1-.75f*m.stare)*(1-m.hear);
        if(m.sight==null){
            yaw=Mth.lerp(m.rest.focus,yaw,.53f*m.rest.ear);
            pitch+=m.rest.bow;
            // Stop the idle sweep as the hand reaches the wall. Before
            // we see anybody, look down the opening, not at the quarry.
            float brace=Stride.ease(Math.abs(m.catchWall)/.38f);
            yaw=Mth.lerp(brace,yaw,-.042f*Math.signum(m.catchWall));
            pitch=Mth.lerp(brace,pitch,-.05f);
            // The server faces the last audible approach. No scanning
            // away from that opening, and no following through walls.
            yaw=Mth.lerp(m.guard,yaw,.035f*m.shift*(1-m.primed));
            pitch=Mth.lerp(m.guard,pitch,-.058f+.03f*m.breathing);
        }
        m.tilt=Mth.lerp(damp(dt,.24f),m.tilt,tilt);
        m.pan=Mth.lerp(damp(dt,.34f),m.pan,focus*(yaw+.33f*m.turn));
        m.nod=Mth.lerp(damp(dt,.23f),m.nod,pitch*focus);
        m.neckYaw=Mth.lerp(damp(dt,.41f),m.neckYaw,m.pan);
        m.neckPitch=Mth.lerp(damp(dt,.35f),m.neckPitch,m.nod);
        m.twist=Mth.lerp(damp(dt,.19f),m.twist,Mth.clamp(.29f*m.neckYaw+.44f*m.turn,-.53f,.53f));
    }
    // A correction for the jaw or lintel can move the socket midpoint.
    // Re-aim from there using the SAME angular lag. Never integrate twice
    // just because a frame needed more contact iterations.
    private static void face(Motion m,Matrix4f head,float yaw,float down,boolean advance){
        float x=head.m30(),y=head.m31(),z=head.m32();
        boolean tracking=m.sight!=null;
        if(tracking){
            var r=m.rotation.transformInverse(m.look.set((float)m.sight.x-x,(float)m.sight.y-y,(float)m.sight.z-z));
            float lookYaw=(float)Math.atan2(r.x,r.z);
            float lookDown=(float)(Math.atan2(-r.y,Math.hypot(r.x,r.z))+Math.asin(SOCKET_Y/Math.max(.34f,r.length())));
            // Let the teeth go still before turning. Blend before the
            // angular solver so clearance retries use the same gaze.
            if(m.action==Hunter.FEED&&m.witness>0){
                float turn=Stride.ease(m.witness);
                yaw=Mth.lerp(turn,yaw,Mth.clamp(lookYaw,-2.08f,2.08f));
                down=Mth.lerp(turn,down,lookDown);
            }else {yaw=lookYaw;down=lookDown;}
        }
        // In the last part of a head bite the target belongs between
        // the teeth. Eye tracking alone points the muzzle into the floor.
        if(m.jawDrive>0){
            down=Mth.lerp(m.jawDrive,down,-.285f+.37f*m.fangClose);
            yaw=Mth.lerp(m.jawDrive,yaw,Mth.clamp(yaw,-.13f,.13f));
        }
        if(advance){
            m.head.turn(yaw,down,m.headTilt,m.dt,tracking,false,
                m.walking+m.sprint,m.phase*Mth.TWO_PI,m.jerk,m.breathing);
        }
        m.headTilt=m.head.tilt;
        m.headYaw=m.head.yaw(yaw);
        // Damp the final rotation in world space (limitTurn below).
        // Damping relative angles as well would turn the skull with
        // the rolling torso, then make it sweep back to the same eyes.
        boolean fixed=tracking&&m.action!=Hunter.FEED&&m.jawDrive==0&&m.leaping<.1f;
        if(fixed&&(m.climb.wall>0||m.climb.weight>0)){
            float dx=(float)m.sight.x-x,dy=(float)m.sight.y-y,dz=(float)m.sight.z-z;
            double level=Math.hypot(dx,dz);
            // A vertical spine has no stable horizontal bearing. Keep
            // the horizon level even while the shoulders turn 90 degrees.
            float toward=level>.12?(float)Math.atan2(dx,dz):m.headValid?
                (float)Math.atan2(m.solvedHead.m20(),m.solvedHead.m22()):-m.heading*Mth.DEG_TO_RAD;
            float relative=Mth.wrapDegrees(toward*Mth.RAD_TO_DEG+m.heading);
            float nod=(float)(Math.atan2(-dy,level)+Math.asin(SOCKET_Y/Math.max(.34,Math.hypot(dy,level))));
            head.rotationY((Mth.clamp(relative,-120,120)-m.heading)*Mth.DEG_TO_RAD)
                .rotateX(Mth.clamp(nod,-1.54f,1.46f)).setTranslation(x,y,z);
        }else{
            boolean forward=fixed&&Math.abs(yaw)<2.075f;
            head.rotation(m.rotation).rotateY(forward?yaw:m.headYaw)
                .rotateX(forward?down:m.head.down(down)).setTranslation(x,y,z);
        }
        // The first pass rotates around the eye line. The fitted translation
        // already includes that offset on subsequent passes.
        if(advance)head.translate(0,SOCKET_Y,0).rotateZ(m.headTilt).translate(0,-SOCKET_Y,0);
        else head.rotateZ(m.headTilt);
    }
    private void pose(Hunter h,Motion m,float t,float partial,float dt){
        float c=m.low,b=m.bent,u=Math.max(0,1-b-c),s=m.phase*6.2831853f,run=m.move;
        float out=(int)h.level().getGameTime()-h.strikeTick()+partial;
        boolean special=Hunter.isStrike(m.action)&&m.action!=Hunter.SWIPE;
        // The shoulders load before the faster follow-through. Both the
        // hit and the return to the chase use the server's strike clock.
        float sweepTime=m.action==Hunter.RAKE?4:3;
        m.force=special?Stride.ease((out+Hunter.windup(m.action))/(Hunter.windup(m.action)-sweepTime))
            *Stride.ease((Hunter.recovery(m.action)-out)/(Hunter.recovery(m.action)-3f)):0;
        m.follow=Stride.ease((out+sweepTime)/(m.action==Hunter.RAKE?6f:sweepTime));
        m.retract=m.action==Hunter.REEL?Stride.ease(out/4)*m.force:0;
        run*=1-m.force;
        float rise=m.loom;
        // Sprint can arrive in one packet after a stop. Keep the rib cage
        // inside neck travel even if both gait samples already say full speed.
        float pace=Mth.lerp(partial,m.gait.oldSprint,m.gait.sprint);
        m.sprintPose=m.headValid?Mth.approach(m.sprintPose,pace,.25f*dt):pace;
        float sprint=m.sprint=m.sprintPose*u*(1-m.rising)*(1-m.settling)*(1-m.emerge)*(1-m.work)*(1-m.air)*(1-m.force);
        // The first strides after breaking a stare or shouting throw the
        // shoulders forward. A stationary or folded hunter keeps its support.
        if(m.lastPhase!=h.phase()){
            m.attackStart=h.phase()==Hunter.Phase.HUNT&&(m.lastPhase==Hunter.Phase.ROAR||
                m.lastPhase==Hunter.Phase.STANDOFF)?t:-100;
            m.lastPhase=h.phase();
        }
        float age=t-m.attackStart;
        m.reachOut=sprint*Stride.ease(age/4f)*Stride.ease((17-age)/9f)*(1-m.brace);
        // Server marks the contact tick. Keep the jaw committed through
        // touchdown, even when several poses render between network updates.
        float fang=h.fangTime()==0?-100:(int)h.level().getGameTime()-h.fangTime()+partial;
        // The tracked entity renders roughly three ticks behind the
        // server arc. Open at launch, then snap on the visible downswing.
        float biteFrame=fang-3.15f;
        // A short spring can receive its first fang timestamp already
        // inside the bite window. Never teleport the spine to that frame.
        float bitePose=Stride.ease((fang+11)/4)*Stride.ease((6-biteFrame)/5);
        m.leaping=Mth.approach(m.leaping,bitePose,dt*.29f);
        m.cornerWeight=Stride.ease(m.gather)*(1-m.force)*(1-m.settling)*(1-m.bite);
        float pushOff=Stride.ease(m.drive);
        m.jawDrive=Stride.ease((fang+4)/5)*Stride.ease((4.7f-biteFrame)/4);
        m.fangClose=Stride.ease((biteFrame+.72f)/1.55f);
        m.bound=Stride.ease(Mth.lerp(partial,m.gait.oldBound,m.gait.bound))
            *u*(1-m.rising)*(1-m.slope)*(1-m.settling)*(1-m.emerge)*(1-m.work);
        if(h.action()!=Hunter.IDLE)m.bound*=1-Stride.ease((t-m.actionStart)/3);
        float flight=sin(2*s-1.03);
        float elapsed=t-m.actionStart;
        float sniff=m.smell,listen=m.hear,scream=m.shout;
        float breath=sniff*Stride.ease(1-Math.abs((elapsed%Hunter.BREATH_TICKS)-4)/6);
        // A low collider can be on an open floor, a wall, or inside a
        // one-block slot. Only tuck the ribs for the latter.
        double extended=(c-m.slot)*(1-.76*m.coil-.48*m.impact-.49*m.air);
        // Foot loading drives the pelvis. The upper spine follows slightly later.
        float L=contact(Stride.cycle(m.phase,0)),R=contact(Stride.cycle(m.phase,1));
        m.load=Mth.lerp(damp(dt,.82f),m.load,(L+R)*run);
        m.heft=Mth.lerp(damp(dt,.32f),m.heft,m.load);
        // Transfer support to the palms only when crawling or squeezing.
        float feet=support(Stride.cycle(m.phase,1))-support(Stride.cycle(m.phase,0));
        float arms=support(Stride.cycle(m.phase,3))-support(Stride.cycle(m.phase,2));
        float support=Mth.lerp(c+m.brace,feet,.37f*feet+.63f*arms);
        m.balance=Mth.lerp(damp(dt,.84f),m.balance,support*run);
        m.counter=Mth.lerp(damp(dt,.32f),m.counter,m.balance);
        float wind=0,cut=0;
        if(m.action==Hunter.SWIPE){
            float beat=(int)h.level().getGameTime()-h.strikeTick()+Hunter.STRIKE+partial;
            if(beat>=-1&&beat<=Hunter.SWING+2)elapsed=beat;
            // Cross the target on contact, then carry the claws past it.
            cut=Stride.ease((elapsed-Hunter.STRIKE+3)/4.5f);
            wind=Stride.ease(elapsed/(Hunter.STRIKE-3f))*Stride.ease((Hunter.SWING-elapsed)/(Hunter.SWING-Hunter.STRIKE-1f));
        }
        boolean hold=m.action==Hunter.HOLD,fling=m.action==Hunter.RELEASE;
        float snapTime=m.action==Hunter.SNAP?(int)h.level().getGameTime()-h.strikeTick()+partial:-50;
        m.snapOpen=Stride.ease((snapTime+Hunter.BITE_CONTACT)/(Hunter.BITE_CONTACT-3f))*Stride.ease(-snapTime/3f);
        m.snapDrive=Stride.ease((snapTime+4)/4)*Stride.ease((Hunter.SNAP_TIME-Hunter.BITE_CONTACT-snapTime)/7);
        float bt=h.biteAge(partial);
        m.bite=bt<0?0:Stride.ease(bt/9)*Stride.ease((Hunter.CHOMP+9-bt)/8);
        m.hoist=(float)Hunter.hoist(bt);
        m.openBite=m.bite*(.19f*Stride.ease(bt/8)+.81f*Stride.ease((bt-Hunter.HOIST-6)/27))*Stride.ease((Hunter.CHOMP-bt)/3.4f);
        m.chomp=m.bite*Stride.ease((bt-Hunter.CRUSH)/4);
        if(hold||fling){
            var d=m.rotation.transformInverse(m.look.set(h.cast()));
            m.release=v(d.x,d.y,d.z).normalize();
        }
        // The same server timestamp drives the bite, crunch and two diminishing
        // jaw strokes. Leave a quiet interval for the eyes to find a witness.
        float feed=m.action==Hunter.FEED?Stride.ease((out+Hunter.TAKE)/11):0;
        MealPose meal=m.meal;
        meal.sample(h,m,partial,dt);
        m.feeding=feed>0?feed:Mth.approach(m.feeding,0,dt*(m.action==Hunter.IDLE?.059f:.13f));
        if(m.action==Hunter.FEED&&out<1&&h.level().getEntity(h.gazeId()) instanceof net.minecraft.world.entity.monster.Zombie zombie){
            Vec3 local=zombie.getPosition(partial).subtract(m.pos);
            var at=m.rotation.transformInverse(m.look.set((float)local.x,(float)local.y,(float)local.z));
            m.supper=v(at.x,at.y,at.z);
        }else if(m.feeding==0)m.supper=v(0,0,1.32);
        m.mealHeight=Mth.clamp((float)m.supper.y,-.25f,1.04f)*Stride.ease((14-out)/12f);
        m.swallow=m.feeding*Stride.ease((out+6)/6)*Stride.ease((11-out)/11);
        m.chewing=m.feeding*(.95f*Stride.ease((out+17)/11)*Stride.ease(-out/3)
            +.39f*Stride.ease((out-2)/5)*Stride.ease((11-out)/4)+.22f*Stride.ease((out-12)/6)*Stride.ease((Hunter.CHEW-out)/4));
        if(hold)elapsed=out+Hunter.LIFT;
        if(fling)elapsed=out;
        float grip=hold?Stride.ease(elapsed/6f):0;
        float toss=fling?Stride.ease((16-elapsed)/10f):0;
        m.haul=hold?Stride.ease((elapsed-5)/12f):toss;
        double resistance=hold?Hunter.windBack(elapsed):0;
        m.driveOut=fling?Stride.ease(elapsed/3.6f)*toss:0;
        float cast=grip+toss;
        float swingTwist=wind*h.swingSide()*(.86f-1.96f*cut);
        m.strike=Mth.lerp(damp(dt,.92f),m.strike,swingTwist);
        m.carry=Mth.lerp(damp(dt,.67f),m.carry,grip*(1-.87f*m.haul)+toss*.17f);
        double hit=m.impact+1.18*m.coil;
        double slam=m.slam,work=Stride.ease(m.work);
        double charge=m.driveOut,vertical=m.release.y*charge;
        // Wind the rib cage away from the launch before the hands let
        // go, then drive the shoulders through as the feet stay planted.
        double turnAway=Math.abs(m.release.x)>.25?m.release.x:-.64*h.swingSide();
        double sink=.69*m.bite-.27*m.openBite+.31*slam+.153*m.load+.159*m.heft+.24*hit+.61*m.carry+.264*resistance
            +wind*(.17+.36*cut)-.42*vertical;
        double roll=(R-L)*run*.161+.066*m.turn-.16*wind*h.swingSide()*(1-1.8*cut)
            +.156*charge*m.release.x-.085*m.haul*h.swingSide()-.131*resistance*turnAway;
        double rest=u*(1-run)*(1-m.bite)*(1-cast),lean=(.071*m.shift+.019*m.breathing)*rest;
        double idle=rest*(1-work)*(1-wind);
        RestPose still=m.rest;
        sink+=still.sink;
        roll+=.052*idle*m.shift+.075*still.shoulder;
        double recoil=(.061*sin(2*s-.6)-.092*m.load)*run-.24*wind*(1-cut)-.15*m.haul-.19*resistance+.37*charge;
        double torque=m.twist+m.strike+.215*run*sin(s-.54)+.28*m.haul*h.swingSide()+.35*resistance*turnAway-.76*charge*turnAway;
        torque+=idle*(.097*m.shift-.043*m.breathing)+still.twist;
        Vec3 hip=v(-roll*.55-.058*rest*m.restSide-.07*torque+.43*lean+still.weight,
            1.49*u+.74*rise+.91*b+.63*c+.47*extended-.58*sink-.134*u*run+.07*m.air,
            -.22*u-.43*b-.635*c-.09*hit-.14*m.air-.29*still.reach);
        Vec3 neck=v(roll+.054*rest*m.restSide+lean+.13*torque+.55*still.weight,
            2.18*u+.95*rise+1.28*b+.672*c+.715*extended+.04*m.breathing+.043*m.voice-sink
            +u*(.09*scream-.26*sniff+.083*breath-.27*run)+.058*m.grade+.09*m.air,
            .178*u+.26*b+.37*c+.13*sniff-.10*scream+.268*run*u-.17*hit+.19*m.air
            +recoil+.48*wind*cut+.27*m.carry+still.reach);
        // The pelvis trails on steps. Rotate the spine toward the new
        // tread, maintaining its length even in a one-block passage.
        // Reach on one side while the opposite hip drives the body. The
        // ribcage travels over a planted palm instead of swinging both hands
        // through it. In narrow spaces the limbs travel in two sagittal lanes.
        float left=Stride.handCycle(m.phase,0,h.pullMark()!=0),right=Stride.handCycle(m.phase,1,h.pullMark()!=0);
        double pull=run*(Stride.reach(left)-Stride.reach(right))*.5;
        double wrench=run*(Stride.haul(left,m.restSide<0)-Stride.haul(right,m.restSide>0))*.5;
        double catchLoad=run*(contact(left)+contact(right));
        double push=run*(Stride.reach(Stride.cycle(m.phase,0))-Stride.reach(Stride.cycle(m.phase,1)))*.5;
        double prowl=m.brace*(1-work);
        hip=hip.add(0,m.terrain*.55,0).lerp(v(.03*push,1.108-.12*m.load-.068*m.heft,-.80+.066*push),prowl);
        hip=hip.lerp(v(.049*push,.435-.061*m.load+.026*m.breathing,-.952+.066*push),m.slot);
        double liftRoom=m.headSpace*(prowl+m.slot)*(1-m.settling)*(1-m.emerge);
        double spread=(m.room[0]+m.room[1])*.5*(prowl+m.slot)*(1-work)*(1-m.settling);
        hip=hip.add(-.048*spread*wrench,liftRoom*.39,-.064*spread);
        neck=neck.add(0,m.terrain*.14,0).lerp(v(-.042*pull,1.33-.112*m.load-.073*m.heft-.05*sin(2*s-.52)*run,.121+.062*pull),prowl);
        neck=neck.lerp(v(-.073*wrench,.488-.080*catchLoad+.029*m.breathing,
            -.031+.098*catchLoad-.041*m.heft),m.slot);
        neck=neck.add(.077*spread*wrench,.72*liftRoom,-.075*spread);
        // Press the chest out first. Leave the hips low while the rear
        // knees are sliding through the lip of a one-block passage.
        if(m.slot>0&&h.body()!=Hunter.LOW&&h.entry()!=Hunter.LOW){
            double uncoil=4*m.slot*(1-m.slot)*(1-m.emerge)*(1-work);
            neck=neck.add(0,.139*uncoil,.068*uncoil);
            hip=hip.add(0,-.065*uncoil,0);
        }
        if(m.drawLoad>0){
            // A shoulder takes the load before the pelvis catches up.
            float front=left<.5f?-1:1;
            double load=m.drawLoad*sin((left<.5f?left:right)*Mth.TWO_PI);
            neck=neck.add(.042*front*load,-.048*load,.052*load);
            hip=hip.add(-.026*front*load,.015*load,-.038*load);
            torque-=.12*front*load;
        }
        // Side-to-side load follows the actual distance travelled. One
        // shoulder reaches while the opposite hip advances its knee.
        CrawlMotion floorPose=m.crawl;
        double crawling=(prowl+.63*m.slot)*(1-m.emerge);
        double across=floorPose.rock*crawling;
        double driveLoad=floorPose.drive*crawling;
        double elbowRoom=.48+.52*spread;
        hip=hip.add(-.121*across*elbowRoom,.043*driveLoad,.082*across);
        neck=neck.add(.151*across*elbowRoom,-.069*driveLoad,.087*driveLoad);
        roll+=.105*across;
        double face=m.workAt.z;
        hip=hip.lerp(v(.038*sin(t*.21),1.26-.31*slam+.20*m.draw,face-2.58+.21*slam-.08*m.draw),work*(1-m.slot));
        neck=neck.lerp(v(0,1.92-.59*slam+.52*m.draw,face-2.10+.33*slam-.33*m.draw),work*(1-m.slot));
        if(m.bite>0){
            float side=h.swingSide();
            double legs=Hunter.hoist(bt+2.5),back=m.hoist,snap=m.chomp;
            double load=sin(Math.PI*back);
            // Sit back into a staggered stance, then drive hips before
            // ribs. The final lunge pivots over the planted front foot.
            hip=hip.lerp(v(side*(-.12+.12*legs),1.34+.67*legs-.15*snap,-.55+.24*legs+.18*snap),m.bite);
            neck=neck.lerp(v(side*(.078-.16*load)*(1-snap),2.03+.90*back-.12*snap,
                .047-.24*back+.475*snap),m.bite);
            torque=Mth.lerp(m.bite,torque,side*(-.17+.34*load-.08*back)*(1-snap));
            roll=Mth.lerp(m.bite,roll,side*(.064-.16*load)*(1-snap));
        }
        if(m.feeding>0){
            double weight=m.feeding,thrust=m.swallow;
            hip=hip.lerp(v(-.113+.06*m.mealHeight,1.36+.43*m.mealHeight,-.49+.11*thrust+.30*m.mealHeight),weight);
            neck=neck.lerp(v(.036,1.93+.79*m.mealHeight-.18*thrust+.04*m.chewing,.185+.21*thrust-.10*m.mealHeight),weight);
            torque=Mth.lerp(weight,torque,.11-.17*thrust);
            roll=Mth.lerp(weight,roll,-.072+.04*m.chewing);
        }
        if(m.emerge>0){
            boolean flat=h.rimHeight()==1;
            double catchSide=m.hookSide*sin(Math.PI*Stride.ease((m.rim-2)/12));
            double chestRise=Stride.ease((m.rim-13)/10);
            // Sink over the low palm on impact. The wall shoulder draws
            // back as the other elbow straightens and raises the rib cage.
            double catchFloor=Stride.ease((m.rim-8)/3)*Stride.ease((18-m.rim)/7);
            double drive=Stride.ease((m.rim-10)/7)*Stride.ease((26-m.rim)/6);
            double knee=sin(Math.PI*m.stepIn);
            double pelvis=flat?.405+.31*m.drag:1.02-.15*m.drag;
            double chest=flat?.517+.14*m.drag:1.34-.14*m.drag;
            hip=hip.lerp(v(-.04*catchSide-.12*m.hookSide*knee,pelvis+.55*m.stepIn+.48*m.firstStep,
                (flat?-.965:-.77)+.38*m.drag+.23*m.stepIn),m.emerge);
            neck=neck.lerp(v(.062*catchSide-m.hookSide*(.113*drive+.06*catchFloor),chest-(flat?.065:.22)*catchFloor+(flat?.82:.44)*chestRise+.38*m.stepIn+.78*m.firstStep,
                .035+.405*m.drag-.17*m.firstStep),m.emerge);
            torque=Mth.lerp(m.emerge,torque,-.22*catchSide+.39*m.hookSide*drive);
            roll=Mth.lerp(m.emerge,roll,m.hookSide*(.12*catchFloor+.085*drive));
        }
        // The hip follows the loaded leg. The shoulder girdle banks into
        // a corner, braking folds the chest, and the free arm trails the turn.
        double free=(1-work)*(1-m.bite)*(1-cast)*(1-m.emerge)*(1-m.settling)*(1-m.air);
        double room=free*(1-.83*m.brace-.90*m.slot);
        double brake=Math.max(0,-m.surge),drive=Math.max(0,m.surge);
        double sideLoad=(.18*m.balance+.11*m.bank)*room;
        double tip=(.23*m.bank+.08*m.turn*run)*room;
        double braceKnee=(.21*brake+.12*drive+.14*Math.abs(m.bank))*room;
        hip=hip.add(sideLoad,-braceKnee-.055*room*Math.abs(m.balance),room*(.08*drive-.11*brake));
        neck=neck.add((.13*m.counter+.036*m.balance)*room+tip,
            -1.27*braceKnee-.074*m.impact,room*(.24*brake+.16*drive)+.11*m.impact);
        roll-=.092*m.balance*room+.45*tip;
        torque+=room*(.169*(m.balance-m.counter)-.27*m.bank);
        double strikeLoad=h.swingSide()*wind*(1-2*cut);
        hip=hip.add(.138*strikeLoad,0,.11*wind*cut);
        neck=neck.add(-.075*strikeLoad,0,.072*wind*cut);
        // Take the weight over the ball of the foot, rise through the passing
        // step, then allow the shoulders to settle a fraction after the hips.
        float walking=m.walking=(float)(u*run*(1-sprint)*free*(1-wind)*(1-m.stare)
            *(1-Math.abs(m.catchWall))*(1-m.rising)*(1-m.impact));
        float roomAbove=Stride.ease(rise);
        double rock=walking*(1-.75*m.slope);
        hip=hip.add(0,-.072*flight*rock,.043*walking);
        neck=neck.add(0,.164*walking*roomAbove-.067*sin(2*s-1.46)*rock,-.165*walking);
        // The knee drives the pursuit. Keep the rib cage higher in open
        // chambers, folding the spine progressively for three-block roofs.
        if(sprint>0){
            hip=hip.lerp(v(.041*m.balance+.11*m.bank,2.007-.111*flight+.36*m.terrain,
                -.177+.034*cos(2*s)),sprint);
            neck=neck.lerp(v(.083*m.bank+.036*m.counter,
                2.60+.273*roomAbove-.104*sin(2*s-1.35)+.12*m.terrain,
                .483-.176*roomAbove+.068*m.surge+.039*cos(2*s-.72)),sprint);
            neck=neck.add(0,-.108*m.reachOut,.081*m.reachOut);
            torque=Mth.lerp(sprint,torque,.33*sin(s+1.22)+.36*m.turn);
            roll=Mth.lerp(sprint,roll,.106*sin(s-.47)-.17*m.bank);
        }
        // Apply the contraction after selecting the gait so it survives a sprint.
        double listening=m.listenShift*room*(1-m.move)*(1-Math.abs(m.peek));
        if(listening>.001){
            double side=m.earSide*listening;
            hip=hip.add(-.057*side,-.068*listening,-.038*listening);
            neck=neck.add(.144*side,-.152*listening,.115*listening);
            torque+=.194*side;
            roll-=.112*side;
        }
        double spasm=m.shiver*free*(1-wind)*(1-m.impact)*(1-m.slot)*(1-m.hear);
        neck=neck.add(.053*spasm,.048*Math.abs(spasm),.061*spasm);
        torque+=.152*spasm;
        roll+=.102*spasm*u;
        // The hand bears the lean. Keep the ribs and elbow tucked behind
        // the stone even when the outside eye has a clear line of sight.
        // Extend the shoulder girdle before leaning, so the wrist can
        // reach the far edge without lengthening either arm segment.
        float reachWall=Stride.ease(Math.abs(m.catchWall)/.38f);
        if(m.wrap&&reachWall>0)neck=neck.add(.09*reachWall*Math.signum(m.catchWall),0,.17*reachWall);
        float peek=Stride.ease(Math.abs(m.peek))*Math.signum(m.peek)*u;
        float leanWeight=Math.abs(peek);
        hip=hip.lerp(v(-.095*Math.signum(peek),hip.y-.044,-.23),leanWeight);
        neck=neck.lerp(v((m.peekLean-.43)*Math.signum(peek),neck.y-.088,.04+(m.wrap?.19:0)),leanWeight);
        torque=Mth.lerp(leanWeight,torque,-.38*Math.signum(peek));
        roll=Mth.lerp(leanWeight,roll,-.132*Math.signum(peek));
        // Bend the knees and lower the shoulder girdle before the eyes
        // disappear. Keep the feet on their original tread.
        float shelf=Stride.ease(m.shelf)*(1-c)*(1-run);
        double dip=WatchPost.DIP*Stride.ease(m.lowerHead);
        if(shelf>0){
            hip=hip.add(0,-shelf*dip*.82,-shelf*(.044+dip*.16));
            neck=neck.lerp(v(.018,1.26*b+u*(2.095+.98*rise)-dip,.055),shelf);
            torque*=1-.86*shelf;
            roll*=1-.8*shelf;
        }
        double lunge=.29*m.snapDrive-.12*m.snapOpen;
        neck=neck.add(0,.042*m.snapOpen,lunge*(1-.65*m.slot));
        if(special){
            double leading=h.swingSide(),press=m.follow;
            if(m.action==Hunter.RAKE){
                // Load the outside hip, then uncoil across the guard.
                // The low claw rises through the chest as weight changes feet.
                hip=hip.lerp(v(leading*(.18-.34*press),1.16+.28*press,-.44+.32*press),m.force);
                neck=neck.lerp(v(leading*(.32-.53*press),1.78+.41*press,.06+.43*press),m.force);
                torque=Mth.lerp(m.force,torque,leading*(.74-1.62*press));
                roll+=leading*(-.24+.45*press)*m.force;
            }else if(m.action==Hunter.REEL){
                hip=hip.lerp(v(-leading*.16,1.37-.31*press,-.42+.27*press),m.force);
                neck=neck.lerp(v(leading*.15,2.07-.56*press,.12+.54*press),m.force);
                neck=neck.add(-leading*.21*m.retract,.33*m.retract,-.56*m.retract);
                torque=Mth.lerp(m.force,torque,leading*(.63-1.48*press))+.97*m.retract*leading;
                roll-=leading*.24*press*m.force;
            }else{
                // Bite across the near shoulder. Budget for the ten texels
                // in front of the skull pivot and stop extending on impact,
                // so the recoil cannot drag the face after the camera.
                if(m.sight!=null&&out<=0){
                    float extra=Mth.clamp((float)(m.sight.horizontalDistance()-Hunter.BUFFER),-.08f,.50f);
                    m.maulReach=Mth.lerp(damp(dt,.72f),m.maulReach,extra);
                }
                hip=hip.lerp(v(.14*leading,1.46-.41*press,-.57+(.48+.33*m.maulReach)*press),m.force);
                neck=neck.lerp(v(leading*(.29-.41*press),2.20-.68*press,-.17+(.62+.80*m.maulReach)*press),m.force);
                torque=Mth.lerp(m.force,torque,leading*(.53-1.08*press));
                roll+=leading*(.27-.50*press)*m.force;
            }
        }
        if(cast>0){
            // Square the shoulders over the captive. Both elbows have to
            // reach the ribs before the legs straighten to lift the load.
            double holdWeight=cast*(1-m.driveOut);
            neck=neck.lerp(v(.035*h.swingSide(),neck.y,Math.max(-.045,neck.z)),holdWeight);
            torque*=1-.75*holdWeight;roll*=1-.77*holdWeight;
        }
        if(m.bound>0){
            // Opposite ends compress half a stride apart. The chest takes
            // the paired hand impacts before the hips pass over the wrists.
            double rear=cos(s-1.1),front=cos(s-4.16);
            hip=hip.lerp(v(.085*sin(s),1.38-.195*rear,-.28+.115*sin(s)),m.bound);
            neck=neck.lerp(v(.108*sin(s-.43),1.84-.222*front,.49+.095*sin(s-.53)),m.bound);
            torque=Mth.lerp(m.bound,torque,.18*sin(s+.28));
            roll=Mth.lerp(m.bound,roll,-.115*sin(s-.28));
        }
        if(m.cornerWeight>0){
            // Lower the pelvis under the ribs. The outside shoulder trails
            // the plant, then passes the knee as the rear leg extends.
            float last=m.outside*(1-pushOff)*m.sideRoom;
            double weight=m.cornerWeight;
            hip=hip.lerp(v(-.34*last,1.16-.14*pushOff-.045*m.load,-.43+.10*pushOff),weight);
            neck=neck.lerp(v(-.475*last,1.65-.245*pushOff-.035*m.load,.095+.155*pushOff),
                weight*Stride.ease((m.gather-.02f)/.58f));
            torque=Mth.lerp(weight,torque,m.outside*(.48*pushOff-.315));
            roll=Mth.lerp(weight,roll,m.outside*(.14-.21*pushOff));
        }
        if(m.leaping>0){
            double clamp=m.jawDrive;
            hip=hip.lerp(v(0,.94+.12*clamp,-.34+.58*clamp),m.leaping);
            neck=neck.lerp(v(0,1.26+.12*clamp,.34+.57*clamp),m.leaping);
            torque*=1-.86*m.leaping;roll*=1-.81*m.leaping;
        }
        ClimbPose climb=m.climb;
        climb.allowRoom(m.sight,dt);
        // Leave room for the snout when a player holds the edge instead
        // of retreating. The feet stay planted while the spine rocks back.
        double range=m.sight==null?4:m.sight.horizontalDistance();
        double backOff=m.action==Hunter.IDLE&&h.phase()==Hunter.Phase.HUNT&&m.sight!=null&&
            m.sight.y>.6&&m.sight.y<2.36&&h.entry()==0&&h.peekSide()==0&&!h.bracing()
            ?1-Mantle.blend((float)range,1.20f,1.86f):0;
        m.drawBack=Mth.approach(m.drawBack,(float)backOff,.087f*dt);
        double avoid=m.drawBack*(1-m.slot)*(1-m.emerge)*(1-m.low);
        hip=hip.add(0,0,-.32*avoid);
        neck=neck.add(0,.038*avoid,-.61*avoid);
        if(climb.wall>0){
            // The rib cage hangs from one wrist. The opposite knee
            // drives up underneath it before the next long reach.
            double draw=run*(Stride.reach(left)-Stride.reach(right))*.5;
            double hangingSide=m.restSide*(1-run);
            double shift=draw+.42*hangingSide;
            hip=hip.lerp(v(.122*shift,.83+.119*push-.037*m.breathing,-.63+.093*push),climb.wall);
            neck=neck.lerp(v(-.16*shift,.736-.109*catchLoad+.04*m.breathing,.353+.094*pull),climb.wall);
            roll=Mth.lerp(climb.wall,roll,-.185*shift);
            torque=Mth.lerp(climb.wall,torque,.32*shift);
        }
        if(climb.weight>0){
            hip=hip.lerp(climb.hips(m.rotation),climb.weight);
            neck=neck.lerp(climb.ribs(m.rotation),climb.weight);
            torque=Mth.lerp(climb.weight,torque,.28*climb.bias());
            roll=Mth.lerp(climb.weight,roll,-.16*climb.bias());
        }
        // At the mouth of a tunnel catch the chest on the first palm.
        // The rear knee then comes down, the other arm reaches through,
        // and the shoulder girdle moves into the first pull.
        float lowering=floorPose.gather*(1-c);
        if(lowering>0){
            double a=floorPose.lead,d=floorPose.follow;
            double catchLoadIn=4*d*(1-d);
            hip=hip.lerp(v(-.11*floorPose.swing,1.24-.156*a-.09*d-.075*catchLoadIn,
                -.48-.31*a-.08*d),lowering);
            neck=neck.lerp(v(.126*floorPose.swing,1.63-.18*a-.12*d-.105*catchLoadIn+.014*m.breathing,
                .01+.21*a-.13*d),lowering);
        }
        // Absorb the last pull at the elbow. Drive the opposite knee
        // outside the ribs, bring the pelvis over that foot, then extend
        // the leg. Keep the chin forward until the foot owns the weight.
        float rising=floorPose.push;
        if(rising>0){
            double bend=floorPose.compress,knee=floorPose.knee;
            double press=floorPose.extend,leg=floorPose.thrust;
            hip=hip.lerp(v(-.137*floorPose.swing,1.04-.13*bend+.162*knee+.535*leg,
                -.806+.373*knee+.305*leg),rising);
            neck=neck.lerp(v(.159*floorPose.swing,1.30-.126*bend+.54*press+.363*leg,
                .119+.295*knee+.132*press-.222*leg),rising);
        }
        torque+=.25*floorPose.swing;
        roll-=.16*floorPose.swing;
        if(floorPose.sitBack>0){
            hip=hip.add(0,0,-.25*floorPose.sitBack);
            neck=neck.add(0,0,-.32*floorPose.sitBack);
        }
        // Let the blow travel from the rib cage into the hips and then
        // the loose wrists. Planted hands, feet and grip targets stay fixed.
        HitReaction wound=m.wound;
        wound.update(h,m,t);
        if(wound.ribs!=0||wound.hips!=0){
            float kick=wound.ribs;
            neck=neck.add(.235*kick*wound.lateral,-.113*kick,.318*kick*wound.forward);
            hip=hip.add(.068*wound.hips*wound.lateral,-.098*wound.hips,.083*wound.hips*wound.forward);
            torque+=.48*kick*wound.twist;
            roll-=.142*kick*wound.twist;
        }
        CornerStep placement=m.gait.corner;
        float stepLoad=placement.weight(partial)*u*(1-m.air)*(1-m.settling);
        float acrossStep=stepLoad>0?placement.fraction(m.pos):0;
        if(stepLoad>0){
            // Push off one loaded knee. The head leads, then the ribs and
            // finally the hips pass the support and settle on the new foot.
            double swing=sin(acrossStep*Math.PI)*stepLoad;
            double shift=placement.lead*swing;
            hip=hip.add(-.17*shift*cos(Math.PI*acrossStep),-.228*swing,-.053*swing);
            neck=neck.add(.093*shift,-.178*swing,.076*swing);
            roll-=.126*shift;
            torque-=.245*shift;
        }
        // A watching hunter carries its weight behind one bent knee,
        // one wrist hanging low, the other drawn up alongside the ribs.
        // Keep the skull independent of the shoulder line.
        float poise=m.poise=Stride.ease(m.watching)*u*(1-Math.abs(m.peek))*(1-m.shelf)
            *(1-m.emerge)*(1-m.rising)*(1-m.settling)*(1-m.air)*(1-m.bite)*(1-m.cornerWeight);
        if(poise>0){
            double side=poise*m.restSide;
            hip=hip.add(-.124*side,-.243*poise,-.058*poise);
            neck=neck.add(.194*side,-.345*poise,(.199+.075*Stride.ease(m.stare))*poise);
            roll-=.208*side;
            torque-=.49*side;
            // Sit back over the trailing heel, then come onto the front
            // foot as a returning caver comes within earshot.
            float wait=Stride.ease(m.guard)*poise,load=Stride.ease(m.primed)*wait;
            hip=hip.add(.105*m.restSide*load,-.177*wait-.104*load,-.118*wait+.223*load);
            neck=neck.add(-.099*m.restSide*load,-.235*wait-.123*load,.056*wait+.139*load);
            torque+=.305*load*m.restSide;
        }
        if(meal.weight>0){
            hip=hip.lerp(meal.pelvis(),meal.weight);
            neck=neck.lerp(meal.ribs(),meal.weight);
            torque=Mth.lerp(meal.weight,torque,.173-.32*meal.side*meal.pull);
            roll=Mth.lerp(meal.weight,roll,.084*meal.side*meal.press);
        }
        // The running pose is taller than the collision hull. Absorb the
        // lost headroom at the knees before solving the shoulders and neck.
        // Both ends of the spine travel together, leaving the gaze independent.
        if(m.roof<4&&clearance.horizontal()&&climb.weight==0&&m.bite==0&&!hold&&!fling){
            // Leave space for the crown during the last running stride,
            // including when several movement packets arrive together.
            double ceiling=Math.max(1.34,m.roof-.88+.24*b+.34*lowering*(1-b));
            double sinkBy=neck.y-ceiling;
            if(sinkBy>0){
                hip=hip.add(0,-sinkBy,0);
                neck=neck.add(0,-sinkBy,0);
            }
        }
        double extraLift=floorPose.riseExcess(hip.y,neck.y,dt);
        if(extraLift>0){
            hip=hip.add(0,-extraLift,0);
            neck=neck.add(0,-extraLift,0);
        }
        if(m.slot>0){
            hip=clearance.guide(hip,m.slot);
            neck=clearance.guide(neck,m.slot);
        }
        hip=clearance.joint(hip,.24);
        neck=clearance.joint(within(hip,neck,1.02),.26);
        Vec3 spine=hip.lerp(neck,.36).add(-.037*m.turn,.049*(run+c),-.043*u);
        float turn=(float)(torque*(1-m.slot)*(1-m.brace)+.235*across*elbowRoom+.19*floorPose.swing);
        Rig rig=m.rig;
        limb(rig.hips,hip,spine,turn*.31f);
        // At a tunnel lip the animated spine can already be upright
        // while the fitted ribs are still trapped beneath the last block.
        // Let the shoulders clear it before the neck starts to extend.
        float priorChest=rig.chest.pose.m31();
        limb(rig.chest,spine,neck,turn*.86f);
        if(m.emerge>0&&m.headValid&&dt<3&&clearance.horizontal()){
            float riseLimit=priorChest+.18f*dt;
            if(rig.chest.pose.m31()>riseLimit){
                rig.chest.pose.m31(riseLimit);
                rig.chest.fit(clearance);
            }
            double anchor=rig.chest.pose.m31()+.26;
            if(neck.y>anchor)neck=v(neck.x,anchor,neck.z);
        }
        rig.core(clearance);
        for(int sign:SIDES){
            int i=sign<0?0:1;
            float stride=Stride.cycle(m.phase,i);
            double swing=Stride.reach(stride)*run;
            double load=Stride.lift(stride)*run;
            double sweep=.158*swing+sign*.42*sin(torque);
            double cycle=stride*2*Math.PI;
            sweep=Mth.lerp(sprint,sweep,.219*cos(cycle+.29)-.12*sign*m.turn);
            sweep+=.075*sign*spasm*(walking+sprint);
            Vec3 shoulder=neck.add(sign*(.437-.063*b+.024*c)*cos(torque),
                sign*(roll*.78+.046*rest*m.restSide+.034*m.breathing*idle+.086*still.shoulder)-.04-.052*run,-sweep);
            // Fold the leading elbow back alongside the ribs while
            // the shoulder is still behind the corner.
            if(m.cornerWeight>0&&(sign==m.outside||m.sideRoom<.5f))
                shoulder=shoulder.lerp(neck.add(sign*.29,-.075,-.16),m.cornerWeight*(1-pushOff));
            double open=extended*(1-m.slope)*(1-work);
            shoulder=shoulder.lerp(neck.add(sign*.514,-.045+.09*pull*sign,-.115*sign*pull),open);
            shoulder=shoulder.lerp(neck.add(.292*sign,-.139+.047*sign*pull,-.05-.134*sign*pull),prowl);
            shoulder=shoulder.lerp(neck.add(.283*sign,-.071+.096*sign*wrench,-.12-.23*sign*wrench),m.slot);
            double underHand=(sign*across-.8*floorPose.swing*sign)*elbowRoom;
            if(underHand!=0)shoulder=shoulder.add(0,-.073*underHand,.196*underHand);
            if(climb.wall+climb.weight>0)
                shoulder=shoulder.lerp(neck.add((.415+(climb.spread(sign)?.093:0)*climb.weight)*sign,sign*.54*roll-.045,-.057-sign*.32*torque),climb.wall+climb.weight);
            Vec3 root=clearance.joint(hip.add(.156*sign,.032*sign*rest-.05*load,.086*swing+.065*sign*m.turn),.18);
            Vec3 foot=v(sign*(.233+.223*c+.076*rest)+.07*m.turn,
                .164+load*(.35*u+.075*rise+.266*b+.28*c+.145*Math.abs(m.grade)),
                -.09-.48*b-1.48*c-.18*extended+sign*(.26*rest+.15*c*(1-run))+swing*(.66*u+.125*rise+.585*b+.57*c));
            // A planted foot keeps its spot. Only the returning foot
            // widens to catch a hard turn or a forward stop.
            foot=foot.add((.14*m.bank+.062*sign*Math.abs(m.bank))*load*room,
                0,.22*brake*load*room);
            if(m.emerge>0)shoulder=shoulder.lerp(neck.add(sign*(.29+.145*m.stepIn),-.12+sign*roll,-sign*.35*torque),m.emerge);
            root=root.lerp(hip.add(sign*.203,-.015,.118*swing),prowl);
            double rear=m.room[i+2]*(1-work)*(1-m.emerge)*(1-m.settling);
            foot=foot.lerp(v(sign*(.224+.245*rear),.14,-1.804+.536*swing+.106*rear),prowl);
            foot=foot.lerp(v(sign*(.222+.249*rear),.14,-2.816+.319*swing+.273*rear),m.slot);
            double slide=sign*m.dropSide;
            // Step the near foot back while the other heel bears the
            // weight. Only move the second after the opposite palm lands.
            float reset=0;
            if(m.lower>=0&&m.settling>0){
                boolean leading=slide>0;
                float shift=Stride.ease((m.lower-(leading?1:9))/8);
                float trail=Stride.ease((m.lower-(leading?12:16))/5);
                double heel=Mth.lerp(shift,leading?-.36:.08,-1.804);
                if(h.entry()==Hunter.LOW)heel-=1.012*trail;
                foot=foot.lerp(v(sign*.231,.131,heel),m.settling);
                reset=.151f*sin(Math.PI*shift);
            }
            // The knee follows its diagonal wrist. The supporting shin
            // stays down until the far hand can bear the next step.
            float takeStep=floorPose.advanceFoot(m,sign);
            float legDrive=floorPose.legWeight(m,sign);
            double footLift=4*takeStep*(1-takeStep);
            foot=foot.lerp(v(sign*.29,.16,-.465+.354*swing),m.slope*(1-m.slot));
            // Contact ends at 35 percent of a running cycle. Trail the heel,
            // fold it under the hamstring, drive the knee forward, then sweep
            // the sole back to meet the ground at the velocity of the stride.
            float release=Stride.ease((stride-.35f)/.22f);
            float recover=Stride.ease((stride-.49f)/.40f);
            float strike=Stride.ease((stride-.884f)/.116f);
            double track=stride<.35?.592-4.5*stride:-.983-.36*release+2.175*recover-.240*strike;
            double kick=sin(Math.PI*Stride.ease((stride-.35f)/.65f));
            double speedLift=.715*kick+.252*release*(1-recover);
            double lane=sprint*(1-.68*m.slope);
            foot=foot.lerp(v(sign*(.181+.053*kick)+.095*m.bank,.131+speedLift,track),lane);
            foot=foot.lerp(v(sign*.35,.16,face-2.34+sign*.51),work*(1-m.slot));
            double attackBase=(wind+grip+toss+m.bite+m.force)*u;
            double front=sign==h.swingSide()?1:-1;
            foot=foot.lerp(v(sign*.446,.14,front*.414-.17),attackBase);
            double pinned=1-sprint*Stride.ease((stride-.28f)/.075f);
            foot=m.gait.anchor(foot,m.pos,m.rotation,i,stride,run*.98*(1-work)*(1-.72*m.slope)*pinned);
            if(h.pullMark()!=0&&m.drawLoad>0){
                // Use the same distance clock as the opposite palm. The
                // filtered speed controls the weight shift, never how far
                // a loaded heel travels relative to the stone.
                double half=TunnelPull.reach(TunnelPull.low(h.pullMark()));
                double slideBack=stride<.5?2*stride:1-Stride.ease(2*stride-1);
                double heel=Mth.lerp(m.slot,-1.804,-2.816)+half*(.5-slideBack);
                foot=foot.lerp(v(sign*(.224-.002*m.slot),foot.y,heel),m.drawLoad*(1-m.emerge)*(1-work));
            }
            if(m.cornerWeight>0){
                double outside=sign==m.outside?1:-1;
                Vec3 press=v(sign*.25-.465*m.outside*(1-pushOff)*m.sideRoom,foot.y,
                    -.24+.36*outside-.36*pushOff+.28*foot.z);
                foot=foot.lerp(press,m.cornerWeight*.91);
            }
            foot=foot.lerp(v(sign*(.39+.1*m.fall),.59+.16*sign-.29*m.fall,
                -1.62-.23*sign+.63*m.fall),m.air);
            foot=foot.lerp(v(sign*.421,.158,-1.05),Math.min(1,hit));
            if(m.emerge>0){
                double from=h.rimHeight()==1?-2.78:-1.82;
                foot=foot.lerp(v(sign*.22,.14,Mth.lerp(m.drag,from,-1.82)),m.emerge*(1-takeStep));
                root=root.lerp(hip.add(.184*sign,0,.096*takeStep),m.emerge);
            }
            double height=load*(.35*u+.075*rise+.266*b+.28*c+.22*m.slope)*(1-.48*m.slot)*(1-work);
            height=Mth.lerp(lane,height,speedLift);
            if(m.lower>=0)height=Mth.lerp(m.settling,height,reset);
            height*=1-m.emerge;
            boolean plantFeet=clearance.horizontal()&&m.air<.08f&&m.coil<.16f;
            double leg=length(THIGH)+length(SHIN)-.012;
            if(m.bound>0){
                float strideTime=Stride.boundCycle(m.phase,i);
                float tuck=Stride.boundLift(strideTime);
                Vec3 goal=v(sign*(.288+.075*tuck),.142+.68*tuck,-.425+.795*Stride.boundReach(strideTime));
                goal=m.gait.anchor(goal,m.pos,m.rotation,i,strideTime,1-Stride.ease((strideTime-.25f)/.08f));
                foot=foot.lerp(goal,m.bound);
                height=Mth.lerp(m.bound,height,.68*tuck);
            }
            if(climb.wall>0){
                double high=Stride.lift(stride)*run;
                Vec3 holdWall=v(sign*(.48+.23*high),PLANT+.36*high,
                    -1.29+.66*swing+sign*.405*m.restSide*(1-run));
                holdWall=m.gait.anchor(holdWall,m.pos,m.rotation,i,stride,run);
                foot=foot.lerp(holdWall,climb.wall);
            }
            if(climb.weight>0){
                foot=foot.lerp(climb.toe(m.rotation,sign),climb.weight);
                plantFeet=false;
            }
            if(legDrive>0){
                // Apply after the running and pulling targets. Neither
                // may drag a supporting sole along with the pelvis.
                foot=foot.lerp(floorPose.strideFoot(m,sign,takeStep),legDrive);
                height=Mth.lerp(legDrive,height,.36*footLift);
            }
            if(plantFeet&&stepLoad>0){
                float transfer=placement.swing(sign,acrossStep);
                Vec3 planted=placement.foot(sign,transfer).subtract(m.pos);
                double lift=placement.lift(sign,transfer);
                foot=foot.lerp(local(m,planted.x,.164+lift,planted.z),stepLoad);
                height=Mth.lerp(stepLoad,height,lift);
            }
            if(meal.weight>0)foot=foot.lerp(v(sign*.369,PLANT,sign*.38-.48),meal.weight);
            if(plantFeet){
                foot=clearance.pad(clearance.trail(foot,sign,m.slot+m.brace),false,height);
                root=within(foot,root,leg);
            }else{
                foot=within(root,clearance.joint(foot,.145),leg);
                if(h.action()==Hunter.IDLE&&m.air<.08f&&m.coil<.16f){
                    foot=clearance.grip(foot,h.side(),(1-Stride.lift(stride)*run)*(1-climb.weight));
                    root=within(foot,root,leg);
                }
            }
            pitches[i]=.27f*Stride.ease((float)(height/.34));
            pitches[i]=Mth.lerp((float)lane,pitches[i],(float)(.81*release*(1-recover)+.17*kick-.064*recover*(1-strike)));
            pitches[i]*=1-climb.wall;
            if(climb.weight>0)pitches[i]=Mth.lerp(climb.weight,pitches[i],climb.toePitch(m.rotation,sign));
            Vec3 bend=v(sign*(.31+.63*b+1.68*c),-.36-.42*c,1);
            if(meal.weight>0)bend=bend.lerp(v(sign*.94,-.32,.75),meal.weight);
            bend=bend.lerp(v(sign*.083,-.09,1.28),lane);
            // On an incline the knee points back and out. A forward pole
            // would plant the middle of the shin inside the next riser.
            bend=bend.lerp(v(sign*1.65,.35,-.36),open);
            bend=bend.lerp(v(sign*.62,.12,-1),m.slope*(1-m.slot)*(1-.87*sprint));
            // In a crouch the shins sweep behind the hips. Keep each
            // knee below the waist rather than swivelling across the spine.
            bend=bend.lerp(v(sign*.062,-.22,1),prowl);
            if(m.cornerWeight>0&&sign==m.outside)
                bend=bend.lerp(v(-.19*sign,-.30,1.1),m.cornerWeight*(1-pushOff));
            float fold=m.emerge*Stride.ease((m.rim-14)/6);
            bend=bend.lerp(v(sign*.63,-.35,1),fold);
            if(legDrive>0)
                bend=bend.lerp(v(sign*(.21+.52*footLift),-.39,1.11),legDrive);
            if(climb.wall>0)bend=bend.lerp(v(sign*1.2,.51,1.04),climb.wall);
            if(climb.weight>0)bend=bend.lerp(v(sign*1.24,.71,.45+climb.cross),climb.weight);
            Vec3 knee=fold>0||rising>0||prowl<1&&m.slot<1?joint(root,foot,bend,THIGH,SHIN):root;
            if(prowl>0){
                double kneeLoad=prowl*(1-fold)*(1-legDrive*takeStep);
                double laneWidth=.254+.39*rear;
                Vec3 tucked=planar(root,foot,sign*laneWidth,THIGH,SHIN,false);
                // Set the shin down on the tread. On the return stroke
                // bend it off the floor and advance it beneath the ribs.
                double bendLoad=m.move*(1-m.settling)*(1-rising)*Stride.lift(stride);
                double kneeTop=clearance.floor(tucked.z)+.184+.247*bendLoad;
                Vec3 shin=v(tucked.x,Math.max(tucked.y,kneeTop),tucked.z+.136*bendLoad);
                knee=knee.lerp(shin,kneeLoad);
            }
            if(m.slot>0){
                // Keep the heel trailing and lift the knee on recovery. A
                // fixed-length construction from the planted foot moves the
                // hip socket fore and aft as the leg draws underneath it.
                double high=.555+.176*load+.074*swing-.16*rear+.21*liftRoom;
                // Leave room for the rotated corners of the shin. A high
                // knee with the toes flat can span both floor and ceiling.
                high=Mth.lerp(Stride.ease(m.slot*1.6f),high,Math.min(high,.645+.21*liftRoom));
                double kneeX=sign*(.236+rear*(.468+.09*load));
                double shin=length(SHIN),thigh=length(THIGH);
                double z=foot.z+alongBone(shin,high-foot.y,kneeX-foot.x);
                double seat=z+alongBone(thigh,high-hip.y,kneeX-sign*.213);
                Vec3 socket=v(sign*.213,hip.y,Mth.clamp(seat,hip.z-.29,hip.z+.23));
                root=clearance.joint(clearance.trail(root.lerp(socket,m.slot*(1-fold)),sign,m.slot),.174);
                knee=knee.lerp(v(kneeX,high,z),m.slot*(1-fold));
            }
            if(prowl>0||m.slot>0)
                knee=clearance.joint(clearance.trail(knee,sign,m.slot+m.brace,foot,m.slot),.182);
            limb(rig.thigh[i],knee,root,0);
            limb(rig.shin[i],foot,knee,0);
            paw(foot,i,rig.foot[i]);
            clearance.reaching=m.catchWall!=0||stepLoad>0||m.poise>0||m.cornerWeight>0;
            if(clearance.reaching&&m.roomTick!=h.tickCount){
                m.roomTick=h.tickCount;
                m.closeWall[0]=clearance.closeWall(-1);
                m.closeWall[1]=clearance.closeWall(1);
            }
            boolean tight=clearance.reaching&&m.closeWall[i];
            m.tuckedElbow[i]=Mth.approach(m.tuckedElbow[i],tight?1:0,dt*(tight?.235f:.094f));
            arm(h,shoulder,sign,swing,m,t,wind,cut);
            clearance.reaching=false;
        }
        Vec3 skull=neck.add(-.03*rest+.22*sin(m.neckYaw),
            .267*u+.087*rise+.159*b+.1*c+.073*extended-.067*sniff+.057*breath
            -.092*run*u-.078*sin(m.neckPitch)+.065*m.load,
            .354+.136*c+.068*b+.068*sniff-.038*m.coil+.136*scream-.286*(1-cos(m.neckYaw))*u-.21*cast);
        // Isolate the stare from a portion of each ground impact.
        skull=skull.add(-.54*tip-.07*m.counter*room,.48*braceKnee+.068*m.heft*room,-.063*brake*room);
        // Don't cancel the rise with an equal and opposite neck movement.
        // One beat of follow-through after the foot catches, with a small
        // lateral recoil. Stairs still use the world-height filter below.
        skull=skull.lerp(neck.add(.078*sin(m.neckYaw),.271,.458),sprint);
        double bob=(rock+.76*sprint)*(1-.56*m.slope);
        skull=skull.add(.042*m.jerk*(walking+sprint),
            -.039*sin(2*s-1.99)*bob+.029*m.jerk*(walking+sprint),
            .049*cos(2*s-1.7)*bob+.055*m.jerk*(walking+sprint));
        skull=skull.lerp(neck.add(.012*pull,.239,.412),prowl);
        // Hang the muzzle between the arms. Let the chest buckle under
        // the head, with a slow off-axis roll interrupted by a short recoil.
        float cant=sin(.087*t*m.tempo+m.offset)+.45f*sin(.192*t+m.offset);
        skull=skull.lerp(v(.021*sin(m.neckYaw)-.046*wrench+.018*cant,
            .608+.013*m.breathing-.025*catchLoad+.81*liftRoom,.39+.091*catchLoad+.037*m.jerk-.044*spread),m.slot);
        skull=skull.lerp(neck.add(0,.205+.095*m.draw,.23-.16*slam),work*(1-m.slot));
        if(m.emerge>0)skull=skull.lerp(neck.add(0,.171+.143*m.stepIn,.37+.063*m.drag),m.emerge);
        float through=h.cue==Hunter.BREACH_CUE&&m.action==Hunter.ROARING?scream:0;
        if(through>0&&m.sight!=null){
            // Look up from between the wrists while the ribs remain low.
            skull=skull.add(0,.102*through*(m.slot+m.brace),.155*through*(m.slot+m.brace));
        }
        if(m.bite>0){
            if(m.sight!=null)m.biteEye=Mth.clamp((float)m.sight.y,1.38f,3.24f);
            skull=skull.lerp(v(0,m.biteEye+.36-.088*m.chomp,.255-.152*m.hoist+.544*m.chomp),m.bite);
        }
        skull=skull.lerp(v(m.supper.x*.65,2.11+.92*m.mealHeight+.084*m.chewing-.23*m.swallow,Math.min(.51,m.supper.z-.79)+.21*m.swallow),m.feeding);
        if(meal.weight>0)skull=skull.lerp(meal.skull(),meal.weight);
        skull=skull.lerp(v(m.peekLean*Math.signum(peek),2.32+.98*rise+.018*m.breathing,.41),leanWeight);
        if(shelf>0)skull=skull.lerp(v(0,1.407*b+u*(2.285+.98*rise)-dip+.009*m.breathing,.30),shelf);
        // Reserve room for the lower jaw before it opens over a raised chest.
        if(cast>0)skull=skull.add(0,.091*cast,.055*cast);
        if(m.bound>0)skull=skull.lerp(neck.add(0,.245+.085*cos(s-4.32),.46),m.bound);
        if(m.cornerWeight>0){
            // Keep the muzzle inside the silhouette of the jamb until
            // the final step. The gaze solver still tracks the caver.
            skull=skull.lerp(neck.add(-.028*m.outside*(1-pushOff),.246-.012*pushOff,.307+.038*pushOff),
                m.cornerWeight);
        }
        if(m.leaping>0){
            // Reach past the shoulders at head height, then recoil as
            // the palms brake the landing. Only sighted prey gives a height.
            double eyes=m.sight==null?1.55:Mth.clamp(m.sight.y,1.06,1.86);
            double level=Mth.lerp(m.jawDrive,1.64,eyes+.215);
            // Open the throat clear of the chest as the outside arm
            // shoots forward. Fade the extra room out before jaw contact.
            double stretch=.192*m.cornerWeight*(1-m.jawDrive);
            skull=skull.lerp(v(0,level,.655+stretch+.817*m.jawDrive),m.leaping);
        }
        if(m.action==Hunter.MAUL)
            skull=skull.lerp(neck.add(.16*h.swingSide()*(1-m.follow),.26-.11*m.follow,
                .26+(.10+.20*m.maulReach)*m.follow),m.force);
        skull=skull.add(0,.087*m.snapOpen*(1-m.slot),.18*m.snapDrive-.08*m.snapOpen);
        if(climb.wall>0)skull=skull.lerp(neck.add(.032*pull,.245,.428),climb.wall);
        if(climb.weight>0)skull=skull.lerp(climb.skull(m.rotation,neck),climb.weight);
        if(wound.head!=0)skull=skull.add(.064*wound.head*wound.lateral,
            -.051*wound.head,.104*wound.head*wound.forward);
        // The stair mesh raises the feet in discrete treads. Carry the
        // head on a short world-space suspension while the shoulders rise.
        // Bound neck travel and reset for teleports, grabs and surface changes.
        double target=m.pos.y+skull.y;
        boolean carryHead=clearance.horizontal()&&h.entry()==0&&!h.bracing()&&m.action==Hunter.IDLE
            &&climb.weight==0&&climb.wall==0&&m.cornerWeight<.01&&m.bite==0&&m.work<.01&&m.low<.02&&m.brace<.06&&m.catchWall==0&&h.deathTime==0;
        m.rawLevel=target;
        float step=h.grade()!=0||Math.abs(m.pos.y-h.yo)>.014?1:m.slope;
        m.stepWeight=carryHead?Math.max(step,Mth.approach(m.stepWeight,step,.110f*dt)):0;
        skull=m.head.suspend(skull,neck,target,m.stepWeight,dt,carryHead);
        matrix.pushPose();matrix.translate(skull.x,skull.y,skull.z);
        m.headTilt=(1-.94f*m.slot)*Mth.clamp(m.tilt+.028f*m.breathing
            +(.175f+.099f*(walking+sprint))*m.jerk+.061f*(walking+sprint)*sin(s-1.06),-.7853982f,.7853982f);
        m.headTilt=Mth.lerp(poise*(1-.78f*m.hear),m.headTilt,m.restSide*(.206f+.183f*Stride.ease(m.stare)+.032f*m.shift-.176f*m.primed));
        m.headTilt=Mth.lerp(leanWeight,m.headTilt,-.31f*Math.signum(peek)+.016f*m.shift);
        if(m.action==Hunter.MAUL)m.headTilt=Mth.lerp(m.force,m.headTilt,h.swingSide()*(.71f-.29f*m.follow));
        m.headTilt+=m.slot*(.095f*cant+.066f*m.restSide+.102f*m.jerk);
        if(wound.head!=0)m.headTilt=Mth.clamp(m.headTilt-.36f*wound.head*wound.twist,-.7853982f,.7853982f);
        m.headYaw=(1-.86f*m.slot)*Mth.clamp(m.neckYaw+.134f*m.jerk+.023f*run*sin(s)+.17f*sniff*sin(t*.23)+(.54f*listen-.18f*m.listenShift+.108f*m.listenCheck)*m.earSide,-2.0943952f,2.0943952f);
        // Lift the upper jaw and project the throat as it opens. Looking
        // down from full height must not drive the lower jaw into the ribs.
        float bow=Mth.lerp(scream,(.176f+m.neckPitch)*(1-.83f*c),-.055f+.12f*m.neckPitch);
        float chinPitch=.21f*m.slam+(1-.95f*m.slot)*(bow+.02f*sin(t*.19)+.049f*(float)bob*cos(2*s-1.88)+(.38f*sniff-.155f*breath)*(1-c)-.18f*listen+.19f*m.listenShift-.061f*m.listenCheck-.055f*m.grade+.114f*m.air-.084f*wind);
        if(climb.weight>0||climb.wall>0){
            // Watch the ledge while facing up the wall. A real sight
            // line to prey still takes precedence in the gaze solver.
            chinPitch=Mth.lerp(climb.wall,chinPitch,.23f+.07f*(float)pull);
            chinPitch=Mth.lerp(climb.weight,chinPitch,.8f*climb.tilt+.034f);
            m.headTilt+=.116f*(float)climb.bias()*climb.weight;
        }
        float gape=.068f+.024f*sin(t*.17f)+.10f*m.move+.39f*wind+.28f*grip+m.air*.79f+scream*(1.045f+.036f*sin(t*1.82));
        gape=Math.max(gape,m.voice)*(1-.54f*m.brace);
        float snarl=.188f+.041f*m.breathing+.087f*m.voice+.037f*(float)catchLoad;
        gape=Mth.lerp(m.slot,gape,snarl);
        gape=Math.max(gape,.72f*wound.head);
        if(through>0)gape=Math.max(gape,through*(.91f-.29f*m.slot));
        gape=Mth.lerp(m.bite,gape,Math.max(m.voice*(1-m.chomp),.014f+1.215f*m.openBite));
        if(m.action==Hunter.SNAP)gape=.036f+(.83f-.49f*m.slot)*m.snapOpen+.06f*(1-m.snapDrive);
        gape=Mth.lerp(m.feeding,gape,.035f+m.chewing);
        if(m.action==Hunter.MAUL)gape=Mth.lerp(m.force,gape,.025f+1.08f*Stride.ease((.8f-out)/3.5f));
        m.headYaw*=1-m.feeding;
        chinPitch=Mth.lerp(m.feeding,chinPitch,.42f-.13f*m.chewing);
        m.headTilt=Mth.lerp(m.feeding,m.headTilt,.096f+.095f*m.swallow+.21f*m.restSide*Stride.ease(m.witness));
        if(meal.weight>0){
            gape=Mth.lerp(meal.weight,gape,meal.open);
            m.headYaw=Mth.lerp(meal.weight,m.headYaw,meal.side*meal.pull*.18f);
            chinPitch=Mth.lerp(meal.weight,chinPitch,1.18f-.22f*meal.press-.095f*meal.pull-.32f*meal.open);
            m.headTilt=Mth.lerp(meal.weight,m.headTilt,meal.side*(.185f*meal.press-.31f*meal.pull));
        }
        m.headTilt=Mth.lerp(shelf,m.headTilt,.091f*m.restSide);
        if(m.leaping>0){
            float close=m.fangClose;
            gape=Mth.lerp(m.leaping,gape,.025f+1.13f*Stride.ease((fang+8)/4)*(1-close));
            m.headTilt=Mth.lerp(m.leaping,m.headTilt,m.restSide*(.23f-.46f*close));
        }
        // A full bellow can fit once the chin clears the edge. Let
        // the hinge open continuously from the last *fitted* aperture
        // instead of springing from half gape to full in one frame.
        if(climb.wall+climb.weight>0){
            float clear=climb.weight>0?Mantle.blend(climb.time,Mantle.CLEAR-2,Mantle.KNEE+2):0;
            float cap=.52f+.66f*clear;
            gape=Mth.lerp(Math.min(1,(climb.wall+climb.weight)*1.55f),gape,Math.min(gape,cap));
        }
        if(m.headValid&&m.action==Hunter.IDLE&&dt<3)
            gape=Math.min(gape,m.jaw+.102f*dt);
        var skullMatrix=matrix.last().pose();
        if(m.bite>0&&bt>=Hunter.CLASP){
            // Bring the actual palate, hinge and tooth cutouts through the
            // first-person near plane. Only the victim's grip steers the view.
            float bx=skullMatrix.m30(),by=skullMatrix.m31(),bz=skullMatrix.m32();
            float align=Stride.ease((bt-Hunter.CLASP)/7);
            float bitePitch=.22f*(1-align)-.28f*m.openBite+.09f*m.chomp;
            float rollBite=.153f*h.swingSide()*sin(Math.PI*m.hoist)*(1-m.chomp);
            m.head.turn(0,bitePitch,rollBite,dt,false,true,0,0,0,0);
            skullMatrix.rotation(m.rotation).rotateX(bitePitch).rotateZ(rollBite).setTranslation(bx,by,bz);
        }else face(m,skullMatrix,m.headYaw,chinPitch,true);
        boolean heldBite=m.bite>0&&bt>=Hunter.CLASP;
        boolean continuous=m.headValid&&dt<3&&bt<Hunter.CLASP&&m.bite<.1&&
            (m.leaping<.1||m.cornerWeight>.9&&m.leaping<.82);
        if(continuous){
            float travel=carryHead?(float)(m.pos.y-m.renderLevel+m.solvedHead.m31()):0;
            m.head.limit(skullMatrix,m.animatedHead,dt,travel,carryHead||m.emerge>0);
        }
        boolean freeNeck=bt<0&&m.leaping<.1&&m.feeding<.1&&meal.weight<.1&&!hold&&!fling&&leanWeight<.1;
        if(freeNeck){
            Vec3 offset=local(m,skullMatrix.m30(),skullMatrix.m31(),skullMatrix.m32()).subtract(neck);
            // Bound lag relative to the current spine while folding or rising.
            Vec3 point=neck.add(offset.x,Mth.clamp(offset.y,-.14,.44),offset.z);
            var limited=m.rotation.transform(m.look.set((float)point.x,(float)point.y-.5f,(float)point.z));
            skullMatrix.setTranslation(limited.x,limited.y+.5f,limited.z);
        }
        float fall=Mth.lerp(m.slot,.16f-.8f*gape+.095f*run+.045f*sin(t*.23)+.91f*c,1.55f);
        // Keep the original gaze, hinge and neck attachment. Stone can
        // encourage a tuck, but never chooses a new pose or shuts the jaw.
        rig.mouth(skullMatrix,gape);
        for(int pass=0;pass<2&&!rig.clearJaw();pass++){
            if(climb.weight<.1f||!rig.liftOverLip(skullMatrix,climb.forward()))
                rig.liftJaw(skullMatrix,carryHead||hold||fling||m.cornerWeight>.1?m.rotation:null,carryHead);
            rig.mouth(skullMatrix,gape);
        }
        // The original animation owns the spine, shoulders and neck root.
        // Sample the head once, then damp only its response to nearby rock.
        // Neither the next animation frame nor the torso sees that response.
        m.animatedHead.set(skullMatrix);
        if(heldBite)m.look.zero();
        else{
            head(gape,fall,null,h,m);
            clearance.headOffset(m.look);
        }
        m.head.contact(m.look,m.look.lengthSquared()>0?rig.jawSpace():0,dt,!m.headValid||dt>=3||heldBite);
        rig.limitNudge(m.look);
        skullMatrix.translateLocal(m.look.x,m.look.y,m.look.z);
        rig.mouth(skullMatrix,gape);
        m.solvedHead.set(skullMatrix);m.headValid=true;
        if(meal.weight>0)DeathView.face(h,m.pos,skullMatrix);
        // Project the perceived player's interpolated eyes into the constrained
        // skull frame. This also works when the creature is inverted.
        var player=h.gazeId()<0?null:h.level().getEntity(h.gazeId());
        float x=0,y=0;
        if(player instanceof net.minecraft.world.entity.player.Player&&player.isAlive()){
            Vec3 ray=m.sight!=null?m.sight:player.getEyePosition(partial).subtract(m.pos);
            var gaze=m.inverse.set(skullMatrix).invert().transformPosition(m.look.set((float)ray.x,(float)ray.y,(float)ray.z));
            float forward=Math.max(.12f,gaze.z-.3333f);
            float distance=(float)Math.hypot(gaze.y-SOCKET_Y,forward);
            if(m.sight!=null)m.aimError=(float)Math.toDegrees(Math.atan2(Math.hypot(gaze.x,gaze.y-SOCKET_Y),gaze.z-.3343f));
            x=Mth.clamp(gaze.x/distance*.072f,-PAN,PAN);
            y=Mth.clamp((float)Math.atan2(gaze.y-SOCKET_Y,forward)*.082f,-TILT,TILT);
        }
        float follow=damp(dt,m.sight!=null?2.26f:1.3f);
        m.gazeX=Mth.lerp(follow,m.gazeX,x);m.gazeY=Mth.lerp(follow,m.gazeY,y);
        m.renderLevel=m.pos.y+skullMatrix.m31();
        if(hold)GripView.eyes(h,skullMatrix.m31()+SOCKET_Y*skullMatrix.m11()+.3343*skullMatrix.m21());
        m.jaw=gape;m.fringe=fall;
        matrix.popPose();
        // Keep the original nape between the spine and the back of the skull.
        var fixedHead=rig.skull.pose;
        Vec3 base=local(m,fixedHead.m30()-.225f*fixedHead.m20(),
            fixedHead.m31()-.225f*fixedHead.m21(),fixedHead.m32()-.225f*fixedHead.m22());
        limb(rig.neck,neck,base,0);
        rig.throat(clearance);
        for(int i=0;i<2;i++){
            rig.chain(rig.hips,rig.thigh[i],rig.shin[i],rig.foot[i],clearance);
            attachPad(m,rig.shin[i],rig.foot[i],i);
            if(!lockedGrip(m,i)){
                rig.chain(rig.chest,rig.upper[i],rig.fore[i],rig.palm[i],clearance);
                attachPad(m,rig.fore[i],rig.palm[i],i+2);
            }
        }
    }
    private void drawPose(Hunter h,Motion m,Vec3 pos,PoseStack stack,MultiBufferSource source,int packed){
        Rig rig=m.rig;
        outer=stack;light=packed;overlay=OverlayTexture.pack(0,h.hurtTime>0||h.deathTime>0);
        boolean shifted=!m.pos.equals(pos);
        if(shifted){
            stack.pushPose();
            stack.translate(m.pos.x-pos.x,m.pos.y-pos.y,m.pos.z-pos.z);
        }
        buffer=source.getBuffer(RenderType.entitySolid(HIDE));
        if(m.headValid){
            outer.pushPose();MeshAccess.apply(outer,m.solvedHead);
            for(int side:SIDES)eye(outer.last(),side*SOCKET_X+m.gazeX,SOCKET_Y+m.gazeY);
            outer.popPose();
            matrix.pushPose();matrix.last().pose().set(m.solvedHead);
            head(m.jaw,m.fringe,source,h,m);
            matrix.popPose();
            buffer=source.getBuffer(RenderType.entitySolid(HIDE));
        }
        draw(rig.hips);draw(rig.chest);if(rig.braceNeck)draw(rig.collar);if(rig.extended)draw(rig.nape);draw(rig.neck);
        for(int i=0;i<2;i++){
            draw(rig.thigh[i]);draw(rig.shin[i]);draw(rig.upper[i]);draw(rig.fore[i]);
        }
        buffer=source.getBuffer(RenderType.entityCutoutNoCull(HIDE));
        for(int i=0;i<2;i++){
            drawPad(rig.foot[i],i);drawPad(rig.palm[i],i+2);
        }
        m.wound.arrows.draw(h,rig,m.clock,stack,source,packed,entityRenderDispatcher);
        if(shifted)stack.popPose();
        buffer=null;outer=null;
        if(Rig.VERIFY){
            if(!m.headValid&&(Rig.missing<6||Rig.missing%50==0))System.out.println("VORAX MISSING "+m.pos+" body "+h.body()+" action "+h.action());
            rig.verify(m.headValid);
        }
    }
    // Jaw clearance can move the chest after ordinary arm IK. During a
    // load-bearing stroke solve from the fixed palm back to that final
    // shoulder. If a candidate touches rock or loses a joint, try bending
    // the elbow around the axis between shoulder and wrist, never moving
    // the contact or scaling either bone.
    private final Rig.Box loadArm=new Rig.Box(ARM),loadFore=new Rig.Box(FOREARM),
        loadPalm=new Rig.Box(PALM,new Matrix4f(),PALM.w(),PALM.d(),PALM.h());
    private boolean lockedGrip(Motion m,int i){
        int sign=i==0?-1:1;
        if(m.climb.weight==0||m.climb.plant(sign)<.999f)return false;
        Rig rig=m.rig;
        matrix.pushPose();
        Matrix4f palm=matrix.last().pose();
        m.climb.seat(palm,sign);
        clearance.beginRigid();digits(i+2,true);
        boolean free=clearance.fitRigid(palm);
        loadPalm.set(palm);matrix.popPose();
        if(!free)return false;

        Matrix4f chest=rig.chest.pose,at=loadPalm.pose;
        Vec3 side=v(at.m00(),0,at.m02()).scale(sign);
        Vec3 onward=v(at.m20(),0,at.m22());
        Vec3 socket=v(chest.m30(),chest.m31(),chest.m32()).add(side.scale(.262))
            .add(chest.m10()*.146,chest.m11()*.146,chest.m12()*.146);
        Vec3 wrist=v(at.m30(),at.m31()+.091,at.m32()).subtract(onward.scale(.052));
        Vec3 axis=wrist.subtract(socket);
        double span=axis.length(),a=length(ARM),b=length(FOREARM);
        if(span<.181||span>=a+b)return false;
        axis=axis.scale(1/span);
        double along=(span*span+a*a-b*b)/(2*span);
        Vec3 middle=socket.add(axis.scale(along));
        double radius=Math.sqrt(Math.max(0,a*a-along*along));
        Vec3 pole=side.scale(1.08-.26*m.climb.push).add(0,1.32-.38*m.climb.push,0)
            .subtract(onward.scale(.58+.48*m.climb.cross));
        Vec3 radial=pole.subtract(axis.scale(axis.dot(pole))).normalize().scale(radius);
        Vec3 tangent=axis.cross(radial);
        for(int tries=0;tries<9;tries++){
            double angle=((tries+1)/2)*((tries&1)==0?-.39:.39);
            Vec3 elbow=middle.add(radial.scale(Math.cos(angle))).add(tangent.scale(Math.sin(angle)));
            if(!seatBone(loadFore,wrist,elbow)||!rig.connected(loadFore,loadPalm))continue;
            if(!seatBone(loadArm,elbow,socket)||!rig.connected(loadArm,loadFore)||!rig.connected(rig.chest,loadArm))continue;
            rig.upper[i].set(loadArm.pose);
            rig.fore[i].set(loadFore.pose);
            rig.palm[i].set(at);
            m.palms[i]=local(m,at.m30(),at.m31(),at.m32());
            m.elbows[i]=local(m,elbow.x,elbow.y,elbow.z);
            return true;
        }
        return false;
    }
    private boolean seatBone(Rig.Box bone,Vec3 a,Vec3 b){
        Vec3 d=b.subtract(a).normalize(),p=a.lerp(b,.5);
        bone.pose.rotation(rot.rotationTo(0,1,0,(float)d.x,(float)d.y,(float)d.z))
            .setTranslation((float)p.x,(float)p.y,(float)p.z);
        clearance.beginRigid();
        clearance.include(bone.pose,bone.part.w(),bone.part.h(),bone.part.d());
        if(!clearance.fitRigid(bone.pose))return false;
        bone.axes();return true;
    }
    private void attachPad(Motion m,Rig.Box limb,Rig.Box pad,int index){
        // The pad and straight nails form a single assembly. If a
        // cramped elbow has changed its end point, re-seat all of them.
        Matrix4f shaft=limb.pose,at=pad.pose;
        if(index>=2?wristDistance(shaft,at)<.116:m.rig.connected(limb,pad))return;
        matrix.pushPose();
        Matrix4f target=matrix.last().pose();
        float half=(float)length(limb.part)*.5f;
        for(int i=0;i<6;i++){
            target.set(at).setTranslation(shaft.m30()-half*shaft.m10(),shaft.m31()-half*shaft.m11(),shaft.m32()-half*shaft.m12());
            if(i>=3)target.rotateY(Mth.HALF_PI);
            // At a tunnel mouth the narrower forearm can already be
            // outside while one corner of the palm still catches the jamb.
            // Try carrying the wrist one texel past the lip before allowing
            // the side wall to push the whole hand back into the passage.
            if(index>=2&&i==0&&clearance.horizontal()){
                float x=target.m30(),y=target.m31(),z=target.m32();
                m.look.set(0,0,(float)TEXEL).rotate(m.rotation);
                target.setTranslation(x+m.look.x,y,z+m.look.z);
                clearance.beginRigid();digits(index,true);
                if(clearance.fitRigid(target)&&wristDistance(shaft,target)<.116){
                    pad.set(target);
                    if(m.rig.connected(limb,pad))break;
                }
                target.set(at).setTranslation(x,y,z);
            }
            clearance.beginRigid();digits(index,true);
            if(clearance.fitRigid(target)){
                pad.set(target);
                if(index>=2?wristDistance(shaft,at)<.116:m.rig.connected(limb,pad))break;
            }
            half=i==2?(float)length(limb.part)*.5f:half*.72f;
        }
        // A step solver can lift the whole foot to a higher tread
        // after the shin has already cleared its side. In that case
        // keep the ankle on the shaft and fold the toes off the riser.
        if(!m.rig.connected(limb,pad)){
            m.inverse.set(at);
            for(int turn=0;turn<4;turn++){
                target.set(m.inverse).rotateY(Mth.HALF_PI*turn);
                for(int slide=0;slide<3;slide++){
                    float dist=(float)length(limb.part)*(.45f-.16f*slide);
                    target.setTranslation(shaft.m30()-dist*shaft.m10(),shaft.m31()-dist*shaft.m11(),shaft.m32()-dist*shaft.m12());
                    clearance.beginRigid();digits(index,true);
                    if(!clearance.fitHead(target))continue;
                    pad.set(target);
                    if(m.rig.connected(limb,pad))break;
                }
                if(m.rig.connected(limb,pad))break;
            }
        }
        matrix.popPose();
        if(index>=2)m.palms[index-2]=local(m,at.m30(),at.m31(),at.m32());
    }
    // Twelve texels per block. Pivot the bridge on its top front edge. Its
    // top drops two pixels over six, from the face (z=4,y=1) to (z=10,y=-1).
    // The spare length sits inside the skull, so no piece needs to be scaled.
    private static final float SLOPE=(float)Math.atan2(2,6);
    private void teeth(boolean upper,boolean measure){
        // The current origin is at the centre of the corresponding cuboid.
        // A 1/64 texel normal offset separates overlapping planes when the
        // bite closes. No offsets along the row or across the gum seam.
        Part front=upper?UPPER_FRONT:LOWER_FRONT;
        Part side=upper?UPPER_SIDE:LOWER_SIDE;
        double width=2.5+(upper?1:-1)/64.;
        int up=upper?-1:1;
        matrix.pushPose();
        matrix.translate(0,up*(TEXEL+front.h*.5),(upper?3:5.5)*TEXEL);
        fixed(front,measure);
        matrix.popPose();
        for(int sign:SIDES){
            matrix.pushPose();
            matrix.translate(sign*width*TEXEL,up*(TEXEL+side.h*.5),0);
            matrix.mulPose(Axis.YP.rotationDegrees(-90));
            fixed(side,measure);
            matrix.popPose();
        }
    }
    private void throatTeeth(boolean measure){
        // One flat tooth per edge. Each starts on the dark opening and
        // projects a single pixel along local +Z. No front caps or folds.
        for(int edge=0;edge<4;edge++){
            matrix.pushPose();
            matrix.mulPose(Axis.ZP.rotationDegrees(90*edge));
            matrix.translate(-.5*TEXEL,TEXEL,MOUTH.d/2+TEXEL/2);
            matrix.mulPose(Axis.XP.rotationDegrees(90));
            fixed(INNER_TOOTH,measure);
            matrix.popPose();
        }
    }
    private void head(float gape,float fall,MultiBufferSource source,Hunter h,Motion motion){
        boolean measure=source==null;
        if(measure)clearance.beginSkull();
        fixed(HEAD,measure);
        matrix.pushPose();matrix.translate(0,-2/12.,7/12.);
        fixed(MUZZLE,measure);
        if(Rig.VERIFY&&!measure)motion.rig.snout.set(matrix.last().pose());
        if(!measure)buffer=source.getBuffer(RenderType.entityCutoutNoCull(HIDE));
        if(!measure)teeth(true,false);
        if(!measure)buffer=source.getBuffer(RenderType.entitySolid(HIDE));
        matrix.popPose();
        matrix.pushPose();matrix.translate(0,-1/12.,10/12.);
        matrix.mulPose(Axis.XP.rotation(SLOPE));matrix.translate(0,-1/12.,-3.5/12.);
        fixed(BRIDGE,measure);matrix.popPose();
        matrix.pushPose();matrix.translate(0,-3/12.,-2/12.);
        matrix.mulPose(Axis.XP.rotation(gape*.5f));
        matrix.pushPose();matrix.translate(0,0,(1+.49*gape)/12.);
        fixed(MOUTH,measure);
        if(Rig.VERIFY&&!measure)motion.rig.hinge.set(matrix.last().pose());
        if(!measure)buffer=source.getBuffer(RenderType.entityCutoutNoCull(HIDE));
        if(!measure)throatTeeth(false);
        if(!measure)buffer=source.getBuffer(RenderType.entitySolid(HIDE));
        matrix.popPose();
        matrix.mulPose(Axis.XP.rotation(gape*.5f));matrix.translate(0,-1/12.,5.5/12.);
        fixed(JAW,measure);
        if(Rig.VERIFY&&!measure)motion.rig.measuredJaw(matrix.last().pose());
        if(!measure)ClientEffects.lip(h,motion,matrix.last().pose());
        // Two short cutouts under the chin use the same lighting as the skin. They
        // trail the jaw and are part of the same rigid clearance calculation.
        if(!measure)buffer=source.getBuffer(RenderType.entityCutoutNoCull(HIDE));
        if(measure){matrix.popPose();return;}
        teeth(false,false);
        matrix.translate(0,-.6/12.,4.25/12.);
        matrix.mulPose(Axis.XP.rotation(fall));matrix.translate(0,-2/12.,0);
        fixed(FRINGE,measure);
        matrix.translate(.18/12.,0,-.6/12.);matrix.mulPose(Axis.YP.rotationDegrees(90));
        fixed(TUFT,measure);matrix.popPose();
    }
    private void fixed(Part p,boolean measure){
        var transform=matrix.last().pose();
        if(measure){
            clearance.include(transform,p.w,p.h,p.d+(p==HEAD?.0021:0));
        }else{
            outer.pushPose();MeshAccess.apply(outer,transform);
            outer.scale(16f/12f,16f/12f,16f/12f);
            MeshAccess.cube(p.mesh,outer.last(),buffer,light,overlay);
            outer.popPose();
        }
    }
    // One opaque quad per eye, flush to the same constrained face. A tiny
    // depth bias avoids coplanar flicker. There are no side faces or halos.
    private void eye(PoseStack.Pose pose,float x,float y){
        final float r=EYE_RADIUS;
        eyeCorner(pose,x-r,y-r);eyeCorner(pose,x+r,y-r);
        eyeCorner(pose,x+r,y+r);eyeCorner(pose,x-r,y+r);
    }
    private void eyeCorner(PoseStack.Pose pose,float x,float y){
        MeshAccess.eye(buffer,pose,x,y,.3343f,37.5f/128f,49.5f/64f);
    }
    private static float flinch(float t){
        if(t<=0||t>=7)return 0;
        return Stride.ease(t/1.35f)*Stride.ease((3.6f-t)/2.25f)
            -.36f*Stride.ease((t-2.7f)/1.45f)*Stride.ease((7-t)/2.85f);
    }
    private static float pulse(float t,float duration){
        float p=Mth.clamp(Math.min(t*.18f,(duration-t)*.16f),0,1);
        return p*p*(3-2*p);
    }

    private static float support(float p){
        // Smooth double support at handover. Peak under the stance limb.
        if(p>.82f)p-=1;
        return Stride.ease((p+.073f)/.19f)*Stride.ease((.56f-p)/.21f);
    }
    private static float contact(float p){
        return Stride.ease((p+.035f)/.14f)*Stride.ease((.43f-p)/.33f);
    }
    // Two-link solution in a vertical plane, with a fixed bend direction.
    // A positive bend hangs the elbow down on a forward reaching arm.
    private static double alongBone(double length,double a,double b){
        return Math.sqrt(Math.max(.0001,length*length-a*a-b*b));
    }
    private static Vec3 planar(Vec3 base,Vec3 end,double x,Part upper,Part lower,boolean forward){
        double dz=end.z-base.z,dy=end.y-base.y;
        double span=Math.max(.01,Math.hypot(dz,dy));
        double a=alongBone(length(upper),x-base.x,0),b=alongBone(length(lower),x-end.x,0);
        double u=Mth.clamp((a*a-b*b+span*span)/(2*span),-a,a);
        double offset=Math.sqrt(Math.max(.0,a*a-u*u))*(forward?1:-1);
        return v(x,base.y+(dy*u-dz*offset)/span,base.z+(dz*u+dy*offset)/span);
    }
    // Closest distance from the fitted palm centre to the solid forearm.
    // The hand contains a radius-1.5-texel sphere in every orientation.
    static double wristDistance(Matrix4f bone,Matrix4f pad){
        double x=pad.m30()-bone.m30(),y=pad.m31()-bone.m31(),z=pad.m32()-bone.m32();
        double dx=Math.max(0,Math.abs(x*bone.m00()+y*bone.m01()+z*bone.m02())-FOREARM.w*.5);
        double dy=Math.max(0,Math.abs(x*bone.m10()+y*bone.m11()+z*bone.m12())-FOREARM.h*.5);
        double dz=Math.max(0,Math.abs(x*bone.m20()+y*bone.m21()+z*bone.m22())-FOREARM.d*.5);
        return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }
    private Vec3 forearm(Motion m,int i,Vec3 wrist,Vec3 elbow,float wrap){
        matrix.pushPose();
        Matrix4f bone=matrix.last().pose(),pad=m.pad[i],best=m.fore[i];
        Vec3 axis=elbow.subtract(wrist).normalize();
        if(axis.lengthSqr()<.01)axis=v(0,1,0);
        double gap=Double.POSITIVE_INFINITY,half=length(FOREARM)*.5;
        // Usually one fit. If stone displaces the shaft, fold the elbow
        // toward a clear axis while keeping the palm and forearm connected.
        for(int k=0;k<=6;k++){
            if(k==0){
                matrix.translate(wrist.x,wrist.y,wrist.z);
                matrix.mulPose(rot.rotationTo(0,1,0,(float)axis.x,(float)axis.y,(float)axis.z));
                matrix.translate(0,length(FOREARM)*.5,0);
            }else{
                Direction dir=Surface.DIR[k-1];
                bone.rotation(rot.rotationTo(0,1,0,dir.getStepX(),dir.getStepY(),dir.getStepZ()));
                // A hooked palm is on the far face. Start the fallback
                // shaft at its outer heel so it can run alongside the jamb
                // without dragging the fingers back through the stone.
                float heel=.164f*wrap;
                bone.setTranslation(pad.m30()-heel*pad.m20(),pad.m31()-heel*pad.m21(),pad.m32()-heel*pad.m22())
                    .translate(0,(float)length(FOREARM)*.5f,0);
            }
            if(!clearance.bone(bone,FOREARM.w,FOREARM.h,FOREARM.d))continue;
            double d=wristDistance(bone,pad);
            if(k==0&&d<.116){best.set(bone);gap=0;break;}
            double dx=bone.m30()+bone.m10()*half,dy=bone.m31()+bone.m11()*half,dz=bone.m32()+bone.m12()*half;
            double cost=Math.max(0,d-.104)*500+local(m,dx,dy,dz).distanceToSqr(elbow);
            if(cost<gap){gap=cost;best.set(bone);}

        }
        if(gap<Double.POSITIVE_INFINITY){
            if(wristDistance(best,pad)>.116){
                // A split-level collision can put the two parts on different
                // treads. Re-seat the assembly as one volume in that case.
                matrix.pushPose();
                Matrix4f together=matrix.last().pose();
                for(int k=0;k<=3;k++){
                    if(k==0)bone.set(best);
                    else{
                        bone.identity();
                        if(k==1)bone.rotateX(Mth.HALF_PI);
                        if(k==2)bone.rotateZ(Mth.HALF_PI);
                        bone.setTranslation(best.m30(),best.m31(),best.m32());
                    }
                    float x=bone.m30(),y=bone.m31(),z=bone.m32();
                    together.set(pad).setTranslation(x-(float)half*bone.m10(),y-(float)half*bone.m11(),z-(float)half*bone.m12());
                    clearance.beginRigid();clearance.include(bone,FOREARM.w,FOREARM.h,FOREARM.d);
                    digits(i+2,true);
                    if(!clearance.fitRigid(bone))continue;
                    best.set(bone);
                    pad.set(together).translateLocal(bone.m30()-x,bone.m31()-y,bone.m32()-z);
                    m.palms[i]=local(m,pad.m30(),pad.m31(),pad.m32());
                    m.fitted[i]=true;
                    break;
                }
                matrix.popPose();
            }
            bone.set(best);
            elbow=local(m,bone.m30()+half*bone.m10(),bone.m31()+half*bone.m11(),bone.m32()+half*bone.m12());
        }
        matrix.popPose();
        return elbow;
    }
    // Wrist relative to the moving shoulder. The torso already contributes
    // the first part of each swing. Keep the hand below the ribs, let it
    // trail at toe-off, and curl the fingers in on the forward pass.
    // Columns are outward distance, drop, reach and palm pitch in radians.
    private static final float[][] CHASE_ARC={
        {.22f,1.87f,-.49f,1.58f}, {.24f,1.96f,-.43f,1.61f},
        {.22f,2.02f,-.20f,1.56f}, {.18f,1.96f, .16f,1.41f},
        {.15f,1.74f, .47f,1.21f}, {.16f,1.61f, .60f,1.04f},
        {.19f,1.65f, .53f,1.03f}, {.27f,1.83f, .25f,1.21f},
        {.30f,1.95f,-.10f,1.40f}, {.27f,1.89f,-.38f,1.51f}
    };
    // Wrist path through a gallop, starting at ground contact. Hook back,
    // draw the wrist under the ribs, reach past the jaw and catch the load.
    // Each column is lateral offset, height, forward reach and palm pitch.
    private static final float[][] KNUCKLE_ARC={
        {.68f,PLANT,1.48f,0}, {.68f,PLANT,.968f,0},
        {.69f,PLANT,.456f,0},{.70f,PLANT,-.056f,0},
        {.79f,.48f,-.31f,.63f}, {.91f,.91f,.035f,.97f},
        {.94f,1.25f,.88f,.82f}, {.86f,1.43f,1.83f,.44f},
        {.75f,1.28f,2.25f,.26f},{.69f,.73f,2.02f,.34f}
    };
    private static final float[][] WALK_ARC={
        {.21f,2.11f,-.35f,1.49f}, {.20f,2.15f,-.32f,1.52f},
        {.19f,2.19f,-.18f,1.50f}, {.17f,2.18f, .04f,1.43f},
        {.15f,2.11f, .26f,1.32f}, {.15f,2.02f, .40f,1.21f},
        {.18f,1.99f, .38f,1.17f}, {.23f,2.03f, .23f,1.26f},
        {.26f,2.11f, .01f,1.39f}, {.24f,2.13f,-.22f,1.46f}
    };
    // Cyclic Catmull-Rom. Both position and velocity match across the seam.
    private static float sample(float[][] path,int col,float phase){
        int n=path.length;
        float t=(phase-Mth.floor(phase))*n;
        int k=(int)t;
        float x=t-k;
        float a=path[(k+n-1)%n][col],b=path[k%n][col],c=path[(k+1)%n][col],d=path[(k+2)%n][col];
        return b+.5f*x*(c-a+x*(2*a-5*b+4*c-d+x*(3*(b-c)+d-a)));
    }
    private void arm(Hunter h,Vec3 root,int sign,double swing,Motion m,float t,float wind,float arc){
        double b=m.bent,c=m.low,u=Math.max(0,1-b-c);
        int i=sign<0?0:1;
        float p=Stride.handCycle(m.phase,i,h.pullMark()!=0);
        float sweep=Stride.reach(p),lift=Stride.lift(p);
        boolean leading=sign==m.restSide;
        float hookReach=Stride.haul(p,leading);
        float rake=Stride.ease((p-(leading?.57f:.51f))/(leading?.43f:.49f));
        lift=Mth.lerp(m.slot,lift,4*rake*(1-rake));
        double rail=m.brace*(1-Stride.ease(m.work));
        // A low roof constrains height. Only pinch the arm on a side with
        // an actual wall. Keep the reach difference fixed through a pull.
        double room=m.room[i]*(1-m.emerge)*(1-m.settling)*(1-m.work);
        lift*=m.move;
        sweep*=m.move;
        double load=Math.min(1,c+rail);
        double width=.568+.052*m.loom-.136*b+.178*c;
        double idle=u*(1-m.move);
        double beat=t*m.tempo+m.offset;
        double pendulum=sin(.076*beat+1.54*sign);
        double curl=.5+.5*sin(.101*beat+.7*sign+.68*pendulum);
        // Relax the wrists a beat behind the ribs. Avoid a mirrored swing
        // and leave the elbow slightly flexed under the hanging forearm.
        Vec3 hanging=v(sign*(width+.093*m.move+.054*idle*pendulum)+.09*m.turn+.047*m.shift*idle,
            .554*u+.32*m.loom+.395*b+.22*c+idle*(.147*curl+.057*sign*m.restSide+.045*m.breathing)+m.move*(.17+.16*lift),
            .272+.068*b-(.43-.30*m.walking)*swing+idle*(.181*pendulum-.109*sign*m.restSide+.12*curl+.112*sign*m.jerk)+.11*m.turn);
        hanging=hanging.add(-.215*m.bank-.105*m.counter,-.084*Math.abs(m.bank),-.32*m.surge);
        RestPose still=m.rest;
        if(still.hand>0){
            boolean raised=sign==still.side;
            hanging=hanging.add(sign*(raised?.13:.045)*still.hand+.45*still.weight,
                (raised?.54:-.13)*still.hand-.45*still.sink,
                (raised?.43:-.18)*still.hand+still.reach);
        }
        float drive=m.sprint;
        // The higher wrist alternates slowly. Keep the same foot phase
        // through acceleration and let measured travel open up the arc.
        float mobile=Math.min(1,m.walking+drive);
        float pitchTarget=0,hooked=0;
        if(mobile>0){
            float carry=.5f+.5f*sign*sin(.079*beat+.88*sin(.041*beat)+.72*m.restSide);
            float step=Stride.cycle(m.phase,i);
            float q=step+.024f*sign*m.restSide-.042f*(1-carry);
            float dart=Stride.ease((step-.17f)/.19f)*Stride.ease((.78f-step)/.17f);
            float angle=drive/mobile*Mth.clamp((m.armPace-.38f)/.62f,0,1);
            float drag=sign*m.echo;
            hooked=carry*dart;
            float x=Mth.lerp(angle,sample(WALK_ARC,0,q),sample(CHASE_ARC,0,q));
            float down=Mth.lerp(angle,sample(WALK_ARC,1,q),sample(CHASE_ARC,1,q));
            float z=Mth.lerp(angle,sample(WALK_ARC,2,q),sample(CHASE_ARC,2,q));
            pitchTarget=Mth.lerp(angle,sample(WALK_ARC,3,q),sample(CHASE_ARC,3,q));
            double high=hooked*(.135+.042*angle)+.045*carry;
            // Flex the elbow under a low roof. Only a crawling hand plants.
            double drop=Math.min(down-high-.082*drag,root.y-.48);
            Vec3 crooked=root.add(sign*(x+.055*carry+.056*drag)-.15*m.bank,
                -drop, z+.042*hooked-.071*drag-.095*m.surge);
            pitchTarget+=.145f*hooked-.13f*drag;
            hanging=hanging.lerp(crooked,mobile);
            if(m.reachOut>0){
                // Stagger the open hands, keeping the opposite elbow loaded.
                double handPhase=.5+.5*cos((step-.47)*Math.PI*2);
                double push=m.reachOut*(.19+.68*handPhase);
                hanging=hanging.lerp(root.add(sign*.255,-1.03+.22*handPhase,1.06+.30*handPhase),push);
                pitchTarget=Mth.lerp((float)push,pitchTarget,-.38f);
            }
        }
        if(m.wound.hands!=0){
            double recoil=m.wound.hands*(1+.45*sign*m.wound.twist);
            hanging=hanging.add(.135*sign*recoil,.29*recoil,-.26*recoil*m.wound.forward);
        }
        Vec3 reach=v(sign*(width+.166*lift),PLANT+lift*(.395-.056*c+.19*Math.abs(m.grade)),
            .568+.546*c+sweep*(.682-.068*c)+.081*m.grade);
        float post=m.crawl.post(sign);
        Vec3 hand=hanging.lerp(reach,load);
        // In a two-high squeeze the knuckles haul the chest along the floor.
        // The opposite arm starts its recovery only after the catch.
        hand=hand.lerp(v(sign*(.271+.397*room),PLANT+.179*lift,1.511+.499*sweep-.17*room),rail);
        double throwOut=(leading?.356:.31)*hookReach*m.move;
        hand=hand.lerp(v(sign*(.283-.069*lift+room*(.397+.084*lift)),PLANT+.163*lift,
            1.79-.26*room+throwOut+(leading?.048:-.048)*(1-m.move)),m.slot);
        hand=m.gait.anchor(hand,m.pos,m.rotation,i+2,p,load*m.move);
        if(m.drawLoad>0){
            // During support the local reach shortens by exactly the
            // distance the body covers. Only the unloaded palm travels.
            float returnArc=Stride.ease(2*p-1);
            float rise=4*returnArc*(1-returnArc);
            double draw=p<.5f?2*p:1-returnArc;
            // A change of pull spacing is immediate on the server. The
            // forearm and heel must unfold with the shoulders on screen.
            double z=Mth.lerp(m.slot,TunnelPull.front(false)-TunnelPull.reach(false)*draw,
                TunnelPull.front(true)-TunnelPull.reach(true)*draw);
            Vec3 planted=v(sign*(.271+m.slot*(.009-.047*rise)+room*(.397+.084*rise)),
                PLANT+rise*(.179-.016*m.slot),z-(.17+.09*m.slot)*room);
            float w=m.drawLoad*(1-m.emerge)*(1-m.work);
            hand=hand.lerp(planted,w);
            lift=Mth.lerp(w,lift,rise);
        }
        if(m.settling>0&&m.lower>=0){
            // Carry the wrist over the ground, land it, then hold through
            // compression. A later catch leaves one arm free to reach.
            float catchAt=h.catchTick(sign);
            float reachTime=Stride.ease((m.lower-(catchAt-8))/8);
            float set=Stride.ease((m.lower-catchAt+1.8f)/2);
            double arch=sin(Math.PI*reachTime);
            double reachZ=Stride.catchReach(h,sign);
            double y=PLANT+.52*(1-reachTime)+.135*arch;
            Vec3 catchPose=v(sign*(.28+.20*(1-reachTime)),y,.44+(reachZ-.44)*reachTime);
            catchPose=m.crawl.catchPoint(m,i,catchPose,m.lower-catchAt);
            float carrying=m.settling*(1-Stride.ease((m.lower-catchAt-3)/3));
            hand=hand.lerp(catchPose,carrying);
            load=Mth.lerp(carrying,load,set);
            lift*=1-carrying;
        }
        // The hand that stays behind uses a fixed point on the floor.
        // Straighten the other arm before returning it to the running arc.
        if(m.crawl.push>0){
            float releaseArm=m.crawl.push*(1-post);
            hand=hand.lerp(hanging.add(.106*sign,.18,-.57),releaseArm);
            load*=1-releaseArm;
            rail*=1-m.crawl.push;
        }
        hand=hand.lerp(v(sign*.495,PLANT,.36),m.coil);
        hand=hand.lerp(v(sign*.62,PLANT,.942),m.impact);
        float elapsed=t-m.actionStart;
        if(m.action==Hunter.BITE){
            float reachAge=h.biteAge(t-h.tickCount);
            Vec3 gather=v(sign*1.075,1.65,.116);
            var victim=h.level().getEntity(h.gazeId());
            Vec3 grip=v(sign*.365,m.biteEye-.3,1.105);
            if(victim!=null){
                Vec3 chest=victim.getPosition(t-h.tickCount).subtract(m.pos).add(0,victim.getEyeHeight()-.80,0);
                m.look.set((float)chest.x,(float)chest.y,(float)chest.z);m.rotation.transformInverse(m.look);
                grip=v(m.look.x+sign*.365,m.look.y+.50,m.look.z-.062);
            }
            hand=hand.lerp(gather.lerp(grip,Stride.ease((reachAge-6)/6)),m.bite);
        }else if(m.action==Hunter.HOLD){
            // Track opposite ribs of the same player in the interpolated
            // local frame. Keep separate release origins for both wrists.
            var victim=h.level().getEntity(h.gazeId());
            Vec3 chest=v(sign*.34,1.17,Hunter.GRASP-.12);
            if(victim!=null){
                Vec3 local=victim.getPosition(t-h.tickCount).subtract(m.pos);
                m.look.set((float)local.x,(float)local.y+.67f,(float)local.z);
                m.rotation.transformInverse(m.look);
                chest=v(m.look.x+.34*sign,m.look.y+.5,m.look.z-.12);
            }
            m.heldPalm[i]=chest;
            hand=hand.lerp(chest,Stride.ease(elapsed/5.5f));
        }else if(m.action==Hunter.RELEASE){
            elapsed=(int)h.level().getGameTime()-h.strikeTick()+t-h.tickCount;
            float follow=Stride.ease(elapsed/3.1f);
            Vec3 d=m.release;
            Vec3 end=v(.46*sign+1.37*d.x,1.62+1.45*d.y,.87+1.39*d.z);
            Vec3 start=m.heldPalm[i]==null?v(sign*.34,2,2):m.heldPalm[i];
            hand=hand.lerp(start.lerp(end,follow),Stride.ease((16-elapsed)/10f));
        }else if(m.action==Hunter.RAKE){
            double cross=m.follow;
            Vec3 crossHand=sign==h.swingSide()?
                v(sign*(1.52-2.14*cross),.55+1.33*cross,-.28+2.48*sin(2.12*cross)):
                v(sign*(.82+.34*cross),1.52-.63*cross,.94-1.79*cross);
            hand=hand.lerp(crossHand,m.force);
        }else if(m.action==Hunter.REEL){
            if(sign==h.swingSide()){
                Vec3 hook=v(sign*1.13,.74,-.84).lerp(v(sign*.21,.80,2.26),m.follow);
                hand=hand.lerp(hook,m.force).add(sign*.21*m.retract,.66*m.retract,-1.20*m.retract);
            }else hand=hand.lerp(v(sign*1.03,1.18+.39*m.follow,.62-1.35*m.follow),m.force);
        }else if(m.action==Hunter.MAUL){
            double pin=sign==h.swingSide()?m.follow:Stride.ease((m.follow-.21f)/.79f);
            hand=hand.lerp(v(sign*(1.15-.70*pin),1.17+.14*sign*h.swingSide(),-.48+2.03*pin),m.force);
        }else if(m.action==Hunter.SWIPE){
            if(sign==h.swingSide()){
                double y=2.42-1.44*arc-.78*b-1.22*c;
                hand=hand.lerp(v(sign*(1.66-2.27*arc),Math.max(.229,y),-.27+2.39*sin(arc*2.12)),wind);
            }else hand=hand.lerp(v(sign*.96,1.495-.72*b-.91*c,-.85+1.28*(1-arc)),wind);
        }
        if(m.action!=Hunter.BITE&&m.action!=Hunter.HOLD)hand=hand.add(v(.16*sign,.24,.235).scale(m.shout*(1-load)));
        double work=Stride.ease(m.work);
        double close=m.workAt.z;
        Vec3 ready=v(sign*(.68+.33*m.draw),.75+2.15*m.draw,close-1.31-1.57*m.draw);
        ready=ready.lerp(v(sign*.275,.39+.18*m.draw,close-.46-.45*m.draw),m.slot);
        Vec3 blow=m.workAt.add(sign*.193,0,-.132);
        hand=hand.lerp(ready.lerp(blow,m.slam),work);
        float peering=Stride.ease(Math.abs(m.peek))*(float)u;
        // Keep the free arm drawn back, clear of the corner.
        boolean outside=sign*m.peek>0;
        if(m.poise>0){
            Vec3 waiting=sign==m.restSide?v(sign*.67,.427+.25*m.loom+.038*m.breathing,.711+.067*m.shift)
                :v(sign*.615,.781+.36*m.loom+.064*m.breathing,-.14+.078*m.shift);
            if(m.guard>0){
                float press=Stride.ease(m.primed);
                Vec3 braced=sign==m.restSide?v(sign*.653,.22+.32*m.loom-.18*press,.665+.31*press)
                    :v(sign*.72,1.05+.31*m.loom-.41*press,-.23+.63*press);
                waiting=waiting.lerp(braced,Stride.ease(m.guard));
            }
            hand=hand.lerp(waiting,m.poise);
        }
        hand=hand.lerp(v(sign*(outside?.82:.32),(outside?.97:1.02)-.67*(1-m.loom),
            outside?.34:-.04),peering);
        if(m.action==Hunter.SNAP)hand=hand.lerp(v(sign*(.67-.39*m.brace),PLANT,.99+.41*m.brace),.28*(1-m.slot));
        if(m.feeding>0){
            float loosen=Stride.ease(((int)h.level().getGameTime()-h.strikeTick()+t-h.tickCount-2-sign*2)/13);
            Vec3 palms=m.supper.add(sign*.34,1.24+.048*sign,-.09);
            hand=hand.lerp(palms.lerp(v(sign*.66,.75,.50),loosen),m.feeding);
        }
        // Draw the near wrist up under the ribs, counterbalance with
        // the far hand. Neither motion can take a planted palm off a wall.
        if(m.listenShift>.001f){
            double shift=m.listenShift*u*(1-m.move)*(1-Math.abs(m.peek))*(1-m.emerge);
            double near=.5+.5*sign*m.earSide;
            hand=hand.add(sign*shift*(.082-.15*near),shift*(.037+.38*near),shift*(-.147+.49*near));
        }
        float catchUp=m.action==Hunter.BITE||Hunter.isStrike(m.action)||m.action==Hunter.HOLD||m.action==Hunter.RELEASE?1.75f:.57f+1.18f*(float)load;
        boolean quiet=h.phase()==Hunter.Phase.STALK||h.phase()==Hunter.Phase.STANDOFF||h.phase()==Hunter.Phase.RETREAT;
        if(quiet)catchUp=.265f+.41f*(float)load;
        catchUp=Mth.lerp(m.feeding,catchUp,.76f);
        if(m.meal.weight>0){
            hand=hand.lerp(m.meal.hand(sign),m.meal.weight);
            catchUp=Mth.lerp(m.meal.weight,catchUp,.76f);
        }
        catchUp=Mth.lerp(mobile,catchUp,.65f+.69f*m.armPace);
        // Fold the running arm beside the ribs before the fingers reach
        // the near corner. Keep the planted hand and wall grip independent.
        if(m.drawIn[i]>0&&h.action()==Hunter.IDLE&&m.emerge==0&&m.catchWall==0&&m.air==0){
            double tuck=m.drawIn[i]*(1-load)*(1-work)*(1-post);
            if(sign*hand.x>.255)hand=hand.add((sign*.255-hand.x)*tuck,0,0);
        }
        if(m.tuckedElbow[i]>0&&m.action==Hunter.IDLE)hand=hand.lerp(v(.254*sign,hand.y,.54),m.tuckedElbow[i]);
        if(m.loose[i]!=null){
            double step=Mth.lerp(mobile,quiet?.106:.213,.125+.44*m.armPace)*m.dt;
            // A support wrist has already been solved against the actual
            // interpolated travel. Filtering it again makes the palm skate.
            Vec3 smooth=m.loose[i].lerp(hand,Mth.lerp(m.drawLoad,damp(m.dt,catchUp),1f));
            hand=work>.01||m.bite>.01||Hunter.isStrike(m.action)||m.carry>.01||m.action==Hunter.RELEASE||
                m.rim>=0||m.lower>=0||m.air>.01||m.slot>.01||rail>.01?smooth:within(m.loose[i],smooth,step);
            if(m.slot>.01&&m.slot<1&&m.action==Hunter.IDLE&&m.emerge==0&&m.lower<0)
                hand=within(m.loose[i],hand,.43*m.dt);
        }
        hand=m.crawl.supportPoint(m,i,hand,post);
        if(m.settling>0&&m.lower>=h.catchTick(sign)){
            float anchor=m.settling*(1-Stride.ease((m.lower-h.catchTick(sign)-3)/3));
            hand=hand.lerp(m.crawl.catchPoint(m,i,hand,0),anchor);
        }
        if(post>0){
            load=Math.max(load,post);
            lift*=1-post;
        }
        hand=hand.lerp(blow,work*m.slam);
        float hook=0;
        boolean support=sign!=m.hookSide;
        if(h.bracing()&&m.rim>=0){
            boolean first=sign==m.hookSide;
            float start=first?0:Hunter.STAGGER;
            float extend=Stride.ease((m.rim-start)/Hunter.CATCH);
            float retract=Stride.ease((m.rim-(first?Hunter.LET_GO:Hunter.LET_GO+3))/6);
            hook=extend*(1-retract);
            if(hook>0){
                var relative=h.rimPoint(sign).subtract(m.pos);
                m.look.set((float)relative.x,(float)relative.y,(float)relative.z);
                m.rotation.transformInverse(m.look);
                // Reach past the face before opening the elbow. The target
                // stays in world space while the chest moves past it.
                double arch=sin(Math.PI*extend)+sin(Math.PI*retract);
                Vec3 catchAt=v(m.look.x,m.look.y+(support?.29:.14)*arch,m.look.z+(support?.14:.49)*arch);
                hand=hand.lerp(catchAt,hook);
                rail*=1-hook;
            }
        }
        // Keep the relaxed target separate from the planted target. Feeding
        // the pinned hand back into the filter delayed release at the lip.
        m.loose[i]=hand;
        float extension=Math.abs(m.catchWall);
        float wall=m.wallGrip!=null&&sign*m.catchWall>0?Stride.ease(extension/.72f):0;
        // Keep the other arm inside the outline of a narrow post. A loose
        // elbow can give him away on the opposite side even after he ducks.
        float spare=sign*m.catchWall<0?Stride.ease(extension/.42f):0;
        spare=Math.max(spare,sign*m.guardArm);
        spare*=(1-m.cornerWeight)*(1-m.air);
        if(spare>0)hand=hand.lerp(v(sign*.19,.83+.032*m.breathing,.51),spare);
        float wrap=0;
        if(wall>0){
            Direction out=sign>0?m.gripFront.getCounterClockWise():m.gripFront.getClockWise();
            wrap=m.wrap?Stride.ease((extension-.72f)/.28f):0;
            float approach=Stride.ease(extension/.74f);
            // Clear the outside edge in block space before dropping the
            // elbow. Otherwise the collision fit has to pick a different
            // side of the wall as the palm crosses the lip.
            double clearanceSide=m.wrap?.43*(1-wrap):.28*(1-wall);
            Vec3 grip=m.wallGrip.relative(out,clearanceSide+.141*m.peel).add(0,.17*m.peel,0)
                .relative(m.gripFront,.115*sin(Math.PI*wrap)-.64*(1-approach)).subtract(m.pos);
            Vec3 contact=local(m,grip.x,grip.y,grip.z);
            hand=hand.lerp(contact,approach);
            root=root.add(-.048*sign*wall,-.068*wall,.152*wall);
        }
        // A vault starts at the shoulders. One elbow comes through first,
        // then both wrists reach out to catch the body on the downswing.
        // Drive after ground smoothing so the crawl cannot pin either palm.
        if(m.cornerWeight>0){
            leading=sign==m.outside;
            float unwind=Stride.ease(m.drive);
            Vec3 poised=leading?v(sign*.33,.44+.37*unwind,.16+.90*unwind):
                v(sign*.53,.81-.30*unwind,-.75+.62*unwind);
            if(m.sideRoom<.5f)
                poised=poised.lerp(v(sign*(leading?.21:.13),leading?.43:.66,leading?.24:.19),1-unwind);
            hand=hand.lerp(poised.add(-.47*m.outside*(1-unwind)*m.sideRoom,0,0),m.cornerWeight);
            load*=1-m.cornerWeight;
        }
        float vault=Math.max(m.air,m.leaping*Stride.ease((m.air+.54f*m.fall)/.7f));
        float armLead=leading?1:-1;
        float liftArm=Stride.ease((m.air-(leading?.025f:.21f))/(leading?.78f:.76f));
        float brace=Stride.ease((m.impact-.035f)/.67f);
        float flying=vault*(1-brace);
        if(vault>.001){
            root=root.add(.025*sign*flying,.07*armLead*flying,(.087+.062*armLead)*flying);
            double lower=.46*m.fall;
            Vec3 folded=root.add(sign*.52,-.80,.78);
            Vec3 ahead=root.add(sign*(.34+.05*armLead),-.18+.105*armLead-lower,
                    1.93+.154*armLead-.21*m.fall);
            Vec3 aim=folded.lerp(ahead,liftArm).lerp(v(sign*.62,PLANT,1.05+.16*armLead),brace);
            hand=hand.lerp(aim,vault);
            load*=1-flying;
        }
        float knucklePitch=0,extend=0;
        if(m.bound>0){
            float strideTime=Stride.boundCycle(m.phase,i+2);
            float flex=Stride.boundLift(strideTime);
            extend=Stride.ease((strideTime-.49f)/.25f)*Stride.ease((1-strideTime)/.15f);
            root=root.add(0,.065*extend*m.bound,.14*extend*m.bound);
            float press=1-Stride.ease((strideTime-.28f)/.10f)*Stride.ease((1-strideTime)/.085f);
            Vec3 knuckle=v(sign*sample(KNUCKLE_ARC,0,strideTime),
                    Math.max(PLANT,sample(KNUCKLE_ARC,1,strideTime)),sample(KNUCKLE_ARC,2,strideTime));
            knuckle=m.gait.anchor(knuckle,m.pos,m.rotation,i+2,strideTime,1-Stride.ease((strideTime-.25f)/.08f));
            hand=hand.lerp(knuckle,m.bound);
            load=Mth.lerp(m.bound,load,press);
            lift=Mth.lerp(m.bound,lift,flex);
            knucklePitch=sample(KNUCKLE_ARC,3,strideTime);
        }
        ClimbPose climb=m.climb;
        float latch=climb.weight>0?climb.plant(sign):0;
        if(climb.wall>0){
            double clawLift=Stride.lift(p)*m.move;
            double spread=.61+.23*clawLift;
            Vec3 reachUp=v(sign*spread,PLANT+.365*clawLift,
                1.04+.65*Stride.reach(p)*m.move-.465*sign*m.restSide*(1-m.move));
            reachUp=m.gait.anchor(reachUp,m.pos,m.rotation,i+2,p,m.move);
            hand=hand.lerp(reachUp,climb.wall);
            load=Mth.lerp(climb.wall,load,1-clawLift);
            lift=Mth.lerp(climb.wall,lift,(float)clawLift);
        }
        if(latch>0){
            hand=hand.lerp(climb.hand(m.rotation,sign),latch);
            load=Mth.lerp(latch,load,1.0);
            rail*=1-latch;
        }
        root=clearance.joint(root,.182);
        boolean planted=latch==0&&hook<.025&&clearance.horizontal()&&load>.76&&work<.01&&m.air<.06&&!Hunter.isStrike(m.action)&&m.action!=Hunter.BITE&&m.action!=Hunter.HOLD;
        if((planted||latch==0&&load>.28&&clearance.horizontal()&&hook<.025&&h.action()==Hunter.IDLE)&&work<.01){
            double limit=Stride.ease((float)((m.slot-.51)/.4));
            double narrow=Stride.ease((float)((rail-.51)/.4));
            hand=hand.lerp(v(Mth.clamp(hand.x,-.29-.5*room,.29+.5*room),hand.y,Mth.clamp(hand.z,1.41-.26*room,2.16)),limit);
            hand=hand.lerp(v(Mth.clamp(hand.x,-.281-.5*room,.281+.5*room),hand.y,Mth.clamp(hand.z,1.0-.17*room,2.035)),narrow);
            hand=clearance.reach(hand,(1-post)*(1-m.emerge));
            Vec3 floor=clearance.pad(hand,true,lift*(.352-.189*m.slot-.173*rail+.16*m.slope));
            hand=planted?floor:clearance.joint(hand,.19).lerp(floor,Stride.ease((float)((load-.28)/.48)));
        }else{
            // At a face, probe the palm thickness. A wider probe hits the
            // back of a thin wall and pulls a wrapped hand to the near side.
            double margin=wall>.96||hook>.95||latch>.95?PALM.d*.5:work>.8?.128:.19;
            hand=clearance.joint(hand,margin);
        }
        double range=length(ARM)+length(FOREARM)-.014;
        if(!planted&&hook<=.95&&wall<.45&&latch<.95)hand=within(root,hand,range);
        double clingLoad=h.action()==Hunter.IDLE&&h.side()!=Direction.DOWN?load*(1-lift):0;
        clingLoad*=1-latch;
        if(clingLoad>0)hand=clearance.grip(hand,h.side(),clingLoad);
        float free=Stride.ease((float)((hand.y-.19)/.24));
        float pitch=Mth.lerp(Stride.ease((float)((load-.31)/.45)),1.38f*free,(.19f+.19f*m.slot)*lift);
        pitch+=free*idle*(1-m.bite)*(.118*curl+.083*sin(.121*beat-sign));
        pitches[i+2]=Mth.lerp((float)work,Mth.lerp(Math.max(m.bite,Math.max(m.carry,m.haul)),pitch,.04f),.11f);
        pitches[i+2]=Mth.lerp(m.force,pitches[i+2],m.action==Hunter.RAKE&&sign==h.swingSide()?.26f-.54f*m.follow:.08f);
        pitches[i+2]=Mth.lerp(hook,pitches[i+2],support?0:1.5707963f);
        if(hook<.01&&work<.01&&m.settling<.01)
            pitches[i+2]=Mth.approach(m.wristPitch[i],pitches[i+2],m.dt*(quiet?.095f:.25f));
        pitches[i+2]=Mth.lerp(mobile*(1-(float)load),pitches[i+2],pitchTarget);
        // Uncurl the fingers before the palm lands. A vertical claw can
        // otherwise push the wrist up until the very last frame of contact.
        if(m.lower>=0)pitches[i+2]*=1-m.settling*Stride.ease((m.lower-h.catchTick(sign)+6)/5);
        pitches[i+2]*=1-post;
        pitches[i+2]=Mth.lerp(m.bound,pitches[i+2],knucklePitch);
        pitches[i+2]=Mth.lerp(vault,pitches[i+2],(.29f+.24f*m.fall+.34f*(1-liftArm)-.07f*armLead)*(1-brace));
        pitches[i+2]*=(1-wall)*(1-clingLoad);
        if(latch>0)pitches[i+2]=Mth.lerp(latch,pitches[i+2],climb.palmPitch(m.rotation));
        m.wristPitch[i]=pitches[i+2];
        hand=seatPalm(m,i,hand,sign,wall,wrap);
        m.palms[i]=hand;
        // The wrist sits on the outside heel of the hooked hand. The
        // forearm stays on the clear side of the stone all the way down.
        // Seat the wrist one pixel toward the heel, in the fitted pad's
        // own frame. The forearm leaves the full fingertip edge exposed.
        Matrix4f palm=m.pad[i];
        double heel=TEXEL*(1-wall)+.164*wrap;
        // The weight-bearing wrist enters the back of the hand from
        // above. Keep the shaft's lower corners out of the upper tread.
        heel=Mth.lerp(latch,heel,.044);
        hand=local(m,palm.m30()-heel*palm.m20(),palm.m31()-heel*palm.m21()+.085*latch,palm.m32()-heel*palm.m22());
        root=within(hand,root,range);
        Vec3 pole=v(sign*(.48+1.13*c+.51*load),.06+.17*c+.12*load,-1.22);
        // On an open surface, keep the leading elbow outside its own
        // shoulder. The opposite knee sweeps outward behind the waist.
        pole=pole.lerp(v(sign*1.67,.11,-.71),c*(1-m.slot)*(1-m.slope)*(1-m.air)*(1-work));
        // Flare the elbow on recovery. Keep it outside the ribs while
        // the wrist folds inward, leaving the fingertips free to trail.
        pole=pole.lerp(v(sign*(.61+.24*hooked+.12*sign*m.shiver),
            -.21-.21*hooked+.14*drive,-1.18+.14*hooked),mobile*(1-load));
        pole=pole.lerp(v(.07*sign,-1,-.16),Math.max(rail,m.slot));
        // An elbow bearing the rib cage folds behind its palm. As the
        // shoulder rises the angle opens without changing the bone lengths.
        pole=pole.lerp(v(sign*(.36+.58*room),-.54+.58*m.crawl.extend,-1.27),post);
        pole=pole.lerp(v(sign*(.84-.39*m.hoist),-1,-.55),m.bite);
        pole=pole.lerp(v(sign*.87,.19-1.28*extend,-1.13+.55*extend),m.bound);
        if(m.cornerWeight>0&&leading)
            pole=pole.lerp(v(-.24*sign,-.34,-1.22),m.cornerWeight*(1-Stride.ease(m.drive)));
        if(m.cornerWeight>0&&m.sideRoom<.5f)
            pole=pole.lerp(v(-.145*sign,-.25,-1.32),m.cornerWeight*(1-Stride.ease(m.drive)));
        pole=pole.lerp(v(sign*.91,-.94-.21*armLead,-.56),flying);
        if(m.action==Hunter.HOLD||m.action==Hunter.RELEASE)
            pole=pole.lerp(v(sign*.89,-1.10,-.26),Math.max(m.haul,m.carry));
        pole=pole.lerp(v(1.22*sign,.48,-1.03),work*(1-m.slot));
        pole=pole.lerp(support?v(1.27*sign,.38+.28*m.drag,.74-1.41*m.drag):
            v(sign*(.47+1.06*m.drag),.15+.44*m.drag,1.35-.82*m.drag),hook);
        if(m.tuckedElbow[i]>0&&m.action==Hunter.IDLE)pole=pole.lerp(v(-sign*.12,-.4,-1.25),m.tuckedElbow[i]);
        if(spare>0)pole=pole.lerp(v(-.31*sign,-.31,-1.25),spare);
        pole=pole.lerp(v(sign*(.46-.53*wrap),-1.27,-.24),Stride.ease(extension/.55f)*(wall>0?1:0));
        if(climb.wall>0)pole=pole.lerp(v(sign*1.34,.57,-1.08),climb.wall);
        if(climb.weight>0)pole=pole.lerp(climb.elbowPole(m.rotation,sign),Math.max(climb.weight,latch));
        Vec3 elbow=hook>0||rail<1&&m.slot*(1-work)<1?joint(root,hand,pole,ARM,FOREARM):root;
        // In one block there is no room for the normal elbow arc. Slide
        // the shoulder along the ribs as the palm pulls instead. The arm
        // stays on its own side of the face throughout the recovery.
        if(rail>0){
            // Solve back from the planted hand. The forearm skims the
            // floor, while the shoulder slides along the rib cage on pull.
            double y=.218+.24*lift+.224*Stride.ease((float)((hand.z-1.42)/.55))+.21*room;
            double elbowX=sign*(.295+room*(.56+.09*lift)),seatX=sign*(.289+.116*room);
            double z=hand.z-alongBone(length(FOREARM),y-hand.y,elbowX-hand.x);
            double shoulderZ=z-alongBone(length(ARM),y-root.y,elbowX-seatX);
            double seat=Mth.clamp(shoulderZ,-.58,.16);
            Vec3 braced=v(elbowX,y,z);
            root=clearance.joint(root.lerp(v(seatX,root.y,seat),rail),.181);
            elbow=clearance.joint(elbow.lerp(braced,rail),.183);
        }
        double pull=m.slot*(1-work)*(1-hook);
        if(pull>0){
            // Winch back on a low elbow. The opposite forearm folds
            // upward against the ribs during the fast return stroke.
            double height=.204+.24*lift+.087*Stride.ease((float)((hand.z-1.67)/.42))+.07*room;
            double seatY=.35+.099*lift+.072*m.move*hookReach+m.headSpace*.55;
            double elbowX=sign*(.302+room*(.63+.10*lift)),seatX=sign*(.287+.105*room);
            double run=alongBone(length(FOREARM),hand.y-height,elbowX-hand.x);
            Vec3 tucked=v(elbowX,height,hand.z-run);
            double back=alongBone(length(ARM),seatY-height,elbowX-seatX);
            root=clearance.joint(root.lerp(v(seatX,seatY,tucked.z-back),pull),.181);
            elbow=clearance.joint(elbow.lerp(tucked,pull),.179);
        }
        if(m.lower>=0&&m.settling>0&&work==0&&hook==0){
            // A forearm straddling the entrance must clear the edge with
            // its whole cross section. Blending two bent elbows can leave
            // the wrist ahead of the bone. Reconstruct from the caught palm.
            float lane=Stride.ease((m.lower-h.catchTick(sign)+4)/3)*m.settling*
                (1-Stride.ease((m.lower-h.catchTick(sign)-3)/3));
            if(lane>0){
                double fore=length(FOREARM),upper=length(ARM);
                double chest=Mth.clamp(root.y,.32,1.82);
                double high=Math.max(chest-.98,Mth.lerp(m.slot,.45,.263));
                double dz=Math.sqrt(Math.max(.01,fore*fore-Math.pow(hand.y-high,2)));
                double back=Math.sqrt(Math.max(.01,upper*upper-Math.pow(chest-high,2)));
                double z=hand.z-dz;
                elbow=clearance.joint(elbow.lerp(v(.275*sign,high,z),lane),.18);
                root=clearance.joint(root.lerp(v(.285*sign,chest,z-back),lane),.18);
            }
        }
        // Collision candidates can alternate across the shoulder-wrist
        // axis at a wall. Transport the previous bend on the new IK circle
        // instead of snapping between the two valid elbow positions.
        if(m.elbows[i]!=null&&latch<.03&&hook==0&&rail<.01&&pull<.01&&work<.01&&m.settling<.01){
            Vec3 axis=hand.subtract(root);
            double span=axis.length();
            if(span>.27&&span<range+.02){
                axis=axis.scale(1/span);
                Vec3 pivot=root.add(axis.scale(elbow.subtract(root).dot(axis)));
                Vec3 bend=elbow.subtract(pivot);
                Vec3 prior=m.elbows[i].subtract(pivot);
                prior=prior.subtract(axis.scale(axis.dot(prior)));
                if(prior.lengthSqr()>.001&&bend.lengthSqr()>.0002){
                    Vec3 unit=prior.normalize();
                    double a=Math.atan2(axis.dot(unit.cross(bend)),unit.dot(bend));
                    double rate=(quiet?.14:load>.6?.36:.54)*m.dt;
                    double angle=Mth.clamp(a,-rate,rate);
                    Vec3 arcPoint=pivot.add(unit.scale(Math.cos(angle)*bend.length()))
                        .add(axis.cross(unit).scale(Math.sin(angle)*bend.length()));
                    elbow=clearance.joint(arcPoint,.19);
                }
            }
        }
        m.elbows[i]=elbow;
        elbow=forearm(m,i,hand,elbow,wrap);
        if(clearance.reaching)m.elbows[i]=elbow;
        limb(m.rig.upper[i],elbow,root,0);

    }
}
