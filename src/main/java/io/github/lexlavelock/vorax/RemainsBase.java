package io.github.lexlavelock.vorax;

import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;

abstract class RemainsBase extends Entity {
    RemainsBase(EntityType<? extends Remains> type,Level level){super(type,level);}
    abstract void fields(HunterBase.Fields data);
    @Override protected void defineSynchedData(SynchedEntityData.Builder b){fields(b::define);}
}
