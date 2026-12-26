package check;

import io.github.lexlavelock.vorax.Vorax;
import io.github.lexlavelock.vorax.Hunter;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.fml.common.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.*;
import com.mojang.authlib.GameProfile;
import java.util.UUID;

@Mod("vorax_server_check")
@GameTestHolder("vorax_server_check")
@PrefixGameTestTemplate(false)
public class ThrowChecks {
    static void require(GameTestHelper t,boolean value,String check) {
        t.assertTrue(value,check);
        System.out.println("VORAX SERVER PASS "+check);
    }
    static Hunter spawn(GameTestHelper t,int x,int z) {
        Hunter h=Vorax.TYPE.get().create(t.getLevel());
        h.moveTo(Vec3.atBottomCenterOf(t.absolutePos(new BlockPos(x,2,z))));
        h.getRandom().setSeed(8243);
        if(!t.getLevel().noCollision(h)||t.getLevel().getBlockState(h.blockPosition().below()).isAir())t.fail("bad room height");
        t.getLevel().addFreshEntity(h);
        return h;
    }
    static ServerPlayer join(GameTestHelper t, String name, GameType mode,int x,int z){
        var l=t.getLevel();
        var cookie=net.minecraft.server.network.CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(),name),false);
        var p=new ServerPlayer(l.getServer(),l,cookie.gameProfile(),cookie.clientInformation());
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        l.getServer().getPlayerList().placeNewPlayer(connection,p,cookie);
        p.setGameMode(mode);
        Vec3 at=Vec3.atBottomCenterOf(t.absolutePos(new BlockPos(x,2,z)));
        p.teleportTo(at.x,at.y,at.z);
        return p;
    }
    static int captive(Hunter h){
        try{
            var m=Hunter.class.getDeclaredMethod("captive");
            m.setAccessible(true);return (int)m.invoke(h);
        }catch(Exception e){throw new RuntimeException(e);}
    }
    static Object invoke(Hunter h,String name,Class<?> param,Object value){
        try{
            var m=Hunter.class.getDeclaredMethod(name,param);
            m.setAccessible(true);return m.invoke(h,value);
        }catch(Exception e){throw new RuntimeException(e);}
    }
    static void place(GameTestHelper t,ServerPlayer p,int x,int z){
        Vec3 at=Vec3.atBottomCenterOf(t.absolutePos(new BlockPos(x,2,z)));
        p.teleportTo(at.x,at.y,at.z);p.setOnGround(true);p.setDeltaMovement(Vec3.ZERO);
    }
    static void wall(GameTestHelper t,int x,int z,boolean solid){
        for(int y=2;y<=5;y++)t.getLevel().setBlock(t.absolutePos(new BlockPos(x,y,z)),
            (solid?Blocks.DEEPSLATE:Blocks.AIR).defaultBlockState(),18);
    }
    private enum Scene {
        SOLO, WATCHING, RUNNING, HIDDEN, LEAVES, CLOSED_AT_RELEASE, CLOSED_AT_LIFT, REROUTE, GROUP, REPRIEVE;

        boolean hasWitness() {
            return this==WATCHING||this==HIDDEN||this==LEAVES||this==GROUP||this==REPRIEVE;
        }
        boolean hasRunner() {
            return this==RUNNING||this==GROUP;
        }
        String label() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_','-');
        }
    }

    @GameTest(template="hall",timeoutTicks=785)
    public static void throwChoices(GameTestHelper t){
        var players=new ServerPlayer[4];
        t.runAtTickTime(3,()->{
            players[0]=join(t,"Lookout",GameType.SPECTATOR,12,6);
            players[1]=join(t,"Runner",GameType.SPECTATOR,11,3);
            players[2]=join(t,"Explorer",GameType.SURVIVAL,8,9);
            players[3]=join(t,"Builder",GameType.CREATIVE,6,7);
        });
        Scene[] scenes=Scene.values();
        int[] releasedAt={-1};
        Hunter[] holder={null};
        // Simulated connections cannot acknowledge motion packets. Leaving the
        // thrown player at the release point makes the switch harder to hold.
        t.onEachTick(()->{
            if(t.getTick()<10)return;
            int elapsed=(int)t.getTick()-10;
            int index=Math.min(elapsed/60,scenes.length-1),k=elapsed-index*60;
            Scene scene=scenes[index];
            var witness=players[0];var runner=players[1];
            var victim=players[2];var creative=players[3];
            boolean present=scene.hasWitness(),running=scene.hasRunner();
            String mode=scene.label();
            if(k==0){
                for(int z=2;z<=12;z++)wall(t,10,z,scene==Scene.HIDDEN);
                wall(t,7,9,scene==Scene.CLOSED_AT_LIFT);wall(t,9,9,scene==Scene.CLOSED_AT_LIFT);wall(t,8,10,scene==Scene.CLOSED_AT_LIFT);
                place(t,creative,6,7);place(t,victim,8,9);
                victim.setHealth(20);victim.removeAllEffects();victim.invulnerableTime=0;
                witness.setGameMode(present?GameType.SURVIVAL:GameType.SPECTATOR);
                runner.setGameMode(running?GameType.SURVIVAL:GameType.SPECTATOR);
                place(t,witness,13,4);place(t,runner,9,3);
                witness.setYRot(51);runner.setYRot(180);runner.setSprinting(running);
                var h=spawn(t,8,7);holder[0]=h;
                invoke(h,"prepare",ServerPlayer.class,victim);
                invoke(h,"stage",Hunter.Phase.class,Hunter.Phase.HUNT);
                require(t,h.getTarget()==victim,"start "+mode+" on original player");
                boolean grabbed=(boolean)invoke(h,"lift",int.class,scene==Scene.REROUTE?2:1);
                require(t,grabbed==(scene!=Scene.CLOSED_AT_LIFT),mode+" initial lane check "+h.report());
                if(scene==Scene.CLOSED_AT_LIFT){
                    require(t,h.action()!=Hunter.HOLD,"no lift without throw lane");
                    h.discard();System.out.println("VORAX_SERVER PASS "+mode);
                }
            }
            var h=holder[0];
            if(h.isRemoved()){
                t.assertTrue(scene==Scene.CLOSED_AT_LIFT||scene==Scene.CLOSED_AT_RELEASE&&k>Hunter.LIFT+1||
                    scene!=Scene.REPRIEVE&&k>45,"early removal "+mode);
                return;
            }
            if(running&&k>=16&&k<48){
                int step=k-16;
                var at=Vec3.atBottomCenterOf(t.absolutePos(new BlockPos(9,2,4)));
                runner.teleportTo(at.x-.18*step,at.y,at.z-.04*step);runner.setOnGround(true);runner.setSprinting(true);
            }
            if(k==20){
                require(t,h.action()==Hunter.HOLD&&h.getTarget()==victim&&victim.getY()>h.getY()+.75,"grip before release "+mode);
                if(scene==Scene.CLOSED_AT_RELEASE||scene==Scene.REROUTE){
                    wall(t,9,9,true);
                    if(scene==Scene.CLOSED_AT_RELEASE){wall(t,7,9,true);wall(t,8,10,true);}
                }
            }
            if(k==Hunter.LIFT+1){
                var what=h.report();
                System.out.println("VORAX_SERVER decision "+mode+" "+what+" act "+h.action()+" v "+victim.getDeltaMovement());
                require(t,captive(h)==-1,"look released "+mode);
                if(scene==Scene.CLOSED_AT_RELEASE){
                    require(t,h.action()==Hunter.IDLE&&victim.getDeltaMovement().lengthSqr()<.001&&
                        victim.getActiveEffects().isEmpty(),"closed release harmless");
                    h.discard();System.out.println("VORAX_SERVER PASS "+mode);return;
                }
                require(t,h.action()==Hunter.RELEASE&&victim.getDeltaMovement().horizontalDistance()>.6&&
                    victim.getDeltaMovement().y>=0,"launched away "+mode);
                if(scene==Scene.REROUTE)require(t,victim.getDeltaMovement().x<.1,"new lane avoids placed stone");
                boolean rightTarget=scene==Scene.GROUP?h.getTarget()==witness||h.getTarget()==runner:
                    h.getTarget()==(running?runner:present&&scene!=Scene.HIDDEN?witness:victim);
                require(t,rightTarget,"target after "+mode+" "+what);
            }
            if(scene==Scene.LEAVES&&k==Hunter.LIFT+9)witness.setGameMode(GameType.SPECTATOR);
            if(scene==Scene.REPRIEVE){
                if(h.action()==Hunter.RELEASE&&releasedAt[0]<0)releasedAt[0]=k;
                if(k<Hunter.LIFT+1)return;
                t.assertTrue(releasedAt[0]>=0,"never released the player");
                // Hold distances constant so physical pursuit cannot bring the
                // witness closer than the original player. Let all the normal
                // perception, target selection and combat ticks run.
                h.setPos(Vec3.atBottomCenterOf(t.absolutePos(new BlockPos(8,2,7))));
                place(t,witness,14,2);
                int age=k-releasedAt[0];
                t.assertTrue(h.distanceTo(victim)+4<h.distanceTo(witness),"nearer victim fixture");
                if(age<160)t.assertTrue(h.getTarget()==witness,"switched back after "+age+" ticks "+h.report());
                else if(h.getTarget()==victim){
                    System.out.println("VORAX_SERVER PASS "+mode+" reassessed after "+age+" ticks");
                    h.discard();
                    t.succeed();
                }else t.assertTrue(age<=168,"original player never eligible again "+h.report());
                return;
            }
            if(k==45){
                if(scene==Scene.WATCHING||scene==Scene.RUNNING||scene==Scene.GROUP)require(t,h.getTarget()!=victim&&h.getTarget()!=creative&&h.getTarget()!=null,
                    "follow-through does not snap back "+mode+" "+h.report());
                if(scene==Scene.LEAVES)require(t,h.getTarget()==victim,"return when witness becomes spectator "+h.report());
                System.out.println("VORAX_SERVER PASS "+mode+" "+h.report());
                h.discard();
            }
        });
    }
}