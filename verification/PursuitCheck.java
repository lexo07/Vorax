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

    public static void main(String[] args) {
        PursuitMemory cautious = new PursuitMemory();
        PursuitMemory runner = new PursuitMemory();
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
        walker.resume(15);
        require(!walker.walkingAway(15, Vec3.ZERO), "Matched a previous quarry's walk");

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

        System.out.println("Checked pursuit evidence, baiting, attention, isolation, branch memory and mining.");
    }
}
