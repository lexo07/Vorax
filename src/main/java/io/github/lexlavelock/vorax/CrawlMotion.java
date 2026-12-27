package io.github.lexlavelock.vorax;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Floor locomotion. The forequarters can take weight before the rear knee
 * folds, or push up under a taller shelf while the heels are still inside.
 * The phase is reversible. A second low opening can interrupt any rise.
 */
final class CrawlMotion {
    private int depth;
    private float startBend, startLow, entryStrength;
    private int loadedSide;
    private float pressure,clock;
    private Vec3 lastPosition,rearToe;
    private final Vec3[] catches=new Vec3[2],soles=new Vec3[2];
    private boolean pushing, finishing;
    private double chestLevel;
    float sitBack;
    float gather, push, lead, follow, swing, rock, drive, step;
    float compress, knee, extend, thrust;
    private final Vec3[] posts=new Vec3[2];

    private static float ramp(float t,float left,float right){
        return Stride.ease((t-left)/(right-left));
    }
    private static float arch(float phase){
        return 4*phase*(1-phase);
    }

    void advance(Hunter h,Skin.Motion m,float dt,float partial,boolean floor,boolean first){
        boolean ground=floor&&!h.bracing()&&m.climb.weight==0&&h.deathTime==0;
        boolean ordinary=ground&&m.action==Hunter.IDLE;
        int entry=floor?h.entry():0;
        float age=entry!=0?h.entryAge()+partial:-1;
        if(entry!=0){
            if(depth!=entry||age<m.lower-2){
                startBend=m.duck;
                startLow=m.tuck;
                entryStrength=1-ramp(startBend,.48f,.94f);
                catches[0]=catches[1]=null;
            }else age=Mth.approach(m.lower+dt,age,dt*.15f);
            m.dropSide=h.firstHand();
        }
        depth=entry;
        m.lower=age;
        boolean tunnel=floor&&(entry==Hunter.LOW||h.body()==Hunter.LOW);
        boolean low=tunnel||h.body()==Hunter.LOW;
        boolean bent=low||entry==Hunter.BENT||h.body()==Hunter.BENT;

        // Forecast the next lintel, but release the back as soon as the
        // current one clears. Never substitute an old roof for a new sample.
        float ahead=ground?m.contacts.roofAhead(h,pushing||pressure>0):4;
        if(entry!=0)ahead=2;
        m.roof=Mth.approach(m.roof,ahead,dt*(ahead<m.roof?.14f:.105f));
        float brake=ground?Mth.clamp(3-m.roof,0,1):0;
        float upright=h.body()==Hunter.LOOM?Mth.clamp(m.roof-3,0,1):0;
        m.stand=Mth.approach(m.stand,upright,dt*(upright<m.stand?.132f:.082f));

        // Hand contact happens on the same beats as the material sounds.
        // A crouched hunter entering a lower slot keeps his palms down.
        float plant=entry==0?0:ramp(age,0,7)*(1-ramp(age,12,18));
        m.settling=plant*entryStrength;
        lead=ramp(age,1,9);
        follow=ramp(age,5,13);
        float old=m.duck;
        if(entry!=0){
            float down=Mth.clamp(age/(entry==Hunter.LOW?12.6f:16),0,1);
            m.duck=Mth.approach(m.duck,Mth.lerp(down,startBend,1),dt*.09f);
            float flat=entry==Hunter.LOW?Mth.lerp(Mth.clamp((age-8)/12.5f,0,1),startLow,1):0;
            m.tuck=Mth.approach(m.tuck,flat,dt*(flat>m.tuck?.088f:.054f));
        }else{
            // Rise through a kneel. The chest may start to lift in the
            // last part of a prone pull. Never stand under a two-high roof.
            float target=bent?1:Math.max((.29f+.27f*pressure)*brake,ramp(m.tuck,.12f,.48f));
            m.duck=Mth.approach(m.duck,target,dt*(bent?.074f:target>m.duck?.052f:.05f));
            m.tuck=Mth.approach(m.tuck,low?1:0,dt*(low?floor?.069f:.31f:.065f));
        }
        m.squeeze=Mth.approach(m.squeeze,tunnel?m.tuck:0,dt*(tunnel?.09f:.065f));
        // Sit over the heel while reaching beneath a one-block lintel.
        // Move the weight forward again as the elbows fold under the head.
        float heel=entry==Hunter.LOW?1-ramp(m.tuck,.47f,.87f):0;
        sitBack=Mth.approach(sitBack,heel,dt*(heel>sitBack?.26f:.13f));
        boolean lift=ordinary&&!bent&&m.tuck<.48f&&old>(pushing?.01f:.62f)&&brake<.94f;
        if(lift&&!pushing){
            // Take the last *rendered* palm positions, before this frame's
            // turn. Keep the lower hand down and step with the opposite leg.
            for(int i=0;i<2;i++){
                var p=m.rig.palm[i].pose;
                posts[i]=lastPosition==null?null:lastPosition.add(p.m30(),p.m31(),p.m32());
            }
            loadedSide=grip(m.palms[0])>grip(m.palms[1])?-1:1;
            rearToe=null;
            soles[0]=soles[1]=null;
            clock=0;
        }
        // Transfer weight faster on a long pull. A stationary hunter can
        // still stand up, but cannot slide along an infinitely planted arm.
        if(lift||pressure>0){
            double travel=lastPosition==null?0:lastPosition.distanceTo(m.pos);
            clock+=dt*.53f+(float)Math.min(.81*dt,travel*2.62);
        }
        if(h.bracing()&&m.rim<0)rearToe=soles[0]=soles[1]=null;
        lastPosition=m.pos;
        pushing=lift;
        pressure=Mth.approach(pressure,lift?1:0,dt*(lift?.33f:.18f));
        finishing=ordinary&&!bent&&pressure>0&&!first;
        m.rising=Stride.ease(pressure)*ramp(m.duck,.025f,.34f)*(1-ramp(brake,.36f,.97f))*
            (1-ramp(clock,14,21));
        float closing=entry!=0?brake*(1-ramp(age,8,16))*entryStrength:
            bent?0:brake*(1-ramp(old,.48f,.96f));
        gather=Mth.approach(gather,ordinary?closing:0,dt*(entry!=0?.22f:.14f));
        if(first&&entry==0&&bent)gather=0;
    }

