package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.Hunter;
import io.github.lexlavelock.vorax.Vorax;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

import static io.github.lexlavelock.checks.Check.*;

/** Disposable client trial. Live suspicion and timings. Only the quiet outcome of the stare is selected. */
final class StealthChecks {
    private static volatile boolean forward, crouch;
    private static int vetoes, firstCall, firstPursuit;
    private static Vec3 initial, pause;
    private static boolean noticed, acquired, heard, screenedClue, leaked;
    private static Hunter.Phase prior;

    static void keys(){
        mc.options.keyUp.setDown(forward);
        mc.options.keyShift.setDown(crouch);
    }

    static void veto(LivingChangeTargetEvent event){
        if(stage==202&&h!=null&&event.getEntity()==h&&event.getNewAboutToBeSetTarget()==p){
            vetoes++;
            event.setCanceled(true);
        }
    }

    // The wall in this test is full height. Trace the outer corners of the
    // player's body separately from the AI's own eye and shoulder tests.
    private static boolean clearCorner(){
        var box=p.getBoundingBox().deflate(.001);
        for(double x:new double[]{box.minX,box.maxX})for(double z:new double[]{box.minZ,box.maxZ}){
            Vec3 point=new Vec3(x,box.getCenter().y,z);
            if(l.clip(new ClipContext(h.getEyePosition(),point,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,h)).getType()==HitResult.Type.MISS)return true;
        }
        return false;
    }

