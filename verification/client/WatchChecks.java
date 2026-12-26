package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.Hunter;
import io.github.lexlavelock.vorax.Vorax;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
import java.util.Set;
import static io.github.lexlavelock.checks.Check.*;

/** Real survival encounters in reproducible terrain. Only these tests fast-forward the spawn clock. */
final class WatchChecks {
    private static final Set<String> calls=Set.of("scrape","lurking","warning","rumble","rattle","breath");
    private static volatile int warnings;
    private static boolean wet,bank,ate,raised;
    private static Zombie walker;
    private static double best;
    private static int bites,casts,other;
    private static Object director;
    private static volatile int samples;
    private static volatile double outer,left,right,headroom;
    static void frame(Hunter client,Object pose)throws Exception{
        if(stage<404||stage>407||client.getZ()<-3||client.getZ()>2)return;
        if(client.body()!=(stage==406?Hunter.BENT:Hunter.LOW))return;
        var arms=(Vec3[])field(pose,"palms");
        if(arms[0]==null||arms[1]==null)return;
        double a=Math.abs(arms[0].x),b=Math.abs(arms[1].x);
        outer=Math.max(outer,Math.max(a,b));
        left+=a;right+=b;
        headroom=Math.max(headroom,(float)field(pose,"headSpace"));
        samples++;
    }
    private static final String NS="io.github.lexlavelock.vorax.";

    static void heard(String sound){
        if(calls.contains(sound))warnings++;
    }
    private static void clock() throws Exception {
        var type=Class.forName(NS+"Encounter$Clock");
        var rng=RandomSource.create(71239);
        int now=0,min=100,max=0;
        boolean valid=true;
        for(int i=0;i<4096;i++){
            int n=(int)call(type,"arrival",rng,false);
            if(n==0)now++;else {valid&=n>=3&&n<=36;min=Math.min(n,min);max=Math.max(n,max);}
        }
        check(valid&&now>1190&&now<1540&&min==3&&max==36,"warn once, immediate "+now+"/4096, otherwise "+min+" to "+max+" s");
        var rule=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        rule.set(true,l.getServer());
        try {
            director=call(Class.forName(NS+"Encounter"),"of",l);
            var clocks=(Map<?,?>)field(director,"clocks");
            call(director,"advance",l);
            var c=clocks.get(p.getUUID());
            check(c!=null&&!(boolean)field(c,"fast")&&(int)field(c,"warnings")==0,"natural underground clock created without a command");
            if(c==null)return;
            int delay=(int)field(c,"remaining");
            check(delay>0,"unwarned wait "+delay+" seconds");
            field(c,"remaining",1);
            // Each call below is an ordinary once-per-second pass. No direct spawn call.
            for(int i=0;i<68;i++){
                call(director,"advance",l);
                var hunters=l.getEntitiesOfClass(Hunter.class,p.getBoundingBox().inflate(40));
                if(!hunters.isEmpty()){
                    h=hunters.getFirst();
                    check(hunters.size()==1&&h.phase()==Hunter.Phase.STALK&&h.distanceTo(p)>=9.95,"natural stalker after "+i+" s");
                    break;
                }
                if(clocks.get(p.getUUID())!=c)break;
            }
            check((int)field(c,"warnings")==1&&h!=null,"clock reaches placement after a single warning");
            if(h!=null)clear();
        }finally{rule.set(false,l.getServer());}
    }
    private static boolean allowed(int x,int y,int z)throws Exception {
        var b=at(x,y,z);
        return (boolean)call(Class.forName(NS+"Wading"),"allowed",l,b,l.getBlockState(b));
    }
    private static void sample()throws Exception {
        field(h,"nextGrab",0);
        call(h,"attack");
        if(h.action()==Hunter.BITE){bites++;call(h,"abortBite");}
        else if(h.action()==Hunter.HOLD){casts++;call(h,"letGo");}
        else other++;
    }

