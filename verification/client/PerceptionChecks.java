package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.Hunter;
import io.github.lexlavelock.vorax.Vorax;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static io.github.lexlavelock.checks.Check.*;

/** Survival tests with live player block events and no edits to suspicion or AI decisions. */
final class PerceptionChecks {
    private static boolean listened, chargedAtNoise, heard, leaked, searched, around, caught, charged, firstRush;
    private static int quiet, loud, resumed, secondLook, reached, engaged;
    private static double nearest;
    private static Vec3 start, stopped;
    private static final int FIRST_LOOK=305;
    private static void create(int z){
        h=Vorax.TYPE.get().create(l);
        h.moveTo(.5,Y,z+.5,0,0);
        l.addFreshEntity(h);
        h.getRandom().setSeed(stage*7141L+29);
        start=h.position();
    }
    static void tick() throws Exception {
        if(stage==0){hall();stage=300;}
        if(++age==1){
            clear();landed=secondLook=reached=engaged=0;
            listened=chargedAtNoise=heard=leaked=searched=around=caught=charged=firstRush=false;nearest=1000;
            armor(true);p.removeAllEffects();p.setHealth(20);p.invulnerableTime=0;
            p.getFoodData().setFoodLevel(20);
            fill(-5,0,-22,5,4,22,Blocks.AIR);
            if(stage<=302){
                // Walkable dogleg. The last wall keeps the miner hidden
                // even when Vorax reaches the exact source of the noise.
                fill(-5,0,-3,stage==302?5:2,4,3,Blocks.DEEPSLATE);
                fill(-5,0,12,5,4,12,Blocks.DEEPSLATE);
                if(stage!=301)fill(0,0,7,0,0,7,Blocks.STONE);
                teleport(.5,9.5,180,28);
            }else if(stage<FIRST_LOOK){
                if(stage==304)fill(-5,1,0,5,4,0,Blocks.DEEPSLATE);
                teleport(.5,stage==303?18.5:10.5,0,0);
            }else teleport(.5,18.5,180,-6);
        }
        if(age==21)create(stage==302||stage==303?-18:stage<FIRST_LOOK?-10:0);
        if(age<21)return;
        if(stage<=302){editTrial();return;}
        if(stage<FIRST_LOOK){
            if(age==35){
                check(h.gazeId()==p.getId()&&h.getTarget()==null,
                    stage==303?"recognizes standing player at 36 blocks":"notices exposed legs through a low gap");
                clear();next();
            }
            return;
        }
        if(age==49){
            check(h.phase()==Hunter.Phase.STANDOFF&&h.getTarget()==null&&start.distanceTo(h.position())<.65,
                "mutual gaze holds "+stage);
            teleport(.5,18.5,0,0);
        }
        if(age>=50)charged|=h.phase()==Hunter.Phase.ROAR||h.phase()==Hunter.Phase.HUNT;
        if(age==71){
            if(charged){
                loud++;firstRush=true;
                check(h.phase()==Hunter.Phase.HUNT&&h.getZ()>start.z+1,"broken stare commits to pursuit "+stage);
            }else{
                quiet++;
                check(h.phase()==Hunter.Phase.STANDOFF&&h.getTarget()==null&&
                    h.getZ()>start.z+5&&h.distanceTo(p)<12,"quiet approach crosses stalking radius "+stage);
            }
            teleport(.5,18.5,180,-7);
        }
        if(age==74)stopped=h.position();
        if(!charged&&age==88){
            caught=true;
            check(h.position().distanceTo(stopped)<.08&&h.getTarget()==null&&landed==0,
                "looking back arrests the run "+stage);
            teleport(.5,18.5,0,0);
        }
        if(caught&&age==104){
            check(h.position().distanceTo(stopped)>1&&h.distanceTo(p)<8,
                "second turn resumes pursuit "+stage+" gap="+h.distanceTo(p)+" phase="+h.phase());
        }
        // Wait for the measured distance. Running speed can vary with
        // effects, tick scheduling and the original stalking position.
        if(caught&&age>=104&&!charged&&secondLook==0&&h.distanceTo(p)<5.6){
            resumed++;secondLook=age;
            teleport(.5,18.5,180,-13);
            stopped=h.position();
        }
        if(secondLook!=0&&age==secondLook+12){
            check(h.phase()==Hunter.Phase.STANDOFF&&h.distanceTo(p)<6&&
                h.position().distanceTo(stopped)<.6&&landed==0,
                "second glance holds inside six blocks "+stage+" gap="+h.distanceTo(p)+" movement="+h.position().distanceTo(stopped));
        }
        if(firstRush){
            if(reached==0&&h.distanceTo(p)<=2.1)reached=age;
            if(engaged==0&&h.getTarget()==p)engaged=age;
        }
        if(age==145||landed>0){
            if(caught&&!charged)check(secondLook>0&&age>=secondLook+12,"reached and held the close stare "+stage);
            if(firstRush)check(engaged>0&&(reached==0||engaged<=reached+15),
                "prompt target lock "+stage+" arrived="+reached+" engaged="+engaged);
            if(firstRush)check(landed>0||h.action()==Hunter.HOLD||h.action()==Hunter.BITE,
                "full rush reaches the player despite renewed eye contact "+stage+" "+h.report());
            check(age>=71,"no premature hit "+stage);
            if(stage>=FIRST_LOOK+11){
                note("Broken gazes quiet="+quiet+" full hunt="+loud+" second quiet approach="+resumed);
                check(quiet>0&&loud>0&&resumed>0,"both reactions occur across seeded encounters");
                finish(null);
            }else{clear();next();}
        }
    }
    private static void editTrial() throws Exception {
        BlockPos edit=at(0,0,7);
        if(age==35){
            check(p.isCrouching()&&field(h,"prey")==null&&!h.hasLineOfSight(p),
                "no prior detection behind rock "+stage);
            if(stage==301){
                var stack=new ItemStack(Items.STONE,2);
                p.setItemInHand(InteractionHand.MAIN_HAND,stack);
                var hit=new BlockHitResult(Vec3.atBottomCenterOf(edit),Direction.UP,edit.below(),false);
                p.gameMode.useItemOn(p,l,stack,InteractionHand.MAIN_HAND,hit);
                check(l.getBlockState(edit).is(Blocks.STONE),"placed a real block");
            }else check(p.gameMode.destroyBlock(edit)&&l.getBlockState(edit).isAir(),"broke a real block "+stage);
        }
        if(age==37)teleport(.5,17.5,180,0);
        if(age<35)return;
        heard|=(long)field(h,"heardAt")>=0;
        Vec3 known=(Vec3)field(h,"lastKnown");
        listened|=h.action()==Hunter.LISTEN;
        chargedAtNoise|=h.phase()==Hunter.Phase.HUNT||h.phase()==Hunter.Phase.ROAR;
        searched|=known!=null&&known.distanceTo(edit.getCenter())<.01&&h.phase()==Hunter.Phase.STALK;
        leaked|=h.getTarget()!=null||h.gazeId()==p.getId()||landed>0||known!=null&&known.z>12;
        around|=h.getX()>=3.4&&Math.abs(h.getZ())<2;
        nearest=Math.min(nearest,h.position().distanceTo(edit.getCenter()));
        if(age==55||age==95)note("Edit "+stage+" t="+age+" "+h.report()+" "+h.position()+" clue="+known);
        if(age==(stage==302?90:192)||nearest<1.55){
            check(!leaked,"block noise never reveals the hidden player "+stage);
            if(stage==302)check(!heard&&!searched,"distant sealed impact stays muffled");
            else{
                check(heard&&searched&&listened,"stops and listens to the block "+stage);
                check(!chargedAtNoise,"investigates without starting a blind charge "+stage);
                check(around&&nearest<1.85,"rounds the bend to the source "+stage+" nearest="+nearest);
            }
            clear();next();
        }
    }
}