    static void tick() throws Exception {
        if(stage==0){
            hall();
            check(p.isAlive()&&!p.isCreative()&&!p.isSpectator(),"Survival player");
            if(stealth())check((boolean)call(Class.forName("io.github.lexlavelock.vorax.Awareness"),"integrated"),
                "HnS enabled with live suspicion");
            stage=200;
        }
        ++age;
        if(age==1){
            clear();
            fill(-5,0,-22,5,4,22,Blocks.AIR);
            armor(true);p.removeAllEffects();p.setHealth(20);p.invulnerableTime=0;
            p.getFoodData().setFoodLevel(20);
            landed=vetoes=firstCall=firstPursuit=0;
            heard=noticed=acquired=forward=screenedClue=leaked=false;prior=null;
            crouch=stage==205||stage==208;
            if(stage==205||stage==206)fill(-2,0,4,2,4,4,Blocks.DEEPSLATE);
            if(stage==207)fill(-5,0,4,5,4,4,Blocks.DEEPSLATE);
            if(stage==203||stage==204)fill(2,0,14,2,0,14,Blocks.TORCH);
            double z=switch(stage){case 200,208->9.5;case 201,202->3.25;case 203,204->14.5;default->7.5;};
            teleport(.5,z,stage>=204?0:180,0);
        }
        if(age==30){
            initial=p.position();
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,.5,0,0);
            l.addFreshEntity(h);h.getRandom().setSeed(472);
        }
        if(age<30)return;
        int t=age-30;
        if(h.phase()!=prior||t%100==0){
            note("Behavior "+stage+" t="+t+" "+h.phase()+" alert="+suspicion()+
                " distance="+h.distanceTo(p)+" lock="+(h.getTarget()==p)+" gaze="+(h.gazeId()==p.getId()));
            prior=h.phase();
        }
        if(firstCall==0&&h.phase()==Hunter.Phase.ROAR)firstCall=t;
        if(firstPursuit==0&&h.phase()==Hunter.Phase.HUNT)firstPursuit=t;
        if(stage>=205&&stage<=207&&!noticed&&h.gazeId()==p.getId()){
            note("First look "+stage+" t="+t+" from "+h.position()+" to "+p.position()+
                " eye ray="+h.hasLineOfSight(p)+" body corner="+clearCorner()+" peek="+h.peekSide());
            check(clearCorner(),"a body corner clears the screen before the first look");
        }
        noticed|=h.gazeId()==p.getId();
        acquired|=h.getTarget()==p;
        heard|=(long)field(h,"heardAt")>=0;
        boolean contact=landed!=0||h.action()==Hunter.HOLD;
        if(t>950)throw new AssertionError("stalled trial "+stage);
        switch(stage){
            case 200 -> {
                // Advance into the six-block warning distance without hitting it.
                if(t==4)forward=true;
                if(p.getZ()<4.8)forward=false;
                if(contact||t>=170){
                    note("Dark approach t="+t+" lock="+acquired+" hits="+landed+" gap="+h.distanceTo(p));
                    check(initial.distanceTo(p.position())>3&&noticed,"walking into view without a hit");
                    check(firstPursuit>0&&acquired&&contact,"close approach in darkness leads to a permitted attack");
                    advance();
                }
            }
            case 201,202 -> {
                if(t==2)check(h.hurt(p.damageSources().playerAttack(p),3),"accepted player damage");
                if(t==6){
                    check(firstCall>0&&h.phase()==Hunter.Phase.ROAR&&!contact,"warning precedes contact");
                    if(stage==201){
                        if(stealth())check(acquired,"visible attacker recognized during call");
                        fill(-5,0,2,5,4,2,Blocks.DEEPSLATE);
                        teleport(3.5,10.5,180,0);
                    }
                }
                if(stage==201&&t>=10){
                    if(h.getTarget()!=null||h.gazeId()==p.getId()||contact)
                        throw new AssertionError("tracked through stone during windup");
                    if(t==32){
                        check(((Vec3)field(h,"lastKnown")).z<6,"stone hides the escape during the call");
                        advance();
                    }
                }else if(stage==202&&t==80){
                    check(vetoes>0&&!acquired&&!contact&&p.getHealth()==20,
                        "another mod may refuse combat even after provocation");
                    advance();
                }
            }
            case 203 -> {
                if(t==35){
                    check(h.phase()==Hunter.Phase.STANDOFF&&!acquired,"looking at it produces a standoff");
                    pause=h.position();
                    field(h,"rushOnBreak",false);
                    teleport(.5,14.5,0,0);
                }
                if(t==56){
                    note("Standoff movement while unwatched "+pause.distanceTo(h.position()));
                    check(h.phase()==Hunter.Phase.STANDOFF&&!acquired&&pause.distanceTo(h.position())>4,
                        "it moves while unwatched without attacking");
                    Vec3 to=h.getEyePosition().subtract(p.getEyePosition());
                    teleport(.5,14.5,(float)Math.toDegrees(Math.atan2(-to.x,to.z)),0);
                }
                if(t==61)pause=h.position();
                if(t==77){
                    note("Movement after looking back "+pause.distanceTo(h.position()));
                    check(pause.distanceTo(h.position())<.25&&!acquired,"looking back arrests the approach");
                    advance();
                }
            }
            case 204 -> {
                if(t==300)check(noticed&&firstPursuit==0&&firstCall==0&&!acquired,"patient with an unaware player");
                if(contact||t>=880){
                    int intake=firstPursuit-firstCall;
                    check(firstCall>=360&&intake>=5&&intake<=10&&contact,
                        "patient stalk followed by a prompt charge");
                    note("Opening at "+firstCall+", hunt at "+firstPursuit+", contact="+contact+" at "+t);
                    advance();
                }
            }
            case 205,206,207 -> {
                if(t==8)forward=true;
                // The open corner allows an investigation. Check the interval
                // with a solid screen between both bodies, before it can flank.
                if(h.getZ()<3.5&&Math.abs(h.getX()-.5)<2&&p.getZ()>5.5&&h.peekSide()==0){
                    screenedClue|=heard;
                    leaked|=h.gazeId()==p.getId()||h.getTarget()==p||contact;
                }
                if(t==48){
                    double walked=p.position().distanceTo(initial);
                    note("Screened walk "+stage+" distance="+walked+" heard="+heard+" crouching="+p.isCrouching()+
                        " early clue="+screenedClue+" end="+h.position());
                    check(walked>1&&p.isCrouching()==(stage==205),"sustained movement behind cover");
                    check(!leaked&&!contact&&!acquired&&(stage==206||!noticed),"sound alone gives no visual target or hit");
                    check(stage==206?screenedClue:!heard,switch(stage){
                        case 205->"sneaking leaves no step clue";
                        case 206->"footsteps give a search clue around an open corner";
                        default->"walking in a sealed passage does not leak a clue";
                    });
                    advance();
                }
            }
            case 208 -> {
                if(t==120){
                    check(p.isCrouching()&&!noticed&&!acquired&&!contact&&firstPursuit==0,
                        "a quiet crouched player in darkness can stay hidden");
                    advance();
                }
            }
        }
    }
    private static void advance(){
        clear();forward=crouch=false;
        if(stage==208)finish(null);else next();
    }
}