    void load(Skin.Motion m,float dt,boolean floor){
        // The two shoulders travel different arcs. First clear the elbow,
        // then bring a foot underneath the body and extend that leg.
        float support=m.rising*(1-m.slope)*(1-m.emerge);
        push=support*(1-m.low);
        step=Mth.clamp(clock/14.5f,0,1);
        compress=arch(ramp(step,0,.39f));
        knee=ramp(step,.09f,.43f);
        extend=ramp(step,.21f,.72f);
        thrust=ramp(step,.406f,.97f);
        float catchWeight=m.settling*(lead-follow);
        float recoverWeight=push*(arch(ramp(step,0,.67f))-.72f*arch(ramp(step,.4f,1)));
        swing=m.dropSide*catchWeight+loadedSide*recoverWeight;
        // A crawl moves with distance, including when a pull stalls. Carry
        // the last side through stops and changes of path direction.
        float cycle=Stride.handCycle(m.phase,0,m.drawLoad>.05f);
        float travel=m.move*(1-m.settling)*(1-m.emerge)*(floor?1:0);
        float side=Mth.sin(cycle*Mth.TWO_PI);
        float f=Skin.damp(dt,.84f);
        rock=Mth.lerp(f,rock,travel*side);
        drive=Mth.lerp(f,drive,travel*Mth.cos(cycle*Mth.TWO_PI*2-.74f));
    }
    private static double grip(Vec3 palm){
        if(palm==null)return -1;
        return Math.min(1.7,palm.z)-3*Math.max(0,palm.y-Skin.PLANT);
    }

