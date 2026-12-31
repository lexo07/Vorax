package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;

/**
 * What this hunter has witnessed from one quarry in this encounter.
 * No player handle, hidden position or path. The history is a snapshot
 * of a few outcomes, separate from the evidence needed for navigation.
 * Movement is a series of confirmed samples, never the entity's reported
 * velocity (which also changes during teleports, knockback and grabs).
 */
final class PursuitMemory {
    final HuntingTrail trail=new HuntingTrail();
    final EncounterHistory history=new EncounterHistory();
    final CaveReading cave=new CaveReading();
    boolean offeredReveal,offeredStride,checkedOpening;
    int watchUntil,nextPause,flankAfterBluff;
    private Vec3 seen,heard;
    private Vec3 track=Vec3.ZERO;
    private long noiseTime=-1;
    private int seenAt=-100,lastCheck=-100,lastTurn=-100;
    private int straight,looks,checking,approach,pressure;
    private boolean facing;
    private int interval,expected=-100;
    // The third deliberate glance can establish a rhythm. This is a
    // prediction of a single glance from the same person. A skipped
    // check expires it. There is no repeating timer or hidden view ray.
    private void glance(int now){
        int since=now-lastCheck;
        boolean close=interval>0&&Math.abs(interval-since)<=Math.max(5,interval/5);
        expected=close?now+(interval+since)/2-3:-100;
        interval=lastCheck>=0&&since>=24&&since<=123?since:0;
        lastCheck=now;
        looks=Math.min(4,looks+1);
    }
    boolean aboutToLook(int now){return now>=expected-9&&now<=expected+7;}
    boolean hasRhythm(int now){return now>=expected-16&&now<=expected+7;}

    // Remember signs of alarm, never infer calm just because the player
    // vanished. A run and a series of shoulder checks buy different waits.
    private int waryUntil,scanAt=-100;
    private Vec3 lookSample;
    private int lastSweep=-100,sweepSign;
    void alarm(int now){
        waryUntil=Math.max(waryUntil,now+80+Math.min(4,looks)*19);
    }
    boolean wary(int now){return now<waryUntil;}
    boolean unguarded(int now){
        return seenAt==now&&!wary(now)&&!watching()&&!hasRhythm(now)&&!turned(now);
    }
    // Two quick opposing head turns suggest a search even if the player
    // hasn't spotted the hunter. One turn to follow a bend is ordinary.
    private void scan(int now,Vec3 look){
        if(seenAt!=now-1||look.horizontalDistanceSqr()<.49){
            lookSample=null;sweepSign=0;
        }
        if(lookSample!=null){
            if(now-scanAt<6)return;
            double cross=look.x*lookSample.z-look.z*lookSample.x;
            if(Math.abs(cross)>.65){
                int sign=cross<0?-1:1;
                if(sign==-sweepSign&&now-lastSweep<=28)alarm(now);
                lastSweep=now;sweepSign=sign;
            }
        }
        lookSample=look;scanAt=now;
    }

    // Only confirmed sounds or inspected blocks reach this record. Two
    // cuts at head and foot height in one column are a single advance.
    private BlockPos change;
    private long changedAt=-1;
    private Vec3 workDirection;
    private boolean plugged;
    void change(long time,BlockPos pos,boolean placed,Vec3 observer){
        if(time<=changedAt)return;
        Vec3 movement=change==null?Vec3.ZERO:Vec3.atLowerCornerOf(pos.subtract(change));
        boolean nearby=change!=null&&time-changedAt<=100&&movement.lengthSqr()<=12;
        if(!nearby||plugged!=placed)workDirection=null;
        if(placed){
            // A plug is usually placed from the other side. Work from the
            // visible face, not the direction of the builder's camera.
            workDirection=pos.getCenter().subtract(observer).multiply(1,0,1).normalize();
        }else if(nearby&&movement.horizontalDistanceSqr()>=1){
            workDirection=movement.normalize();
        }
        change=pos.immutable();changedAt=time;plugged=placed;
    }
    Vec3 workExit(long now,Vec3 at){
        return change!=null&&now>=changedAt&&now-changedAt<=240&&
            change.distToCenterSqr(at)<=9?workDirection:null;
    }
    void clearWork(){change=null;workDirection=null;changedAt=-1;}

