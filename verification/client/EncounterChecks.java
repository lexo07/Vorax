package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static io.github.lexlavelock.checks.Check.*;

/** Run on the integrated server. Movements are in blocks per server tick. */
final class EncounterChecks {
    static final boolean baseline=Boolean.getBoolean("vorax.baseline");
    static final int[] MOVES={Hunter.SWIPE,Hunter.REEL,Hunter.MAUL,Hunter.RAKE};
    static final String[] PATHS={"still","walk across","backpedal","sprint across","sprint away","late sidestep","cover"};
    static volatile int sample;
    static int contact,count;
    static Object feeding;
    static Vec3 start;
    static boolean raised,attacked;
    static volatile double nearestFace=Double.POSITIVE_INFINITY;
    static volatile int biteFrames;
    static void measureBite(Object pose)throws Exception{
        // The regular side bite must leave the skull in front of the player.
        // The separate execution intentionally encloses the camera.
        if(sample!=2||!(boolean)field(pose,"headValid")||!(field(pose,"sight") instanceof Vec3 eye))return;
        var skull=(org.joml.Matrix4f)field(pose,"solvedHead");
        var point=new org.joml.Vector3f((float)eye.x,(float)eye.y,(float)eye.z);
        new org.joml.Matrix4f(skull).invert().transformPosition(point);
        nearestFace=Math.min(nearestFace,point.z-4./12);
        biteFrames++;
    }
    static double moved;
    static int chase,attempts,previous,caught,followed;
    static final String[] RUNS={"circle left","circle right","back up","run","weave","reverse"};
    static volatile boolean walk;
    static boolean sprinted,ranged;
    static int movingTicks;

