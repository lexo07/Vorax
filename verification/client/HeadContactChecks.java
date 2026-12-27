package io.github.lexlavelock.checks;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.lexlavelock.vorax.Hunter;
import io.github.lexlavelock.vorax.Vorax;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import static io.github.lexlavelock.checks.Check.*;

/** Check the animated hinge and the final, slightly displaced skull separately. */
final class HeadContactChecks {
    static void prepare(){
        teleport(2.5,-17.5,0,0);
        fill(-4,0,-20,4,4,20,Blocks.AIR);
        fill(0,0,-5,0,4,-4,Blocks.DEEPSLATE);
        fill(0,2,2,1,2,3,Blocks.COBBLED_DEEPSLATE_SLAB);
        fill(-3,2,7,3,4,9,Blocks.DEEPSLATE);
        fill(-3,1,15,3,4,17,Blocks.DEEPSLATE);
        fill(-1,0,13,-1,1,18,Blocks.DEEPSLATE);
        fill(1,0,13,1,1,18,Blocks.DEEPSLATE);
        fill(-3,2,-11,-1,3,-11,Blocks.DEEPSLATE);
        fill(-3,1,0,-3,4,1,Blocks.DEEPSLATE);
    }

    static void run()throws Exception{
        Class<?> rig=Class.forName("io.github.lexlavelock.vorax.Rig");
        Class<?> contacts=Class.forName("io.github.lexlavelock.vorax.Clearance");
        for(int samples:new int[]{1,3,6}){
            for(int route=0;route<10;route++)path(route,samples);
        }
        for(String key:new String[]{"missing","detached","jawHits","throatHits"})
            check((long)field(rig,key)==0,"Contact geometry "+key+" "+field(rig,key));
        check((long)field(contacts,"overlaps")==0,"Block overlaps "+field(contacts,"overlaps"));
        note("Contact samples "+field(rig,"frames")+" links "+field(rig,"links"));
    }

