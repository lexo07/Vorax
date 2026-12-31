package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Run without a world. Exercises observations, never reads a player. */
public final class PursuitCheck {
    private static final Vec3 EYES = new Vec3(14, 0, 0);
    private static final Vec3 LOOK = new Vec3(-1, 0, 0);

    private static void require(boolean ok, String issue) {
        if (!ok) throw new AssertionError(issue);
    }

    private static void warningIntervals(){
        var rng=net.minecraft.util.RandomSource.create(34419L);
        for(int base:new int[]{5,301,300,86400}){
            int spread=base/2,early=0,late=0,immediate=0;
            long sum=0;
            for(int i=0;i<16384;i++){
                int first=Encounter.Clock.delay(rng,base,false);
                int repeat=Encounter.Clock.delay(rng,base,true);
                require(first>=base&&first<=base*2,"First warning outside configured range");
                require(Math.abs(repeat-base*2)<=spread,"Repeat warning outside configured range");
                if(repeat<base*2)early++;
                if(repeat>base*2)late++;
                sum+=repeat;
                int arrival=Encounter.Clock.arrival(rng,false);
                if(arrival==0)immediate++;
                else require(arrival>=3&&arrival<=36,"Invalid delay after a single warning");
            }
            require(early>5500&&late>5500&&Math.abs(sum/16384.-base*2)<.03*spread,
                "Predictable or biased repeat warning");
            require(immediate>5100&&immediate<5850,"Skewed immediate arrival chance");
        }
        System.out.println("Checked 65,536 first warnings, repeat waits and arrival windows.");
    }

    private static void encounters(){
        var hidden=EncounterHistory.Lesson.HID;
        var stop=EncounterHistory.Lesson.STOPPED;
        var escape=EncounterHistory.Lesson.ESCAPED;
        var tag=new net.minecraft.nbt.CompoundTag();
        for(int n=0;n<10;n++)EncounterHistory.update(tag,hidden,500,false);
        require(EncounterHistory.strength(tag,hidden,500)==3,"Repeated sightings overflowed");
        require(EncounterHistory.strength(tag,stop,500)==0,"Habits crossed over");
        EncounterHistory.update(tag,escape,500,false);
        EncounterHistory.update(tag,stop,500,false);
        EncounterHistory.update(tag,stop,500+2800,false);
        require(EncounterHistory.strength(tag.copy(),stop,3300)==2,"Save lost a lesson");
        require(EncounterHistory.strength(new net.minecraft.nbt.CompoundTag(),hidden,500)==0,"Shared history between cavers");
        require(EncounterHistory.strength(tag,hidden,499)==0,"Applied future memory");
        require(EncounterHistory.strength(tag,escape,500+96000)==0,"Another lesson refreshed an old escape");
        require(EncounterHistory.strength(tag,hidden,500+192000)==1,"Lessons did not fade separately");
        require(EncounterHistory.strength(tag,hidden,500+288000)==0,"Old encounters stayed permanent");
        EncounterHistory.update(tag,hidden,3500,true);
        require(EncounterHistory.strength(tag,hidden,3500)==0&&EncounterHistory.strength(tag,stop,3500)==2,
            "Surprise was repeated or affected a different lesson");
        require(CaveReading.classify(1,1,0,0)==CaveReading.Shape.POCKET,"Missed a dead end");
        require(CaveReading.classify(2,2,0,0)==CaveReading.Shape.PASSAGE,"Missed a tunnel");
        require(CaveReading.classify(3,3,1,0)==CaveReading.Shape.FORK,"Missed a junction");
        require(CaveReading.classify(4,4,4,0)==CaveReading.Shape.HALL,"Missed an open gallery");
        require(CaveReading.classify(1,1,0,1)==CaveReading.Shape.DROP,"Called a ledge a trap");
        require(CaveReading.classify(0,0,0,0)==CaveReading.Shape.UNKNOWN,"Invented an exit");
        CaveReading cave=new CaveReading();
        cave.confirm(10,Vec3.ZERO,CaveReading.Shape.FORK);
        cave.confirm(23,LOOK,CaveReading.Shape.PASSAGE);
        require(cave.entrance(27,EYES)==null,"Waited at the entrance immediately");
        require(Vec3.ZERO.equals(cave.entrance(80,EYES)),"Missed the observed threshold");
        require(cave.recent(80)==CaveReading.Shape.UNKNOWN,"Stale passage still changed pacing");
        require(cave.entrance(600,EYES)==null,"Chose a stale intercept");
        cave.confirm(65,EYES,CaveReading.Shape.HALL);
        require(cave.entrance(87,EYES)==null,"Kept the old exit in another chamber");
        cave.confirm(142,LOOK,CaveReading.Shape.POCKET);
        require(cave.entrance(189,LOOK)==null,"Guessed an entrance across a blind gap");
        for(var front:net.minecraft.core.Direction.Plane.HORIZONTAL){
            for(int side:new int[]{-1,1}){
                var corner=new Corner(BlockPos.ZERO,front,side);
                Vec3 foot=Vec3.atBottomCenterOf(corner.feet());
                Vec3 wall=foot.relative(front,2);
                for(double skew:new double[]{-2,0,1}){
                    Vec3 seen=wall.relative(front,12).relative(corner.openSide(),skew);
                    Vec3 back=foot.relative(front,-1).relative(corner.openSide(),corner.pillarOffset(seen,1));
                    require(back.lerp(seen,3./15).distanceToSqr(wall)<1.e-8,
                        "Retreat exposed the far side of a pillar");
                }
            }
        }
    }