    private final BlockPos[] searched=new BlockPos[4];
    private int cursor;
    int lastActive,stares,orbit,observing,window,nextStare;
    private int doubledBack,lastReverse=-100;
    boolean feinted;
    int nextCrossing;

    // A finished standoff belongs to a pair of positions. A second
    // look across another room should still be a new confrontation.
    private Vec3 starePost,stareTarget;
    private int staredAt;
    void finishedStare(int now,Vec3 hunter,Vec3 target){
        starePost=hunter;stareTarget=target;staredAt=now;
    }
    boolean sameStare(int now,Vec3 hunter,Vec3 target){
        return starePost!=null&&now-staredAt<480&&hunter.distanceToSqr(starePost)<3*3&&
            target.distanceToSqr(stareTarget)<3*3;
    }

    // Only a corner witnessed on both sides is useful. A previous turn
    // breaks a tie in a blind junction, never becomes a live target.
    private record Turn(Vec3 spot,Vec3 entry,Vec3 way,int when){}
    private final Turn[] turns=new Turn[4];
    private int turnIndex;
    private Vec3 bend,entry;
    private void confirmTurn(int now,Vec3 at){
        Vec3 leaving=at.subtract(bend).multiply(1,0,1);
        if(leaving.horizontalDistanceSqr()<.16||Math.abs(at.y-bend.y)>1.25)return;
        leaving=leaving.normalize();
        if(Math.abs(entry.dot(leaving))>.58)return;
        turns[turnIndex++&3]=new Turn(bend,entry,leaving,now);
    }
    Vec3 familiarExit(int now,Vec3 clue){
        if(!running()||now-seenAt>160)return null;
        Vec3 incoming=track.normalize();
        for(int i=1;i<=turns.length;i++){
            Turn t=turns[(turnIndex-i)&3];
            if(t==null||now-t.when>600)break;
            if(t.when+17>seenAt||Math.abs(t.spot.y-clue.y)>.95||
                t.spot.distanceToSqr(clue)>3.24||t.entry.dot(incoming)<.84)continue;
            return t.way;
        }
        return null;
    }

    // A single impact is only a clue. Several nearby, evenly spaced
    // breaks make an opportunity to move under the sound of a pickaxe.
    // Use world time here, as with hearing. No block or player references.
    private long impact=-1;
    private Vec3 vein;
    private int chain,period;
    long lastBlow(){return impact;}
    void breakHeard(long time,Vec3 point){
        if(time<=impact)return;
        long gap=time-impact;
        if(vein!=null&&gap<3&&point.distanceToSqr(vein)<=9)return;
        if(vein==null||gap<3||gap>42||point.distanceToSqr(vein)>9){
            chain=1;period=0;
        }else{
            int interval=(int)gap;
            if(chain>1&&Math.abs(interval-period)>Math.max(4,period/2)){
                chain=2;period=interval;
            }else{
                period=chain==1?interval:(period*2+interval+1)/3;
                chain=Math.min(6,chain+1);
            }
        }
        vein=point;impact=time;
    }
    // A missing impact is itself a reason to stop. Listen for a few
    // beats of this pick, once, without extending the deadline each tick.
    int listeningTime(long now,Vec3 at){
        if(!missedBeat(now)||vein.distanceToSqr(at)>=36)return 0;
        return (int)Math.max(0,impact+period+Mth.clamp(2*period+8,26,52)-now);
    }
    boolean working(long now,Vec3 seenAt){
        return chain>=3&&now>=impact&&now-impact<=period+18&&vein.distanceToSqr(seenAt)<6*6;
    }
    boolean missedBeat(long now){return chain>=3&&now-impact>period+2;}
    double approachSpeed(long now){
        long age=now-impact;
        int length=Mth.clamp((period+1)/2,4,10);
        if(chain<3||age<0||age>=length)return 0;
        // Move during the noise. Ease into a stationary hold between impacts.
        return .171*Math.min(1,Math.min((age+1)*.62,(length-age)*.48));
    }
    private void stopListening(){impact=-1;vein=null;chain=period=0;}

