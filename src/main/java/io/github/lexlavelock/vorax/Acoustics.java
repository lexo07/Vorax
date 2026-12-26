package io.github.lexlavelock.vorax;

import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Server-side propagation for one recorded sound. No room scan or client data. */
final class Acoustics {
    private Acoustics(){}

    private static BlockHitResult trace(Hunter h,Vec3 from,Vec3 to){
        return h.level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,h));
    }

    private static boolean around(Hunter h,Vec3 a,Vec3 turn,Vec3 b,double range){
        return a.distanceTo(turn)+turn.distanceTo(b)+3<=range&&
            Encounter.clear(h.level(),a,turn,h)&&Encounter.clear(h.level(),turn,b,h);
    }

    static boolean reaches(Hunter h,Encounter.Noise sound){
        Vec3 b=sound.point();
        double range=sound.range();
        double distance=h.position().distanceToSqr(b);
        if(distance>range*range)return false;
        // A local impact travels through stone. The event gives us the
        // block, never the player's position. Beyond this radius the cave
        // still matters, as it always does for footsteps and other sounds.
        if(sound.edit()&&distance<=24*24)return true;
        // Probe at passage height too. An upright hunter can hear down a low tunnel.
        Vec3 a=h.position().add(0,Math.min(.65,h.getEyeHeight()),0);
        BlockHitResult hit=trace(h,a,b);
        if(hit.getType()==HitResult.Type.MISS||Encounter.clear(h.level(),h.getEyePosition(),b,h))return true;
        double d=a.distanceTo(b);
        // Charge for the entire span between the first and last obstruction.
        // Two rays suffice even through a sealed shaft. Only a pick breaking
        // stone carries through more than a single wall.
        if(range>=30&&range!=Encounter.WALK_RANGE&&d<=range*.52){
            BlockHitResult back=trace(h,b,a);
            if(back.getType()==HitResult.Type.BLOCK){
                if(hit.getBlockPos().equals(back.getBlockPos()))return true;
                if(sound.digging()&&d+8*hit.getLocation().distanceTo(back.getLocation())<=range)return true;
            }
        }
        if(d+3>range)return false;
        // Test both possible elbows of an L-shaped passage, then openings
        // on either side of the first obstruction for diagonal approaches.
        double y=(a.y+b.y)*.5;
        if(around(h,a,new Vec3(a.x,y,b.z),b,range)||around(h,a,new Vec3(b.x,y,a.z),b,range))return true;
        Vec3 side=new Vec3(a.z-b.z,0,b.x-a.x).normalize();
        Vec3 corner=hit.getLocation().add(a.subtract(b).normalize().scale(.28));
        for(int i=1;i<=3;i+=2){
            Vec3 offset=side.scale(i+.25);
            if(around(h,a,corner.add(offset),b,range)||around(h,a,corner.subtract(offset),b,range))return true;
        }
        // Footsteps and impacts can carry through several connected turns. Reuse
        // the dry passage graph only after the inexpensive rays failed.
        if(range<27||d>range*.82)return false;
        var map=new Surface(h.level());
        var end=net.minecraft.core.BlockPos.containing(b);
        if(!map.open(end))return false;
        BlockHitResult floor=trace(h,b,b.add(0,-2,0));
        if(floor.getType()==HitResult.Type.BLOCK)
            end=net.minecraft.core.BlockPos.containing(floor.getLocation().add(0,.01,0));
        var route=map.find(h.blockPosition(),end,false,sound.digging()?136:range<=Encounter.WALK_RANGE?72:112);
        return route.reached()&&route.cost()+4<=range;
    }
}
