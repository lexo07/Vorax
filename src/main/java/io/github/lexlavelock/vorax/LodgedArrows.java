package io.github.lexlavelock.vorax;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** Vanilla owns the arrow count and expiry. The rig owns the points of entry. */
final class LodgedArrows {
    private record Shot(Vec3 point,Vec3 direction,boolean spectral,int color,float time){}
    private Shot pending;
    private final ArrayDeque<Pin> pins=new ArrayDeque<>();
    private static final int MAX_DRAWN=24;
    private int count;

    void hit(AbstractArrow arrow,Vec3 at,Vec3 travel,float time){
        pending=new Shot(at,travel,arrow instanceof SpectralArrow,
            arrow instanceof Arrow a?a.getColor():-1,time);
    }

    // Cast once, in the final oriented boxes. An arrow can hit the larger
    // vanilla hitbox between limbs. In that case seat it on the nearest
    // surface along its line of flight instead of leaving it in empty air.
    private static Pin bind(Rig rig,Shot shot){
        Rig.Box[] parts={rig.chest,rig.hips,rig.skull,rig.neck,rig.jaw,
            rig.upper[0],rig.upper[1],rig.fore[0],rig.fore[1],rig.palm[0],rig.palm[1],
            rig.thigh[0],rig.thigh[1],rig.shin[0],rig.shin[1],rig.foot[0],rig.foot[1]};
        Vector3f origin=shot.point.toVector3f(),travel=shot.direction.toVector3f().normalize();
        origin.fma(-origin.dot(travel)-6,travel);
        Matrix4f inverse=new Matrix4f();
        Vector2f range=new Vector2f();
        Vector3f p=new Vector3f(),d=new Vector3f(),point=new Vector3f(),axis=new Vector3f();
        Rig.Box bone=null;
        float first=Float.MAX_VALUE,nearest=Float.MAX_VALUE;
        for(var box:parts){
            box.pose.invertAffine(inverse);
            inverse.transformPosition(origin,p);
            inverse.transformDirection(travel,d);
            float x=box.x,y=box.y,z=box.z;
            if(Intersectionf.intersectRayAab(p.x,p.y,p.z,d.x,d.y,d.z,-x,-y,-z,x,y,z,range)){
                if(range.x>=first)continue;
                first=range.x;
                point.set(p).fma(first,d);
            }else{
                if(first<Float.MAX_VALUE)continue;
                p.fma(-p.dot(d),d);
                float miss=p.distanceSquared(Mth.clamp(p.x,-x,x),Mth.clamp(p.y,-y,y),Mth.clamp(p.z,-z,z));
                if(miss>=nearest)continue;
                nearest=miss;
                // Slide the line just inside this box, then backtrack
                // to its entry face. Keep the original flight direction.
                p.set(Mth.clamp(p.x,-.86f*x,.86f*x),Mth.clamp(p.y,-.86f*y,.86f*y),Mth.clamp(p.z,-.86f*z,.86f*z));
                Intersectionf.intersectRayAab(p.x,p.y,p.z,-d.x,-d.y,-d.z,-x,-y,-z,x,y,z,range);
                point.set(p).fma(-range.y,d);
            }
            axis.set(d);
            bone=box;
        }
        return new Pin(bone,point,axis,shot);
    }

    // A client can start tracking a hunter with arrows already in it.
    // Reconstruct these once from the UUID, with no invented fresh impact.
    private static Pin existing(Hunter h,Rig rig,int index){
        long seed=h.getUUID().getLeastSignificantBits()+index*0x9E3779B97F4A7C15L;
        Rig.Box bone=switch(index%5){
            case 1->rig.upper[0];case 2->rig.hips;case 3->rig.upper[1];default->rig.chest;
        };
        float x=((seed>>>8&255)/127.5f-1)*.79f,y=((seed>>>20&255)/127.5f-1)*.73f;
        float side=seed<0?-1:1;
        return new Pin(bone,new Vector3f(x*bone.x,y*bone.y,side*bone.z),
            new Vector3f(-x*.36f,-y*.25f,-side).normalize(),null);
    }

    void draw(Hunter h,Rig rig,float t,PoseStack stack,MultiBufferSource buffers,int light,EntityRenderDispatcher dispatcher){
        int next=Math.max(0,h.getArrowCount());
        if(pending!=null&&t-pending.time>5)pending=null;
        if(next!=count){
            // Vanilla sheds the oldest shaft first. Above the display cap
            // those older shafts have already fallen out of this queue.
            while(pins.size()>next)pins.removeFirst();
            for(int i=Math.max(count,next-MAX_DRAWN);i<next;i++){
                if(pins.size()==MAX_DRAWN)pins.removeFirst();
                boolean fresh=i==next-1&&pending!=null;
                pins.addLast(fresh?bind(rig,pending):existing(h,rig,i));
                if(fresh)pending=null;
            }
            count=next;
        }
        if(pins.isEmpty())return;
        for(Pin pin:pins)pin.draw(h,t,stack,buffers,light,dispatcher);
    }

    private static final class Pin {
        final Rig.Box bone;
        final Vector3f point;
        final Quaternionf angle;
        final float since;
        final boolean spectral;
        final int color;
        // Don't pin the client world via Skin's weak-keyed pose cache.
        WeakReference<AbstractArrow> display=new WeakReference<>(null);
        Pin(Rig.Box bone,Vector3f point,Vector3f axis,Shot shot){
            this.bone=bone;
            this.point=point;
            angle=new Quaternionf().rotationTo(0,0,1,axis.x,axis.y,axis.z);
            since=shot==null?-100:shot.time;
            spectral=shot!=null&&shot.spectral;
            color=shot==null?-1:shot.color;
        }
        void draw(Hunter h,float t,PoseStack stack,MultiBufferSource buffers,int light,EntityRenderDispatcher dispatcher){
            AbstractArrow arrow=display.get();
            if(arrow==null){
                if(spectral)arrow=new SpectralArrow(EntityType.SPECTRAL_ARROW,h.level());
                else if(color>0)arrow=new Arrow(EntityType.ARROW,h.level()){
                    @Override public int getColor(){return color;}
                };
                else arrow=new Arrow(EntityType.ARROW,h.level());
                display=new WeakReference<>(arrow);
            }
            stack.pushPose();
            MeshAccess.apply(stack,bone.pose);
            stack.translate(point.x,point.y,point.z);
            stack.mulPose(angle);
            float age=t-since;
            if(age>=0&&age<5){
                float fade=1-age/5;
                stack.mulPose(com.mojang.math.Axis.XP.rotation(.096f*Mth.sin(age*4.7f)*fade*fade));
            }
            dispatcher.getRenderer(arrow).render(arrow,0,0,stack,buffers,light);
            stack.popPose();
        }
    }
}