    static void tick()throws Exception{
        if(stage==0){hall();stage=400;}
        if(++age==1){
            clear();wet=bank=raised=ate=false;best=100;
            armor(true);p.removeAllEffects();p.setHealth(20);p.invulnerableTime=0;
            p.getFoodData().setFoodLevel(20);
            fill(-5,0,-23,5,4,23,Blocks.AIR);
            fill(-5,-2,-23,5,-1,23,Blocks.DEEPSLATE);
            switch(stage){
            case 400 -> {
                teleport(.5,1.5f,0,0);warnings=0;
                fill(-5,0,-9,1,4,-8,Blocks.DEEPSLATE);
                fill(-1,0,8,5,4,9,Blocks.DEEPSLATE);
            }
            case 401 -> {
                fill(-5,-1,-6,5,-1,4,Blocks.WATER);
                fill(4,-2,-18,4,-1,-18,Blocks.WATER);
                fill(-4,-1,-18,-4,-1,-18,Blocks.LAVA);
                check(allowed(0,-1,0)&&!allowed(4,-1,-18)&&!allowed(4,-2,-18)&&!allowed(-4,-1,-18),
                    "one block has footing, both depths in the pool and lava are excluded");
                teleport(.5,10.5f,180,0);
            }
            case 402 -> teleport(.5,2.55f,180,0);
            case 403 -> teleport(.5,16.5f,0,0);
            case 404,405,406,407 -> {
                int roof=stage==406?2:1;
                fill(-5,roof,-9,5,4,8,Blocks.DEEPSLATE);
                if(stage==407){
                    var slab=Blocks.STONE_SLAB.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.SlabBlock.TYPE,net.minecraft.world.level.block.state.properties.SlabType.TOP);
                    for(var at:BlockPos.betweenClosed(at(-5,1,-9),at(5,1,8)))l.setBlock(at,slab,18);
                }
                if(stage==404||stage==406)fill(-5,0,-9,-1,roof-1,8,Blocks.DEEPSLATE);
                if(stage==404)fill(1,0,-9,5,roof-1,8,Blocks.DEEPSLATE);
                left=right=outer=headroom=samples=0;
                teleport(.5,13.5f,180,6);
            }
            }
        }
        switch(stage){
        case 400 -> {
            if(age==32)clock();
            if(age>=66){check(warnings==1,"client received "+warnings+" natural warning sound(s)");next();}
        }
        case 401 -> {
            if(age==8){spawn(-12,Hunter.Phase.HUNT);field(h,"nextLeap",999);field(h,"attackAt",999);}
            if(age<9)return;
            wet|=h.isInWater()&&h.getY()<Y-.5;
            bank|=h.phase()==Hunter.Phase.BANK;
            best=Math.min(best,h.distanceTo(p));
            if(best<3.15||age>=165){
                check(wet&&!bank&&best<3.15,"chase through eleven blocks of shallow water, distance "+best+", bank="+bank+" "+h.report());
                next();
            }
        }
        case 402 -> {
            if(age==7){
                spawn(0,Hunter.Phase.HUNT);h.setSilent(true);field(h,"attackAt",999);
                h.getRandom().setSeed(74453);
            }
            if(age==17){
                check((boolean)call(Hunter.class,"wounded",6f,20f)&&!(boolean)call(Hunter.class,"wounded",6.1f,20f)
                    &&(boolean)call(Hunter.class,"wounded",12f,40f),"threshold scales with max HP");
                p.setHealth(6);
            }
            if(age>=18&&age<50){
                for(int i=0;i<8;i++)sample();
                field(h,"attackAt",999);
            }
            if(age==50){
                check(bites>=95&&bites<=161&&casts+bites==256,"eligible wounded attacks "+bites+" bites, "+casts+" casts, "+other+" fallback");
                next();
            }
        }
        case 403 -> {
            if(age==6){
                spawn(0,Hunter.Phase.STALK);
                field(h,"watchFor",550);
                h.getRandom().setSeed(3585);
            }
            if(age==38){
                walker=EntityType.ZOMBIE.create(l);walker.moveTo(2.5,Y,-2.5,0,0);
                l.addFreshEntity(walker);
            }
            if(age<39)return;
            raised|=walker.isAlive()&&walker.getY()>=Y+.55&&h.action()==Hunter.FEED;
            ate|=!walker.isAlive()&&h.action()==Hunter.FEED;
            if(ate||age>=236){
                check(ate&&raised&&h.getTarget()!=p&&p.getHealth()==20,"late-arriving moving zombie lifted while stalking "+h.report());
                if(walker.isAlive())walker.discard();
                clear();next();
            }
        }
        case 404,405,406,407 -> {
            if(age==10){spawn(-7,Hunter.Phase.HUNT);field(h,"nextLeap",999);field(h,"attackAt",999);}
            if(age<=10)return;
            if(age>=182||h.getZ()>4){
                double a=left/Math.max(1,samples),b=right/Math.max(1,samples);
                boolean open=switch(stage){
                    case 404 -> outer<.354;
                    case 406 -> Math.min(a,b)<.36&&Math.max(a,b)>.51;
                    case 407 -> headroom>.32&&headroom<.53&&Math.min(a,b)>.53;
                    default -> Math.min(a,b)>.52;
                };
                check(h.getZ()>4&&samples>2&&open,"passage "+stage+" measured "+samples+" rendered frames, palms "+a+", "+b+" headroom "+headroom+" peak "+outer);
                clear();if(stage==407)finish(null);else next();
            }
        }
        }
    }
}
