package io.github.lexlavelock.vorax;

import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.util.Mth;

/** 1.20 stores eye height outside the collision box and interpolates inline in aiStep. */
abstract class HunterBase extends Monster {
    HunterBase(EntityType<? extends Hunter> type,Level level){super(type,level);}
    interface Fields { <T> void define(EntityDataAccessor<T> key,T value); }
    abstract void fields(Fields data);
    @Override protected void defineSynchedData(){
        super.defineSynchedData();
        fields(entityData::define);
    }
    protected abstract EntityDimensions getDefaultDimensions(Pose pose);
    @Override public EntityDimensions getDimensions(Pose pose){return getDefaultDimensions(pose);}
    @Override protected float getStandingEyeHeight(Pose pose,EntityDimensions dimensions){
        return Hunter.eyeHeightFor(dimensions);
    }

    public double lerpTargetX(){return lerpSteps>0?lerpX:getX();}
    public double lerpTargetY(){return lerpSteps>0?lerpY:getY();}
    public double lerpTargetZ(){return lerpSteps>0?lerpZ:getZ();}
    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps,boolean teleport){
        lerpTo(x,y,z,yaw,pitch,steps);
    }
    public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps){
        super.lerpTo(x,y,z,yaw,pitch,steps,false);
    }
    @Override public void aiStep(){
        if(!level().isClientSide||lerpSteps<=0||isControlledByLocalInstance()){
            super.aiStep();return;
        }
        // Run the shared corner and ledge correction exactly once per network step.
        int steps=lerpSteps;
        lerpPositionAndRotationStep(steps,lerpX,lerpY,lerpZ,lerpYRot,lerpXRot);
        lerpSteps=0;
        super.aiStep();
        lerpSteps=steps-1;
    }
    protected void lerpPositionAndRotationStep(int steps,double x,double y,double z,double yaw,double pitch){
        double t=1.0/steps;
        setPos(Mth.lerp(t,getX(),x),Mth.lerp(t,getY(),y),Mth.lerp(t,getZ(),z));
        setRot((float)(getYRot()+Mth.wrapDegrees(yaw-getYRot())*t),(float)Mth.lerp(t,getXRot(),pitch));
    }
}
