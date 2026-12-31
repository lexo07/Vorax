package io.github.lexlavelock.vorax;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One small fall of stone from a loaded hand. Never a ground footstep. */
final class CeilingDust extends TerrainParticle {
    private CeilingDust(ClientLevel level,BlockPos ceiling,BlockState state,Vec3 origin,int index){
        super(level,origin.x,origin.y,origin.z,0,0,0,state,ceiling);
        // Use the actual rock for the heavy fragments and a paler mineral
        // face for fresh fractures and powder. All use the local cave light.
        boolean chip=index%3!=2;
        updateSprite(!chip?Blocks.CALCITE.defaultBlockState():
            index%3==1?Blocks.ANDESITE.defaultBlockState():state,ceiling);
        gravity=chip?.68f+.25f*random.nextFloat():.28f+.19f*random.nextFloat();
        friction=chip?.984f:.965f;
        quadSize=(chip?.102f:.068f)+random.nextFloat()*(chip?.048f:.030f);
        setSize(.095f,.095f);
        setParticleSpeed((random.nextFloat()-.5)*.090,-(chip?.083:.018),(random.nextFloat()-.5)*.090);
        float tint=index%3==0?.66f+random.nextFloat()*.22f:1f;
        setColor(tint,tint,tint);
        // A slow grain can take over two seconds to drop through a high room.
        lifetime=78;
    }
    @Override public void tick(){
        super.tick();
        if(onGround)remove();
    }
    static boolean fromHold(Hunter h){
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null||!h.isAlive()||h.isSilent()||mc.options.particles().get()==ParticleStatus.MINIMAL)return false;
        // Re-check support before releasing anything. Use the near lip of
        // the loaded block, never the air in front of the claws.
        Vec3 at=h.position().add(0,.31,0);
        Vec3 toward=mc.player.getEyePosition().subtract(at).multiply(1,0,1);
        if(toward.horizontalDistanceSqr()>8.4*8.4||!inFront(at.add(0,.68,0).subtract(mc.player.getEyePosition()),mc.player.getLookAngle()))return false;
        var hit=mc.level.clip(new ClipContext(at,at.add(0,1.04,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,h));
        if(hit.getType()!=HitResult.Type.BLOCK||hit.getDirection()!=Direction.DOWN)return false;
        BlockPos block=hit.getBlockPos();
        Vec3 contact=hit.getLocation().add(toward.normalize().scale(.35));
        return shed(h,block,mc.level.getBlockState(block),contact);
    }
    static boolean shed(Hunter h,BlockPos ceiling,BlockState state,Vec3 at){
        var mc=Minecraft.getInstance();
        var player=mc.player;var level=mc.level;
        if(player==null||level==null||h.level()!=level||mc.options.particles().get()==ParticleStatus.MINIMAL||
           !state.is(BlockTags.BASE_STONE_OVERWORLD)&&!state.is(Blocks.DRIPSTONE_BLOCK)&&!state.is(Blocks.GRAVEL))return false;
        Vec3 contact=new Vec3(Math.clamp(at.x,ceiling.getX()+.08,ceiling.getX()+.92),at.y,
            Math.clamp(at.z,ceiling.getZ()+.08,ceiling.getZ()+.92));
        Vec3 eye=player.getEyePosition(),offset=contact.subtract(eye);
        if(!inFront(offset,player.getLookAngle()))return false;
        // A shelf underneath, a closed wall or a different cave overhead
        // would hide the whole fall. Probe only on an eligible hand contact.
        Vec3 start=contact.add(0,-.09,0),low=start.with(Direction.Axis.Y,eye.y-.22);
        if(level.clip(new ClipContext(start,low,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,h)).getType()!=HitResult.Type.MISS||
           !Encounter.clear(level,eye,low,h))return false;
        int count=mc.options.particles().get()==ParticleStatus.DECREASED?5:9;
        var rand=h.getRandom();
        for(int i=0;i<count;i++){
            double x=Math.clamp(start.x+(rand.nextFloat()-.5)*.42,ceiling.getX()+.08,ceiling.getX()+.92);
            double z=Math.clamp(start.z+(rand.nextFloat()-.5)*.42,ceiling.getZ()+.08,ceiling.getZ()+.92);
            var pos=new Vec3(x,start.y-.13*rand.nextFloat(),z);
            mc.particleEngine.add(new CeilingDust(level,ceiling,state,pos,i));
        }
        return true;
    }
    static boolean inFront(Vec3 offset,Vec3 look){
        if(offset.y<1.55||offset.y>12)return false;
        if(offset.horizontalDistanceSqr()<=1.45*1.45)return true;
        if(offset.horizontalDistanceSqr()>9*9)return false;
        double ahead=offset.x*look.x+offset.z*look.z;
        return ahead>0&&ahead*ahead>.57*offset.horizontalDistanceSqr()*look.horizontalDistanceSqr();
    }
}