    /** Real client movement packets, with separate melee and ranged starts. */
    static void play() throws Exception {
        if(stage==0){
            hall();fill(-5,0,-22,5,4,22,Blocks.AIR);
            armor(true);stage=110;age=0;return;
        }
        ++age;
        if(stage<=111){
            if(age==1){
                clear();p.removeAllEffects();p.setHealth(20);p.invulnerableTime=0;
                p.getFoodData().setFoodLevel(20);teleport(.5,ranged?-10.5:-15.5,0,0);
                sprinted=false;chase=landed=movingTicks=0;
            }
            if(age==10){
                h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-18.25,0,0);
                l.addFreshEntity(h);h.getRandom().setSeed(472);
            }
            if(age<12)return;
            if(age==12){
                start=p.position();walk=true;
                if(ranged){
                    var arrow=EntityType.ARROW.create(l);
                    arrow.setOwner(p);arrow.setPos(h.getX(),h.getY()+1.7,h.getZ()+.35);
                    check(h.hurt(p.damageSources().arrow(arrow,p),2),"provoked by simulated arrow hit");
                }else check(h.hurt(p.damageSources().playerAttack(p),2),"provoked during getaway");
            }
            if(p.isSprinting())sprinted=true;
            if(walk&&p.isSprinting()==(stage==111)&&p.getZ()>start.z+.05)movingTicks++;
            if(h.phase()==Hunter.Phase.HUNT&&chase==0)chase=age;
            if(h.action()==Hunter.HOLD||landed>0||age>=138||p.getZ()>20){
                walk=false;
                double run=p.position().distanceTo(start);
                note("Play "+stage+" ranged="+ranged+" sprint="+sprinted+" travel="+run+" ticks="+age+" pursuit="+chase+
                    " attack="+h.action()+" hits="+landed+" health="+p.getHealth());
                if(!ranged)check(chase>12&&chase-12<=8,"close hit starts a charge promptly");
                check(sprinted==(stage==111)&&movingTicks>=10&&run>(ranged?5:1.5),
                    "client sustained "+(stage==111?"sprint":"walk")+(ranged?" after arrow":" after melee hit"));
                check(chase>0&&(h.action()==Hunter.HOLD||landed==1)&&p.getZ()<20,"caught in open passage");
                clear();next();
                if(stage==112&&!ranged){ranged=true;stage=110;}
            }
            return;
        }
        if(stage==112){
            if(age==1){
                p.setGameMode(GameType.CREATIVE);p.setHealth(20);p.removeAllEffects();
                teleport(.5,2.4,180,0);landed=0;
                h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,.5,0,0);l.addFreshEntity(h);
            }
            if(age==6)check(h.hurt(p.damageSources().playerAttack(p),2),"Creative response started");
            if(age>6)checkSafe();
            if(age==212){
                check(p.getHealth()==20&&landed==0&&field(h,"prey")==null&&h.getTarget()==null&&
                    h.phase()==Hunter.Phase.STALK,"Creative response expires and returns to patrol");
                clear();next();
            }
            return;
        }
        if(stage==113){
            if(age==1){
                teleport(.5,2.3,180,0);
                h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,.5,0,0);l.addFreshEntity(h);
            }
            if(age==5){
                h.hurt(p.damageSources().playerAttack(p),1);
                var f=new net.minecraft.server.level.ServerPlayer(l.getServer(),l,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Caver"),
                    net.minecraft.server.level.ClientInformation.createDefault());
                f.setPos(.5,Y,9.5);meter(f,100);
                call(h,"choose",l,java.util.List.of(p,f));
                check(field(h,"prey")==f,"Survival quarry wins over closer Creative aggressor");
                h.invulnerableTime=0;h.hurt(p.damageSources().playerAttack(p),2);
                check(field(h,"prey")==f,"Creative damage cannot divert a Survival hunt");
                clear();next();
            }
            return;
        }
        if(stage==114){
            var feed=(net.neoforged.neoforge.common.ModConfigSpec.BooleanValue)field(Vorax.class,"FEED");
            if(age==1){
                feed.set(false);teleport(.5,-8,0,0);
                h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,.5,0,0);l.addFreshEntity(h);
                meal=EntityType.ZOMBIE.create(l);meal.moveTo(.5,Y,2.5,180,0);
                meal.setNoAi(true);meal.setOnGround(true);l.addFreshEntity(meal);
            }
            if(h.action()==Hunter.FEED||!meal.isAlive())throw new AssertionError("feeding while disabled");
            if(age==110){
                check(h.getTarget()==null,"feeding disabled on patrol");feed.set(true);
                clear();meal.discard();finish(null);
            }
        }
    }

    /** Real damage source starts the fight. No forced target, phase, move or cooldown. */
    static void duel() throws Exception {
        if(stage==0){
            hall();fill(-5,0,-22,5,4,22,Blocks.AIR);
            armor(true);stage=104;age=0;return;
        }
        int kind=sample%RUNS.length;
        if(++age==1){
            clear();p.removeAllEffects();p.setHealth(20);p.invulnerableTime=0;
            p.setSprinting(false);teleport(.5,-9.1,180,0);
            chase=attempts=previous=landed=0;
        }
        if(age==5){
            h=Vorax.TYPE.get().create(l);h.moveTo(.5,Y,-11.5,0,0);
            l.addFreshEntity(h);h.getRandom().setSeed(187+sample*733L);
        }
        if(age==7&&!h.hurt(p.damageSources().playerAttack(p),3))throw new AssertionError("attack refused");
        if(age<7)return;
        if(h.phase()==Hunter.Phase.HUNT&&chase==0)chase=age;
        int action=h.action();
        if(action!=previous){
            for(int move:MOVES)if(action==move)attempts++;
            previous=action;
        }
        boolean grab=action==Hunter.HOLD,damage=landed>0;
        if(grab||damage||age>144){
            if(kind==3&&!baseline)check(attempts>0||grab,"pursuit at sprint speed produces a real attack");
            if(grab||damage)caught++;
            if(chase>0)followed++;
            note("Duel "+sample+" "+RUNS[kind]+" pursuit="+chase+" ticks="+age+" attempts="+attempts+
                " result="+(grab?"grip":damage?"hit":"escaped")+" gap="+p.distanceTo(h));
            if(landed>1||!p.isAlive())throw new AssertionError("unexpected damage");
            clear();age=0;
            if(++sample==RUNS.length*2){
                note("Duel total "+caught+"/"+sample+" reached, "+followed+" hunts");
                check(followed==sample,"every provocation started a hunt");
                if(!baseline)check(caught>=9,"persistent pressure against varied movement");
                finish(null);
            }
            return;
        }
        if(chase==0)return;
        int t=age-chase+1;
        // Use the same trajectory and capped horizontal speed for both builds.
        double x=.5,z=-9.1;
        if(kind<=1){
            double phase=t*.215/2.4;
            x+=Math.sin(phase)*2.4*(kind==0?1:-1);z=-11.5+Math.cos(phase)*2.4;
        }else if(kind<=3){
            z+=t*(kind==2?.17:.28);
        }else if(kind==4){
            x+=1.55*Math.sin(t*.108);z+=t*.134;
        }else x+=2.1*Math.sin(t*.13);
        float yaw=(float)Math.toDegrees(Math.atan2(x-h.getX(),h.getZ()-z));
        boolean sprint=kind==3||kind==5;
        p.setSprinting(sprint);
        teleport(x,z,sprint?(kind==3?0:(Math.cos(t*.13)>0?-90:90)):yaw,0);
    }

    static void tick() throws Exception {
        if(stage==0){
            hall();fill(-5,0,-22,5,4,22,Blocks.AIR);
            p.setGameMode(GameType.CREATIVE);teleport(.5,-7,0,0);
            stage=101;age=0;return;
        }
        age++;
        if(stage==101){
            if(age==25){
                l.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4),"summon vorax:vorax 0.5 16 0.5");
                h=l.getEntitiesOfClass(Hunter.class,p.getBoundingBox().inflate(15)).getFirst();
                h.getRandom().setSeed(1729);start=h.position();
                meal=EntityType.ZOMBIE.create(l);meal.moveTo(.5,Y,5.5,180,0);
                meal.getRandom().setSeed(821);
                l.addFreshEntity(meal);
            }
            if(age<25)return;
            if(age%20==0&&age<165)note("Patrol "+age+" "+h.report()+" "+h.position()+" zombie="+meal.position()+
                " grounded="+meal.onGround()+" goal="+field(h,"goal"));
            if(h.action()==Hunter.FEED||feeding!=null){
                if(feeding==null)feeding=field(h,"roaming");
                if(meal.isAlive()&&field(feeding,"meal")!=null&&(age%5==0||h.action()!=Hunter.FEED))
                    note("Feeding "+age+" active="+h.action()+" stable="+call(h,"stable")+" upright="+call(h,"upright")+
                        " contact="+call(feeding,"contact",h,l)+" grounded="+meal.onGround()+" origin="+field(feeding,"start")+
                        " hand="+field(feeding,"point")+" zombie="+meal.position()+" velocity="+meal.getDeltaMovement());
                if(h.action()!=Hunter.FEED)feeding=null;
            }
            moved=Math.max(moved,h.position().distanceTo(start));
            raised|=meal.getY()>Y+.48;
            if(age==165){
                boolean eaten=!meal.isAlive()&&!l.getEntitiesOfClass(Remains.class,h.getBoundingBox().inflate(6)).isEmpty();
                note("Encounter Creative summon travel="+moved+" raised="+raised+" remains="+eaten);
                if(!baseline){
                    check(moved>2,"summoned Vorax moves in Creative");
                    check(raised&&eaten,"zombie lifted, killed and remains left without Survival player");
                }
                meal.discard();
                teleport(h.getX(),h.getZ()+1.94,180,0);
                p.setHealth(20);landed=0;
            }
            if(age==170){
                check(h.hurt(p.damageSources().playerAttack(p),2),"creative attack accepted");
            }
            if(age>170){
                if(age%10==0)note("Response "+age+" "+h.report()+" gap="+h.distanceTo(p)+" move="+h.action()+
                    " lock="+(h.getTarget()==p)+" upright="+call(h,"upright")+" valid="+call(h,"valid",p));
                for(int move:MOVES)attacked|=h.action()==move;
                checkSafe();
            }
            if(age==250){
                note("Encounter Creative counterattack="+attacked+" health="+p.getHealth());
                if(!baseline)check(attacked,"provocation produces a counterattack");
                check(p.getHealth()==20&&landed==0,"creative immunity");
                clear();p.setGameMode(GameType.SURVIVAL);armor(true);next();
            }
            return;
        }
        if(stage==102)matrix();
        else if(stage==103)egg();
    }
    static void checkSafe(){
        if(h.action()==Hunter.HOLD||p.getHealth()!=20||!p.isAlive())throw new AssertionError("unsafe Creative reaction");
    }

    static void matrix() throws Exception {
        int kind=sample/MOVES.length, move=MOVES[sample%MOVES.length];
        if(age==1){
            clear();fill(-4,0,1,4,3,1,Blocks.AIR);
            p.setHealth(20);p.invulnerableTime=0;landed=0;loss=0;
            teleport(.5,2.38,180,0);
        }
        if(age==4){spawn(0,Hunter.Phase.HUNT);field(h,"attackAt",9999);}
        if(age==6){
            call(h,"beginStrike",move);field(h,"attackAt",9999);
            contact=6+(int)call(Hunter.class,"windup",move);start=h.position();
        }
        if(age>=6&&age<contact){
            if(landed!=0)throw new AssertionError("early hit");
            int n=age-5;
            switch(kind){
                case 1 -> teleport(.5+.215*n,2.38,180,0);
                case 2 -> teleport(.5,2.38+.17*n,180,0);
                case 3 -> teleport(.5-.28*n,2.38,180,0);
                case 4 -> teleport(.5,2.38+.28*n,180,0);
                case 5 -> {if(age==contact-2)teleport(2.5,2.38,180,0);}
                case 6 -> {if(age==contact-3)fill(-4,0,1,4,3,1,Blocks.DEEPSLATE);}
            }
        }
        if(age<7||age!=contact+2)return;
        if(landed>1)throw new AssertionError("duplicate hit");
        if(landed==1)count++;
        note("Sample "+PATHS[kind]+" move="+move+" hits="+landed+" advance="+start.distanceTo(h.position()));
        if(++sample%MOVES.length==0){
            note("Matrix "+PATHS[kind]+" "+count+"/4");
            if(kind==0)check(count==4,"each attack connects on a stationary player");
            if(!baseline&&kind>=1&&kind<=3)check(count>=2&&count<4,"movement punishes heavy windups but quick strikes catch "+PATHS[kind]);
            if(kind>=5)check(count==0,"counterplay "+PATHS[kind]);
            count=0;
        }
        age=0;
        if(sample==PATHS.length*MOVES.length){clear();if(baseline)finish(null);else next();}
    }
    static void egg() throws Exception {
        if(age==1){
            note("Side bite camera gap "+nearestFace+" over "+biteFrames+" rendered frames");
            check(biteFrames>0&&nearestFace>.36,"a normal side bite leaves room in front of the camera");
            fill(-4,0,1,4,3,1,Blocks.AIR);
            p.setGameMode(GameType.CREATIVE);
            teleport(.5,-3,0,0);p.setHealth(20);landed=0;
            Item item=BuiltInRegistries.ITEM.get(ResourceLocation.parse("vorax:vorax_spawn_egg"));
            check(item instanceof SpawnEggItem&&SpawnEggItem.byId(Vorax.TYPE.get())==item,"Vorax spawn egg mapping");
            var stack=new ItemStack(item);
            check(stack.getHoverName().getString().equals("Vorax Spawn Egg"),"egg name");
            check(mc.getItemRenderer().getItemModelShaper().getItemModel(stack)!=mc.getModelManager().getMissingModel(),"baked egg model");
            CreativeModeTabs.tryRebuildTabContents(l.enabledFeatures(),true,l.registryAccess());
            var tab=BuiltInRegistries.CREATIVE_MODE_TAB.get(CreativeModeTabs.SPAWN_EGGS);
            check(tab.getDisplayItems().stream().filter(i->i.is(item)).count()==1,"listed once on Spawn Eggs tab");
            p.setItemInHand(InteractionHand.MAIN_HAND,stack);
            var hit=new BlockHitResult(new Vec3(.5,Y,.5),Direction.UP,at(0,-1,0),false);
            stack.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit));
            var group=l.getEntitiesOfClass(Hunter.class,p.getBoundingBox().inflate(8));
            check(group.size()==1,"using the egg creates exactly one Vorax");
            h=group.getFirst();h.getRandom().setSeed(2033);
            start=h.position();moved=0;
            p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        }
        moved=Math.max(moved,h.position().distanceTo(start));
        if(age==72){
            check(moved>2&&h.getTarget()==null&&field(h,"prey")==null,"unprovoked egg patrol, Creative observer ignored");
            check((int)field(h,"searches")<6,"bounded patrol planning");
            p.setGameMode(GameType.SPECTATOR);
        }
        if(age==90){
            check(h.getTarget()==null&&field(h,"prey")==null,"spectator never selected");
            p.setGameMode(GameType.SURVIVAL);armor(true);
            teleport(h.getX(),h.getZ()+1.9,180,0);
        }
        if(age==102)check(field(h,"prey")==p,"egg patrol yields to Survival player");
        if(landed>0||age==185){
            check(landed==1&&p.getHealth()<20,"egg spawn attacks after game mode change");
            clear();finish(null);
        }
    }
}