    void resume(int now){
        stopListening();continuous=sightings=0;
        clearWork();
        interval=0;expected=-100;
        seen=heard=bend=entry=null;seenAt=-100;noiseTime=-1;
        track=Vec3.ZERO;
        facing=false;
        straight=checking=approach=0;
        if(now-lastCheck>180){looks=pressure=0;}
        lastActive=now;
        java.util.Arrays.fill(searched,null);
    }

    void observe(int now,Vec3 at,Vec3 look,Vec3 hunter){
        lastActive=now;
        trail.contact(now,at);
        scan(now,look);
        boolean linked=seen!=null&&now==seenAt+1;
        sightings=linked?Math.min(9,sightings+1):0;
        continuous=linked&&seen.distanceToSqr(at)<.64?Math.min(15,continuous+1):0;
        walk[now&15]=at;
        Vec3 bearing=hunter.subtract(at);
        double sq=bearing.horizontalDistanceSqr();
        double attention=sq<.01?0:(bearing.x*look.x+bearing.z*look.z)/Math.sqrt(sq);
        if(attention>.63&&sq<32*32)alarm(now);
        // Require a real look and a clear turn away. One prolonged stare
        // or a few ticks hovering over a threshold counts only once.
        if(attention<.48||now-seenAt>8){checking=0;facing=false;}
        if(sq<28*28&&attention>.87){
            if(++checking>=4&&!facing){
                if(now-lastCheck>=22)glance(now);
                facing=true;
            }
        }else checking=0;
        if(now-lastCheck>180){looks=0;pressure=0;}
        if(now-seenAt!=1||seen==null){
            track=Vec3.ZERO;straight=approach=0;bend=null;
        }else{
            Vec3 step=new Vec3(at.x-seen.x,0,at.z-seen.z);
            double speed=step.horizontalDistanceSqr();
            if(continuous>=10){
                Vec3 flight=at.subtract(walk[(now-10)&15]);
                if(flight.horizontalDistanceSqr()>2.62*2.62&&flight.dot(bearing)<0)alarm(now);
            }
            if(speed<.0009||speed>.32){
                if(speed>.32)lastTurn=now;
                straight=approach=0;bend=null;
                track=Vec3.ZERO;
            }else{
                double dot=track.dot(step);
                if(straight!=0&&(dot<0||dot*dot<.40*speed*track.horizontalDistanceSqr())){
                    bend=null;
                    if(straight>=5&&track.horizontalDistanceSqr()>.0081&&
                        dot*dot<.34*speed*track.horizontalDistanceSqr()){
                        bend=seen;entry=track.normalize();
                    }
                    // Cut the lead as soon as they double back.
                    if(dot<0&&straight>=5&&now-lastReverse>=6){
                        doubledBack=now-lastReverse>120?1:Math.min(3,doubledBack+1);
                        lastReverse=now;
                    }
                    lastTurn=now;straight=0;
                }
                track=straight==0?step:track.lerp(step,.38);
                straight=Math.min(30,straight+1);
                if(bend!=null&&straight>=3){
                    confirmTurn(now,at);
                    bend=null;
                }
                if(sq>1&&sq<24*24&&attention>.6&&step.dot(bearing)>.075*Math.sqrt(sq)){
                    if(++approach==9)pressure=Math.min(3,pressure+1);
                }else approach=0;
            }
        }
        seen=at;seenAt=now;
    }

