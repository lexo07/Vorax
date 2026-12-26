package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Ground support, not the presence of a splash, distinguishes a ford from a pool. */
final class Wading {
    private Wading(){}

    static boolean allowed(Level l,BlockPos at,BlockState state){
        var fluid=state.getFluidState();
        if(fluid.isEmpty())return true;
        if(!fluid.is(FluidTags.WATER)||state.is(Blocks.BUBBLE_COLUMN))return false;
        BlockPos above=at.above();
        if(!l.getFluidState(above).isEmpty())return false;
        if(!state.getCollisionShape(l,at).isEmpty())return Surface.tread(l,at)>0;
        BlockPos support=at.below();
        var floor=l.getBlockState(support);
        if(floor.is(Blocks.MAGMA_BLOCK)||floor.is(Blocks.CACTUS)||floor.is(Blocks.CAMPFIRE)||
            floor.is(Blocks.SOUL_CAMPFIRE)||floor.is(Blocks.POWDER_SNOW))return false;
        double tread=Surface.tread(l,support);
        // Use the real fluid level for flowing water and half-height treads.
        return tread>0&&fluid.getHeight(l,at)<=tread+.001&&
            l.getBlockState(above).getCollisionShape(l,above).isEmpty();
    }

    static boolean swimming(Entity target){
        if(!target.isInWater())return false;
        var l=target.level();
        BlockPos at=target.blockPosition();
        var state=l.getBlockState(at);
        if(!state.getFluidState().isEmpty())return !allowed(l,at,state);
        // A swimmer briefly bobs above the fluid surface. A wader at
        // the dry lip or on a submerged stair still has a place to stand.
        BlockPos below=at.below();
        return !target.onGround()&&!allowed(l,below,l.getBlockState(below));
    }

    // Most sweeps never touch liquid. Only inspect individual columns
    // on a positive hit, and never modify a fluid or load a distant chunk.
    static boolean blocked(Level l,AABB box){
        if(!l.containsAnyLiquid(box))return false;
        for(BlockPos p:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX-1e-7,box.maxY-1e-7,box.maxZ-1e-7))){
            if(!l.hasChunkAt(p))return true;
            var state=l.getBlockState(p);
            if(!state.getFluidState().isEmpty()&&p.getY()+state.getFluidState().getHeight(l,p)>box.minY+.0001&&
                    !allowed(l,p,state))return true;
        }
        return false;
    }
}
