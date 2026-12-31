package io.github.lexlavelock.vorax;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

/** Non-living, non-interactive evidence. Never occupies a block or ticks AI. */
public final class Remains extends RemainsBase {
    private static final EntityDataAccessor<Long> BORN=SynchedEntityData.defineId(Remains.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> SOURCE=SynchedEntityData.defineId(Remains.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> RISE=SynchedEntityData.defineId(Remains.class,EntityDataSerializers.FLOAT);
    static final int LIFE=2400;
    public Remains(EntityType<? extends Remains> type,Level level){super(type,level);}
    @Override void fields(HunterBase.Fields b){b.define(BORN,0L);b.define(SOURCE,-1);b.define(RISE,0f);}
    protected void addAdditionalSaveData(CompoundTag tag){tag.putLong("Born",entityData.get(BORN));}
    protected void readAdditionalSaveData(CompoundTag tag){entityData.set(BORN,tag.getLong("Born"));}
    public long age(){return level().getGameTime()-entityData.get(BORN);}
    public float rise(){return entityData.get(RISE);}
    public int source(){return entityData.get(SOURCE);}
    public boolean isPushedByFluid(){return false;}
    public boolean isIgnoringBlockTriggers(){return true;}
    public AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(.86,2.7,.86);}
    private boolean fits(){
        boolean x=getDirection().getAxis()==Direction.Axis.X;
        AABB volume=AABB.ofSize(position().add(0,.165,0),x?1.66:1.28,.327,x?1.28:1.66);
        if(!level().hasChunksAt(BlockPos.containing(volume.minX,volume.minY,volume.minZ),
                BlockPos.containing(volume.maxX,volume.maxY,volume.maxZ))||
            !GameAccess.clear(level(),this,volume)||level().containsAnyLiquid(volume))return false;
        for(int i=-1;i<=1;i++){
            BlockPos below=BlockPos.containing(position().relative(getDirection(),.62*i)).below();
            if(!level().getBlockState(below).isFaceSturdy(level(),below,Direction.UP))return false;
        }
        return true;
    }
    static Remains plan(ServerLevel l,Hunter h,Zombie z,double floor){
        Remains body=Vorax.REMAINS.get().create(l);
        if(body==null)return null;
        Direction away=Direction.fromYRot(h.getYRot());
        for(int offset:new int[]{0,1,3,2}){
            Direction dir=Direction.from2DDataValue((away.get2DDataValue()+offset)%4);
            Vec3 center=z.position().relative(dir,.48);
            body.moveTo(center.x,floor+.003,center.z,dir.toYRot(),0);
            if(!body.fits())continue;
            body.getEntityData().set(BORN,l.getGameTime());
            body.getEntityData().set(RISE,(float)(z.getY()-floor));
            body.getEntityData().set(SOURCE,z.getId());
            return body;
        }
        return null;
    }
    static java.util.function.Consumer<Remains> clientTick;
    @Override public void tick(){
        super.tick();
        if(level().isClientSide&&clientTick!=null&&tickCount<=12)clientTick.accept(this);
        if(!level().isClientSide&&(age()<0||age()>=LIFE||tickCount%20==0&&!fits()))discard();
    }
}