    @SuppressWarnings("unchecked")
    static void path(int route,int samples)throws Exception{
        var actor=Vorax.TYPE.get().create(mc.level);
        actor.setUUID(new UUID(105+route,317));
        actor.moveTo(.5,Y,0,180,0);
        data(actor,"BODY",switch(route){case 2->Hunter.BENT;case 3,7,8->Hunter.LOW;case 6->Hunter.TALL;default->Hunter.LOOM;});
        if(route==6)actor.getEntityData().set((EntityDataAccessor<BlockPos>)field(Hunter.class,"GRIP_BLOCK"),at(0,1,-5));
        if(route==7)data(actor,"SIDE",Direction.UP.ordinal());
        if(route==8){data(actor,"SIDE",Direction.EAST.ordinal());data(actor,"AIM",1);}
        boolean scan=route==4;
        data(actor,"GAZE",scan?-1:mc.player.getId());
        data(actor,"MOOD",(scan||route==6?Hunter.Phase.STALK:Hunter.Phase.HUNT).ordinal());
        var renderer=mc.getEntityRenderDispatcher().getRenderer(actor);
        var gait=call(Class.forName("io.github.lexlavelock.vorax.Stride"),"of",actor);
        var stack=new PoseStack();
        var sink=new Sink();
        Vec3 last=null,lastNeck=null,lastChest=null;
        Quaternionf rotation=null;
        int snaps=0,turns=0,repeats=0;
        Vec3 lastTick=null,velocity=null;
        double acceleration=0,sideTravel=0,nudge=0,vertical=0;
        double peak=0,angle=0,neck=0,total=0,neckSpeed=0,ribsSpeed=0;
        for(int i=0;i<84*samples;i++){
            int tick=i/samples;
            float partial=(i%samples)/(float)samples;
            double t=tick+partial;
            double wave=Math.cos(t*.091);
            double x=switch(route){
                case 2,6->.5;case 3->.5+.041*wave;case 5->-1.45+1.31*wave;
                case 7,8->-.50;case 9->-1.43+.068*wave;
                default->-.56-.076*Math.cos(t*.27);
            };
            double z=switch(route){
                case 0->-4+2.58*wave;case 1->3+2.67*wave;
                case 2->8.5+2.53*wave;case 3->16.5+1.96*wave;
                case 4->-4.28;case 6->-2.5;case 7->-4+2.31*wave;case 8->-4.5;
                case 9->1+2.65*wave;default->-9.38+.13*wave;
            };
            float yaw=(float)(180+(route==4?67:route==5?37:14)*Math.sin(t*.14));
            if(route==6){
                yaw=180;
                data(actor,"PEEK",tick>=6&&tick<47?-(1+Direction.NORTH.ordinal()|8|78<<4):0);
            }
            actor.moveTo(x,Y+(route==7?4:route==8?1.93-1.80*wave:0),z,yaw,0);
            actor.setOldPosAndRot();
            actor.tickCount=tick+1;
            data(actor,"ACT",route>=6?Hunter.IDLE:tick>=19&&tick<41?Hunter.ROARING:tick>=56&&tick<74?Hunter.LISTEN:Hunter.IDLE);
            field(gait,"speed",scan||route==6?0f:.68f);
            field(gait,"phase",(tick+1)/17f);field(gait,"old",tick/17f);
            renderer.render(actor,yaw,partial,stack,k->sink,0xf000f0);
            var state=((Map<?,?>)field(renderer,"states")).get(actor);
            var rig=field(state,"rig");
            var skull=(Matrix4f)field(field(rig,"skull"),"pose");
            var chest=(Matrix4f)field(field(rig,"chest"),"pose");
            var joint=(Matrix4f)field(field(rig,"neck"),"pose");
            var collar=new Vec3(joint.m30(),joint.m31(),joint.m32());
            var ribs=new Vec3(chest.m30(),chest.m31(),chest.m32());
            var point=new Vec3(skull.m30(),skull.m31(),skull.m32());
            var authored=(Matrix4f)field(state,"animatedHead");
            nudge=Math.max(nudge,point.distanceTo(new Vec3(authored.m30(),authored.m31(),authored.m32())));
            vertical=Math.max(vertical,Math.abs(point.y-authored.m31()));
            var now=skull.getNormalizedRotation(new Quaternionf()).normalize();
            // A head pinned to the wall can pass a speed limit while the
            // body walks away, then reverse direction in a single sample.
            if(i%samples==0){
                if(lastTick!=null){
                    Vec3 move=point.subtract(lastTick);
                    if(velocity!=null)acceleration=Math.max(acceleration,move.distanceTo(velocity));
                    velocity=move;
                }
                lastTick=point;
                sideTravel=Math.max(sideTravel,Math.abs(point.x));
            }
            if(last!=null&&tick>=4){
                double degrees=2*Math.toDegrees(Math.acos(Math.min(1,Math.abs(now.dot(rotation)))));
                double dist=point.distanceTo(last);
                peak=Math.max(peak,dist*samples);angle=Math.max(angle,degrees*samples);
                neck=Math.max(neck,point.distanceTo(ribs));
                neckSpeed=Math.max(neckSpeed,collar.distanceTo(lastNeck)*samples);
                ribsSpeed=Math.max(ribsSpeed,ribs.distanceTo(lastChest)*samples);
                total+=degrees;
                if(degrees*samples>14)turns++;
                if(dist*samples>.34)snaps++;
                if((dist*samples>.34||degrees*samples>14)&&snaps+turns<4)
                    note("Jump "+route+" @ "+t+" from "+last+" to "+point+" angle "+degrees+" gape "+field(state,"jaw"));
            }
            last=point;rotation=now;lastNeck=collar;lastChest=ribs;
            if(i%13==0){
                var before=new Matrix4f(skull);
                renderer.render(actor,yaw,partial,stack,k->sink,0xf000f0);
                if(!before.equals(skull,.0002f))repeats++;
            }
        }
        note("Route "+route+" fps "+20*samples+" peak "+peak+" angle "+angle+" neck "+neck+" motion "+total+" acceleration "+acceleration+" joint "+neckSpeed+" chest "+ribsSpeed);
        check(nudge<.12&&vertical<.065,"Stone deflection "+nudge+" vertical "+vertical);
        if(route==5){
            check(sideTravel<.94&&acceleration<.19,"Overhang release, sideways reach "+sideTravel+" change in velocity "+acceleration);
            check(ribsSpeed<.30,"Chest travel past ledge "+ribsSpeed);
        }
        check(snaps==0&&turns==0,"Head continuity route "+route+" at "+20*samples+" fps, jumps "+snaps+" turns "+turns);
        check(repeats==0,"Duplicate draw route "+route+" at "+20*samples+" fps, changed "+repeats);
        check(neck<1.28&&neckSpeed<.4&&total>12,"Connected moving gaze route "+route+" at "+20*samples+" fps");
    }
}
