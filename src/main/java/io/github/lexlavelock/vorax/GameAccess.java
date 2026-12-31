package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;

/** Loader differences in block-only collisions, reach and protection events. */
final class GameAccess {
    static void disableShield(ServerPlayer p){p.disableShield();}
    static net.minecraft.sounds.SoundEvent impact(boolean last){
        return last?net.minecraft.sounds.SoundEvents.MACE_SMASH_GROUND_HEAVY:net.minecraft.sounds.SoundEvents.MACE_SMASH_GROUND;
    }
    static boolean clear(Level level,Entity entity,AABB bounds){return level.noBlockCollision(entity,bounds);}
    static boolean canReach(ServerPlayer p,BlockPos pos){return p.canInteractWithBlock(pos,1);}
    static boolean canGrief(Level level,Hunter h){return EventHooks.canEntityGrief(level,h);}
    static boolean mayBreak(Hunter h,BlockPos pos,BlockState state){return EventHooks.onEntityDestroyBlock(h,pos,state);}
    static EntityDimensions size(float w,float h,float eye){return EntityDimensions.scalable(w,h).withEyeHeight(eye);}
    static float width(EntityDimensions d){return d.width();}
    static float height(EntityDimensions d){return d.height();}
}
