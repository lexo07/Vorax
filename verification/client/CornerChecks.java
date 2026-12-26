package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.Hunter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import static io.github.lexlavelock.checks.Check.*;

/** Cast from the rendered camera to the final pupils, after head and jaw constraints. */
final class CornerChecks {
    private static int variant,withdraw;
    private static boolean sprang,charged;
    private static final int BARRICADE=8,VETO=9;
    private static Vec3 origin,previous;
    private static int driveAt,denied;
    private static boolean stopped,primed;
    private static volatile float frameTime;
    private static volatile double headStep;
    private static volatile Vec3 headPoint;
    private static volatile int samples;

    static void veto(net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent e){
        if(variant==VETO&&h!=null&&e.getEntity()==h&&e.getNewAboutToBeSetTarget()==p){
            denied++;e.setCanceled(true);
        }
    }
    private static volatile int frames,both,hidden,palms;
    private static volatile double slip;
    private static boolean clearRay(Vec3 target){
        return mc.level.clip(new ClipContext(mc.gameRenderer.getMainCamera().getPosition(),
            target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player)).getType()==HitResult.Type.MISS;
    }
    static void frame(Hunter client,Object pose)throws Exception{
        if(stage!=26)return;
        if(age>=116&&(client.cornerDrive()!=0||client.action()==Hunter.LEAP)){
            float time=(float)field(pose,"clock");
            Matrix4f skull=(Matrix4f)field(pose,"solvedHead");
            Vec3 point=new Vec3(skull.m30(),skull.m31(),skull.m32());
            float dt=time-frameTime;
            if(headPoint!=null&&dt>.025f&&dt<=1.35f){
                // Relative to the feet so the forward arc isn't counted
                // as a change of pose. Check every axis, including the turn.
                headStep=Math.max(headStep,point.distanceTo(headPoint));
                samples++;
            }
            headPoint=point;frameTime=time;
        }
        if(age<50||age>72||client.peekSide()==0||
            Math.abs((float)field(pose,"peek"))<.995f||!(boolean)field(pose,"headValid"))return;
        Matrix4f head=(Matrix4f)field(pose,"solvedHead");
        Vec3 base=(Vec3)field(pose,"pos");
        int visible=0;
        for(int side=-1;side<=1;side+=2){
            var point=head.transformPosition(side/6f+(float)field(pose,"gazeX"),
                1/24f+(float)field(pose,"gazeY"),.3343f,new org.joml.Vector3f());
            if(clearRay(base.add(point.x,point.y,point.z)))visible++;
        }
        Matrix4f pad=((Matrix4f[])field(pose,"pad"))[client.peekSide()>0?1:0];
        Vec3 hand=base.add(pad.m30(),pad.m31(),pad.m32());
        if(clearRay(hand))palms++;
        slip=Math.max(slip,hand.distanceTo(client.wallGrip()));
        if(visible==2)both++;
        if(visible==0)hidden++;
        if(visible!=1)note("Pupil miss "+variant+" t="+age+" visible="+visible+
            " yaw="+field(pose,"headYaw")+" lean="+field(pose,"peekLean")+" facing="+head.m20()+
            " pivot="+head.m30()+" gaze="+client.gazeId());
        frames++;
    }
    static void tick()throws Exception{
        if(stage==0){stage=26;hall();age=-60;}
        if(++age<1)return;
        int side=(variant&1)==0?1:-1;
        boolean thick=(variant&2)!=0;
        boolean follows=variant<4||variant>=BARRICADE;
        double offset=!follows?side*(thick?-.54:.68):0;
        if(age==1){
            armor(true);p.setHealth(20);p.invulnerableTime=0;
            driveAt=denied=samples=0;stopped=primed=false;
            frameTime=0;headStep=0;headPoint=previous=null;
            frames=both=hidden=palms=withdraw=0;slip=0;sprang=charged=false;
            grips=0;palmError=0;
            fill(-5,0,2,5,4,4,Blocks.AIR);
            fill(side==1?-5:0,0,2,side==1?0:5,4,thick?3:2,Blocks.DEEPSLATE);
            fill(3*side,0,4,3*side,0,4,Blocks.TORCH);
            teleport(.5+offset,14.5,180+side*28+(float)Math.toDegrees(Math.atan2(-offset,14)),-7);
        }
        if(age==5){
            spawn(0,Hunter.Phase.STALK);
            // Supply a remembered place, never force a corner, hand, or look.
            field(h,"lastKnown",new Vec3(.5,Y,14.5));
            field(h,"watchFor",500);
        }
        if(age>=5)meter(p,100);
        if(age==61||age==69)shot="peek-"+variant+"-"+age;
        if(age==74){
            note("Corner "+variant+" wrap="+h.wrapsCorner()+" direction="+h.peekSide()+" frames="+frames+
                " both="+both+" hidden="+hidden+" hand="+palms+" slip="+slip+" feet="+h.position()+" "+h.report());
            check(h.peekSide()==side&&h.wrapsCorner()!=thick&&h.phase()==Hunter.Phase.STALK&&
                !p.hasLineOfSight(h)&&h.getTarget()==null,"standing behind stone, appropriate hand "+variant);
            check(frames>=3&&both==0&&hidden==0,"one visible pupil "+variant);
            check(frames>=3&&palms==frames&&slip<.035,"visible braced hand "+variant);
            // Check.java starts measuring the grip during the lean, before
            // the head has settled into its final peek.
            check(grips>=frames&&palmError<.035,"hand stays planted through lean "+variant+" error "+palmError);
            check(furthest<.124,"forearm joined to palm "+variant+" max gap "+furthest);
            origin=h.position();
            // Four mirror/cover cases investigate, two stay still, and
            // two get close without putting the reticle on the eye.
            if(variant<6||follows)teleport(.5+offset,14.5,180,-7);
        }
        if(age>74){
            if(!follows&&variant>=6&&age<=94)teleport(.5+offset,14.5-.215*(age-74),180+side*28,-6);
            if(h.phase()==Hunter.Phase.RETREAT&&withdraw==0)withdraw=age;
            if(age==112){
                check(withdraw>74&&withdraw<=(variant<6?85:98)&&h.phase()==Hunter.Phase.RETREAT&&
                    h.peekSide()==0&&h.gazeId()==-1&&h.getTarget()==null,"caught peek withdrawn "+variant+" tick "+withdraw);
                check(origin.distanceTo(h.position())>.72&&!p.hasLineOfSight(h),
                    "backed into cover "+variant+" "+h.position());
            }
            if(follows&&age>=116&&age<=154){
                double step=age-115;
                teleport(.5+side*Math.min(1.17,step*.06),14.5-.215*step,180,-7);
            }
            if(variant<2&&age>=144&&age<167)note("Rush "+age+" "+h.position()+" "+h.action()+
                " visible="+field(h,"visible")+" gap="+h.distanceTo(p)+" "+h.report());
            if(age>=116&&!sprang){
                int drive=h.cornerDrive();
                if(Math.abs(drive)==1&&!p.hasLineOfSight(h))primed=true;
                if(Math.abs(drive)==2&&driveAt==0){
                    driveAt=age;
                    if(variant==BARRICADE)fill(-5,0,4,5,4,4,Blocks.DEEPSLATE);
                }
                if(h.action()==Hunter.COIL||driveAt>0&&previous!=null&&
                   h.position().distanceToSqr(previous)<.0001)stopped=true;
                if(h.action()==Hunter.LEAP){
                    check(primed&&driveAt>0&&!stopped&&age-driveAt<=6&&h.getTarget()==p,
                        "running takeoff "+variant+" steps="+(age-driveAt)+" stopped="+stopped);
                }
                previous=h.position();
            }
            sprang|=h.action()==Hunter.LEAP;
            charged|=h.phase()==Hunter.Phase.HUNT&&h.getTarget()==p;
        }
        if(age==(follows?183:150)){
            note("Ambush "+variant+" withdraw="+withdraw+" sprang="+sprang+" charged="+charged+" "+h.position()+" "+h.report());
            if(variant<4){
                check(charged&&sprang,"investigation springs ambush "+variant);
                check(samples>=3&&headStep<.72,
                    "continuous head through turn "+variant+" samples="+samples+" max displacement="+headStep);
            }else if(variant==BARRICADE)check(driveAt>0&&!sprang&&p.getHealth()==20,"late wall stops corner launch");
            else if(variant==VETO)check(denied>0&&!sprang&&!charged&&p.getHealth()==20,
                "target veto prevents corner bite");
            else check(!charged&&!sprang&&h.phase()==Hunter.Phase.RETREAT,"no investigation, no charge "+variant);
            clear();age=0;
            if(++variant>VETO)finish(null);
        }
    }
}