    /** Only a pair of audible contacts supplies a direction. */
    void hear(Vec3 point,long time){
        if(time<=noiseTime)return;
        if(heard!=null&&time-noiseTime<=16){
            Vec3 step=new Vec3(point.x-heard.x,0,point.z-heard.z);
            if(step.horizontalDistanceSqr()>.16&&step.horizontalDistanceSqr()<25)
                track=step.scale(1.0/(time-noiseTime));
            else track=Vec3.ZERO;
        }else track=Vec3.ZERO;
        straight=0;bend=null;heard=point;noiseTime=time;
    }
    int nextTail;
    // These are actual sightings. A late movement packet can produce a
    // zero followed by a double step, or a double step several ticks later.
    // Measure over both halves of a short walk. Never fill a gap in vision.
    private final Vec3[] walk=new Vec3[16];
    private int continuous,sightings;
    // Only queried when choosing a strike. Several sprint packets can
    // arrive together, which looks like a turn to the long-range planner.
    // Use the actual ground covered, and drop the lead on a cut or stop.
    double recedingSpeed(int now,Vec3 hunter){
        if(now!=seenAt||sightings<9)return 0;
        double x=seen.x-hunter.x,z=seen.z-hunter.z;
        double gap=Math.sqrt(x*x+z*z);
        if(gap<.01)return 0;
        double travel=0;
        for(int i=0;i<9;i++){
            Vec3 b=walk[(now-i)&15],a=walk[(now-i-1)&15];
            double dx=b.x-a.x,dz=b.z-a.z;
            if(b.distanceToSqr(a)>1.25*1.25)return 0;
            double away=(x*dx+z*dz)/gap;
            if(i<4&&(away<-.04||Math.abs(x*dz-z*dx)/gap>Math.max(.08,away)))return 0;
            travel+=away;
            if(i==3&&travel<.16)return 0;
        }
        return travel>0&&travel<=9*.4?travel/9:0;
    }
    boolean walkingAway(int now,Vec3 hunter){
        if(seenAt!=now||continuous<14||watchful()||pressing()||turned(now))return false;
        Vec3 from=walk[(now-14)&15],half=walk[(now-7)&15];
        double x=seen.x-from.x,z=seen.z-from.z,sq=x*x+z*z;
        if(sq<1.82*1.82||sq>3.54*3.54)return false;
        double first=(half.x-from.x)*x+(half.z-from.z)*z;
        if(first<.29*sq||first>.71*sq)return false;
        double dx=seen.x-hunter.x,dz=seen.z-hunter.z,along=x*dx+z*dz;
        return along>0&&along*along>.66*sq*(dx*dx+dz*dz);
    }
    Vec3 walkingStep(int now){
        if(now!=seenAt||continuous<9)return Vec3.ZERO;
        Vec3 from=walk[(now-9)&15];
        return new Vec3((seen.x-from.x)/9,0,(seen.z-from.z)/9);
    }
    boolean watching(){return facing;}
    boolean watchful(){return looks>=2;}
    boolean pressing(){return pressure>0;}
    boolean turned(int now){return now-lastTurn<6;}
    Vec3 heading(){return track;}
    boolean running(){return straight>=5&&track.horizontalDistanceSqr()>.0081;}
    Vec3 intercept(int now,Vec3 hunter,double gap){
        if(now!=seenAt||gap<4.35||gap>28||!running()||turned(now))return null;
        double across=track.x*(seen.z-hunter.z)-track.z*(seen.x-hunter.x);
        if(Math.abs(across)<.075*gap)return null;
        // Commit a few strides ahead only while they are crossing the
        // hunter's path. Close the distance normally on a head-on run.
        // Someone who doubles back twice in a few seconds has been
        // baiting the charge. Cut a shorter angle until the run holds.
        double ticks=Mth.clamp(gap*1.24,4,11);
        if(doubledBack>=2&&now-lastReverse<95&&straight<25)
            ticks*=.38+.62*(straight-5)/20.0;
        ticks=Math.min(ticks,2.8/Math.sqrt(track.horizontalDistanceSqr()));
        return seen.add(track.scale(ticks));
    }

    void checked(BlockPos p){searched[cursor++&3]=p.immutable();}
    boolean recent(BlockPos p){
        for(var point:searched)if(point!=null&&point.distSqr(p)<9)return true;
        return false;
    }
}
