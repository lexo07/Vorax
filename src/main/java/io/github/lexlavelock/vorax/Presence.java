package io.github.lexlavelock.vorax;

import java.lang.reflect.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** Client-only optional bridge. Resolve the material at the contacting limb,
 * including walls and roofs, instead of asking for a block below the feet. */
final class Presence {
    private static Adapter adapter;
    private static boolean checked;
    static boolean play(Hunter h,BlockPos pos,BlockState state,boolean run,boolean land,boolean climb,boolean hand){
        try{
            if(!checked){
                checked=true;
                if(ModList.get().isLoaded("presencefootsteps"))adapter=new Adapter();
            }
            return adapter!=null&&adapter.play(h,pos,state,run,land,climb,hand);
        }catch(ReflectiveOperationException|LinkageError|RuntimeException e){
            adapter=null;
            System.getLogger("Vorax").log(System.Logger.Level.WARNING,"Using block sounds. Presence Footsteps API unavailable",e);
            return false;
        }
    }
    static final class Adapter {
        private static Class<?> type(String suffix)throws ClassNotFoundException{
            return Class.forName("eu.ha3.presencefootsteps."+suffix);
        }
        final Field engine;
        final Object pf,substrate,foot,palm,impact,walking,running,landing,climbing;
        final Method enabled,isolate,library,get,emitter,play;
        final Constructor<?> pool;
        Adapter()throws ReflectiveOperationException{
            var main=type("PresenceFootsteps");
            pf=main.getMethod("getInstance").invoke(null);engine=main.getField("engine");
            var sound=type("sound.SoundEngine");var assoc=type("world.AssociationPool");
            var key=type("world.SoundsKey");var event=type("sound.State");var opts=type("sound.Options");
            enabled=sound.getMethod("isEnabledFor",Entity.class);isolate=sound.getMethod("getIsolator");
            pool=assoc.getConstructor(LivingEntity.class,sound);
            get=assoc.getMethod("get",BlockPos.class,BlockState.class,String.class);
            substrate=type("world.Substrates").getField("DEFAULT").get(null);
            emitter=key.getMethod("isEmitter");
            library=type("sound.Isolator").getMethod("acoustics");
            play=type("sound.acoustics.AcousticLibrary").getMethod("playAcoustic",LivingEntity.class,key,event,opts);
            var modifier=opts.getMethod("singular",String.class,float.class);
            // PF also applies an entity-size factor. Preserve its variation
            // above the engine's 0.5 pitch floor on the tall rig.
            foot=modifier.invoke(null,"pitch_percentage",.79f);
            palm=modifier.invoke(null,"pitch_percentage", .855f);
            impact=modifier.invoke(null,"pitch_percentage",.69f);
            walking=event.getField("WALK").get(null);running=event.getField("RUN").get(null);
            landing=event.getField("LAND").get(null);climbing=event.getField("CLIMB").get(null);
        }
        boolean play(Hunter h,BlockPos pos,BlockState block,boolean run,boolean land,boolean climb,boolean hand)throws ReflectiveOperationException{
            Object e=engine.get(pf);
            if(e==null||!(boolean)enabled.invoke(e,h))return false;
            Object key=get.invoke(pool.newInstance(h,e),pos,block,substrate);
            if(key==null||!(boolean)emitter.invoke(key))return false;
            Object player=library.invoke(isolate.invoke(e));
            play.invoke(player,h,key,land?landing:climb?climbing:run?running:walking,land?impact:hand?palm:foot);
            return true;
        }
    }
}