    // The last drive off the rear foot can coincide with a sprint or a
    // gallop. Limit the extra upward travel of the whole spine only here.
    double riseExcess(double hip,double neck,float dt){
        double level=Mth.lerp(.68,hip,neck);
        double excess=finishing&&dt<3?Math.max(0,level-chestLevel-.118*dt):0;
        chestLevel=level-excess;
        return excess;
    }

    float post(int sign){
        if(push==0)return 0;
        float load=sign==loadedSide?1-ramp(step,.56f,.775f):1-ramp(step,.01f,.255f);
        return Math.min(1,pressure*3)*load*(pushing?1:push);
    }
    private Vec3 world(Skin.Motion m,Vec3 point){
        m.rotation.transform(m.look.set((float)point.x,0,(float)point.z));
        return m.pos.add(m.look.x,0,m.look.z);
    }
    private Vec3 local(Skin.Motion m,Vec3 point){
        Vec3 d=point.subtract(m.pos);
        m.rotation.transformInverse(m.look.set((float)d.x,0,(float)d.z));
        return new Vec3(m.look.x,Skin.PLANT,m.look.z);
    }
    Vec3 catchPoint(Skin.Motion m,int i,Vec3 target,float t){
        if(t<0)return target;
        if(catches[i]==null)catches[i]=world(m,target);
        return local(m,catches[i]);
    }
    Vec3 supportPoint(Skin.Motion m,int i,Vec3 hand,float weight){
        if(weight<=0||posts[i]==null)return hand;
        Vec3 pad=local(m,posts[i]);
        // Peel away if the player doubles back instead of crossing the
        // arm through the chest. The tread probe supplies the final Y.
        float free=ramp((float)-pad.z,.66f,1.24f);
        double side=i==0?-1:1;
        free=Math.max(free,ramp((float)(-side*pad.x),-.12f,.24f));
        return hand.lerp(pad,weight*(1-free));
    }
    boolean front(Skin.Motion m,int sign){
        return m.emerge>0?sign==m.hookSide:sign!=loadedSide;
    }
    float getUp(Skin.Motion m){
        return m.emerge>0?Mth.clamp((m.rim-14)/16,0,1):step;
    }
    float advanceFoot(Skin.Motion m,int sign){
        float t=getUp(m);
        return front(m,sign)?ramp(t,.09f,.43f):ramp(t,.423f,.822f);
    }
    float legWeight(Skin.Motion m,int sign){
        float weight=m.emerge>0?m.emerge*ramp(m.rim,12,17):push;
        if(front(m,sign))return weight*(1-ramp(getUp(m),.68f,.98f));
        if(pushing&&step<.4f)weight=Math.max(weight,ramp(step,0,.17f)*(1-ramp(step,.28f,.4f)));
        return weight;
    }
    Vec3 strideFoot(Skin.Motion m,int sign,float pass){
        int i=sign<0?0:1;
        boolean lead=front(m,sign);
        double lane=.24+.12*arch(pass)+.055*m.room[i+2];
        double back=-1.82;
        if(!lead&&pass<1){
            // Hold the trailing toe on the floor until the opposite foot
            // lands. The knee leaves the ground before the toes do.
            if(rearToe==null)rearToe=world(m,new Vec3(sign*lane,Skin.PLANT,-1.33));
            back=Math.max(-2.10,local(m,rearToe).z);
        }
        double heel=Mth.lerp(pass,back,lead?.175:.48);
        Vec3 point=new Vec3(sign*lane,Skin.PLANT,heel);
        if(pass<1)return point;
        if(soles[i]==null)soles[i]=world(m,point);
        Vec3 pin=local(m,soles[i]);
        return new Vec3(sign*Mth.clamp(sign*pin.x,.15,.60),Skin.PLANT,Math.max(-1.28,pin.z));
    }
}
