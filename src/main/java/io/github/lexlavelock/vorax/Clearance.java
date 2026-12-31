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
    boolean reaching;
    // Room for the elbow beside a standing body. Reuse this draw's
    // collision boxes, including the return wall just beyond the shoulder.
    boolean closeWall(int side){
        double dx=fz*side,dz=-fx*side;
        double x=feet.x+dx*.74,z=feet.z+dz*.74;
        double halfX=.29+.2*Math.abs(fx),halfZ=.29+.2*Math.abs(fz);
        for(AABB b:nearby)
            if(b.intersects(x-halfX,feet.y+.36,z-halfZ,x+halfX,feet.y+2.66,z+halfZ))return true;
        return false;
    }

    // Trace a shoulder-width lane through the collision boxes already collected
    // for the rig. A wall cuts the lane short, so its upper blocks and the
    // roof on the far side cannot make a passing hunter crouch.
    private final float[] headroom=new float[9];
    private final net.minecraft.core.BlockPos.MutableBlockPos probe=new net.minecraft.core.BlockPos.MutableBlockPos();
    private int roofTick=-1;
    private float forecast=4;
    private double approachSpeed;
    float roofAhead(Hunter h,boolean rising){
        if(roofTick==h.tickCount)return forecast;
        int elapsed=Math.max(1,h.tickCount-roofTick);
        roofTick=h.tickCount;
        double dx=h.getX()-h.xo,dz=h.getZ()-h.zo;
        double speed=Math.sqrt(dx*dx+dz*dz);
        if(speed>.025){dx/=speed;dz/=speed;}
        else{dx=fx;dz=fz;}
        // Read the close lane from the rig cache. At a sprint a full
        // stride can carry the jaw across this whole region.
        // Interpolation can hold the same position for a tick and then
        // deliver two steps together. Don't stand back up during that gap.
        approachSpeed=Math.max(Math.min(.54,speed),approachSpeed-.067*elapsed);
        double range=Math.min(6.24,1.36+approachSpeed*11);
        double crownLead=Math.min(1.11,approachSpeed*2.18);
        int steps=(int)Math.ceil(range/.48);
        int last=Math.min(headroom.length-1,steps);
        double minX=Math.min(0,dx*range),maxX=Math.max(0,dx*range);
        double minZ=Math.min(0,dz*range),maxZ=Math.max(0,dz*range);
        java.util.Arrays.fill(headroom,4);
        for(AABB b:nearby){
            double height=b.minY-feet.y;
            if(height>=4||b.maxY<=feet.y+.06)continue;
            double x=b.minX-feet.x-.28,z=b.minZ-feet.z-.28;
            double xx=b.maxX-feet.x+.28,zz=b.maxZ-feet.z+.28;
            if(x>maxX||xx<minX||z>maxZ||zz<minZ)continue;
            for(int i=0;i<=last;i++){
                double s=i*.48;
                if(dx*s>=x&&dx*s<=xx&&dz*s>=z&&dz*s<=zz)
                    headroom[i]=Math.min(headroom[i],(float)height);
            }
        }
        // Look for each drop independently. A three-block roof otherwise
        // masks the next, lower shelf until the muzzle is almost inside it.
        float upper=0,lower=0;
        for(int i=0;i<=steps&&lower<1;i++){
            float height;
            if(i<=last)height=headroom[i];
            else{
                // Up to three early hints along the line of travel. Only
                // solid lintels count this far out. No extra collision scan.
                if((i&1)==0)continue;
                probe.set(feet.x+dx*i*.48,feet.y+.05,feet.z+dz*i*.48);
                var level=h.level();
                if(!level.hasChunkAt(probe))break;
                height=0;
                while(height<4&&!level.getBlockState(probe).isCollisionShapeFullBlock(level,probe)){
                    height++;
                    probe.move(0,1,0);
                }
                if(height<2)break;
            }
            if(height<.78f)break;
            float lead=Stride.ease((float)((range+.58-i*.48)/Math.max(.82,range-1.43)));
            float crown=Stride.ease((float)((range+.58+crownLead-i*.48)/Math.max(.82,range-1.43)));
            upper=Math.max(upper,crown*Mth.clamp(4-height,0,1));
            lower=Math.max(lower,lead*Mth.clamp(3-height,0,1));
        }
        // Only an actual tunnel entry is allowed to initiate a full crawl.
        forecast=4-upper-lower;
        if(rising&&forecast>2){
            // A head turning out of a crawl sweeps a wider arc than the
            // feet. Leave space for a nearby second lintel, including at
            // right angles to travel. This can limit a rise, never start
            // a crawl. Test only the already cached, exposed undersides.
            final double sweepRange=3.6;
            double closest=sweepRange*sweepRange,high=closest;
            for(AABB b:nearby){
                double height=b.minY-feet.y;
                if(height<.78||height>3.25)continue;
                double x=Mth.clamp(feet.x,b.minX,b.maxX)-feet.x;
                double z=Mth.clamp(feet.z,b.minZ,b.maxZ)-feet.z;
                double d=x*x+z*z;
                boolean tall=height>2.25;
                if(d>=(tall?high:closest)||x*dx+z*dz<-.02)continue;
                // A wall column has no space below its upper block.
                double px=Mth.clamp(feet.x,b.minX+.001,b.maxX-.001);
                double pz=Mth.clamp(feet.z,b.minZ+.001,b.maxZ-.001);
                if(support(px,pz,height+.01)>.35)continue;
                if(tall)high=d;
                else closest=d;
            }
            // He can straighten his legs under a three-high overhang,
            // but the crown must stay below it through the turn.
            if(high<sweepRange*sweepRange)
                forecast=Math.min(forecast,4-Stride.ease((float)((sweepRange-Math.sqrt(high))/1.48)));
            if(closest<sweepRange*sweepRange){
                float sweep=Stride.ease((float)((sweepRange-Math.sqrt(closest))/1.55));
                forecast=Math.min(forecast,3-sweep);
            }
        }
        return forecast;
    }

    // Four independent lateral clearances, in the facing frame of the
    // actual model. A low shelf may leave the elbows room even when the
    // hind legs are still in a shaft. Reuse the renderer collision list.
    private final float[] lanes=new float[4];
    private int lastSample=Integer.MIN_VALUE;
    private double ceiling;
    private boolean alongX;
    private double railMin,railMax;
    // The last narrow part of the passage is still behind the pelvis
    // when the shoulders start the turn. Remember its exit in world space.
    private boolean trailX;
    private double trailMid,trailEnd,trailDir;
    private int lastRail;
    void measurePassage(int tick,boolean flat){
        if(lastSample==tick)return;
        lastSample=tick;ceiling=3;
        alongX=Math.abs(fx)>Math.abs(fz);
        railMin=Double.NEGATIVE_INFINITY;
        railMax=Double.POSITIVE_INFINITY;
        double behind=alongX?feet.x-.84*fx:feet.z-.84*fz;
        double across=alongX?feet.z:feet.x;
        double dir=Math.copySign(1,alongX?fx:fz);
        double endLo=0,endHi=0;
        java.util.Arrays.fill(lanes,1.4f);
        for(AABB b:nearby){
            double bottom=b.minY-feet.y;
            if(b.maxY-feet.y<.055||bottom>3)continue;
            if(bottom<.45&&b.maxY>feet.y+.45&&
                (alongX?b.minX:b.minZ)<=behind&&(alongX?b.maxX:b.maxZ)>behind){
                double lo=alongX?b.minZ:b.minX,hi=alongX?b.maxZ:b.maxX;
                double lip=dir>0?(alongX?b.maxX:b.maxZ):-(alongX?b.minX:b.minZ);
                if(hi<=across&&hi>railMin){railMin=hi;endLo=lip;}
                if(lo>=across&&lo<railMax){railMax=lo;endHi=lip;}
            }
            double x=(b.maxX+b.minX)*.5-feet.x,z=(b.maxZ+b.minZ)*.5-feet.z;
            double w=(b.maxX-b.minX)*.5,d=(b.maxZ-b.minZ)*.5;
            double along=fx*x+fz*z,extent=Math.abs(fx)*w+Math.abs(fz)*d;
            double end=along+extent,start=along-extent;
            if(end< -3.04||start>2.44)continue;
            double side=fz*x-fx*z,half=Math.abs(fz)*w+Math.abs(fx)*d;
            // The head leads the hips by more than a block on a belly
            // pull. Keep it down until the chin and the next reach fit.
            if(start<(flat?2.04:1.28)&&end>-.97&&Math.abs(side)-half<.36&&bottom>.68)
                ceiling=Math.min(ceiling,bottom);
            if(bottom>=(flat?.88:1.53))continue;
            if(end>-.30)lane(0,side,half);
            if(start<-.34)lane(2,side,half);
        }
        for(int n=0;n<4;n++)lanes[n]=Stride.ease((lanes[n]-.53f)/.79f);
        if(railMax-railMin>=.76&&railMax-railMin<=1.18){
            trailMid=(railMin+railMax)*.5;
            trailX=alongX;
            trailDir=dir;
            trailEnd=Math.max(endLo,endHi);
            lastRail=tick;
        }
    }
    // Guide each ankle and knee independently before testing the footprint.
    // Otherwise the wall behind a bend can move both heels to its far face.
    Vec3 trail(Vec3 point,int sign,float crawl){
        return trail(point,sign,crawl,null,0);
    }
    Vec3 trail(Vec3 point,int sign,float crawl,Vec3 heel,float prone){
        if(!floorFrame||crawl<=0||trailDir==0||frame-lastRail>34)return point;
        double f=trailX?fx:fz,g=trailX?fz:fx;
        if(f*trailDir<.22)return point;
        double across=trailX?feet.z:feet.x;
        if(Math.abs(across-trailMid)>1.85)return point;
        double axis=trailX?-1:1;
        double along=(trailX?feet.x:feet.z)+f*point.z-axis*g*point.x;
        double side=across+g*point.z+axis*f*point.x;
        double behind=trailEnd-along*trailDir;
        // A knee can clear the lip a full shin before its foot. Until
        // the heel comes through, bend forward rather than rotating the
        // shaft sideways through the jamb and displacing the planted foot.
        if(heel!=null){
            double contact=(trailX?feet.x:feet.z)+f*heel.z-axis*g*heel.x;
            behind=Math.max(behind,trailEnd-contact*trailDir-.13);
        }
        if(behind<=-.61)return point;
        double weight=Stride.ease((float)((behind+.61)/.53))*Stride.ease(crawl*2);
        double shift=(trailMid+.19*axis*trailDir*sign-side)*weight;
        double forward=0;
        if(heel!=null&&prone>0){
            // The transverse correction changes the distance to the heel.
            // Reconstruct that distance ALONG the old tunnel, not along the
            // turned shoulders. Otherwise a vertical shin spans both slabs.
            double lateral=side+shift-(across+g*heel.z+axis*f*heel.x);
            double up=point.y-heel.y,length=Skin.length(Skin.SHIN);
            double reach=Math.sqrt(Math.max(0,length*length-up*up-lateral*lateral));
            double current=f*(point.z-heel.z)-axis*g*(point.x-heel.x);
            forward=(trailDir*reach-current)*weight*Stride.ease(prone*1.48f);
        }
        return point.add(axis*(f*shift-g*forward),0,g*shift+f*forward);
    }
    private void lane(int offset,double middle,double radius){
        if(middle-radius<-.16)lanes[offset]=Math.min(lanes[offset],(float)(-middle-radius));
        if(middle+radius>.16)lanes[offset+1]=Math.min(lanes[offset+1],(float)(middle-radius));
    }
    float room(int lane){return lanes[lane];}
    // On a bend the shoulder is still turning when the next palm has to
    // reach down the passage. Remove the outward part of the reach before
    // probing for a tread. Otherwise the wrist can catch the top of the
    // side wall, then skip forward a whole block once it clears.
    private float biasX,biasZ;
    void steerHands(float dt,float crawl){
        float x=0,z=0;
        if(floorFrame&&crawl>0&&lastSample==frame){
            double f=alongX?fx:fz,g=alongX?fz:fx;
            double wall=g>0?(alongX?front:right):-(alongX?back:left);
            float pressure=Stride.ease((float)((1.19-wall)/.55))*
                Stride.ease((float)((Math.abs(f)-.69)/.14))*Stride.ease(crawl*1.6f);
            if(alongX)z=-(float)g*pressure;else x=-(float)g*pressure;
        }
        // The nearest wall can change axes in one frame as the chest
        // crosses its edge. Unwind the reach over the next few frames.
        biasX=Mth.approach(biasX,x,dt*.105f);
        biasZ=Mth.approach(biasZ,z,dt*.105f);
    }
    Vec3 reach(Vec3 palm,float load){
        if(!floorFrame||load<=0||palm.z<=0||biasX==0&&biasZ==0)return palm;
        double amount=palm.z*load;
        return palm.add((fz*biasX-fx*biasZ)*amount,0,(fx*biasX+fz*biasZ)*amount);
    }
    // A corner can turn the head while the pelvis is still between two
    // jambs. Guide the spine down that lane before solving the limbs.
    // Otherwise a grazing hip can push the whole chest out past the lip.
    Vec3 guide(Vec3 point,float low){
        if(!floorFrame||low<=0||railMax-railMin>1.18||railMax-railMin<.76)return point;
        double side=alongX?feet.z-fx*point.x+fz*point.z:feet.x+fz*point.x+fx*point.z;
        double shift=(inset(side,railMin,railMax,.47)-side)*low;
        return alongX?point.add(-fx*shift,0,fz*shift):point.add(fz*shift,0,fx*shift);
    }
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
        if(hand&&y>.27){
            // The top of the bottom block of a solid wall is not a
            // tread. Stop the reach on this side of the face. Keep a
            // real step if the palm and its claws fit above it.
            for(AABB b:nearby){
                if(b.maxY<=feet.y+y+.005||b.minY>=feet.y+y+.32||
                    b.maxX<=x||b.minX>x||b.maxZ<=z||b.minZ>z)continue;
                double dx=x-feet.x,dz=z-feet.z;
                double tx=dx>0?(b.minX-feet.x-.20)/dx:dx<0?(b.maxX-feet.x+.20)/dx:0;
                double tz=dz>0?(b.minZ-feet.z-.20)/dz:dz<0?(b.maxZ-feet.z+.20)/dz:0;
                double along=Mth.clamp(Math.max(tx,tz),0,1);
                x=feet.x+dx*along;z=feet.z+dz*along;
                y=support(x,z,.22);
                break;
            }
        }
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
        if(!floorFrame||b< -3.2||
                (a>=left&&d<=right&&c>=back&&f<=front&&b>=bottom&&e<=top))return Double.NaN;
        // A fully extended heel can cross the nominal span for one frame
        // during yaw. Use the bounds actually queried around the sample
        // before falling back to the separating plane beside the torso.
        if(a< -span||c< -span||d>span||f>span){
            double x=feet.x-sample.x,z=feet.z-sample.z,range=span+CACHE_PAD;
            if(x+a< -range||z+c< -range||x+d>range||z+f>range)return Double.NaN;
        }
        double lift=0;
        for(AABB box:nearby){
            if(box.minX>=feet.x+d||box.maxX<=feet.x+a||box.minZ>=feet.z+f||box.maxZ<=feet.z+c||
                    box.minY>=feet.y+e||box.maxY<=feet.y+b)continue;
            double level=box.maxY-feet.y;
            // The wrist can project into an opening before the collider
            // becomes low. Correct a small floor graze vertically even then.
            if((!canStep&&(level>.005||level-b>.135))||level>1.02||level-b>1.35){
                return Double.NaN;
            }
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
    // Reuse the per-part head bounds across frames.
    private double[] pieces=new double[6*18];
    private int used;
    void beginRigid(){
        used=-1;
        x0=y0=z0=Double.POSITIVE_INFINITY;
        x1=y1=z1=Double.NEGATIVE_INFINITY;
    }
    void beginSkull(){beginRigid();used=0;}
    void include(Matrix4f m,double w,double h,double d){
        double x=(Math.abs(m.m00())*w+Math.abs(m.m10())*h+Math.abs(m.m20())*d)*.5;
        double y=(Math.abs(m.m01())*w+Math.abs(m.m11())*h+Math.abs(m.m21())*d)*.5;
        double z=(Math.abs(m.m02())*w+Math.abs(m.m12())*h+Math.abs(m.m22())*d)*.5;
        x0=Math.min(x0,m.m30()-x);x1=Math.max(x1,m.m30()+x);
        y0=Math.min(y0,m.m31()-y);y1=Math.max(y1,m.m31()+y);
        z0=Math.min(z0,m.m32()-z);z1=Math.max(z1,m.m32()+z);
        if(used>=0){
            if(used==pieces.length)pieces=java.util.Arrays.copyOf(pieces,used*2);
            pieces[used++]=m.m30()-x;pieces[used++]=m.m31()-y;pieces[used++]=m.m32()-z;
            pieces[used++]=m.m30()+x;pieces[used++]=m.m31()+y;pieces[used++]=m.m32()+z;
        }
    }
    // Sample pressure on the authored pose once. Adjacent voxel faces
    // share a response, so a seam cannot double the force or flip its sign.
    private static float edge(double distance){
        float f=(float)Math.clamp(distance/.17,0,1);
        return f*f*(3-2*f);
    }
    private static double deflection(double depth,double reach){
        // No push from a grazing texel. Ease into contact, then run out
        // of neck travel without locking the skull to a point in the world.
        double value=Math.max(0,depth-.025);
        return Math.min(value,reach)*edge(value+.062);
    }
    void headOffset(Vector3f offset){
        double west=0,east=0,up=0,down=0,north=0,south=0;
        double x=feet.x,y=feet.y,z=feet.z;
        for(AABB b:nearby){
            if(!b.intersects(x+x0,y+y0,z+z0,x+x1,y+y1,z+z1))continue;
            // Choose the exposed faces from the body side. Looking across
            // the centre of a thin block must never eject the head through it.
            int sx=x<=b.minX?-1:x>=b.maxX?1:0;
            int sy=y+.42<=b.minY?-1:y+.42>=b.maxY?1:0;
            int sz=z<=b.minZ?-1:z>=b.maxZ?1:0;
            for(int i=0;i<used;i+=6){
                double ax=x+pieces[i],ay=y+pieces[i+1],az=z+pieces[i+2];
                double bx=x+pieces[i+3],by=y+pieces[i+4],bz=z+pieces[i+5];
                if(!b.intersects(ax,ay,az,bx,by,bz))continue;
                double dx=sx<0?bx-b.minX:sx>0?b.maxX-ax:10;
                double dy=sy<0?by-b.minY:sy>0?b.maxY-ay:10;
                double dz=sz<0?bz-b.minZ:sz>0?b.maxZ-az:10;
                double d=Math.min(dx,Math.min(dy,dz));
                double wx=edge(.17+d-dx),wy=edge(.17+d-dy),wz=edge(.17+d-dz);
                double load=1/Math.max(1,wx+wy+wz);
                double px=load*wx*deflection(dx,.11),py=load*wy*deflection(dy,.055),pz=load*wz*deflection(dz,.11);
                if(sx<0)west=Math.max(west,px);else east=Math.max(east,px);
                if(sy<0)down=Math.max(down,py);else up=Math.max(up,py);
                if(sz<0)north=Math.max(north,pz);else south=Math.max(south,pz);
            }
        }
        // A side wall should never duck the entire gait. Limit even a deep
        // collision to a little over one model pixel, less on the vertical.
        offset.set((float)(east-west),(float)(up-down),(float)(south-north));
        float length=offset.length();
        if(length>.11f)offset.mul(.11f/length);
    }
    // A head must slide past a point or tuck under it. Never apply the
    // stair solver here: a grazing chin can otherwise climb an entire block.
    boolean fitHead(Matrix4f m){
        return slideRigid(m,Double.POSITIVE_INFINITY)||fitBox(m);
    }
    private double slideX,slideY,slideZ;
    private boolean slideRigid(Matrix4f m,double limit){
        if(!slide(x0,y0,z0,x1,y1,z1,limit))return false;
        m.translateLocal((float)slideX,(float)slideY,(float)slideZ);
        if(VERIFY)verify(new AABB(x0+slideX,y0+slideY,z0+slideZ,x1+slideX,y1+slideY,z1+slideZ));
        return true;
    }
    // A long shin can graze the roof AND floor of the previous opening.
    // Try small local corrections in all three axes, never a push into
    // the space around the torso just because the limb is behind a wall.
    private boolean slide(double x0,double y0,double z0,double x1,double y1,double z1,double limit){
        double x=0,y=0,z=0;
        for(int pass=0;pass<5;pass++){
            if(x*x+y*y+z*z>limit*limit)return false;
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
                slideX=x;slideY=y;slideZ=z;
                return true;
            }
        }
        return false;
    }
    boolean fitRigid(Matrix4f m){
        double lift=tread(x0,y0,z0,x1,y1,z1);
        if(Double.isFinite(lift)){
            m.m31(m.m31()+(float)lift);
            if(VERIFY)verify(new AABB(x0,y0+lift,z0,x1,y1+lift,z1));
            return true;
        }
        if(floorFrame&&y0>-.35&&(y1<=2.4||reaching)&&beyondCorner(x0,z0,x1,z1)&&slideRigid(m,.29))return true;
        return fitBox(m);
    }
    private boolean beyondCorner(double a,double c,double d,double f){
        return a<left-.10||d>right+.10||c<back-.10||f>front+.10;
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
        double spare=Math.max(0,h.pendingWidth()-GameAccess.width(size))*.5;
        AABB body=size.makeBoundingBox(pos).deflate(.001);
        if(spare>0){
            Vec3 room=escape(h,pos,wall,target,body.inflate(spare,0,spare));
            if(room!=pos)return room;
        }
        return escape(h,pos,wall,target,body);
    }
    private Vec3 escape(Hunter h,Vec3 pos,AABB wall,Vec3 target,AABB body){
        Vec3 delta=target.subtract(pos);
        if(delta.lengthSqr()<=36&&GameAccess.clear(h.level(),h,body.move(delta)))return target;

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
            if(value<score&&GameAccess.clear(h.level(),h,body.move(dx,0,dz))){
                best=pos.add(dx,0,dz);
                score=value;
            }
        }
        return best;
    }
    private static final double CACHE_PAD=.56;
    Vec3 prepare(Hunter h,Vec3 pos,Quaternionf rotation){
        return prepare(h,pos,rotation,true);
    }
    private Vec3 prepare(Hunter h,Vec3 pos,Quaternionf rotation,boolean correct){
        turn=rotation;feet=pos;mantling=h.mantleAge()>=0;reaching=false;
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
            double range=span+CACHE_PAD;
            var region=new AABB(-range,-3.84,-range,range,4.96,range).move(pos);

            for(var shape:h.level().getBlockCollisions(h,region)){
                if(!shape.isEmpty())shape.forAllBoxes((a,b,c,d,e,f)->nearby.add(new AABB(a,b,c,d,e,f)));
            }
            Vec3 center=pos.add(0,.42,0);
            nearby.sort(Comparator.comparingDouble(b->b.distanceToSqr(center)));
        }

        left=back=-span;right=front=span;bottom=-3.20;top=4.36;
        double shoulder=h.getBbWidth()*.5-.02;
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
            double side=Math.max(dx,dz);
            boolean beside=floorFrame&&y0>.05&&(side>=shoulder||side>0&&y0<h.getBbHeight()-.02);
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
        if(floorFrame&&beyondCorner(temp.x-margin,temp.z-margin,temp.x+margin,temp.z+margin)&&
                slide(temp.x-margin,temp.y+.5-margin,temp.z-margin,temp.x+margin,temp.y+.5+margin,temp.z+margin,.29)){
            temp.set((float)slideX,(float)slideY,(float)slideZ);
            turn.transformInverse(temp);
            return local.add(temp.x,temp.y,temp.z);
        }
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