    private static void cornerStride(){
        for(var normal:Surface.SIDES)for(int side:new int[]{-1,1})for(boolean back:new boolean[]{false,true}){
            Corner edge=new Corner(BlockPos.ZERO,normal,side);
            Vec3 lane=Vec3.ZERO.relative(normal,7);
            require(edge.facesLane(Vec3.ZERO,lane.relative(edge.openSide(),1)),"Rejected the lane along the corner");
            require(!edge.facesLane(Vec3.ZERO,lane.relative(edge.openSide(),3)),"Torso exposed on the return path");
            require(!edge.facesLane(Vec3.ZERO,lane.relative(edge.openSide(),-2)),"Peeking through the back wall");
            Vec3 from=new Vec3(-36.379,13,75.01);
            Vec3 travel=Vec3.ZERO.relative(normal,back?-1.04:.23).relative(edge.openSide(),back?-.81:1.13);
            int mark=CornerStep.encode(edge,travel,back);
            CornerStep step=new CornerStep();
            int lead=back?-side:side,plants=0;
            require(step.update(mark,from,true,false)==0&&step.lead==lead,"Wrong foot leads at the corner");
            Vec3 old=step.foot(-lead,0),next=step.foot(lead,1);
            for(int i=0;i<=70;i++){
                Vec3 pos=from.add(travel.scale(Math.min(1,i/60.)));
                float p=step.fraction(pos),first=step.swing(lead,p),last=step.swing(-lead,p);
                require(first==1||last==0,"Both feet in the air");
                require(p>=.49||step.foot(-lead,last).equals(old),"Sliding inside foot");
                require(p<=.39||step.foot(lead,first).equals(next),"Sliding outside foot");
                int plant=step.update(mark,pos,true,false);
                if(plant!=0)require(plant==(plants++==0?lead:-lead),"Wrong footfall order");
            }
            require(plants==2&&step.lift(lead,.5f)>.18,"Missed corner plant or flat swing");
            for(int i=0;i<20;i++)require(step.update(0,from.add(travel),true,true)==0,"Step echoed at rest");
            require(step.active()!=back,"Corner pose did not settle");
            step.update(0,from,false,false);
            require(!step.active(),"Corner contact survived a jump");
        }
        System.out.println("Checked both feet through a reveal and withdrawal on all four wall faces.");
    }

    private static void closeEncounters(){
        require(Corner.assess(6,true,true,true,true)==Corner.Response.BREAK,"Held a release while rushed");
        require(Corner.assess(13,false,false,false,false)==Corner.Response.WAIT,"Ignored a cautious stare");
        require(Corner.assess(12,true,false,false,false)==Corner.Response.BREAK,"Invited a rush");
        require(Corner.assess(9,false,false,false,true)==Corner.Response.WAIT,"Forgot a previous investigation");
        require(Corner.assess(13,false,true,false,true)==Corner.Response.YIELD,"Offered a bluff to a covered angle");
        require(Corner.assess(10,true,false,true,false)==Corner.Response.YIELD,"Challenged a player when injured");
        Vec3 forward=new Vec3(0,0,1);
        require(CeilingDust.inFront(new Vec3(0,4,-1),forward),"Missed an overhead hold");
        require(CeilingDust.inFront(new Vec3(-1,6,7),forward),"Missed a visible ceiling");
        for(Vec3 at:new Vec3[]{new Vec3(1,5,-5),new Vec3(5,3,0),new Vec3(1,1,3),new Vec3(0,8,11)})
            require(!CeilingDust.inFront(at,forward),"Threw dust from outside the player's path");
        int count=0;
        for(int tick=0;tick<=LastMeal.END;tick++)if(LastMeal.contact(tick))count++;
        require(count==3&&LastMeal.contact(24)&&LastMeal.contact(54)&&LastMeal.contact(88),"Bite timing drift");
    }

