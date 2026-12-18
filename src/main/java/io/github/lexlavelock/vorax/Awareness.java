package io.github.lexlavelock.vorax;

import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.neoforged.fml.ModList;

/** HnS owns the suspicion meter. Read its per-observer value, never write it. */
final class Awareness {
    private static Method sight;
    private static Supplier<?> enabled;
    static {
        if(ModList.get().isLoaded("hackersandslashers"))try{
            String prefix="net.dndats.hackersandslashers.";
            enabled=(Supplier<?>)Class.forName(prefix+"config.ServerConfig").getField("ENABLE_STEALTH_SYSTEM").get(null);
            sight=Class.forName(prefix+"utils.helper.EntityHelper").getMethod("getSightLevel",Player.class,Mob.class);
        }catch(ReflectiveOperationException|LinkageError|ClassCastException ex){
            com.mojang.logging.LogUtils.getLogger().warn("Vorax using local perception. HnS API unavailable",ex);
        }
    }
    static double alert(Hunter h,ServerPlayer p){
        if(sight!=null)try{
            if(Boolean.TRUE.equals(enabled.get()))return (double)sight.invoke(null,p,h);
        }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){
            sight=null;com.mojang.logging.LogUtils.getLogger().warn("Vorax falling back to local perception",ex);
        }
        if(p.isInvisible()&&h.distanceToSqr(p)>4)return 0;
        if(p.isCrouching()&&h.distanceToSqr(p)>16&&p.level().getBrightness(LightLayer.BLOCK,p.blockPosition())<6)return 25;
        return 100;
    }
    static boolean integrated(){return sight!=null&&Boolean.TRUE.equals(enabled.get());}
}
