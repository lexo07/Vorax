package io.github.lexlavelock.vorax;

import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;

/** Version-specific hooks for entity data, collision size and network interpolation. */
abstract class HunterBase extends Monster {
    HunterBase(EntityType<? extends Hunter> type,Level level){super(type,level);}
    interface Fields { <T> void define(EntityDataAccessor<T> key,T value); }
    abstract void fields(Fields data);
    @Override protected void defineSynchedData(SynchedEntityData.Builder b){
        super.defineSynchedData(b);
        fields(b::define);
    }
}
