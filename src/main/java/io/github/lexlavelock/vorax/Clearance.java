package io.github.lexlavelock.vorax;

import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.world.phys.*;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A conservative contact volume in world axes, relative to the interpolated feet.
 * Cache voxel geometry once per client tick. Resolve joints before constructing bones,
 * then bound the final transformed cuboids, including between wall/roof poses. */
final class Clearance {
    private static final boolean VERIFY=Boolean.getBoolean("vorax.verifyGeometry");
    static volatile long measured,overlaps;
    private final ArrayList<AABB> nearby=new ArrayList<>();
    private final Vector3f temp=new Vector3f();
    private int frame=-1;
    private double left,right,bottom,top,back,front;
    private static final double EPS=.005;
    private Quaternionf turn;
    private Vec3 sample;
    private Vec3 feet;
    private boolean canStep,floorFrame,mantling;
    private double fx,fz,span=2.56;
    boolean horizontal(){return floorFrame;}

    // Four independent lateral clearances, in the facing frame of the
    // actual model. A low shelf may leave the elbows room even when the
    // hind legs are still in a shaft. Reuse the renderer collision list.
    private final float[] lanes=new float[4];
    private int lastSample=Integer.MIN_VALUE;
    private double ceiling;
    void measurePassage(int tick,boolean flat){
        if(lastSample==tick)return;
        lastSample=tick;ceiling=3;
        java.util.Arrays.fill(lanes,1.4f);
        for(AABB b:nearby){
            double bottom=b.minY-feet.y;
            if(b.maxY-feet.y<.055||bottom>3)continue;
            double x=(b.maxX+b.minX)*.5-feet.x,z=(b.maxZ+b.minZ)*.5-feet.z;
            double w=(b.maxX-b.minX)*.5,d=(b.maxZ-b.minZ)*.5;
            double along=fx*x+fz*z,extent=Math.abs(fx)*w+Math.abs(fz)*d;
            double end=along+extent,start=along-extent;
            if(end< -3.04||start>2.44)continue;
            double side=fz*x-fx*z,half=Math.abs(fz)*w+Math.abs(fx)*d;
            if(start<1.28&&end>-.97&&Math.abs(side)-half<.36&&bottom>.68)
                ceiling=Math.min(ceiling,bottom);
            if(bottom>=(flat?.88:1.53))continue;
            if(end>-.30)lane(0,side,half);
            if(start<-.34)lane(2,side,half);
        }
        for(int n=0;n<4;n++)lanes[n]=Stride.ease((lanes[n]-.53f)/.79f);
    }
    private void lane(int offset,double middle,double radius){
        if(middle-radius<-.16)lanes[offset]=Math.min(lanes[offset],(float)(-middle-radius));
        if(middle+radius>.16)lanes[offset+1]=Math.min(lanes[offset+1],(float)(middle-radius));
    }
    float room(int lane){return lanes[lane];}
    float headSpace(boolean flat){
        return (float)Math.clamp(ceiling-(flat?1.02:2.02),0,flat?.63:.76);
    }
    // Highest walkable top below the sample. Negative heights are vital:
    // the entity begins climbing before its rear feet have left the lower tread.
    private double support(double x,double z,double high){
        double y=-3.26;
        for(AABB b:nearby){
            double top=b.maxY-feet.y;
            if(top>high||top<=y||b.maxX<=x||b.minX>x||b.maxZ<=z||b.minZ>z)continue;
            y=top;
        }
        return y;
    }
    double floor(double forward){
        double top=support(feet.x+fx*forward,feet.z+fz*forward,.14);
        return top< -3.15?0:top;
    }
    // Pick a tread before solving the knee. Keep the full toe or knuckle
    // clear of the riser instead of lifting the whole foot to clear a corner.
    Vec3 pad(Vec3 desired,boolean hand,double lift){
        double x=feet.x+fz*desired.x+fx*desired.z,z=feet.z-fx*desired.x+fz*desired.z;
        double high=hand?1.23:.22;
        double y=support(x,z,high);
        // Once the trailing tread is out of leg reach, aim for the
        // next actual top before constructing the shin. A purely vertical
        // clamp at the old X/Z leaves the ankle hanging over empty air.
        if(!hand&&canStep&&y<-.47){
            double best=2.56,tx=x,tz=z,ty=y;
            for(AABB box:nearby){
                double level=box.maxY-feet.y;
                if(level<-.47||level>.54)continue;
                double a=inset(x,box.minX,box.maxX,.15),b=inset(z,box.minZ,box.maxZ,.15);
                double d=(a-x)*(a-x)+(b-z)*(b-z);
                if(d<best){best=d;tx=a;tz=b;ty=level;}
            }
            x=tx;z=tz;y=ty;
        }
        if(floorFrame&&!canStep&&y<-.14){
            // Plant on the supporting tread instead of reaching into a drop.
            for(int i=1;i<=5;i++){
                double tx=Mth.lerp(i*.2,x,feet.x),tz=Mth.lerp(i*.2,z,feet.z);
                double level=support(tx,tz,.14);
                if(level>=-.14){x=tx;z=tz;y=level;break;}
            }
        }
        // At an outside edge the nominal hand can be over a drop. Search
        // the same tread toward the body's centre, then one tread forward.
        // Never pin an ankle two or three blocks down the side of the stairs.
        if(y<(hand?-.68:-1.19)){
            double side=Mth.clamp(desired.x,-.268,.268);
            for(int i=0;i<4;i++){
                double forward=hand?desired.z-i*.32:desired.z+i*.31;
                double tx=feet.x+fz*side+fx*forward,tz=feet.z-fx*side+fz*forward;
                double candidate=support(tx,tz,high);
                if(candidate>y+.08){x=tx;z=tz;y=candidate;}
                if(y>=(hand?-.68:-1.19))break;
            }
        }
        if(y< -2.29)return desired;
        // Use the same wrist-to-edge length as the rotated mesh. Leave
        // a little extra space at the tip for a pitched hand or foot.
        double end=(hand?Skin.PALM.h():Skin.FOOT.d())*.5;
        double w=hand?.196:.173,forward=end+Skin.CLAW.h()+.012,rear=end+.004;
        double x0=Math.abs(fz)*w+Math.max(fx*rear,-fx*forward);
        double x1=Math.abs(fz)*w+Math.max(fx*forward,-fx*rear);
        double z0=Math.abs(fx)*w+Math.max(fz*rear,-fz*forward);
        double z1=Math.abs(fx)*w+Math.max(fz*forward,-fz*rear);
        double h=Hunter.PAD_LIFT+.125+EPS;
        for(AABB b:nearby){
            if(b.maxY<=feet.y+y+.001||b.minY>=feet.y+y+h+lift||
                b.maxX<=x-x0||b.minX>=x+x1||b.maxZ<=z-z0||b.minZ>=z+z1)continue;
            double dx=x<b.minX?b.minX-x-x1-EPS:x>=b.maxX?b.maxX-x+x0+EPS:2;
            double dz=z<b.minZ?b.minZ-z-z1-EPS:z>=b.maxZ?b.maxZ-z+z0+EPS:2;
            if(Math.min(Math.abs(dx),Math.abs(dz))>.52)continue;
            if(Math.abs(dx)<Math.abs(dz))x+=dx;else z+=dz;
        }
        x-=feet.x;z-=feet.z;
        return new Vec3(x*fz-z*fx,y+Hunter.PAD_LIFT+lift,x*fx+z*fz);
    }
    // The front of a stair ends at its tread. Try the actual footprint of
    // the reaching part before accepting the conservative wall constraint.
    private double tread(double a,double b,double c,double d,double e,double f){
        // While turning over a rim, a wrist and a toe can be in two
        // different half-spaces. Accept the exact clear box on either
        // side. Never apply the floor's local Y correction to a tilted rig.
        if(mantling&&!floorFrame&&b>=-3.2&&a>=-span&&c>=-span&&d<=span&&f<=span&&e<=4.36){
            if(a>=left&&d<=right&&c>=back&&f<=front&&b>=bottom&&e<=top)return 0;
            for(AABB box:nearby)
                if(box.intersects(a+feet.x,b+feet.y,c+feet.z,d+feet.x,e+feet.y,f+feet.z))return Double.NaN;
            return 0;
        }
        if(!floorFrame||b< -3.2||a< -span||c< -span||d>span||f>span||
                (a>=left&&d<=right&&c>=back&&f<=front&&b>=bottom&&e<=top))return Double.NaN;
        double lift=0;
        for(AABB box:nearby){
            if(box.minX>=feet.x+d||box.maxX<=feet.x+a||box.minZ>=feet.z+f||box.maxZ<=feet.z+c||
                    box.minY>=feet.y+e||box.maxY<=feet.y+b)continue;
            double level=box.maxY-feet.y;
            // The wrist can project into an opening before the collider
            // becomes low. Correct a small floor graze vertically even then.
            if((!canStep&&(level>.005||level-b>.135))||level>1.02||level-b>1.35)return Double.NaN;
            lift=Math.max(lift,level-b+EPS);
        }
        if(e+lift>4.36)return Double.NaN;
        if(lift>0)for(AABB box:nearby)
            if(box.intersects(a+feet.x,b+feet.y+lift,c+feet.z,d+feet.x,e+feet.y+lift,f+feet.z))return Double.NaN;
        return lift;
    }
    // Merge the independently rotated solids of a rigid assembly in world axes.
    // Their pivot can move to clear stone, but their proportions must stay fixed.
    private double x0,y0,z0,x1,y1,z1;
    void beginRigid(){
        x0=y0=z0=Double.POSITIVE_INFINITY;
        x1=y1=z1=Double.NEGATIVE_INFINITY;
    }
    void include(Matrix4f m,double w,double h,double d){
        double x=(Math.abs(m.m00())*w+Math.abs(m.m10())*h+Math.abs(m.m20())*d)*.5;
        double y=(Math.abs(m.m01())*w+Math.abs(m.m11())*h+Math.abs(m.m21())*d)*.5;
        double z=(Math.abs(m.m02())*w+Math.abs(m.m12())*h+Math.abs(m.m22())*d)*.5;
        x0=Math.min(x0,m.m30()-x);x1=Math.max(x1,m.m30()+x);
        y0=Math.min(y0,m.m31()-y);y1=Math.max(y1,m.m31()+y);
        z0=Math.min(z0,m.m32()-z);z1=Math.max(z1,m.m32()+z);
    }
    // A head must slide past a point or tuck under it. Never apply the
    // stair solver here: a grazing chin can otherwise climb an entire block.
    boolean fitHead(Matrix4f m){
        double x=0,y=0,z=0;
        for(int pass=0;pass<5;pass++){
            double a=feet.x+x0+x,b=feet.y+y0+y,c=feet.z+z0+z;
            double d=feet.x+x1+x,e=feet.y+y1+y,f=feet.z+z1+z;
            if(x0+x< -span||x1+x>span||z0+z< -span||z1+z>span||y0+y< -3.2||y1+y>4.36)break;
            boolean clear=true;
            for(AABB box:nearby){
                if(!box.intersects(a,b,c,d,e,f))continue;
                double dx=d-box.minX<box.maxX-a?box.minX-d-EPS:box.maxX-a+EPS;
                double dy=e-box.minY<box.maxY-b?box.minY-e-EPS:box.maxY-b+EPS;
                double dz=f-box.minZ<box.maxZ-c?box.minZ-f-EPS:box.maxZ-c+EPS;
                double vertical=Math.abs(dy)*(dy>0?1.6:1);
                if(vertical<Math.min(Math.abs(dx),Math.abs(dz)))y+=dy;
                else if(Math.abs(dx)<Math.abs(dz))x+=dx;
                else z+=dz;
                clear=false;break;
            }
            if(clear){
                m.setTranslation(m.m30()+(float)x,m.m31()+(float)y,m.m32()+(float)z);
                if(VERIFY)verify(new AABB(x0+x,y0+y,z0+z,x1+x,y1+y,z1+z));
                return true;
            }
        }
        return fitBox(m);
    }
    boolean fitRigid(Matrix4f m){
        double lift=tread(x0,y0,z0,x1,y1,z1);
        if(Double.isFinite(lift)){
            m.m31(m.m31()+(float)lift);
            if(VERIFY)verify(new AABB(x0,y0+lift,z0,x1,y1+lift,z1));
            return true;
        }
        return fitBox(m);
    }
    private boolean fitBox(Matrix4f m){
        if(x1-x0+2*EPS>right-left||y1-y0+2*EPS>top-bottom||z1-z0+2*EPS>front-back)return false;
        double dx=Mth.clamp(0.,left+EPS-x0,right-EPS-x1);
        double dy=Mth.clamp(0.,bottom+EPS-y0,top-EPS-y1);
        double dz=Mth.clamp(0.,back+EPS-z0,front-EPS-z1);
        m.setTranslation(m.m30()+(float)dx,m.m31()+(float)dy,m.m32()+(float)dz);
        if(VERIFY)verify(new AABB(x0+dx,y0+dy,z0+dz,x1+dx,y1+dy,z1+dz));
        return true;
    }
    private void verify(AABB bounds){
        measured++;
        var bb=bounds.move(feet);
        for(AABB box:nearby)if(bb.intersects(box)){overlaps++;break;}
    }
    private static double inset(double p,double a,double b,double margin){
        return b-a<=2*margin?(a+b)*.5:Mth.clamp(p,a+margin,b-margin);
    }
    // A block update can arrive before the client finishes interpolating
    // a retreat. A centre inside stone gives contradictory separating planes
    // for every bone. Resolve the visual root first, never the server entity.
    private Vec3 escape(Hunter h,Vec3 pos,AABB wall){
        Vec3 target=new Vec3(h.lerpTargetX(),h.lerpTargetY(),h.lerpTargetZ());
        // A late wall packet can also defer the wider upright pose.
        // Reserve its shoulder width while finding the free face, but
        // keep the current height until the ceiling actually clears.
        var size=h.getDimensions(h.getPose());
        double spare=Math.max(0,h.pendingWidth()-size.width())*.5;
        AABB body=size.makeBoundingBox(pos).deflate(.001);
        if(spare>0){
            Vec3 room=escape(h,pos,wall,target,body.inflate(spare,0,spare));
            if(room!=pos)return room;
        }
        return escape(h,pos,wall,target,body);
    }
    private Vec3 escape(Hunter h,Vec3 pos,AABB wall,Vec3 target,AABB body){
        Vec3 delta=target.subtract(pos);
        if(delta.lengthSqr()<=36&&h.level().noBlockCollision(h,body.move(delta)))return target;

        // The block can even beat the movement packet. In that case prefer
        // the nearest free face in the direction the entity was travelling.
        Vec3 travel=delta.horizontalDistanceSqr()>.0001?delta:pos.subtract(h.xo,h.yo,h.zo);
        Vec3 heading=travel.normalize();
        Vec3 best=pos;
        double score=Double.POSITIVE_INFINITY;
        for(int side=0;side<4;side++){
            double dx=side==0?wall.minX-body.maxX-.02:side==1?wall.maxX-body.minX+.02:0;
            double dz=side==2?wall.minZ-body.maxZ-.02:side==3?wall.maxZ-body.minZ+.02:0;
            double value=dx*dx+dz*dz-1.25*(dx*heading.x+dz*heading.z);
            if(value<score&&h.level().noBlockCollision(h,body.move(dx,0,dz))){
                best=pos.add(dx,0,dz);
                score=value;
            }
        }
        return best;
    }
    Vec3 prepare(Hunter h,Vec3 pos,Quaternionf rotation){
        return prepare(h,pos,rotation,true);
    }
    private Vec3 prepare(Hunter h,Vec3 pos,Quaternionf rotation,boolean correct){
        turn=rotation;feet=pos;mantling=h.mantleAge()>=0;
        temp.set(0,1,0).rotate(turn);
        floorFrame=h.side()==net.minecraft.core.Direction.DOWN&&temp.y>.9999f;
        temp.set(0,0,1).rotate(turn);
        fx=temp.x;fz=temp.z;
        canStep=floorFrame&&(h.grade()!=0||h.body()==Hunter.LOW||Math.abs(pos.y-h.yo)>.002);
        // A fully extended rear leg in a narrow crawl trails the root
        // by three blocks. Keep enough geometry for the heel and claws.
        double reach=floorFrame?3.46:2.56;
        if(frame!=h.tickCount||sample==null||sample.distanceToSqr(pos)>.3||reach>span){
            span=reach;
            frame=h.tickCount;sample=pos;nearby.clear();
            var region=new AABB(-span-.56,-3.84,-span-.56,span+.56,4.96,span+.56).move(pos);

            for(var shape:h.level().getBlockCollisions(h,region)){
                if(!shape.isEmpty())shape.forAllBoxes((a,b,c,d,e,f)->nearby.add(new AABB(a,b,c,d,e,f)));
            }
            Vec3 center=pos.add(0,.42,0);
            nearby.sort(Comparator.comparingDouble(b->b.distanceToSqr(center)));
        }

        left=back=-span;right=front=span;bottom=-3.20;top=4.36;
        for(AABB box:nearby){
            double x0=box.minX-pos.x,x1=box.maxX-pos.x,y0=box.minY-pos.y,y1=box.maxY-pos.y,z0=box.minZ-pos.z,z1=box.maxZ-pos.z;
            if(x1<=left||x0>=right||y1<=bottom||y0>=top||z1<=back||z0>=front)continue;
            // Carve the nearest separating plane. A corner shared by two faces needs only one cut.
            double dx=Math.max(x0,-x1),dy=Math.max(y0-.42,.42-y1),dz=Math.max(z0,-z1);
            if(correct&&floorFrame&&dx<=0&&dy<=0&&dz<=0&&y0<=.01&&h.grade()==0){
                Vec3 clear=escape(h,pos,box);
                if(clear!=pos)return prepare(h,clear,rotation,false);
            }
            // An overhead point beside the path is a lateral boundary
            // until the shoulders actually pass under it. Cutting off the
            // entire ceiling a block early snaps the ribs down mid-stride.
            boolean beside=floorFrame&&y0>=1.75&&Math.max(dx,dz)>.47;
            if(!beside&&dy>=dx&&dy>=dz){
                if(y0-.42>.42-y1)top=y0;else bottom=y1;
            }else if(dx>=dz){
                if(x0>-x1)right=x0;else left=x1;
            }else if(z0>-z1)front=z0;else back=z1;
        }
        return pos;
    }
    // A climbing limb can reach past the end of a narrow pillar. Pin it
    // to the nearest supporting face during stance, fading out on release.
    Vec3 grip(Vec3 local,net.minecraft.core.Direction face,double load){
        if(load<=0)return local;
        int dx=face.getStepX(),dy=face.getStepY(),dz=face.getStepZ();
        temp.set(0,1,0).rotate(turn);
        double aligned=Stride.ease((float)((-temp.x*dx-temp.y*dy-temp.z*dz-.94)/.045));
        if(aligned<=0)return local;
        temp.set((float)local.x,(float)(local.y-.5),(float)local.z).rotate(turn);
        double x=feet.x+temp.x,y=feet.y+temp.y+.5,z=feet.z+temp.z;
        double best=1.85,tx=x,ty=y,tz=z;
        for(AABB box:nearby){
            double a=dx==0?Mth.clamp(x,box.minX,box.maxX):dx>0?box.minX-Hunter.PAD_LIFT:box.maxX+Hunter.PAD_LIFT;
            double b=dy==0?Mth.clamp(y,box.minY,box.maxY):dy>0?box.minY-Hunter.PAD_LIFT:box.maxY+Hunter.PAD_LIFT;
            double c=dz==0?Mth.clamp(z,box.minZ,box.maxZ):dz>0?box.minZ-Hunter.PAD_LIFT:box.maxZ+Hunter.PAD_LIFT;
            // Exclude buried faces, such as the side of a ceiling block
            // when rounding the last exposed corner of a pillar.
            if(a<feet.x+left+.12||a>feet.x+right-.12||b<feet.y+bottom+.12||b>feet.y+top-.12||
               c<feet.z+back+.12||c>feet.z+front-.12)continue;
            double depth=(a-x)*dx+(b-y)*dy+(c-z)*dz;
            // When a hand reaches past the lip the wrist can be almost
            // half a block off the wall before the elbow has folded.
            if(depth<-.12||depth>.72)continue;
            double d=(a-x)*(a-x)+(b-y)*(b-y)+(c-z)*(c-z);
            if(d<best){best=d;tx=a;ty=b;tz=c;if(d<.000001)break;}
        }
        temp.set((float)(tx-x),(float)(ty-y),(float)(tz-z));
        turn.transformInverse(temp);
        double w=aligned*load;
        return local.add(temp.x*w,temp.y*w,temp.z*w);
    }
    Vec3 joint(Vec3 local,double margin){
        temp.set((float)local.x,(float)(local.y-.5),(float)local.z).rotate(turn);
        double step=tread(temp.x-margin,temp.y+.5-margin,temp.z-margin,temp.x+margin,temp.y+.5+margin,temp.z+margin);
        if(Double.isFinite(step))return local.add(0,step,0);
        temp.set((float)inset(temp.x,left,right,margin),(float)(inset(temp.y+.5,bottom,top,margin)-.5),(float)inset(temp.z,back,front,margin));
        turn.transformInverse(temp);
        return new Vec3(temp.x,temp.y+.5,temp.z);
    }
    // When there isn't headroom to turn a long bone across a gap, fold
    // it along the open axis. Never change its length or its pixel density.
    boolean bone(Matrix4f m,double w,double h,double d){
        beginRigid();include(m,w,h,d);
        if(fitRigid(m))return true;
        float x=m.m10(),y=m.m11(),z=m.m12();
        double width=Math.hypot(w,d)+2*EPS;
        if(right-left<h+width&&x1-x0+2*EPS>right-left)x=0;
        if(top-bottom<h+width&&y1-y0+2*EPS>top-bottom)y=0;
        if(front-back<h+width&&z1-z0+2*EPS>front-back)z=0;
        float len=(float)Math.sqrt(x*x+y*y+z*z);
        float tx=m.m30(),ty=m.m31(),tz=m.m32();
        if(len>.001){
            m.rotation(new Quaternionf().rotationTo(0,1,0,x/len,y/len,z/len)).setTranslation(tx,ty,tz);
            beginRigid();include(m,w,h,d);
            if(fitRigid(m))return true;
        }
        // A one-wide corridor may require the full shoulders to be square.
        for(int axis=0;axis<3;axis++){
            m.identity();
            if(axis==1)m.rotateX(1.5707963f);
            if(axis==2)m.rotateZ(1.5707963f);
            m.setTranslation(tx,ty,tz);
            beginRigid();include(m,w,h,d);
            if(fitRigid(m))return true;
        }
        return false;
    }
}
