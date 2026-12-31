package io.github.lexlavelock.vorax;

import net.minecraft.world.phys.Vec3;

/**
 * Sparse samples of one caver's actual passage, in this hunter's clock.
 * A guess never feeds back into the trail and never renews a sighting.
 */
final class HuntingTrail {
    private static final int SIZE=32,MASK=SIZE-1;
    private final Vec3[] points=new Vec3[SIZE];
    private final int[] times=new int[SIZE];
    private int cursor,count,lastContact;
    private Vec3 entrance,closePass;
    private int passTime;
    private int entryTime,loopTime=-200,divertAfter;
    private Loop loop;

    record Loop(Vec3 center,Vec3 ahead,Vec3 exit,int observed){}
    private Vec3 back(int age){return points[(cursor-1-age)&MASK];}
    private int when(int age){return times[(cursor-1-age)&MASK];}

    // Two glimpses through a gap can be caused entirely by the hunter
    // moving. Count only separate passes by the same visible caver.
    boolean repeatedPass(int now,Vec3 at){
        if(closePass!=null&&now>=passTime&&now-passTime<=115){
            double dx=at.x-closePass.x,dz=at.z-closePass.z;
            if(dx*dx+dz*dz<2.5*2.5)return false;
            clearPass();
            return true;
        }
        closePass=at;passTime=now;
        return false;
    }
    void clearPass(){closePass=null;}

    void contact(int now,Vec3 at){
        if(count>0){
            if(now<lastContact)return;
            Vec3 recent=back(0);
            // Only horizontal progress advances a circuit. A sprint jump
            // can add two vertical samples while rounding a single corner.
            if(now-lastContact>180||recent.distanceToSqr(at)>18*18){
                count=0;loop=null;entrance=null;clearPass();
            }else if(recent.subtract(at).horizontalDistanceSqr()<1.15*1.15&&Math.abs(at.y-recent.y)<2.5){
                lastContact=now;return;
            }
        }
        if(entrance==null||now-entryTime>680){
            entrance=at;entryTime=now;
        }
        lastContact=now;
        points[cursor]=at;times[cursor]=now;
        cursor=(cursor+1)&MASK;
        count=Math.min(SIZE,count+1);
        if(count>=7&&now-loopTime>90)detectCircuit(now);
    }
    private void detectCircuit(int now){
        // Compare two arrivals on the same side. A backtrack through a
        // corridor, a fall and a long unseen displacement are not a lap.
        Vec3 end=back(0),dir=end.subtract(back(1)).multiply(1,0,1).normalize();
        double area=0,length=0,x=0,z=0;
        for(int i=1;i<count-1;i++){
            Vec3 p=back(i),q=back(i-1);
            double segment=p.subtract(q).horizontalDistance();
            if(segment>4.6||when(i-1)-when(i)>32||now-when(i)>162||Math.abs(p.y-end.y)>2.55)return;
            area+=(p.x-end.x)*(q.z-end.z)-(p.z-end.z)*(q.x-end.x);
            length+=segment;x+=q.x;z+=q.z;
            if(i<5||length<7.2||p.subtract(end).horizontalDistanceSqr()>2.35*2.35||
                Math.abs(p.y-end.y)>1.5||now-when(i)<18)continue;
            if(Math.abs(area)<8||Math.abs(area)<.068*length*length||
                p.subtract(back(i+1)).multiply(1,0,1).normalize().dot(dir)<.28)continue;
            Vec3 center=new Vec3(x/i,end.y,z/i);
            // Aim across the obstruction, halfway round the recorded
            // arc. A point just ahead of the runner leads to tail-chasing.
            Vec3 ahead=back(i/2);
            loop=new Loop(center,ahead,end,now);
            loopTime=now;
            return;
        }
    }
    Loop takeLoop(int now){
        Loop result=loop;loop=null;
        return result!=null&&now>=result.observed&&now-result.observed<=24?result:null;
    }
    boolean mayDivert(int now){return now>=divertAfter;}
    Vec3 wayBack(int now,Vec3 clue){
        if(entrance==null||now<divertAfter||now-entryTime>680||now-entryTime<52||count<4)return null;
        double gap=entrance.distanceToSqr(clue);
        if(gap>=9*9&&gap<=23*23&&Math.abs(entrance.y-clue.y)<5)return entrance;
        // The entry can be out of reach in a long branch. Consider an
        // earlier bend on the same known path instead. Never extrapolate.
        if(gap>23*23)for(int i=count-1;i>=3;i--){
            Vec3 at=back(i);
            double d=at.distanceToSqr(clue);
            if(now-when(i)>=40&&now-when(i)<440&&d>=11*11&&d<=19*19&&Math.abs(at.y-clue.y)<4)return at;
        }
        return null;
    }
    void defer(int until){divertAfter=until;}

    // Give the miner time to turn back after the last swing. A sustained
    // mining sound cannot pin the hunter in the same spot indefinitely.
    static int extendWait(int arrived,int deadline,int now){
        return Math.max(deadline,Math.min(arrived+320,now+100));
    }
}
