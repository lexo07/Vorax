package io.github.lexlavelock.vorax;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * A few impressions that survive a hunt. Keep positions, times of footsteps
 * and the current hunt's guesses out of the player's save entirely.
 */
final class EncounterHistory {
    enum Lesson { HID, STOPPED, FOLLOWED, ESCAPED, RETURNED }
    private static final String KEY="vorax:encounters";
    private static final long FADE=4*24000L;
    private static final Lesson[] LESSONS=Lesson.values();
    private final int[] previous=new int[LESSONS.length];
    private int recorded;
    private boolean active;

    // Read once per quarry. A new observation is for a future encounter.
    void start(ServerPlayer player){
        if(!Encounter.eligible(player))return;
        var root=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var data=root.getCompound(KEY);
        long now=player.level().getGameTime();
        for(Lesson lesson:LESSONS)previous[lesson.ordinal()]=strength(data,lesson,now);
        active=true;
    }

    // Age the lessons independently. Repeatedly following a feint must
    // not refresh an old memory of a barricade or a matched footfall.
    static int strength(CompoundTag data,Lesson lesson,long now){
        if(!data.contains(lesson.name()))return 0;
        var fact=data.getCompound(lesson.name());
        long then=fact.getLong("Time");
        if(then<0||then>now||now-then>=3*FADE)return 0;
        return Math.max(0,Math.min(3,fact.getByte("Count"))-(int)((now-then)/FADE));
    }

    static void update(CompoundTag data,Lesson lesson,long now,boolean spend){
        if(spend){
            data.remove(lesson.name());return;
        }
        int next=Math.min(3,strength(data,lesson,now)+1);
        var fact=new CompoundTag();
        fact.putByte("Count",(byte)next);
        fact.putLong("Time",now);
        data.put(lesson.name(),fact);
    }

    int strength(Lesson lesson){return previous[lesson.ordinal()];}

    void learn(ServerPlayer player,Lesson lesson){save(player,lesson,false);}
    void spend(ServerPlayer player,Lesson lesson){save(player,lesson,true);}

    private void save(ServerPlayer player,Lesson lesson,boolean spend){
        int bit=1<<lesson.ordinal();
        if(!active||(recorded&bit)!=0||!Encounter.eligible(player))return;
        recorded|=bit;
        var root=player.getPersistentData();
        var saved=root.getCompound(Player.PERSISTED_NBT_TAG);
        var data=saved.getCompound(KEY);
        update(data,lesson,player.level().getGameTime(),spend);
        saved.put(KEY,data);
        root.put(Player.PERSISTED_NBT_TAG,saved);
        if(spend)previous[lesson.ordinal()]=0;
    }
}
