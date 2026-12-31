package io.github.lexlavelock.vorax;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** A single lateral stride, in world space. The planted foot belongs to
 * the floor even if the body is turning to follow someone as it steps. */
final class CornerStep {
    private Vec3 start,travel,end;
    private Direction front;
    private double inverse;
    private int marker,release;
    int lead;
    private boolean back;
    private float progress;
    private static final float FIRST=.39f,SECOND=.95f;
    // Two signed nine-bit offsets in units of 1/128 block. The low
    // nibble carries the edge normal and the backward step flag.
    static int encode(Corner edge,Vec3 stride,boolean retreat){
        int dx=pack(stride.x),dz=pack(stride.z);
        return edge.side()*((dx<<13)|(dz<<4)|(retreat?8:0)|(1+edge.forward().ordinal()));
    }
    private static int pack(double value){return (int)Math.max(-256L,Math.min(255L,Math.round(value*128)))&511;}
    private static double component(int n){return ((n&255)-(n&256))/128.;}
    private static float ease(float t){return t*t*(3-2*t);}

    int update(int code,Vec3 position,boolean grounded,boolean staring){
        if(!grounded){marker=0;return 0;}
        if(code!=0&&marker!=code){
            marker=code;
            int bits=Math.abs(code);
            front=Surface.DIR[(bits&7)-1];
            back=(bits&8)!=0;
            lead=Integer.signum(code)*(back?-1:1);
            start=position;
            travel=new Vec3(component(bits>>13),0,component(bits>>4));
            end=start.add(travel);
            inverse=1/Math.max(.01,travel.lengthSqr());
            progress=0;
            release=0;
        }
        if(marker==0)return 0;
        // Entity position packets can trail the state change by three
        // client ticks. Keep the last contact through that interpolation.
        boolean planted=staring&&!back&&position.distanceToSqr(end)<.018;
        if(code==0&&!planted&&++release>6){marker=0;return 0;}
        float old=progress;
        progress=Math.max(progress,fraction(position));
        return old<FIRST&&progress>=FIRST?lead:old<SECOND&&progress>=SECOND?-lead:0;
    }
    boolean active(){return marker!=0;}
    static double remaining(Vec3 feet,Vec3 mark){
        double dx=feet.x-mark.x,dz=feet.z-mark.z;
        return dx*dx+dz*dz;
    }
    float weight(float partial){return marker==0?0:1-ease(Mth.clamp((release-3+partial)/3,0,1));}
    float fraction(Vec3 pos){
        return Mth.clamp((float)(((pos.x-start.x)*travel.x+(pos.z-start.z)*travel.z)*inverse),0,1);
    }
    float swing(int sign,float amount){
        return sign==lead?Mth.clamp(amount/FIRST,0,1):Mth.clamp((amount-.49f)/(SECOND-.49f),0,1);
    }
    double lift(int sign,float swing){
        return (back?.205:sign==lead?.315:.23)*Math.sin(Math.PI*swing);
    }
    Vec3 foot(int sign,float swing){
        float u=ease(swing);
        Direction right=front.getCounterClockWise();
        return start.add(travel.scale(u)).relative(right,sign*(.309+.049*u))
            .relative(front,-.09+sign*.26+u*(sign==lead?.085:-.045));
    }
}