    public static void main(String[] args) {
        closeEncounters();
        require(CornerStep.remaining(LOOK,LOOK.add(.01,.045,0))<.00016,"A small vertical offset cancelled a completed step");
        require(CornerStep.remaining(LOOK,LOOK.add(0,.045,.02))>.00025,"Declared a lateral step complete too early");
        cornerStride();
        encounters();
        warningIntervals();
        PursuitMemory cautious = new PursuitMemory();
        PursuitMemory runner = new PursuitMemory();
        cautious.finishedStare(20,Vec3.ZERO,EYES);
        require(cautious.sameStare(170,LOOK,EYES.add(0,0,1)),"Repeated a stationary standoff");
        require(!runner.sameStare(170,LOOK,EYES),"Standoff leaked across players");
        require(!cautious.sameStare(170,LOOK.add(0,0,5),EYES),"Ignored a change of cover");
        require(!cautious.sameStare(170,LOOK,EYES.add(0,4,0)),"Ignored a change of floor");
        require(!cautious.sameStare(510,LOOK,EYES),"Replayed a stale confrontation");
        for (int t = 0; t < 36; t++) cautious.observe(t, EYES, LOOK, Vec3.ZERO);
        require(cautious.watching() && !cautious.watchful(), "Continuous gaze counted twice");
        for (int t = 36; t < 46; t++) cautious.observe(t, EYES, LOOK.reverse(), Vec3.ZERO);
        require(!cautious.watching(), "Looking away should release the gaze");
        for (int t = 46; t < 51; t++) cautious.observe(t, EYES, LOOK, Vec3.ZERO);
        require(cautious.watchful() && !runner.watchful(), "Gaze history mixed between players");
        for (int t = 51; t < 64; t++) cautious.observe(t, EYES.add((50 - t) * .15, 0, 0), LOOK, Vec3.ZERO);
        require(cautious.pressing() && !runner.pressing(), "Deliberate approach was lost");
        cautious.resume(340);
        require(!cautious.watching() && !cautious.watchful() && !cautious.pressing(), "Old pressure persisted");

        for (int t = 0; t <= 12; t++) runner.observe(t, EYES.add(0, 0, t * .24), LOOK, Vec3.ZERO);
        Vec3 lead = runner.intercept(12, Vec3.ZERO, 14);
        require(lead != null && lead.z > 12 * .24 && lead.z - 12 * .24 <= 2.8, "Missing or excessive lead");
        require(runner.intercept(13, Vec3.ZERO, 14) == null, "Predicted an unseen player's position");
        require(runner.intercept(12, Vec3.ZERO, 3) == null, "Predicted inside attack range");
        runner.observe(13, EYES.add(0, 0, 11 * .24), LOOK, Vec3.ZERO);
        require(!runner.running() && runner.intercept(13, Vec3.ZERO, 14) == null, "Led across a reversal");
        for (int t = 14; t <= 24; t++) runner.observe(t, EYES.add(0, 0, (24 - t) * .24), LOOK, Vec3.ZERO);
        require(runner.intercept(24, Vec3.ZERO, 14).z < 0, "Did not relearn the changed direction");
        for (int t = 25; t <= 32; t++) runner.observe(t, EYES.add(0, 0, (t - 24) * .24), LOOK, Vec3.ZERO);
        Vec3 shorter = runner.intercept(32, Vec3.ZERO, 14);
        require(shorter != null && shorter.z - 8 * .24 < lead.z - 12 * .24, "Ignored repeated baiting");
        runner.observe(33, EYES.add(0, 0, 20), LOOK, Vec3.ZERO);
        require(!runner.running(), "Treated a teleport as a sprint");

        runner.hear(EYES, 100);
        require(runner.heading().lengthSqr() == 0, "Single sound gave away heading");
        runner.hear(EYES.add(0, 0, -1), 105);
        runner.hear(EYES.add(0, 0, 1), 102);
        require(Math.abs(runner.heading().z + .2) < 1.e-6, "A stale sound overwrote recent evidence");
        require(runner.intercept(33, Vec3.ZERO, 14) == null, "Used sound alone for interception");
        runner.hear(EYES.add(0, 0, 1), 131);
        require(runner.heading().lengthSqr() == 0, "Combined unrelated sounds");

        // A second visit to the same blind junction can recall a witnessed
        // turn. It cannot reveal a different player's turn or overrule sound.
        for(int sign:new int[]{-1,1}){
            PursuitMemory witness=new PursuitMemory();
            for(int i=0;i<=10;i++)witness.observe(i,EYES.add((i-10)*.2,0,0),LOOK,Vec3.ZERO);
            for(int i=1;i<=6;i++)witness.observe(10+i,EYES.add(0,0,sign*i*.2),LOOK,Vec3.ZERO);
            require(witness.familiarExit(25,EYES)==null,"Used the first turn to predict itself");
            for(int i=0;i<=10;i++)witness.observe(45+i,EYES.add((i-10)*.2,0,0),LOOK,Vec3.ZERO);
            Vec3 way=witness.familiarExit(130,EYES);
            require(way!=null&&way.z*sign>.9,"Did not recall a witnessed exit");
            require(witness.familiarExit(130,EYES.add(0,2,0))==null,"Borrowed a turn from another floor");
            require(witness.familiarExit(130,EYES.add(5,0,0))==null,"Reused a turn elsewhere");
            require(witness.familiarExit(300,EYES)==null,"Used an old turn without a recent approach");
            require(cautious.familiarExit(130,EYES)==null,"Learned another player's route");
            for(int i=0;i<=10;i++)witness.observe(140+i,EYES.add((10-i)*.2,0,0),LOOK,Vec3.ZERO);
            require(witness.familiarExit(170,EYES)==null,"Predicted an exit from the wrong approach");
            for(int i=0;i<=10;i++)witness.observe(220+i,EYES.add((i-10)*.2,0,0),LOOK,Vec3.ZERO);
            witness.hear(EYES.add(0,0,-sign),3000);
            require(witness.familiarExit(240,EYES)==null,"Old turn overruled a sound");
            for(int i=0;i<=10;i++)witness.observe(620+i,EYES.add((i-10)*.2,0,0),LOOK,Vec3.ZERO);
            require(witness.familiarExit(650,EYES)==null,"Failed to forget an old turn");
        }
        runner.checked(BlockPos.ZERO);
        require(runner.recent(new BlockPos(2, 0, 0)) && !cautious.recent(BlockPos.ZERO), "Branch memory leaked");
        for (int x = 4; x <= 16; x += 4) runner.checked(new BlockPos(x, 0, 0));
        require(!runner.recent(BlockPos.ZERO), "Old branch not evicted");
        runner.resume(540);
        require(!runner.recent(new BlockPos(16, 0, 0)) && !runner.running(), "Kept stale directions after a switch");
        PursuitMemory walker = new PursuitMemory();
        PursuitMemory sprint = new PursuitMemory();
        PursuitMemory crossing = new PursuitMemory();
        Vec3 ahead = new Vec3(1, 0, 0);
        for (int t = 0; t <= 14; t++) {
            walker.observe(t, new Vec3(12 + t * .216, 0, 0), ahead, Vec3.ZERO);
            sprint.observe(t, new Vec3(12 + t * .286, 0, 0), ahead, Vec3.ZERO);
            crossing.observe(t, new Vec3(12, 0, t * .216), ahead, Vec3.ZERO);
            if (t < 14) require(!walker.walkingAway(t, Vec3.ZERO), "Matched a short walk");
        }
        require(walker.walkingAway(14, Vec3.ZERO), "Ignored a sustained walk away");
        require(!walker.walkingAway(14, new Vec3(22, 0, 0)), "Followed an approaching walker");
        require(!walker.walkingAway(15, Vec3.ZERO), "Acted on an unseen step");
        require(!sprint.walkingAway(14, Vec3.ZERO), "Matched a sprint");
        require(!crossing.walkingAway(14, Vec3.ZERO), "Matched a crossing walker");
        require(Math.abs(sprint.recedingSpeed(14,Vec3.ZERO)-.286)<.00001,"Failed to follow sprint");
        require(crossing.recedingSpeed(14,Vec3.ZERO)==0,"Led a sidestep");
        require(sprint.recedingSpeed(14,new Vec3(20,0,0))==0,"Led an approaching player");
        require(sprint.recedingSpeed(15,Vec3.ZERO)==0,"Led an unseen player");
        for(int step=2;step<=4;step++){
            PursuitMemory run=new PursuitMemory();
            for(int t=0;t<=12;t++)
                run.observe(t,new Vec3(12+(t/step)*step*.27,0,0),ahead,Vec3.ZERO);
            require(run.recedingSpeed(12,Vec3.ZERO)>.18,"Grouped sprint mistaken for a turn");
            Vec3 end=new Vec3(12+12*.27,0,0);
            run.observe(13,step==2?end.add(-.22,0,0):step==3?end.add(0,0,.22):end.add(2,0,0),ahead,Vec3.ZERO);
            require(run.recedingSpeed(13,Vec3.ZERO)==0,"Led a reversal, sidestep or teleport");
        }
        for(int t=15;t<=18;t++)sprint.observe(t,new Vec3(12+14*.286,0,0),ahead,Vec3.ZERO);
        require(sprint.recedingSpeed(18,Vec3.ZERO)==0,"Led a stopped runner");
        walker.resume(15);
        require(!walker.walkingAway(15, Vec3.ZERO), "Matched a previous quarry's walk");
        require(walker.recedingSpeed(15,Vec3.ZERO)==0,"Led a previous quarry");

        PursuitMemory batched = new PursuitMemory();
        for (int t = 0; t <= 18; t++) {
            int sample = t == 7 || t == 8 ? 6 : t == 13 ? 12 : t;
            batched.observe(t, new Vec3(12 + sample * .216, 0, 0), ahead, Vec3.ZERO);
        }
        require(batched.walkingAway(18, Vec3.ZERO), "Mistook grouped movement for a sprint");
        require(!batched.wary(18),"Mistook irregular packets for a sustained run");
        require(Math.abs(batched.walkingStep(18).x - .216) < .00001, "Wrong observed pace");
        require(batched.walkingStep(19).lengthSqr() == 0, "Extrapolated the walker through cover");
        batched.observe(20, new Vec3(16, 0, 0), ahead, Vec3.ZERO);
        require(!batched.walkingAway(20, Vec3.ZERO), "Filled a missing sighting");
        require(batched.walkingStep(20).lengthSqr() == 0, "Retained pre-cover speed");
        require(batched.recedingSpeed(20,Vec3.ZERO)==0,"Used pre-cover samples for a hook");
        for (int t = 21; t <= 30; t++)
            batched.observe(t, new Vec3(16 + (t - 20) * .216, 0, 0), ahead, Vec3.ZERO);
        require(!batched.walkingAway(30, Vec3.ZERO), "Mixed in samples from before the interruption");
        batched.observe(31, new Vec3(-10, 0, 0), ahead, Vec3.ZERO);
        require(batched.walkingStep(31).lengthSqr() == 0, "Counted a teleport as a walk");

        PursuitMemory wary = new PursuitMemory();
        PursuitMemory erratic = new PursuitMemory();
        for (int t = 0; t < 117; t++) {
            boolean check = t % 42 < 5;
            boolean glance = t < 5 || t >= 52 && t < 57 || t >= 82 && t < 87;
            wary.observe(t, EYES, check ? LOOK : LOOK.reverse(), Vec3.ZERO);
            erratic.observe(t, EYES, glance ? LOOK : LOOK.reverse(), Vec3.ZERO);
            require(!wary.aboutToLook(t), "Anticipated a look too soon");
        }
        require(wary.aboutToLook(117) && wary.aboutToLook(126), "Missed the next habitual glance");
        require(!runner.aboutToLook(126), "Learned a bystander's gaze");
        for (int t = 117; t <= 200; t++)
            require(!erratic.aboutToLook(t), "Inferred a cycle from irregular glances");
        require(!wary.aboutToLook(134) && !wary.aboutToLook(168), "Repeated an unconfirmed prediction");
        wary.resume(119);
        require(!wary.aboutToLook(126), "A switch kept a time-sensitive prediction");

        PursuitMemory worker = new PursuitMemory();
        worker.breakHeard(100, EYES);
        worker.breakHeard(100, EYES);
        worker.breakHeard(101, EYES.add(1, 0, 0));
        worker.breakHeard(116, EYES.add(0, 1, 0));
        require(!worker.working(117, EYES), "Duplicate break messages created a rhythm");
        worker.breakHeard(131, EYES.add(1, 0, 0));
        require(worker.working(132, EYES) && worker.approachSpeed(132) > 0, "Missed regular digging");
        require(worker.approachSpeed(143) == 0 && !worker.missedBeat(143), "Moved between impacts");
        require(worker.missedBeat(150) && worker.working(150, EYES), "Did not notice the pause");
        require(!worker.working(166, EYES), "Kept stalking to a stale rhythm");
        require(!worker.working(134, EYES.add(12, 0, 0)), "Carried the rhythm to a different tunnel");
        require(!runner.working(134, EYES), "Reacted to another player's mining");
        require(worker.listeningTime(143, EYES) == 0, "Listened before a missed beat");
        require(worker.listeningTime(166, EYES) == 21, "Did not wait after the last swing");
        require(worker.listeningTime(166, EYES.add(9, 0, 0)) == 0, "Waited beside an unrelated vein");
        require(worker.listeningTime(187, EYES) == 0, "Kept listening to an expired clue");
        worker.breakHeard(161, EYES);
        require(!worker.working(162, EYES), "A sudden change of pace did not break the rhythm");
        worker.breakHeard(191, EYES);
        require(worker.working(192, EYES), "Did not learn the slower rhythm");
        worker.breakHeard(221, EYES.add(8, 0, 0));
        require(!worker.working(222, EYES.add(8, 0, 0)), "Joined distant mining sounds");
        worker.breakHeard(236, EYES.add(8, 0, 1));
        worker.breakHeard(251, EYES.add(8, 0, 2));
        require(worker.working(253, EYES.add(8, 0, 0)), "Missed resumed digging");
        worker.resume(254);
        require(!worker.working(255, EYES.add(8, 0, 0)), "Kept an obsolete mining rhythm after switching targets");

        PursuitMemory checking = new PursuitMemory();
        for (int t=0;t<=200;t++) {
            checking.observe(t,EYES,t%45<7?LOOK:LOOK.reverse(),Vec3.ZERO);
            require(!checking.unguarded(t),"Charged between regular shoulder checks");
        }
        require(!checking.unguarded(500),"Assumed an unseen player had relaxed");
        checking.observe(500,EYES,LOOK.reverse(),Vec3.ZERO);
        require(checking.unguarded(500),"An old glance permanently prevented an ambush");
        checking.alarm(500);
        require(!checking.unguarded(500),"Ignored a sprint");
        PursuitMemory scanning=new PursuitMemory();
        for(int t=0;t<13;t++){
            Vec3 side=t>=6&&t<12?new Vec3(.5,0,.866):LOOK.reverse();
            scanning.observe(t,EYES,side,Vec3.ZERO);
            require(scanning.wary(t)==(t==12),"Expected two opposing turns before inferring a search");
        }

        PursuitMemory miner = new PursuitMemory();
        BlockPos cut = new BlockPos(5,1,3);
        miner.change(1,cut,false,Vec3.ZERO);
        miner.change(8,cut.above(),false,Vec3.ZERO);
        require(miner.workExit(10,cut.getCenter())==null,"A head-height cut invented a direction");
        miner.change(18,cut.east(),false,Vec3.ZERO);
        miner.change(24,cut.east().above(),false,Vec3.ZERO);
        require(miner.workExit(26,cut.getCenter()).x>.65,"Lost the heading of a two-high tunnel");
        miner.change(36,cut.east().south(),false,Vec3.ZERO);
        require(miner.workExit(42,cut.getCenter()).z>.65,"Ignored a fresh turn in the tunnel");
        require(miner.workExit(42,EYES)==null&&miner.workExit(310,cut.getCenter())==null,
            "Used a remote or stale excavation");
        require(checking.workExit(42,cut.getCenter())==null,"Mixed evidence between players");
        miner.change(54,cut,true,cut.west().getCenter());
        require(miner.workExit(54,cut.getCenter()).x>.99,"Did not check the far side of a plug");
        miner.resume(59);
        require(miner.workExit(59,cut.getCenter())==null,"Retained a previous quarry's tunnel");

        // Pure sample arithmetic. These tests have no Level, entities,
        // event injection, world generation or influence on gameplay.
        for(int direction:new int[]{-1,1})for(int radius=2;radius<=4;radius++){
            var trail=new HuntingTrail();
            boolean recognized=false;
            for(int n=0;n<160;n++){
                double angle=direction*n*.229/radius;
                trail.contact(n,new Vec3(radius*Math.cos(angle),-42,radius*Math.sin(angle)));
                var lap=trail.takeLoop(n);
                if(lap!=null){
                    require(lap.center().distanceTo(new Vec3(0,-42,0))<1.25,"Misplaced loop center");
                    require(trail.takeLoop(n)==null,"Reused a loop");
                    recognized=true;break;
                }
            }
            require(recognized,"Missed a repeated arc");
        }
        // Rounded field observations from an uneven six-block pillar loop.
        // The sample gaps include attacks and jumps over natural stone.
        double[][] uneven={
            {80, -55.5, -17, 90.99},
            {85, -55.3, -16.58, 89.53},
            {99, -54.06, -16, 89.55},
            {104, -52.71, -16, 89.74},
            {124, -49.19, -16.23, 89.42},
            {133, -49.42, -17, 90.71},
            {138, -49.59, -17, 92.09},
            {143, -49.56, -17, 93.49},
            {147, -49.54, -16.25, 94.7},
            {157, -50.33, -16, 95.54},
            {172, -53.56, -16.57, 95.81},
            {177, -54.85, -17, 95.58},
            {188, -55.63, -16.2, 94.6},
            {205, -55.48, -16.6, 91.28}
        };
        HuntingTrail around=new HuntingTrail();
        HuntingTrail falling=new HuntingTrail();
        for(double[] sample:uneven){
            int tick=(int)sample[0];
            around.contact(tick,new Vec3(sample[1],sample[2],sample[3]));
            falling.contact(tick,new Vec3(sample[1],sample[2]-tick*.07,sample[3]));
        }
        var reverse=around.takeLoop(205);
        require(reverse!=null&&reverse.center().distanceTo(new Vec3(-52.5,-17,92.5))<1.3,
            "Lost a sprinting caver on the uneven circuit");
        require(reverse.ahead().distanceTo(reverse.exit())>4,"Chose the runner’s own side of the pillar");
        require(falling.takeLoop(205)==null,"Mistook a descent for a return to the same pillar");

        // Two reacquisitions while mining in seed 592431. The player
        // moved only 1.4 blocks and the hunter stepped out of cover.
        HuntingTrail cover=new HuntingTrail();
        Vec3 first=new Vec3(-32.581,-12.58,-46.584);
        Vec3 second=new Vec3(-33.267,-12,-45.387);
        require(!cover.repeatedPass(36,first)&&!cover.repeatedPass(85,second),"A flicker at an ore vein triggered an ambush");
        require(!cover.repeatedPass(114,first.add(0,3,0)),"Vertical motion counted as a pass");
        require(cover.repeatedPass(130,first.add(3,0,0)),"Missed a distinct return to cover");
        require(!cover.repeatedPass(160,first),"Reused a spent pass");
        require(!cover.repeatedPass(276,first.add(3,0,0)),"Small glimpses renewed a stale pass");
        cover.clearPass();
        require(!cover.repeatedPass(294,first),"Reused a pass after a target change");
        HuntingTrail branch=new HuntingTrail();
        require(HuntingTrail.extendWait(100,280,104)==280,"First hit shortened an ambush");
        require(HuntingTrail.extendWait(100,280,240)==340,"Ignored a late mining sound");
        require(HuntingTrail.extendWait(100,390,381)==420,"Mining kept an ambush alive forever");
        for(int n=0;n<180;n++){
            Vec3 here=new Vec3((45-Math.abs(n%90-45))*.31,0,0);
            branch.contact(n,here);
            require(branch.takeLoop(n)==null,"Straight double-back called a loop");
        }
        require(Vec3.ZERO.equals(branch.wayBack(181,EYES)),"No observed return passage");
        require(new HuntingTrail().wayBack(181,EYES)==null,"Leaked a return route to another target");
        branch.defer(250);
        require(branch.wayBack(205,EYES)==null&&branch.wayBack(690,EYES)==null,"Stale or repeated trap");
        branch.contact(700,new Vec3(40,0,30));
        require(branch.wayBack(710,EYES)==null,"Inferred a path across a discontinuity");
        System.out.println("Checked pursuit evidence, attention, isolation, mining, return paths and circuits.");
    }
}
