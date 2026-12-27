package io.github.lexlavelock.vorax;

import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A visual impulse, independent of attack timing, knockback and the hurt sound. */
final class HitReaction {
    final LodgedArrows arrows=new LodgedArrows();
    private int endTick=-1;
    private float started=-100,strength;
    float lateral,forward,twist,ribs,hips,head,hands;

    private void start(Hunter h,Skin.Motion m,float t){
        var source=h.getLastDamageSource();
        if(source==null||source.is(DamageTypeTags.NO_IMPACT))return;
        var direct=source.getDirectEntity();
        boolean shot=direct instanceof Projectile||source.is(DamageTypeTags.IS_PROJECTILE);
        var attacker=source.getEntity();
        Vec3 origin=attacker!=null?attacker.getEyePosition():source.getSourcePosition();
        // Fire, poison and suffocation have no incoming blow to recoil from.
        if(origin==null&&!shot)return;
        Vec3 incoming=direct instanceof Projectile p?p.getDeltaMovement().normalize():Vec3.ZERO;
        if(incoming.lengthSqr()<.01&&origin!=null)
            incoming=h.getBoundingBox().getCenter().subtract(origin).normalize();
        if(incoming.lengthSqr()<.01)incoming=h.getLookAngle().reverse();
        Vector3f local=m.rotation.transformInverse(incoming.toVector3f());
        lateral=local.x;
        forward=local.z;
        float side=lateral;
        if(direct instanceof AbstractArrow arrow&&!(arrow instanceof ThrownTrident)&&arrow.getPierceLevel()==0){
            Vec3 relative=arrow.position().subtract(m.pos);
            arrows.hit(arrow,relative,incoming,t);
            // Use the moment about the spine, so a left shoulder shot
            // and a right shoulder shot turn the ribs opposite ways.
            Vector3f line=m.rotation.transformInverse(relative.toVector3f());
            side+=2.3f*(line.z*lateral-line.x*forward);
        }
        if(Math.abs(side)<.22f)side=((h.getId()+h.tickCount)&1)==0?.53f:-.53f;
        twist=Mth.clamp(side,-1,1);
        strength=shot?1.0f:.84f;
        // A packet handled immediately before a client tick arrives at
        // the first visible frame with one tick already spent. Start the
        // motion here, but don't replay old hits when returning to view.
        int elapsed=h.hurtDuration-h.hurtTime;
        started=t-(elapsed<=1?Math.min(.25f,m.dt*.5f):elapsed);
    }
    private static float kick(float age){
        if(age<=0||age>=10)return 0;
        return Stride.ease(age/2.05f)*Stride.ease((6.4f-age)/4.35f)
            -.18f*Stride.ease((age-4.9f)/2)*Stride.ease((10-age)/3.1f);
    }
    void update(Hunter h,Skin.Motion m,float t){
        // hurtTime counts down once per tick. The sum is constant across
        // render passes, including paused frames and shader shadow passes.
        if(h.hurtTime>0&&endTick!=h.tickCount+h.hurtTime){
            endTick=h.tickCount+h.hurtTime;
            start(h,m,t);
        }
        float age=t-started;
        float weight=strength*(1-.67f*Math.max(m.slot,Math.max(m.low,m.brace)))
            *(1-.75f*Math.max(m.climb.weight,m.climb.wall))
            *(1-.8f*Math.max(m.leaping,Math.max(m.bite,m.feeding)));
        if(m.action==Hunter.HOLD||m.action==Hunter.RELEASE)weight*=.23f;
        ribs=weight*kick(age);
        hips=weight*kick(age-.75f);
        head=weight*kick(age-.47f);
        hands=weight*kick(age-1.05f);
    }
}
