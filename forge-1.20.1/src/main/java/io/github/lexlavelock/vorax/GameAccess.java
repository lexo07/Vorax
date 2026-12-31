package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.ForgeEventFactory;

/** Entity collisions must not block the last step of a grab or a bite. */
final class GameAccess {
    static void disableShield(ServerPlayer p){p.disableShield(true);}
    static net.minecraft.sounds.SoundEvent impact(boolean last){
        return last?net.minecraft.sounds.SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR:net.minecraft.sounds.SoundEvents.ZOMBIE_ATTACK_IRON_DOOR;
    }
    static boolean clear(Level level,Entity entity,AABB bounds){
        return !level.getBlockCollisions(entity,bounds).iterator().hasNext();
    }
    static boolean canReach(ServerPlayer p,BlockPos pos){return p.canReach(pos,1);}
    static boolean canGrief(Level level,Hunter h){return ForgeEventFactory.getMobGriefingEvent(level,h);}
    static boolean mayBreak(Hunter h,BlockPos pos,BlockState state){return ForgeEventFactory.onEntityDestroyBlock(h,pos,state);}
    static EntityDimensions size(float w,float h,float eye){return EntityDimensions.scalable(w,h);}
    static float width(EntityDimensions d){return d.width;}
    static float height(EntityDimensions d){return d.height;}
}
