package io.github.lexlavelock.vorax;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** A single witnessed kill. Never search nearby bodies or accept a live physics stand-in. */
final class LastMeal {
    // On a busy client the first complete transform can arrive several
    // seconds after the initial anchor. Never bite the placeholder.
    static final int SETTLE=180;
    static final double REACH=1.48;
    static final int FIRST=24, TEAR=54, LAST=88, END=113;
    static boolean contact(int tick){return tick==FIRST||tick==TEAR||tick==LAST;}
    final UUID owner;
    final int id,death;
    final Vec3 origin;
    Vec3 body;
    int nextRead,nextPlan,still,failedPlans,started=-1;
    boolean claimed;
    private Object[] pose;

    LastMeal(ServerPlayer player,int now){
        owner=player.getUUID();id=player.getId();origin=player.position();death=now;
    }

    // The torso can come to rest against a step or under a shelf where
    // the hunter cannot stand. Look for footing just *beside* the body.
    BlockPos beside(Hunter hunter,Surface map){
        BlockPos base=BlockPos.containing(body);
        BlockPos best=null;
        double cost=Double.POSITIVE_INFINITY;
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            BlockPos p=map.nearFloor(base.offset(x,0,z),1);
            if(p==null||!map.open(p.above())||!map.open(p.above(2)))continue;
            Vec3 feet=map.feet(p);
            double gap=feet.subtract(body).horizontalDistance();
            if(gap>REACH||Math.abs(feet.y-body.y)>.82)continue;
            double score=hunter.position().distanceTo(feet)+Math.abs(1.14-gap)*2.6;
            if(score<cost&&Encounter.clear(hunter.level(),feet.add(0,.86,0),body.add(0,.11,0),hunter)){
                best=p;cost=score;
            }
        }
        return best;
    }

    private static final String ROOT="com.raiiiden.ragdollified.";
    private static final class Bodies {
        static Method retained,live,victim,anchor,transforms;
        static {
            try {
                var manager=Class.forName(ROOT+"server.ServerRagdollSyncManager");
                Method lookup=manager.getMethod("retainedBody",int.class,ResourceKey.class);
                Class<?> view=lookup.getReturnType();
                live=view.getMethod("live");victim=view.getMethod("victim");
                anchor=view.getMethod("anchor");transforms=view.getMethod("pose");
                retained=lookup;
            }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){unavailable("body tracking",ex);}
        }
    }
    private static void unavailable(String what,Throwable e){
        System.getLogger("Vorax").log(System.Logger.Level.WARNING,"Ragdollified "+what+" unavailable",e);
    }

    // The retained view is a snapshot. Read it at 5 Hz and immediately
    // before a bite. Respawns, transfers and revivals are checked every tick.
    boolean refresh(ServerLevel level,int now,boolean bite){
        if(Bodies.retained==null||!Vorax.SCAVENGE.get())return false;
        ServerPlayer p=level.getServer().getPlayerList().getPlayer(owner);
        if(p==null||p.level()!=level||p.getId()!=id||!p.isDeadOrDying()||Impact.downed(p))return false;
        if(!bite&&now<nextRead)return true;
        nextRead=now+4;
        try{
            Object retained=Bodies.retained.invoke(null,id,level.dimension());
            // The death event can precede the physics registration by a tick.
            if(retained==null)return body==null&&now-death<15;
            if(Boolean.TRUE.equals(Bodies.live.invoke(retained))||!owner.equals(Bodies.victim.invoke(retained)))return false;
            Vec3 at=(Vec3)Bodies.anchor.invoke(retained);
            if(at==null||!(origin.distanceToSqr(at)<144)||!level.hasChunkAt(net.minecraft.core.BlockPos.containing(at)))return false;
            pose=(Object[])Bodies.transforms.invoke(retained);
            // The server can receive the same suspended pose several times
            // while a ragdoll is falling. A later move invalidates that plan.
            still=pose!=null&&body!=null&&body.distanceToSqr(at)<.085*.085?still+1:0;
            body=at;
            return true;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){
            Bodies.retained=null;unavailable("body tracking",ex);return false;
        }
    }

    // Only the corpse API may separate a part. In particular, never write
    // AmputationState on the player or change what they respawn with.
    private static final class Parts {
        static final int HEAD=2;
        static Method available,sever;
        static Object enabled,players,heads;
        static final Object[] parts=new Object[3];
        static final int[] ids=new int[3];
        static Field partId,position,x,y,z;
        static {
            try{
                Class<?> cfg=Class.forName("com.raiiiden.ragdollifiedamp.config.AmputationConfig");
                enabled=cfg.getField("ENABLE_DEAD").get(null);
                players=cfg.getField("ENABLE_FOR_PLAYERS").get(null);
                heads=cfg.getField("HEADSHOTS_DECAPITATE").get(null);
                Class<?> part=Class.forName(ROOT+"RagdollPart");
                Class<?> transform=Class.forName(ROOT+"RagdollTransform");
                partId=transform.getField("partId");position=transform.getField("position");
                Class<?> xyz=position.getType();
                x=xyz.getField("x");y=xyz.getField("y");z=xyz.getField("z");
                String[] fields={"LEFT_ARM","RIGHT_ARM","HEAD"};
                for(int i=0;i<fields.length;i++){
                    parts[i]=part.getField(fields[i]).get(null);
                    ids[i]=part.getField("index").getInt(parts[i]);
                }
                available=Class.forName(ROOT+"server.ServerRagdollSyncManager").getMethod("canLosePart",int.class,part);
                sever=Class.forName(ROOT+"api.RagdollifiedServerApi").getMethod("severRagdollPart",
                    ServerLevel.class,Vec3.class,int.class,part,Vec3.class,int.class);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){unavailable("corpse amputation",ex);}
        }
        static boolean on(Object flag)throws ReflectiveOperationException{
            return Boolean.TRUE.equals(flag.getClass().getMethod("get").invoke(flag));
        }
        static Vec3 find(Object[] pose,int id)throws ReflectiveOperationException{
            if(pose!=null)for(Object t:pose)if(t!=null&&partId.getInt(t)==id){
                Object point=position.get(t);
                return new Vec3(x.getFloat(point),y.getFloat(point),z.getFloat(point));
            }
            return null;
        }
    }
    private Vec3 part(Hunter hunter,int i)throws ReflectiveOperationException{
        if(!Boolean.TRUE.equals(Parts.available.invoke(null,id,Parts.parts[i])))return null;
        Vec3 pos=Parts.find(pose,Parts.ids[i]);
        if(pos==null||!(pos.distanceToSqr(body)<1.05)||!(pos.distanceToSqr(hunter.position())<1.85*1.85))return null;
        return Encounter.clear(hunter.level(),hunter.position().add(0,.85,0),pos,hunter)?pos:null;
    }
    private boolean enabled(boolean head)throws ReflectiveOperationException{
        return Vorax.addon("ragdollifiedamp")&&Parts.sever!=null&&Parts.on(Parts.enabled)&&
            Parts.on(Parts.players)&&(!head||Parts.on(Parts.heads));
    }
    Vec3 head(Hunter hunter){
        try{
            if(enabled(true)){
                Vec3 at=part(hunter,Parts.HEAD);
                if(at!=null)return at;
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){
            Parts.sever=null;unavailable("corpse amputation",ex);
        }
        return body;
    }
    ServerPlayer tear(ServerLevel level,Hunter hunter,boolean head){
        try{
            if(!enabled(head))return null;
            int choice=-1;
            double best=1.85*1.85;
            for(int i=head?Parts.HEAD:0;i<(head?3:2);i++){
                Vec3 pos=part(hunter,i);
                if(pos==null)continue;
                double dist=pos.distanceToSqr(hunter.position());
                if(dist<best){best=dist;choice=i;}
            }
            if(choice<0)return null;
            Vec3 pull=hunter.position().subtract(body).multiply(1,0,1).normalize().scale(.65).add(0,2.55,0);
            int result=(int)Parts.sever.invoke(null,level,body,id,Parts.parts[choice],pull,head?2:20);
            if(head&&result!=-1){
                var player=level.getServer().getPlayerList().getPlayer(owner);
                if(player!=null&&player.getId()==id)return hunter.notifyHeadBite(player);
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){
            Parts.sever=null;unavailable("corpse amputation",ex);
        }
        return null;
    }
}
