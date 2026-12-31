package io.github.lexlavelock.vorax;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.*;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import static io.github.lexlavelock.vorax.CaveReading.Shape.*;
import static io.github.lexlavelock.vorax.EncounterHistory.Lesson.*;

public final class Hunter extends HunterBase {
    public enum Phase { STALK, ROAR, HUNT, BANK, FLEE, STANDOFF, RETREAT }
    public static final int TALL=0,BENT=1,LOW=2,LOOM=3;
    public static final int IDLE=0,SWIPE=1,POUND=2,HOLD=3,RELEASE=4,SNIFF=5,LISTEN=6,ROARING=7;
    public static final int COIL=8,LEAP=9,LAND=10,BITE=11,SNAP=12,FEED=13;
    public static final int RAKE=14,REEL=15,MAUL=16,DEVOUR=17;
    private LastMeal meal;
    private static final EntityDataAccessor<Integer> REMAINS_ID=data(), MEAL_TIME=data();
    private static final EntityDataAccessor<org.joml.Vector3f> MORSEL=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.VECTOR3);
    int remainsId(){return entityData.get(REMAINS_ID);}
    int mealAge(){return (int)level().getGameTime()-entityData.get(MEAL_TIME);}
    Vec3 morsel(){
        var relative=entityData.get(MORSEL);
        return new Vec3(relative.x,relative.y,relative.z);
    }
    static boolean isStrike(int move){return move==SWIPE||move==RAKE||move==REEL||move==MAUL;}
    static int windup(int move){
        return switch(move){case RAKE->8;case REEL->7;case MAUL->8;default->STRIKE;};
    }
    static int recovery(int move){
        return switch(move){case RAKE->8;case REEL->7;case MAUL->8;default->SWING-STRIKE;};
    }
    static final int TAKE=39, CHEW=22, RELEASE_MEAL=69;
    private Forage roaming;
    void beginRoam(){roaming=new Forage(this);lookAtPrey(false);}
    private boolean closing;
    private int nextMeal,nextForage;
    boolean hungry(){return tickCount>=nextMeal&&Vorax.FEED.get();}

    // Reuse the route checked at spawn. Its endpoint is the patch of
    // cave that triggered the warnings, never a live hidden player.
    void approach(Surface.Route route){
        if(visible||route.steps().isEmpty())return;
        path=route.steps();
        lastKnown=path.getLast().feet();
        goal=planned=path.getLast().pos();connected=true;closing=true;
        nextPlan=tickCount+16;
        face(lastKnown);
    }
    public static final int CLOSE_TICKS=52,CLASP=12,HOIST=16,APEX=48,CHOMP=60;
    static final int CRUSH=CHOMP-7;
    private Vec3 lastGrip;
    private double biteHeight;
    static double smooth(double t){
        t=Mth.clamp(t,0,1);
        return t*t*(3-2*t);
    }
    static double hoist(double t){
        // A slow break from the floor, a check at the waist, then the final pull.
        return .38*smooth((t-HOIST)/16)+.62*smooth((t-HOIST-12)/(APEX-HOIST-12));
    }
    private int closeTicks,biteStart,nextBite;
    private ServerPlayer biteTarget;
    private boolean clamped;
    public float biteAge(float partial){
        return action()==BITE?(int)level().getGameTime()-strikeTick()+CHOMP+partial:-1;
    }
    static final EntityDataAccessor<Integer> BODY=data(), SIDE=data(), MOOD=data(), ACT=data(), HANDS=data(), AIM=data(), EAR=data(), GAZE=data(), GRADE=data(), CAPTIVE=data(), ARM=data(),ENTRY=data(),ENTRY_TIME=data();
    // Relative coordinates preserve the hit plane even far from world spawn.
    static final EntityDataAccessor<org.joml.Vector3f> CONTACT=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Integer> STRIKE_TICK=data(), RIM_TIME=data(), RIM_INFO=data(), PULL_MARK=data();
    int pullMark(){return entityData.get(PULL_MARK);}
    private int nextPullMark;
    static final EntityDataAccessor<BlockPos> RIM=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.BLOCK_POS);
    static final int CATCH=6, STAGGER=5, PULL=12, LET_GO=18, RECOVERED=34;
    public int rimAge(){return (int)level().getGameTime()-entityData.get(RIM_TIME);}
    public int rimLead(){return (entityData.get(RIM_INFO)&4)==0?-1:1;}
    public int rimHeight(){return 1+((entityData.get(RIM_INFO)>>3)&1);}
    public Direction rimDirection(){return Direction.from2DDataValue(entityData.get(RIM_INFO)&3);}
    public BlockPos rimBlock(int side){
        Direction f=rimDirection();
        BlockPos edge=entityData.get(RIM).relative(side<0?f.getClockWise():f.getCounterClockWise());
        return side==rimLead()?edge.above(rimHeight()-1):edge.relative(f).below();
    }
    public boolean bracing(){
        return entityData.get(RIM_INFO)>=0&&rimAge()>=0&&rimAge()<RECOVERED&&side()==Direction.DOWN&&action()==IDLE;
    }
    // Both pads are three texels thick. Leave a small clearance on stone.
    static final float PAD_LIFT=1.5f/12f+.007f;
    Vec3 rimPoint(int sign){
        boolean high=sign==rimLead();
        return Vec3.atBottomCenterOf(rimBlock(sign)).relative(rimDirection(),high?.5+PAD_LIFT:.24)
            .relative(sign<0?rimDirection().getCounterClockWise():rimDirection().getClockWise(),high?.16:.184)
            .add(0,high?(rimHeight()==1?.642:.36):1+PAD_LIFT,0);
    }
    private boolean sturdy(BlockPos pos,Direction out){
        BlockState b=level().getBlockState(pos);
        return !b.is(Blocks.POINTED_DRIPSTONE)&&b.isFaceSturdy(level(),pos,out)&&b.getFluidState().isEmpty();
    }
    private boolean supports(BlockPos last,Direction forward,Direction side,int row){
        BlockPos jamb=last.relative(side).above(row);
        BlockPos step=last.relative(forward).relative(side.getOpposite());
        return sturdy(jamb,forward)&&sturdy(step.below(),Direction.UP)
            &&space(new AABB(jamb.relative(forward)))&&space(new AABB(step));
    }
    private void findRim(int under,Vec3 delta){
        if(under==0||action()!=IDLE||phase()!=Phase.HUNT||hands()!=3||block!=null||bracing())return;
        Direction forward=Direction.getNearest(delta.x,0,delta.z);
        BlockPos last=edge.pos(),outside=last.relative(forward);
        if(roof(last)!=under||roof(outside)!=0||(!path.isEmpty()&&!path.getFirst().pos().equals(outside)))return;
        int row=under==LOW?0:1;
        // The two loads are different. Pull on an exposed upright, push
        // down on dry ground on the other side. Try the mirror before giving up.
        Direction side=random.nextBoolean()?forward.getClockWise():forward.getCounterClockWise();
        if(!supports(last,forward,side,row)){
            side=side.getOpposite();
            if(!supports(last,forward,side,row))return;
        }
        entityData.set(RIM,last.immutable());
        entityData.set(RIM_INFO,forward.get2DDataValue()|(side==forward.getClockWise()?0:4)|(row<<3));
        entityData.set(RIM_TIME,(int)level().getGameTime());
        cling=false;
        styleUntil=tickCount+RECOVERED+4;
    }
    // Occupied only on the physical client. One entity event per blow,
    // sent before the block removal packet so the original material is known.
    interface Debris {void emit(Hunter h,BlockPos at,Direction out,int blow);}
    static Debris debris;
    private static final int CHIP=-40;
    private static final byte FED=-64,HEAD_EATEN=-65;
    static java.util.function.Consumer<Hunter> headEaten;
    // Exclude only a confirmed victim from the positional bite. Their client
    // plays it once at the listener, even if the body has rolled out of earshot.
    ServerPlayer notifyHeadBite(ServerPlayer player){
        if(player.level()!=level()||!player.isDeadOrDying()||Impact.downed(player))return null;
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(this,HEAD_EATEN));
        return player;
    }
    int freshBiteUntil;
    private static final EntityDataAccessor<BlockPos> PLUG=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.BLOCK_POS);
    public org.joml.Vector3f workPoint(){return entityData.get(CONTACT);}
    public int strikeTick(){return entityData.get(STRIKE_TICK);}
    private int nextLeap,launchAt,landAt,slopeUntil;
    private Pounce jump;
    private int airTick;
    int leaps;
    // Negative entity events are transient. Joining a chunk never replays an old scream.
    static final int GROWL=1,INHALE=2,SNIFF_CUE=3,ROAR_CUE=4,ANGER=5,MOAN=6,SHRIEK=7,SNATCH=8,THROW=9;
    static final int CHASE=10,SCREAM=11,NEARBY=12,MUTTER=13,GROWLING=14,SNARL=15;
    private int lastWhisper,nearAt,voiceBusy;
    private void murmur(int cue,int duration){
        if(tickCount<voiceBusy||action()!=IDLE)return;
        lastWhisper=cue;
        vocal(cue);
        voiceBusy=Math.max(voiceBusy,tickCount+duration);
        noiseAt=voiceBusy+51+random.nextInt(106);
        if(cue==NEARBY)nearAt=voiceBusy+160;
    }
    private void stalkVoice(double gap){
        if(tickCount<voiceBusy||action()!=IDLE||phaseAge<=25)return;
        if(visible&&gap<=9&&tickCount>=nearAt&&lastWhisper!=NEARBY){
            murmur(NEARBY,162);
        }else if(tickCount>=noiseAt){
            int roll=random.nextInt(12);
            int cue=roll==0?MUTTER:roll<4?INHALE:roll<7?MOAN:GROWLING;
            if(cue==lastWhisper)cue=cue==GROWLING?MOAN:GROWLING;
            murmur(cue,switch(cue){case INHALE->33;case MOAN->62;case MUTTER->106;default->114;});
        }
    }
    static final int BREATH_TICKS=16, STRIKE=6, SWING=13;
    public static final int LIFT=31;
    static final int BLOWS=4, BEAT=21, DRAW=12, COIL_TIME=10;
    static final EntityDataAccessor<org.joml.Vector3f> CAST=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.VECTOR3);
    private Impact.Cast choice;
    private int nextCry,lowerUntil,entryDepth;
    private int riseAt=-100,elbowsAt=-100;
    // A single timestamp drives the stationary wind-down, both hand contacts
    // and the final collider change, even for clients rendering at different rates.
    static int lowerTicks(int depth){return depth==LOW?22:18;}
    public int entryAge(){return entry()==0?-1:Math.max(0,(int)level().getGameTime()-entityData.get(ENTRY_TIME));}
    int firstHand(){return ((getUUID().getLeastSignificantBits()^entityData.get(ENTRY_TIME))&1)==0?-1:1;}
    int catchTick(int sign){return sign==firstHand()?9:13;}
    public int entry(){return entityData.get(ENTRY);}
    public org.joml.Vector3f cast(){return entityData.get(CAST);}
    private void cast(Vec3 velocity){entityData.set(CAST,velocity.toVector3f());}
    private ServerPlayer strikeTarget;
    private Vec3 anchor,commitment,lastStrikeSample;
    private double stepLeft,hookPace;
    private boolean exhibition;
    private int stationary,lastStrike;
    int captive(){return entityData.get(CAPTIVE);}
    private int hitAt,lastWalk=-20;
    private double momentum;
    int cue,sequence,hurtSequence,accent,accentSequence;
    private final VocalTiming calls=new VocalTiming();
    void waitForEcho(int remaining){
        voiceBusy=Math.max(voiceBusy,tickCount+remaining);
        nextSense=Math.max(nextSense,voiceBusy);
    }
    private void vocal(int sound){
        if(isSilent()||!calls.start(tickCount,sound))return;
        if(!VocalTiming.contact(sound)){
            int end=tickCount+VocalTiming.duration(sound);
            if(VocalTiming.shout(sound))nextCry=end+3+random.nextInt(8);
            voiceBusy=Math.max(voiceBusy,end);
        }
        level().broadcastEntityEvent(this,(byte)(-90-sound));
    }
    @Override public void handleEntityEvent(byte event){
        if(event==HEAD_EATEN){
            if(headEaten!=null)headEaten.accept(this);
            return;
        }
        if(event==FED){freshBiteUntil=tickCount+160;return;}
        if(event==-90-HURT_CUE){hurtSequence++;return;}
        if(event<=-91&&event>-90-HURT_CUE){
            int sound=-90-event;
            if(VocalTiming.contact(sound)){accent=sound;accentSequence++;}
            else {cue=sound;sequence++;}
            return;
        }
        int chip=CHIP-event;
        if(chip>=0&&chip<6*BLOWS){
            if(debris!=null)debris.emit(this,entityData.get(PLUG),Direction.from3DDataValue(chip%6),1+chip/6);
            return;
        }
        super.handleEntityEvent(event);
    }
    private int nextSense,nextRage,blockedUntil,frustrations;
    private boolean loudBreach;
    private int nextLock,checkExit,breachUntil;
    private BlockPos exit;
    private static final EntityDataAccessor<Integer> PEEK=data(), UNHOOK=data();
    private int retreatDelay;
    private boolean conceding;
    int unhookAge(){
        int start=entityData.get(UNHOOK);
        return start==Integer.MIN_VALUE?-1:(int)level().getGameTime()-start;
    }
    private static final EntityDataAccessor<Integer> CORNER_STEP=data();
    int cornerStep(){return entityData.get(CORNER_STEP);}
    // One update per committed step. No coordinates of the prey travel
    // with it. The client measures the weight transfer from real movement.
    private void plantStep(Corner edge,Vec3 stride,boolean retreat){
        entityData.set(CORNER_STEP,CornerStep.encode(edge,stride,retreat));
    }
    private static final EntityDataAccessor<BlockPos> GRIP_BLOCK=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.BLOCK_POS);
    private Corner corner,blindCorner;
    private int burstAt,cornerLeapUntil;
    private BlockPos lastCorner;
    private int nextCover,exposeAt,coverUntil,withdrawUntil,uprightAfter;
    public static final int BITE_CONTACT=7, SNAP_TIME=15;
    public int peekSide(){return Integer.signum(entityData.get(PEEK));}
    private static final int WRAP=8;
    // The existing corner packet carries the signed grip and the lean in
    // 1/128-block increments. The renderer never needs a hidden player.
    double peekLean(){return (Math.abs(entityData.get(PEEK))>>4)/128.0;}
    private void setPeek(boolean wrap){
        // A coarse sound clue can miss by three blocks. Start near the
        // edge and refine only from positions this hunter has witnessed.
        Vec3 focus=hasSeen?lastKnown:Vec3.atBottomCenterOf(corner.feet()).relative(corner.forward(),14);
        double target=corner.lean(position(),focus,wrap);
        if(peekSide()!=0)target=Math.clamp(target,peekLean()-.055,peekLean()+.055);
        int bits=(1+corner.forward().ordinal())|(wrap?WRAP:0)|((int)Math.round(target*128)<<4);
        entityData.set(PEEK,corner.side()*bits);
    }
    public boolean wrapsCorner(){return (Math.abs(entityData.get(PEEK))&WRAP)!=0;}
    public Direction gripFront(){return Surface.DIR[(Math.abs(entityData.get(PEEK))&7)-1];}
    public Vec3 wallGrip(){
        int side=peekSide();
        if(side==0)return null;
        Direction front=gripFront();
        Direction out=side>0?front.getCounterClockWise():front.getClockWise();
        Vec3 center=Vec3.atCenterOf(entityData.get(GRIP_BLOCK));
        double pad=.5+PAD_LIFT;
        return wrapsCorner()?center.relative(front,pad).relative(out,.530):
            center.relative(out,pad).relative(front,.19);
    }
    private void plantAtCorner(){
        BlockPos lip=corner.feet().relative(corner.forward(),2).above(body()==LOOM?2:1);
        Direction front=corner.forward();
        // The fingers need a whole dry pocket on the player-facing side.
        // A thicker return wall still supports a palm along its exposed edge.
        boolean wrap=level().getBlockState(lip).isFaceSturdy(level(),lip,front)
            && space(new AABB(lip.relative(front))) && space(new AABB(lip.relative(front).relative(corner.openSide())));
        entityData.set(GRIP_BLOCK,lip);
        setPeek(wrap);
    }
    private boolean waitingForSight;
    // Watch time counts down only while stalking. A stare cannot restart it.
    private int eyeTicks,lookAway,stareFor,nextStare,stares,creepUntil,orbit;
    private boolean rushOnBreak;
    private double stareLimit;
    // One bout of work can redirect a search many times, but earns only
    // one pause and one grace period. Mining continuously is not immunity.
    private int listenToPickUntil,workUntil,studyUntil,nextScreen;
    private Vec3 workSite,coverFocus;
    private void forgetWork(){
        workSite=null;listenToPickUntil=workUntil=studyUntil=nextScreen=0;checkedBreak=-1;
    }
    private boolean nearWork(){
        return workSite!=null&&tickCount<workUntil&&lastKnown!=null&&workSite.distanceToSqr(lastKnown)<49;
    }
    private void hearWork(Encounter.Noise sound){
        if(phase()!=Phase.STALK||provoked||action()==FEED)return;
        boolean fresh=workSite==null||tickCount>=workUntil;
        workSite=sound.point();workUntil=tickCount+112;
        if(roaming!=null&&roaming.biteAt!=0)return;
        if(roaming!=null)endRoam();
        // Do not relinquish a perfectly good grip on every swing of the pick.
        // If the sounds have moved into another tunnel, withdraw first.
        if(post!=null&&coverFocus.distanceToSqr(workSite)>49)leavePost();
        if(post!=null||intercept!=null)return;
        if(corner!=null&&coverFocus!=null&&coverFocus.distanceToSqr(workSite)>49){
            tuckAway();clearPath();goal=null;
        }
        if(!fresh)return;
        studyUntil=tickCount+88+random.nextInt(33);
        nextScreen=tickCount;
        if(corner!=null||!stable()||tickCount<withdrawUntil||
            visible&&eyeContact(position().distanceTo(lastKnown))||
            action()!=IDLE&&action()!=SNIFF&&action()!=LISTEN)return;
        if(crossing!=null)dropCrossing();
        if(pacingPick)leavePick();
        closing=false;goal=null;clearPath();
        pointEar(workSite);
        listenToPickUntil=tickCount+26;
        act(LISTEN,26);nextSense=tickCount+84;
    }
    private void pointEar(Vec3 point){
        Vec3 delta=point.subtract(position());
        double yaw=Math.toRadians(getYRot());
        entityData.set(EAR,delta.x*Math.cos(yaw)+delta.z*Math.sin(yaw)<0?-1:1);
        attention=point;
    }
    // Radii of the tall hunter and player total .79. Reserve the next
    // block for a visible wind-up and the full length of the extended arm.
    static final EntityDataAccessor<Integer> FANG_TIME=data(),BOUND=data();
    // Signed by the open side of the wall. One loads the inside leg in
    // shadow, two drives it round the lip. No frame-by-frame pose traffic.
    private static final EntityDataAccessor<Integer> CORNER_DRIVE=data();
    // The signed side also carries the width of the cover during the crouch.
    private static final int PILLAR=3;
    boolean behindPillar(){return Math.abs(entityData.get(CORNER_DRIVE))==PILLAR;}
    public int cornerDrive(){
        int value=entityData.get(CORNER_DRIVE);
        return Math.abs(value)==PILLAR?Integer.signum(value):value;
    }
    static final int BREACH_CUE=16,HURT_CUE=17,BREACH_HOLD=64;
    static final double STARE_RANGE=6.0, RUN_SPEED=.433, BOUND_SPEED=.555;
    private int nextBound, untilBound;
    private Vec3 springEye;
    int springHits;
    public boolean bounding(){return entityData.get(BOUND)!=0;}
    public int fangTime(){return entityData.get(FANG_TIME);}
    static final double BUFFER=1.80,REACH=1.91,GRASP=2.17;
    private boolean spring;
    private int openedUntil,breachCries,breachSettle;
    private Direction breachOut;
    private boolean opening(){
        return openedUntil!=0&&tickCount<=openedUntil&&breachOut!=null;
    }
    // Measure from the player-facing plane, not from first sight through
    // the hole. In a crawl the eye line is about .72 ahead of the body.
    private double lipDistance(){
        BlockPos plug=entityData.get(PLUG);
        return (getX()-plug.getX()-.5)*breachOut.getStepX()
            +(getZ()-plug.getZ()-.5)*breachOut.getStepZ()-.5;
    }
    private boolean atOpening(){
        if(!opening()||action()!=IDLE||block!=null||Wading.swimming(prey)||phase()!=Phase.HUNT)return false;
        double lip=lipDistance();
        BlockPos plug=entityData.get(PLUG);
        if(lip>1.05){openedUntil=0;return false;}
        if(lip<-.38||Math.abs(getY()-plug.getY())>.94||
            Math.abs((getX()-plug.getX()-.5)*breachOut.getStepZ()-
                     (getZ()-plug.getZ()-.5)*breachOut.getStepX())>.59)return false;
        Vec3 eye=getEyePosition().relative(breachOut,body()==LOW?.69:.56);
        if(prey.position().subtract(eye).dot(Vec3.atLowerCornerOf(breachOut.getNormal()))<=0||
           !Encounter.clear(level(),getEyePosition(),eye,this)||
           !Encounter.clear(level(),eye,prey.getEyePosition(),this))return false;
        // Let the rendered body catch up to the last pull. Recheck both
        // sight and the opening on each tick before committing the voice.
        face(prey.getEyePosition());lookAtPrey(true);
        if(!loudBreach){
            // Keep moving on a quiet breach. Neither the sight-recovery
            // roar nor a pending chase loop should undo the same roll.
            openedUntil=0;waitingForSight=false;
            nextCry=Math.max(nextCry,tickCount+85);
            return false;
        }
        if(++breachSettle<4)return true;
        clearPath();ambush=null;cling=false;
        openedUntil=0;breachCries++;blockedUntil=tickCount+BREACH_HOLD;
        nextCry=blockedUntil+85;attackAt=Math.max(attackAt,blockedUntil+4);
        waitingForSight=false;
        act(ROARING,BREACH_HOLD);vocal(BREACH_CUE);
        return true;
    }
    private int hits,hitUntil,listenUntil;
    private int checkBluffUntil,reacquiredAt;
    private Vec3 bluffOrigin;
    private boolean provoked,feinted,bluff;
    private int openingTicks,openingDelay,observing,attackerUntil;
    private boolean retreatFromCombat;
    private Vec3 retreatStart,retreatFooting;
    private double hideGap;
    private UUID savedPrey,thrown;
    private int spareUntil,lastClaw;
    private long heardAt=-1,scentAt=-1;
    private Vec3 attention;
    static EntityDataAccessor<Integer> data(){return SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.INT);}
    private static final float[] EYES={2.44f,1.48f,.49f,3.42f};
    private static final EntityDimensions[] SIZE={
        GameAccess.size(.90f,2.94f,EYES[0]),
        GameAccess.size(.76f,1.79f,EYES[1]),
        GameAccess.size(.76f,.82f,EYES[2]),
        GameAccess.size(.98f,3.95f,EYES[3])};
    static float eyeHeightFor(EntityDimensions d){
        for(int i=0;i<SIZE.length;i++)if(SIZE[i]==d)return EYES[i];
        return Math.min(EYES[0],GameAccess.height(d)*.83f);
    }
    private static final Phase[] PHASES=Phase.values();
    private int phaseAge,watchFor,attackAt,nextGrab,nextScan,nextPlan,nextChoice,lost,noPrey,patience,dryTicks;
    private int styleUntil,actionUntil,hesitate,heldTicks,stalls,noiseAt,unreachable;
    private boolean cling,visible,connected,hasSeen,encounterSpawn;
    private int hiddenTicks,lastEvidence,quietUntil;
    private static final class Exposure { int first,last=-1; }
    private final Map<Integer,Exposure> exposure=new HashMap<>();
    private Vec3 lastKnown,drift=Vec3.ZERO,intent=Vec3.ZERO,gripStart,gripEnd,forward;
    private ServerPlayer prey,held;
    private BlockPos goal,planned,ambush,block;
    private BlockState barricade;
    private int strikes,nextHit;
    private ArrayDeque<Surface.Step> path=new ArrayDeque<>();
    private Surface.Step edge;
    private double falling;
    public int searches,visited;
    public Hunter(EntityType<? extends Hunter> type,Level level){super(type,level);xpReward=35;}
    @Override void fields(Fields b){
        b.define(LIP,BlockPos.ZERO);b.define(LIP_INFO,-1);b.define(LIP_TIME,0);
        b.define(POSTURE,0);b.define(CORNER_DRIVE,0);b.define(FANG_TIME,0);b.define(BOUND,0);b.define(PULL_MARK,0);
        b.define(GRIP_BLOCK,BlockPos.ZERO);b.define(PEEK,0);b.define(RIM_TIME,0);b.define(RIM_INFO,-1);b.define(RIM,BlockPos.ZERO);
        b.define(UNHOOK,Integer.MIN_VALUE);
        b.define(CORNER_STEP,0);
        b.define(PLUG,BlockPos.ZERO);b.define(CONTACT,new org.joml.Vector3f());b.define(STRIKE_TICK,0);b.define(ENTRY,0);b.define(ENTRY_TIME,0);b.define(CAST,new org.joml.Vector3f());
        b.define(BODY,TALL);b.define(SIDE,0);b.define(MOOD,0);b.define(ACT,0);b.define(HANDS,0);b.define(AIM,0);
        b.define(REMAINS_ID,-1);b.define(MEAL_TIME,0);b.define(MORSEL,new org.joml.Vector3f());
        b.define(EAR,1);b.define(GAZE,-1);b.define(GRADE,0);b.define(CAPTIVE,-1);b.define(ARM,-1);
    }
    // Pose metadata can arrive before the position packet has finished
    // blending. Keep the lower pose until the standing box clears the rim.
    // The server's posture and collision dimensions remain authoritative.
    private int previousPose;
    private int reportedPose(){int posture=entityData.get(BODY);return posture==4?LOOM:posture;}
    public int body(){return previousPose!=0?previousPose-1:reportedPose();}
    float pendingWidth(){return GameAccess.width(SIZE[reportedPose()]);}
    private boolean roomForPose(int posture){
        return GameAccess.clear(level(),this,SIZE[posture].makeBoundingBox(position()).deflate(.0005));
    }
    public int action(){return entityData.get(ACT);}
    public int hands(){return entityData.get(HANDS);}
    public int aim(){return entityData.get(AIM);}
    public int listenSide(){return entityData.get(EAR);}
    public int gazeId(){return entityData.get(GAZE);}
    public int grade(){return entityData.get(GRADE);}
    public int swingSide(){return entityData.get(ARM);}
    private void lookAtPrey(boolean seen){
        entityData.set(GAZE,seen&&prey!=null?prey.getId():-1);
    }
    public Direction side(){return Surface.DIR[entityData.get(SIDE)];}
    public Phase phase(){return PHASES[entityData.get(MOOD)];}
    public String report(){return phase()+(roaming==null?"":action()==FEED?" feeding":" roaming")+" | "+side()+" | height "+getBbHeight()+" | "+(prey==null?"-":prey.getScoreboardName())+" | sight lost "+lost+"t | "+searches+" routes | "+visited+" cells";}
    protected EntityDimensions getDefaultDimensions(Pose pose){return SIZE[body()];}
    public void onSyncedDataUpdated(EntityDataAccessor<?> key){
        super.onSyncedDataUpdated(key);
        if(key.equals(BODY)){
            if(level().isClientSide){
                int pose=reportedPose();
                previousPose=0;
                if(GameAccess.height(SIZE[pose])>getBbHeight()&&!roomForPose(pose)){
                    for(int i=0;i<SIZE.length;i++)
                        if(Math.abs(GameAccess.height(SIZE[i])-getBbHeight())<.001){
                            previousPose=i+1;
                            return;
                        }
                }
            }
            refreshDimensions();
        }
    }
    public boolean fudgePositionAfterSizeChange(EntityDimensions old){return false;}
    public boolean isPushable(){return false;}
    public boolean isPushedByFluid(){return false;}
    public boolean causeFallDamage(float distance,float mult,DamageSource source){return false;}
    public AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(1.5);}
    @Override protected SoundEvent getHurtSound(DamageSource s){return null;}
    private int lastInjury=-30;
    @Override public boolean hurt(DamageSource source,float amount){
        float before=getHealth();
        boolean accepted=super.hurt(source,amount);
        if(!accepted||level().isClientSide||!isAlive()||getHealth()>=before)return accepted;
        if(meal!=null)leaveBody();
        // Leave space for the whole clip at the lowest pitch. Fire, poison
        // and other repeated environmental hits get a longer quiet interval.
        if(!isSilent()&&tickCount-lastInjury>=(source.getEntity()==null?24:VocalTiming.HURT_GAP)){
            lastInjury=tickCount;
            level().broadcastEntityEvent(this,(byte)(-90-HURT_CUE));
        }
        if(!(source.getEntity() instanceof ServerPlayer attacker))return accepted;
        if(attacker.isCreative()){
            // A brief response to a hit, local to this mob. Creative observers
            // never start natural encounters or steal an active Survival hunt.
            if(attacker.level()!=level()||!attacker.isAlive()||attacker.isSpectator()||
                distanceToSqr(attacker)>=62*62||held!=null||biteTarget!=null||jump!=null||
                prey!=null&&!prey.isCreative()&&valid(prey))return accepted;
            challenger=attacker.getUUID();counterUntil=tickCount+160;
            quietUntil=0;
            if(phase()==Phase.FLEE||phase()==Phase.BANK)stage(Phase.STALK);
            if(attacker!=prey&&(phase()==Phase.HUNT||phase()==Phase.ROAR))stage(Phase.STALK);
        }
        if(valid(attacker)){
            if(quietExit&&phase()==Phase.FLEE)stage(Phase.STALK);
            if(attacker==prey&&(phase()==Phase.ROAR||phase()==Phase.HUNT||phase()==Phase.BANK))
                recognizeAttacker();
            if(phase()==Phase.HUNT&&attacker==prey){
                hits=tickCount>hitUntil?1:hits+1;
                hitUntil=tickCount+130;
            }else if(phase()==Phase.STALK||phase()==Phase.STANDOFF||phase()==Phase.RETREAT){
                // A hit identifies the assailant even before the first scan.
                // Only a visible attacker supplies a position to aim at.
                if(attacker!=prey){
                    Vec3 clue=position();
                    Vec3 from=source.getSourcePosition();
                    if(from!=null)clue=clue.add(from.subtract(clue).normalize().scale(3));
                    target(attacker);
                    if(!visible)lastKnown=clue;
                }
                provoked=true;quietUntil=0;
                attackerUntil=tickCount+36;
                nextScan=attacker.isCreative()?tickCount+8:attackerUntil;
            }
        }
        return accepted;
    }
    // HnS identifies an assailant at impact. Waiting for the entire call
    // can lose that identification in darkness. Ask through the normal
    // target event now. Only HUNT can turn permission into an attack.
    private void recognizeAttacker(){
        if(!visible||prey==null||getTarget()!=null||getLastHurtByMob()!=prey||
           tickCount-getLastHurtByMobTimestamp()>8||prey.isCreative()||prey.isSpectator()||
           prey.isInvisible()||!Awareness.integrated()||!canAttack(prey)||!hasLineOfSight(prey))return;
        setTarget(prey);
    }
    protected SoundEvent getDeathSound(){return Vorax.DEATH.get();}
    protected void playStepSound(BlockPos p,BlockState b){}
    @Override protected MovementEmission getMovementEmission(){return MovementEmission.EVENTS;}
    public void checkDespawn(){if(level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL)discard();}
    public void addAdditionalSaveData(CompoundTag tag){
        super.addAdditionalSaveData(tag);tag.putBoolean("EncounterSpawn",encounterSpawn);tag.putInt("MawAge",tickCount);tag.putInt("MawPhase",phase().ordinal());
        tag.putInt("MawTime",phaseAge);tag.putInt("Watch",watchFor);tag.putInt("Observed",observing);
        tag.putInt("Orbit",orbit);tag.putBoolean("Feinted",feinted);tag.putInt("Stares",stares);
        if(quietExit)tag.putBoolean("QuietExit",true);
        if(lastKnown!=null){
            tag.putLong("Trail",BlockPos.containing(lastKnown).asLong());
            if(prey!=null||savedPrey!=null)tag.putUUID("Quarry",prey!=null?prey.getUUID():savedPrey);
            tag.putInt("QuietTicks",Math.max(0,tickCount-lastEvidence));
            tag.putInt("OutOfSight",lost);tag.putBoolean("Recognized",hasSeen);
        }
    }
    public void readAdditionalSaveData(CompoundTag tag){
        super.readAdditionalSaveData(tag);
        encounterSpawn=tag.contains("EncounterSpawn")?tag.getBoolean("EncounterSpawn"):tag.contains("Trail");
        var power=getAttribute(Attributes.ATTACK_DAMAGE);
        if(power!=null&&power.getBaseValue()==6)power.setBaseValue(Vorax.DAMAGE);
        tickCount=Mth.clamp(tag.getInt("MawAge"),0,6000);
        // A reload invalidates the mutual gaze and the pre-checked escape path.
        int saved=tag.getInt("MawPhase");
        boolean stare=saved==Phase.STANDOFF.ordinal(),retreat=saved==Phase.RETREAT.ordinal();
        entityData.set(MOOD,stare||retreat?Phase.STALK.ordinal():Mth.clamp(saved,0,4));
        quietExit=phase()==Phase.FLEE&&tag.getBoolean("QuietExit");
        phaseAge=stare||retreat?0:tag.getInt("MawTime");watchFor=tag.getInt("Watch");
        observing=Mth.clamp(tag.getInt("Observed"),0,20*3600);
        orbit=Integer.signum(tag.getInt("Orbit"));feinted=tag.getBoolean("Feinted");stares=tag.getInt("Stares");
        if(tag.contains("Trail"))lastKnown=Vec3.atBottomCenterOf(BlockPos.of(tag.getLong("Trail")));
        if(lastKnown!=null&&tag.hasUUID("Quarry")){
            savedPrey=tag.getUUID("Quarry");
            lastEvidence=tickCount-tag.getInt("QuietTicks");
            lost=tag.getInt("OutOfSight");hasSeen=tag.getBoolean("Recognized");
        }
        if(level() instanceof ServerLevel l){
            restoreTrail(l);
            fit(Vec3.ZERO,Direction.DOWN);
        }
    }
    // Only the last few active players need a trail. On changing quarry,
    // carry over neither positions nor the current decision.
    private final LinkedHashMap<UUID,PursuitMemory> memories=new LinkedHashMap<>();
    private PursuitMemory habits=new PursuitMemory();
    private BlockPos lead,flank;
    private int leadUntil,flankUntil,freezeAt,glimpseAt,nextSlip;
    // A second quick check can catch it moving while a full stare is
    // still on cooldown. It waits for the turn, then changes sides.
    private boolean caughtAgain(boolean caught,double gap){
        if(!visible||corner!=null||!habits.watchful()||!stable()||gap<11||gap>22||
           tickCount>=nextStare||tickCount<nextSlip||Wading.swimming(prey)){
            freezeAt=0;
            return false;
        }
        if(caught&&habits.watching()){
            if(freezeAt==0){
                freezeAt=tickCount;
                if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
                clearPath();goal=null;closing=false;
            }
            glimpseAt=tickCount;
            if(tickCount-freezeAt<19){face(lastKnown);return true;}
            nextSlip=tickCount+80;freezeAt=0;
        }else if(freezeAt!=0){
            if(tickCount-glimpseAt<=3){face(lastKnown);return true;}
            freezeAt=0;
            nextSlip=tickCount+110;
            habits.orbit=orbit=-orbit;
            nextChoice=nextCover=hesitate=tickCount;
            creepUntil=tickCount+36+random.nextInt(18);
            nextSense=creepUntil+10;
        }
        return false;
    }
    private void selectMemory(ServerPlayer player,boolean reloaded){
        forgetTactic();lastRest=-1;
        habits.nextStare=nextStare;
        habits.window=watchFor;
        var key=player.getUUID();
        var selected=memories.remove(key);
        if(selected==null||tickCount-selected.lastActive>20*Vorax.MEMORY.get()){
            selected=new PursuitMemory();
            selected.history.start(player);
            selected.orbit=orbit==0?(random.nextBoolean()?1:-1):orbit;
            if(reloaded){
                selected.feinted=feinted;selected.stares=stares;
                selected.window=watchFor;selected.observing=observing;
            }
        }
        if(memories.size()>=4)memories.remove(memories.keySet().iterator().next());
        memories.put(key,selected);
        crossing=null;expectingLook=false;listenAcross=0;tailUntil=0;
        habits=selected;
        terrain=CaveReading.Shape.UNKNOWN;
        habits.resume(tickCount);
        pacingPick=false;nextPick=0;checkedBreak=-1;
        feinted=habits.feinted;stares=habits.stares;
        orbit=habits.orbit;
        nextStare=habits.nextStare;
        observing=habits.observing;
        watchFor=habits.window;
        if(!reloaded&&watchFor<=0)watchFor=(Vorax.WATCH.get()+random.nextInt(13))*20;
        forgetAim();
        failedFrom=failedCell=null;retryAt=freezeAt=nextSlip=0;
        pauseUntil=glimpseUntil=nextGlimpse=0;lastPerch=null;shelter=null;
    }
    private BlockPos shelter;
    private Vec3 shelterAnchor;
    private int shelterUntil,stayUntil;

    // From a close sighting choose a path away along this ledge, rather
    // than a dark spot in an unrelated chamber several blocks below it.
    private void yieldGround(ServerLevel level,double gap){
        int wait=22+random.nextInt(19);
        nextChoice=tickCount+wait;
        goal=null;clearPath();cling=false;
        var map=new Surface(level);
        BlockPos start=map.feetCell(blockPosition());
        if(!map.floor(start))return;
        var queue=new ArrayDeque<BlockPos>();
        // This search has a distance constraint. A second, unconstrained
        // shortest path to the same spot can run straight at the player.
        var parent=new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<BlockPos>(64);
        queue.add(start);parent.put(start.asLong(),start);
        BlockPos pick=null;
        Vec3 axis=position().subtract(lastKnown).multiply(1,0,1).normalize();
        Vec3 side=new Vec3(-axis.z,0,axis.x);
        Vec3 look=prey.getLookAngle();
        int count=0;
        double best=-Double.MAX_VALUE;
        for(int depth=1;depth<=6&&!queue.isEmpty()&&count<36;depth++){
            int n=queue.size();
            while(n-->0&&count<36){
                var at=queue.removeFirst();count++;
                double previous=depth==1?gap:Math.min(11.55,
                    lastKnown.distanceTo(map.feet(at)));
                for(Direction dir:Surface.SIDES){
                    var p=map.move(at,dir,false);
                    if(p==null||parent.containsKey(p.asLong())||!map.open(p.above())||
                       level.canSeeSky(p)||Math.abs(p.getY()-start.getY())>2)continue;
                    var pos=map.feet(p);
                    Vec3 delta=pos.subtract(lastKnown);
                    double distance=delta.length();
                    if(distance<previous-.001)continue;
                    queue.addLast(p);parent.put(p.asLong(),at);
                    double lateral=delta.dot(side);
                    if(depth<2||distance<gap+.85&&Math.abs(lateral)<2.4)continue;
                    double value=-Math.abs(distance-14)*1.5-level.getBrightness(LightLayer.BLOCK,p)*1.3+
                        .34*Math.abs(lateral)+.20*lateral*orbit-look.dot(delta.normalize())*2-
                        Math.abs(p.getY()-start.getY())*.83+(map.open(p.above(2))?.8:0);
                    if(lastPerch!=null&&lastPerch.distanceToSqr(pos)<6)value-=5;
                    if(value>best){best=value;pick=p;}
                }
            }
        }
        searches++;visited+=count;
        if(pick==null)return;
        var line=new ArrayDeque<BlockPos>();
        for(var p=pick;!p.equals(start);p=parent.get(p.asLong()))line.addFirst(p);
        line.addFirst(start);
        var route=map.alongGround(line,line.size()-1);
        shelter=goal=planned=pick;
        shelterAnchor=lastKnown;
        shelterUntil=tickCount+66;
        stayUntil=0;
        path=route.steps();connected=true;
        nextPlan=nextChoice=shelterUntil;
        unreachable=0;
    }
    private boolean slippingAway(double gap){
        if(shelter==null)return false;
        if(goal==null||!goal.equals(shelter)||gap<7.25||tickCount>=shelterUntil||
           shelterAnchor.distanceToSqr(lastKnown)>2.25||unreachable>0){
            shelter=null;
            clearPath();goal=null;nextPlan=0;
            nextChoice=tickCount+16;
            return false;
        }
        if(edge!=null||!path.isEmpty()){
            walk(.166);
            return true;
        }
        if(stayUntil==0){
            lastPerch=position();
            // Breaking the sight line is intentional. Finish the short
            // withdrawal and wait for movement behind the corner.
            stayUntil=tickCount+17+random.nextInt(18)+(habits.watchful()?12:0);
            shelterUntil=Math.max(shelterUntil,stayUntil+1);
        }
        if(tickCount<stayUntil){face(lastKnown);return true;}
        if(!visible)habits.orbit=orbit=-orbit;
        shelter=null;goal=null;clearPath();nextChoice=tickCount+12;
        return false;
    }


    private int glimpseUntil,pauseUntil,nextGlimpse;
    private Vec3 lastPerch;
    // On an uneven floor a single step can reveal, hide and then
    // reveal the same player again. Finish the step, listen and watch
    // from that side of the ridge before choosing another approach.
    private boolean watchFromCover(double gap){
        if(corner!=null||gap<8.75||gap>20||tickCount-lastEvidence>44||
            visible&&habits.running()||unreachable>=3){
            pauseUntil=glimpseUntil=0;
            return false;
        }
        if(tickCount<glimpseUntil&&stable()&&upright()&&action()==IDLE){
            glimpseUntil=0;
            lastPerch=position();
            pauseUntil=tickCount+28+random.nextInt(24)+(habits.watchful()?12:0);
            nextGlimpse=pauseUntil+34;
            clearPath();forgetAim();goal=null;closing=false;
            nextChoice=nextCover=pauseUntil;
        }
        if(tickCount>=pauseUntil)return false;
        face(lastKnown);
        return true;
    }
    private double trailRadius(){
        // A confirmed footfall in a narrow return can be less than
        // two blocks from the wrong side of a wall.
        return hasSeen||scentAt>=0||heardAt>=0?.93:1.2;
    }
    private void forgetAim(){
        if(lead!=null||flank!=null)nextPlan=0;
        lead=flank=null;leadUntil=flankUntil=0;
    }

    /** Lead a crossing runner. The estimate can never become evidence.
     * The last seen foot position remains the search origin on loss. */
    private BlockPos chasePoint(double gap){
        BlockPos direct=BlockPos.containing(lastKnown);
        if(!visible||!prey.onGround()||block!=null||opening()||lowPosture()||
           side()!=Direction.DOWN||unreachable!=0||entry()!=0||bracing()){
            if(lead!=null)forgetAim();
            return direct;
        }
        Vec3 aim=habits.intercept(tickCount,position(),gap);
        if(aim==null){
            if(lead!=null||habits.turned(tickCount))nextPlan=0;
            lead=null;leadUntil=0;return direct;
        }
        if(tickCount<leadUntil)return lead==null?direct:lead;
        leadUntil=tickCount+4;lead=null;
        // Never predict through a pillar, around a blind turn, into water
        // or over a drop. Sample the player's corridor on the same tread.
        BlockPos candidate=BlockPos.containing(aim);
        if(candidate.equals(direct))return direct;
        double x=aim.x-lastKnown.x,z=aim.z-lastKnown.z;
        int n=Mth.ceil(Math.max(Math.abs(x),Math.abs(z))*2);
        for(int i=1;i<=n;i++){
            BlockPos p=BlockPos.containing(lastKnown.x+x*i/n,lastKnown.y-.02,lastKnown.z+z*i/n);
            if(!level().hasChunkAt(p))return direct;
            double top=Surface.tread(level(),p);
            if(top==0||Math.abs(p.getY()+top-lastKnown.y)>.08)return direct;
        }
        var band=new AABB(lastKnown.x-.3,lastKnown.y+.04,lastKnown.z-.3,
                lastKnown.x+.3,lastKnown.y+1.77,lastKnown.z+.3).expandTowards(x,0,z);
        if(!space(band)||!Encounter.clear(level(),watchEyes(),aim.add(0,1.2,0),this))return direct;
        lead=candidate;
        return lead;
    }

    /** Close from the edge of their view. Choose the next stretch of
     * shadow while they are walking, then commit instead of alternating
     * shoulders with every step. In a narrow passage just keep the trail. */
    private BlockPos shadowPoint(ServerLevel level,double gap){
        BlockPos direct=BlockPos.containing(lastKnown);
        if(!visible||!habits.running()||gap<16||gap>40||unreachable!=0||
            !stable()||entry()!=0||habits.turned(tickCount)){
            if(flank!=null)forgetAim();
            return direct;
        }
        if(tickCount<flankUntil&&flank!=null&&flank.distToCenterSqr(lastKnown)>12*12&&
           flank.distToCenterSqr(position())>5)return flank;
        if(tickCount<flankUntil&&flank==null)return direct;
        flank=null;flankUntil=tickCount+16;
        Vec3 toward=lastKnown.subtract(position()).multiply(1,0,1).normalize();
        Vec3 side=new Vec3(-toward.z,0,toward.x);
        boolean cautious=habits.wary(tickCount);
        Vec3 focus=lastKnown.subtract(toward.scale(cautious?15.6:12.8));
        Vec3 look=prey.getLookAngle();
        Surface s=new Surface(level);
        double best=-Double.MAX_VALUE;
        for(int i=0;i<4;i++){
            int hand=(i%2==0?1:-1)*orbit;
            Vec3 at=focus.add(side.scale(hand*(i<2?3.6:1.9)));
            BlockPos q=s.nearFloor(BlockPos.containing(at),2);
            if(q==null||!s.open(q.above(2))||!s.open(q.above())||level.canSeeSky(q))continue;
            Vec3 spot=s.feet(q);
            if(spot.distanceToSqr(lastKnown)<12*12||spot.distanceToSqr(position())<7)continue;
            Vec3 eyes=spot.add(0,1.45,0);
            if(!Encounter.clear(level(),position().add(0,1.45,0),eyes,this))continue;
            double seen=look.dot(spot.subtract(lastKnown).normalize());
            if(!s.clearPose(q,4))continue;
            boolean cover=Surface.cover(this,eyes,prey.getEyePosition());
            double score=-level.getBrightness(LightLayer.BLOCK,q)*(cautious?2:1.3) -seen*(cautious?6:2)
                    +(hand==orbit?1.8:0)+(cover?(cautious?9:2):0)+(i<2?.45:0);
            if(score>best){best=score;flank=q;}
        }
        return flank==null?direct:flank;
    }

    /** Once a lead goes cold, inspect an actual connected passage.
     * Prefer the last witnessed heading. On failure, try another exit
     * before doubling back. Never inspect the hidden player's location. */
    private BlockPos nextBranch(){
        var s=new Surface(level());
        BlockPos origin=s.feetCell(blockPosition());
        if(!s.floor(origin))return null;
        var queue=new ArrayDeque<BlockPos>();
        var seen=new it.unimi.dsi.fastutil.longs.LongOpenHashSet(56);
        queue.add(origin);seen.add(origin.asLong());
        // Only the first probe can lean on a previous escape. A new
        // sound, footprint or sighting takes priority over the guess.
        Vec3 familiar=exit==null?habits.familiarExit(tickCount,lastKnown):null;
        Vec3 work=exit==null?habits.workExit(level().getGameTime(),lastKnown):null;
        Vec3 heading=habits.heading();
        if(heading.horizontalDistanceSqr()<.001)heading=drift;
        if(heading.horizontalDistanceSqr()<.001)
            heading=Vec3.directionFromRotation(0,getYRot());
        heading=heading.multiply(1,0,1).normalize();
        BlockPos pick=null;
        double best=-Double.MAX_VALUE;
        // Apart from the primary route, this bounded look around costs
        // at most 40 floor expansions once every two or three seconds.
        int count=0;
        for(int depth=1;depth<=7&&!queue.isEmpty()&&count<40;depth++){
            int width=queue.size();
            while(width-->0&&count<40){
                var here=queue.removeFirst();count++;
                for(Direction d:Surface.SIDES){
                    BlockPos q=s.move(here,d,false);
                    if(q==null||!seen.add(q.asLong()))continue;
                    queue.addLast(q);
                    if(depth<3||q.distSqr(origin)<9||habits.recent(q)||level().canSeeSky(q))continue;
                    Vec3 delta=s.feet(q).subtract(lastKnown);
                    if(delta.lengthSqr()>100)continue;
                    double score=delta.dot(heading)*.77+depth*.5+
                        (s.open(q.above())?.45:0)+random.nextDouble()*.45;
                    if(work!=null)score+=delta.dot(work)*1.35;
                    else if(familiar!=null)score+=delta.dot(familiar)*.88;
                    if(score>best){best=score;pick=q;}
                }
            }
        }
        visited+=count;
        return pick;
    }


    private void restoreTrail(ServerLevel l){
        if(savedPrey!=null&&l.getPlayerByUUID(savedPrey) instanceof ServerPlayer player&&
            Encounter.eligible(player)&&distanceToSqr(player)<88*88){
            prey=player;savedPrey=null;selectMemory(player,true);
        }
    }
    // Creative can observe its own command-spawned encounter. The exception
    // is local to this hunter and ends when the player switches to Survival.
    private UUID preview,challenger;
    private int counterUntil,nextPatrol;
    void prepare(ServerPlayer p){
        if(p.isCreative())preview=p.getUUID();
        encounterSpawn=true;
        target(p);
        fit(Vec3.ZERO,Direction.DOWN);face(lastKnown);
    }
    private void target(ServerPlayer p){
        if(!p.isCreative()){
            challenger=null;
            if(prey!=null&&prey.isCreative())stage(Phase.STALK);
        }
        // A patrol may acquire its first observer mid-meal. Keep the
        // existing body, bite clock and chewing pose through that handoff.
        boolean finishing=phase()==Phase.STALK&&roaming!=null&&action()==FEED&&
            roaming.meal==null&&roaming.biteAt>0&&tickCount>=roaming.biteAt;
        if(roaming!=null&&!finishing)endRoam();
        if(phase()==Phase.STANDOFF||phase()==Phase.RETREAT)stage(Phase.STALK);
        tuckAway();lastCorner=null;nextCover=0;
        cancelCornerLeap();
        openingTicks=observing=attackerUntil=0;
        eyeTicks=lookAway=creepUntil=hits=0;provoked=false;orbit=random.nextBoolean()?1:-1;
        closeTicks=stationary=lastStrike=0;anchor=null;prey=p;savedPrey=null;hasSeen=false;selectMemory(p,false);
        // Stalking is private. Register aggression with other mods only on pursuit.
        visible=see(p);lookAtPrey(visible&&!finishing);
        if(phase()==Phase.HUNT||phase()==Phase.BANK)setTarget(visible&&!waitingForSight?p:null);
        else if(phase()==Phase.ROAR&&getTarget()!=null)setTarget(null);
        // The encounter points us at a patch of cave, not the hidden player's position.
        lastKnown=visible?p.position():Vec3.atBottomCenterOf(p.blockPosition().offset(random.nextInt(7)-3,0,random.nextInt(7)-3));
        drift=Vec3.ZERO;lost=0;noPrey=0;exit=null;nextLock=checkExit=breachUntil=openedUntil=0;
        nextChoice=nextPlan=unreachable=patience=dryTicks=0;goal=ambush=obstacle=null;
        nextRage=0;loudBreach=false;
        hasSeen=visible;closing=false;lastEvidence=tickCount;clearPath();stopMining();
        bluffOrigin=null;checkBluffUntil=reacquiredAt=0;habits.trail.clearPass();
        forgetWork();heardAt=scentAt=-1;attention=null;nextSense=tickCount+26;
        if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
    }
    private boolean leavingCombat,quietExit;
    private void stage(Phase phase){
        if(phase()==phase)return;
        boolean committed=phase()==Phase.ROAR||phase()==Phase.STANDOFF;
        if(phase!=Phase.FLEE)quietExit=false;
        if(phase==Phase.HUNT||phase==Phase.ROAR)habits.watchUntil=0;
        forgetTactic();
        if(phase==Phase.FLEE)leavingCombat=phase()==Phase.HUNT||phase()==Phase.BANK||
            phase()==Phase.RETREAT&&retreatFromCombat;
        crossing=null;expectingLook=false;listenAcross=0;tailUntil=0;
        freezeAt=pauseUntil=glimpseUntil=0;forgetAim();shelter=null;pacingPick=false;
        if(phase!=Phase.HUNT){openedUntil=0;thrown=null;}
        exit=null;checkExit=0;
        closing=false;
        if(roaming!=null)endRoam();
        if(phase!=Phase.STANDOFF)tuckAway();
        blindCorner=null;burstAt=0;forgetWork();cancelCornerLeap();
        entityData.set(MOOD,phase.ordinal());phaseAge=0;nextChoice=nextPlan=styleUntil=0;
        goal=ambush=obstacle=null;clearPath();stopMining();cling=false;
        eyeTicks=lookAway=creepUntil=openingTicks=0;
        provoked=false;
        if(phase!=Phase.HUNT&&phase!=Phase.BANK&&getTarget()!=null)setTarget(null);
        if(phase==Phase.RETREAT)lookAtPrey(false);
        // The opening breath plants the feet. The rest of the call carries
        // over the charge, with a shorter intake for a close confrontation.
        if(phase==Phase.ROAR)act(ROARING,prey!=null&&visible&&distanceToSqr(prey)<6*6?3:6);
        else if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
        if(phase==Phase.ROAR){
            waitingForSight=false;
            recognizeAttacker();
            // Most charges start on the long, ragged hunting call. Short
            // challenges hand off to it as soon as that recording finishes.
            vocal(switch(random.nextInt(5)){case 0->SCREAM;case 1->ROAR_CUE;default->CHASE;});
        }
        if(phase==Phase.FLEE){hiddenTicks=0;lookAtPrey(false);held=null;setTarget(null);}
        if(phase==Phase.HUNT){
            if(committed&&visible){
                burstUntil=tickCount+16+random.nextInt(9);
                styleUntil=burstUntil;
                nextBound=Math.max(nextBound,burstUntil);
            }
            if(visible&&prey!=null&&getTarget()!=prey&&!waitingForSight&&see(prey))setTarget(prey);
            lost=0;
        }
    }
    private void act(int id,int length){
        if(id!=COIL&&id!=LEAP&&id!=LAND&&fangTime()!=0)entityData.set(FANG_TIME,0);
        if(id!=HOLD&&id!=BITE&&captive()!=-1)entityData.set(CAPTIVE,-1);
        entityData.set(ACT,id);actionUntil=tickCount+length;
    }
    private void face(Vec3 point){
        Vec3 d=point.subtract(position());
        if(d.horizontalDistanceSqr()<.001)return;
        float a=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        float delta=Mth.wrapDegrees(a-getYRot());
        float speed=phase()==Phase.STALK?13f:26f;
        setYRot(getYRot()+Mth.clamp(delta*.52f,-speed,speed));
        setYHeadRot(Mth.approachDegrees(getYHeadRot(),a,33f));
        yBodyRot=Mth.approachDegrees(yBodyRot,getYRot(),14f);
    }
    private boolean see(ServerPlayer p){
        return recognizes(p,Awareness.alert(this,p));
    }
    private boolean recognizes(ServerPlayer p,double alert){
        double d=distanceToSqr(p);
        boolean following=p==prey&&hasSeen&&tickCount-lastEvidence<=20*Vorax.MEMORY.get();
        // A clear view of a standing silhouette is strong evidence, even
        // while HnS is building suspicion. Crouching in shadow and actual
        // invisibility still work. This only recognizes a player, it never
        // grants an attack or sets the external suspicion meter.
        boolean hidden=p.isInvisible(),quiet=p.isCrouching();
        boolean immediate=p==prey&&tickCount<attackerUntil||(hidden?d<=4:
            quiet?d<=(following?12*12:6*6)||alert>=(following?25:60):
            alert>=(following?12:p.isSprinting()?26:60)||
            d<=(following?64*64:p.isSprinting()?56*56:32*32));
        boolean exposed=!immediate&&!hidden&&(!quiet?d<=62*62:
            following&&d<=20*20&&alert>=20||
            d<=24*24&&level().getMaxLocalRawBrightness(p.blockPosition())>=6);
        int id=p.getId();
        if(!(immediate||exposed)||!sightLine(p)){
            exposure.remove(id);
            return false;
        }
        if(immediate)return true;
        Exposure e=exposure.computeIfAbsent(id,k->new Exposure());
        if(e.last<0||tickCount-e.last>15)e.first=tickCount;
        e.last=tickCount;
        return tickCount-e.first>=(quiet?8:3);
    }
    private boolean sightLine(ServerPlayer p){
        Vec3 eyes=watchEyes(),chest=p.position().add(0,p.getEyeHeight()*.68,0);
        boolean peeking=corner!=null&&exposeAt>0||post!=null&&settledAt>0;
        if(Encounter.clear(level(),eyes,p.getEyePosition(),this)||
            Encounter.clear(level(),eyes,chest,this))return true;
        if(!peeking&&(Encounter.clear(level(),eyes,p.position().add(0,.28,0),this)||
            getEyeHeight()>1.5&&Encounter.clear(level(),position().add(0,1.32,0),chest,this)))return true;
        // A low passage can be the first glimpse of a miner. Require a
        // real open line to their legs, including on the initial scan.
        if(!peeking&&getEyeHeight()>1&&side()==Direction.DOWN&&distanceToSqr(p)<28*28&&
           Encounter.clear(level(),position().add(0,.72,0),p.position().add(0,.44,0),this))return true;
        // A shoulder can clear a corner before the center of the hitbox.
        double r=p.getBbWidth()*.42;
        Vec3 edge=new Vec3(Math.copySign(r,eyes.x-chest.x),0,Math.copySign(r,eyes.z-chest.z));
        return Encounter.clear(level(),eyes,chest.add(edge.x,0,-edge.z),this)||
            Encounter.clear(level(),eyes,chest.add(-edge.x,0,edge.z),this);
    }
    private Encounter.Noise lastProbe;
    private BlockPos probeOrigin;
    private boolean probeResult;
    private int probeTick;
    private boolean audible(Encounter.Noise sound){
        if(sound==null||level().getGameTime()-sound.time()>(sound.edit()?48:32))return false;
        if(sound==lastProbe&&tickCount-probeTick<8&&blockPosition().equals(probeOrigin))return probeResult;
        lastProbe=sound;probeTick=tickCount;probeOrigin=blockPosition();
        return probeResult=Acoustics.reaches(this,sound);
    }
    private Encounter.Noise recent(Encounter.Trail trail,long after){
        if(trail==null)return null;
        Encounter.Noise work=trail.work,other=trail.sound,step=trail.step;
        // Give a completed block one sampling interval of priority over
        // a footstep. A placement can close the sightline in the same
        // tick as the last visual update, before the next hearing check.
        if(other==work)other=null;
        if(work!=null&&work.time()>=after&&work.time()>heardAt&&level().getGameTime()-work.time()<=5){
            if(audible(work))return work;
            work=null;
        }
        // Newest remaining audible event wins. There are at most three
        // slots per player and no spatial search for nearby edits.
        if(other==null||step!=null&&step.time()>other.time()){var tmp=other;other=step;step=tmp;}
        if(other==null||work!=null&&work.time()>=other.time()){var tmp=other;other=work;work=tmp;}
        if(step==null||work!=null&&work.time()>=step.time()){var tmp=step;step=work;work=tmp;}
        if(other!=null&&other.time()>after&&audible(other))return other;
        if(step!=null&&step.time()>after&&audible(step))return step;
        return work!=null&&work.time()>after&&audible(work)?work:null;
    }
    private void remember(Encounter.Noise sound){
        pauseUntil=glimpseUntil=0;
        habits.hear(sound.point(),sound.time());
        if(!sound.edit()&&(sound.range()==Encounter.WALK_RANGE||sound.range()==Encounter.SPRINT_RANGE))
            habits.trail.contact(tickCount,sound.point().add(0,-.4,0));
        if(sound.digging()){
            habits.breakHeard(sound.time(),sound.point());
            habits.change(sound.time(),BlockPos.containing(sound.point()),false,position());
        }else if(sound.placed()){
            habits.change(sound.time(),BlockPos.containing(sound.point()),true,position());
        }else if(sound.range()==Encounter.SPRINT_RANGE)habits.alarm(tickCount);
        if(unreachable>0&&(sound.edit()||lastKnown.distanceToSqr(sound.point())>1)){
            unreachable=0;nextPlan=retryAt=0;
        }
        forgetAim();
        if(exit!=null){nextPlan=0;if(action()==LISTEN||action()==SNIFF)act(IDLE,0);}
        lastKnown=sound.point();drift=Vec3.ZERO;exit=null;checkExit=tickCount+20;
        heardAt=sound.time();lastEvidence=tickCount;
        if(sound.edit()){
            // An old pursuit can go quiet again when the caver settles
            // down to mine elsewhere. Never abandon an active breach.
            if(phase()==Phase.HUNT&&lost>=110&&tickCount>=attackerUntil&&
                block==null&&tickCount>=breachUntil&&tickCount>=openedUntil&&
                action()==IDLE&&stable()&&position().distanceToSqr(sound.point())>11*11&&
                habits.working(level().getGameTime(),sound.point())){
                stage(Phase.STALK);waitingForSight=false;shadowAgain();
            }
            hearWork(sound);
        }
    }
    // A visible cut or filled opening can also be discovered after the
    // noise has faded. Only inspect recent edits in the immediate passage.
    private boolean inspectWork(ServerLevel l,Encounter.Trail trail){
        if(trail==null||trail.edits.isEmpty()||!hasSeen)return false;
        long after=Math.max(heardAt,scentAt),now=l.getGameTime();
        int probes=0;
        Encounter.Edit latest=null;
        var it=trail.edits.descendingIterator();
        while(it.hasNext()){
            var edit=it.next();
            if(edit.time()<=after||now-edit.time()>Math.min(600,20*Vorax.MEMORY.get()))break;
            var pos=edit.pos();
            if(pos.distToCenterSqr(position())>10*10||!l.hasChunkAt(pos))continue;
            if(++probes>6)break;
            var state=l.getBlockState(pos);
            if(edit.state().getCollisionShape(l,pos).isEmpty())continue;
            if(edit.placed()?!state.is(edit.state().getBlock()):!state.getCollisionShape(l,pos).isEmpty())continue;
            var hit=l.clip(new ClipContext(position().add(0,.56,0),pos.getCenter(),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
            if(hit.getType()!=HitResult.Type.MISS&&!hit.getBlockPos().equals(pos))continue;
            if(latest==null){latest=edit;continue;}
            if(edit.pos().getX()!=latest.pos().getX()||edit.pos().getZ()!=latest.pos().getZ()){
                habits.change(edit.time(),pos,edit.placed(),position());
                break;
            }
        }
        if(latest==null)return false;
        habits.change(latest.time(),latest.pos(),latest.placed(),position());
        scentAt=latest.time();lastEvidence=tickCount;unreachable=0;
        attention=lastKnown=latest.pos().getCenter();
        drift=Vec3.ZERO;exit=null;checkExit=tickCount+20;nextPlan=0;
        forgetAim();
        if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
        return true;
    }
    private boolean listenFor(Encounter.Noise sound){
        if(sound==null||sound.time()<=heardAt)return false;
        heardAt=sound.time();
        // Retreats also react to fresh block sounds. A listening beat
        // is optional, but the bearing is needed in every phase.
        if(!sound.edit()||phase()!=Phase.STALK)pointEar(sound.point());
        else attention=sound.point();
        if(!visible){
            remember(sound);
            if(sound.edit()&&phase()==Phase.STALK)return true;
            if(phase()==Phase.HUNT){
                if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
                nextSense=tickCount+38;
                return true;
            }
        }
        act(LISTEN,26);nextSense=tickCount+74+random.nextInt(44);
        return true;
    }
    static java.util.function.Consumer<Hunter> clientTick;
    @Override public void tick(){
        super.tick();
        if(previousPose!=0&&roomForPose(reportedPose())){
            previousPose=0;refreshDimensions();
        }
        if(level().isClientSide&&clientTick!=null)clientTick.accept(this);
        if(!level().isClientSide&&isAlive()&&action()==SNIFF){
            int remaining=actionUntil-tickCount;
            if(remaining==BREATH_TICKS||remaining==2*BREATH_TICKS)vocal(SNIFF_CUE);
        }
    }
    private boolean followPrint(Encounter.Trail trail){
        long now=level().getGameTime(),after=Math.max(scentAt,heardAt);
        int lifetime=20*Vorax.MEMORY.get();
        Vec3 feet=position().add(0,.26,0);
        var it=trail.marks.descendingIterator();
        Surface map=null;
        int bends=0,probes=0;
        while(it.hasNext()){
            var mark=it.next();
            if(mark.time()<=after||now-mark.time()>lifetime)break;
            // Rechecking an unchanged print behind the wall every five
            // ticks cannot improve a route already going to that spot.
            if(connected&&edge!=null&&exit==null&&lastKnown!=null&&
                lastKnown.distanceToSqr(mark.point())<.25)return false;
            double dist=position().distanceToSqr(mark.point());
            if(dist>81)continue;
            if(++probes>10)break;
            Surface.Route found=null;
            if(!Encounter.clear(level(),feet,mark.point().add(0,.26,0),this)&&
               !Encounter.clear(level(),getEyePosition(),mark.point().add(0,.12,0),this)){
                // Follow a scent around the next bend only if there is a short
                // connected route. A parallel tunnel behind stone is no clue.
                if(phase()!=Phase.HUNT||dist>25||bends>=2)continue;
                if(map==null)map=new Surface(level());
                bends++;
                var route=map.find(blockPosition(),BlockPos.containing(mark.point()),false,24);
                searches++;visited+=route.expanded();
                if(!route.reached()||route.steps().size()>6)continue;
                // Reuse this exact short route when the planted foot and
                // planner agree on the origin. A lip or grip must finish first.
                if(!route.steps().isEmpty()&&side()==Direction.DOWN&&tickCount>=retryAt&&
                    (edge==null&&stable()||edge!=null&&edge.face()==Direction.DOWN&&
                    edge.grade()==0&&!edge.transfer()&&edge.offset()==null&&edge.pos().equals(blockPosition())))
                    found=route;
            }
            pauseUntil=glimpseUntil=0;
            habits.hear(mark.point(),mark.time());
            forgetAim();
            attention=lastKnown=mark.point();drift=Vec3.ZERO;scentAt=mark.time();
            lastEvidence=tickCount;exit=null;checkExit=tickCount+18;nextPlan=0;
            if(found!=null&&phase()==Phase.HUNT&&ambush==null&&block==null){
                path=found.steps();connected=true;unreachable=0;
                planned=BlockPos.containing(lastKnown);nextPlan=tickCount+5;
            }
            return true;
        }
        return false;
    }
    private void sniff(Encounter.Trail trail){
        attention=null;
        if(trail!=null&&!visible)followPrint(trail);
        vocal(SNIFF_CUE);
        act(SNIFF,3*BREATH_TICKS);nextSense=tickCount+95+random.nextInt(56);
    }
    private boolean sense(ServerLevel l){
        if(tickCount>=nextSense&&tickCount>=hiddenUntil&&action()==IDLE){
            var trails=Encounter.of(l).trails;
            var trail=trails.get(prey.getUUID());
            if(!listenFor(recent(trail,Math.max(heardAt,scentAt)))){
                // Other players can win the periodic target scan. Never mix
                // a bystander's footstep into this player's trail.
                if(tickCount>=voiceBusy)sniff(trail);
                else nextSense=Math.min(voiceBusy,tickCount+6);
            }
        }
        if(action()!=LISTEN&&action()!=SNIFF)return false;
        if(attention!=null)face(attention);
        else face(lastKnown);
        return true;
    }
    private boolean valid(ServerPlayer p){
        if(p==null||p.level()!=level()||distanceToSqr(p)>=(p==prey?88*88:62*62))return false;
        if(challenger!=null&&challenger.equals(p.getUUID())){
            if(tickCount<counterUntil&&p.isCreative()&&p.isAlive()&&!p.isRemoved()&&!p.isSpectator())return true;
            challenger=null;
        }
        if(preview!=null&&preview.equals(p.getUUID())){
            if(p.isCreative())return p.isAlive()&&!p.isRemoved()&&!p.isSpectator();
            preview=null;
        }
        return Encounter.eligible(p);
    }
    private void scan(ServerLevel l){
        nextScan=tickCount+8;
        if(thrown!=null&&tickCount>=spareUntil)thrown=null;
        if(!exposure.isEmpty())exposure.values().removeIf(e->tickCount-e.last>15);
        choose(l,l.players());
    }
    private record Candidate(ServerPlayer player,Encounter.Noise sound,Vec3 point,
                             boolean wet,double minimum){}
    private void choose(ServerLevel l,List<ServerPlayer> candidates){
        if(candidates.size()==1&&candidates.get(0)==prey&&valid(prey))return;
        var options=new ArrayList<Candidate>(4);
        for(ServerPlayer player:candidates){
            if(!valid(player))continue;
            boolean seen=see(player);
            Encounter.Noise heard=null;
            Vec3 clue;
            if(seen)clue=player.position();
            else if(player==prey&&lastKnown!=null)clue=lastKnown;
            else{
                var trail=Encounter.of(l).trails.get(player.getUUID());
                heard=recent(trail,-1);
                if(heard==null)continue;
                clue=heard.point();
            }
            boolean wet=seen&&Wading.swimming(player);
            // Order by what was perceived. Using an unseen player's real
            // distance here would bias the choice through solid walls.
            double floor=position().distanceTo(clue)+(seen?0:9)+(wet?19:0);
            if(player==prey)floor+=Math.min(12,unreachable*2)-4;
            options.add(new Candidate(player,heard,clue,wet,floor));
        }
        // During the follow-up the thrown caver gets a reprieve while a
        // witness or a runner is within earshot. Use the same perception
        // sample as normal selection, including stealth and cover.
        if(thrown!=null&&phase()==Phase.HUNT){
            if(options.stream().anyMatch(this::otherQuarry))options.removeIf(c->!otherQuarry(c));
            else if(valid(prey)&&prey.getUUID().equals(thrown))return;
        }
        if(options.size()>1&&options.stream().anyMatch(c->!c.player.isCreative()))
            options.removeIf(c->c.player.isCreative());
        if(options.isEmpty()||options.size()==1&&options.get(0).player==prey)return;
        options.sort(Comparator.comparingDouble(Candidate::minimum));
        Candidate pick=null;
        double best=Double.POSITIVE_INFINITY;
        Surface map=null;
        int compared=0;
        for(Candidate c:options){
            // Route penalties are nonnegative. Skip a search that cannot
            // improve the winner, especially in a group of separated cavers.
            if(c.minimum>=best)break;
            if(c.player!=prey&&++compared>3)continue;
            double score=c.minimum;
            if(options.size()>1&&!c.wet){
                if(map==null)map=new Surface(l);
                // A jumping or freshly thrown player can be a full cell
                // above the walkable route. Score the reachable floor just
                // as pursuit does, without looking through a solid surface.
                BlockPos goal=map.feetCell(BlockPos.containing(c.point));
                if(c.sound==null&&map.open(goal)&&!map.floor(goal)){
                    BlockPos below=goal.below();
                    if(map.floor(below))goal=below;
                    else if(map.open(below)&&map.floor(below.below()))goal=below.below();
                }
                var route=map.find(blockPosition(),goal,false,64);
                score+=route.reached()?Math.max(0,route.cost()-position().distanceTo(c.point)):13;
                visited+=route.expanded();searches++;
            }
            if(score<best){best=score;pick=c;}
        }
        if(pick!=null&&pick.player!=prey){
            // A distant witness can catch the tail of a feeding. A close
            // sound, an attack or someone approaching still interrupts it.
            if(prey==null&&roaming!=null&&roaming.meal!=null&&!provoked
                &&position().distanceToSqr(pick.point)>10*10&&pick.sound==null)return;
            // A veto on a new target must not leave an old captive
            // registered as the current combat target with other mods.
            if(prey!=null&&prey.getUUID().equals(thrown)&&getTarget()==prey)setTarget(null);
            target(pick.player);
            if(!visible)listenFor(pick.sound);
        }
    }

    private boolean otherQuarry(Candidate c){
        if(c.player.isCreative()||c.player.getUUID().equals(thrown)||c.wet)return false;
        // Give someone already being pursued time to round a bend. A new
        // runner needs a recent sound or real line of sight to draw focus.
        if(c.player==prey)return tickCount-lastEvidence<60&&position().distanceToSqr(c.point)<32*32;
        return position().distanceToSqr(c.point)<=24*24&&
            (c.sound==null||level().getGameTime()-c.sound.time()<=16);
    }

    private boolean natural(){return encounterSpawn&&!isPersistenceRequired()&&!hasCustomName();}
    private boolean engaged(ServerPlayer p){
        // Combat mods can veto a Creative target. A local counter-swing
        // is cosmetic and never needs to override that veto.
        return getTarget()==p||p.isCreative()&&tickCount<counterUntil&&p.getUUID().equals(challenger);
    }
    private boolean observed(ServerLevel level){
        for(ServerPlayer p:level.players()){
            if(!p.isAlive()||p.isSpectator()||distanceToSqr(p)>96*96)continue;
            if(distanceToSqr(p)<16||Encounter.clear(level,p.getEyePosition(),getEyePosition(),p)||
                Encounter.clear(level,p.getEyePosition(),getBoundingBox().getCenter(),p)||
                Encounter.clear(level,p.getEyePosition(),position().add(0,.22,0),p))return true;
        }
        return false;
    }
    private void waitForPrey(){
        forgetTactic();
        stage(Phase.STALK);clearPath();stopMining();cancelEntry();setTarget(null);
        prey=null;savedPrey=null;lastKnown=null;goal=ambush=null;hasSeen=visible=waitingForSight=false;
        provoked=closing=cling=false;forgetAim();lookAtPrey(false);
        act(IDLE,0);phaseAge=noPrey=lost=watchFor=0;
    }
    void killedPlayer(ServerPlayer victim){
        if(isAlive()&&victim.level()==level()&&distanceToSqr(victim)<15*15)
            meal=new LastMeal(victim,tickCount);
    }
    private void leaveBody(){
        if(meal.claimed){clearPath();goal=null;closing=false;nextPlan=nextScan=0;}
        if(action()==DEVOUR)act(IDLE,0);
        entityData.set(REMAINS_ID,-1);
        meal=null;
    }
    private boolean feedAtBody(ServerLevel level){
        LastMeal f=meal;
        int age=tickCount-f.death,t=f.started<0?-1:tickCount-f.started;
        boolean bite=LastMeal.contact(t);
        if(t>=LastMeal.END||!f.refresh(level,tickCount,bite))return false;
        if(!f.claimed){
            // A release, a landing or a bite must finish first.
            if(valid(prey)||held!=null||strikeTarget!=null&&valid(strikeTarget))return false;
            if(isStrike(action())||action()==RELEASE||age<5||f.body==null)return age<35;
            if(!stable()||!upright())return age<40;
            waitForPrey();f.claimed=true;
            entityData.set(REMAINS_ID,f.id);
        }
        if(age%6==0)for(ServerPlayer p:level.players()){
            if(valid(p)&&distanceToSqr(p)<12*12&&see(p))return false;
        }
        if(f.body==null||distanceToSqr(f.body)>15*15)return false;
        Vec3 delta=f.body.subtract(position());
        double gap=delta.horizontalDistance();
        boolean reach=Math.abs(delta.y)<.86&&gap<1.6&&
            Encounter.clear(level,position().add(0,.88,0),f.body.add(0,.11,0),this);
        if(t<0){
            if(age>LastMeal.SETTLE+44)return false;
            // A thrown body can tumble down a slope for several seconds.
            // Its first anchor is the player's death position, not a meal.
            if(f.still<3){
                if(edge==null){clearPath();goal=null;}
                else walk(.15);
                face(f.body);return age<LastMeal.SETTLE;
            }
            if(!reach||gap>LastMeal.REACH){
                if(reach&&stable()&&stepTo(f.body,.108))return true;
                if(tickCount>=f.nextPlan){
                    f.nextPlan=tickCount+21;
                    Surface map=new Surface(level);
                    BlockPos floor=f.beside(this,map);
                    if(floor==null)return ++f.failedPlans<4;
                    if(floor.equals(blockPosition())){
                        f.nextPlan=tickCount+1;
                        return stepTo(map.feet(floor),.105);
                    }
                    var route=map.find(blockPosition(),floor,false,Math.min(100,Vorax.BUDGET.get()));
                    searches++;visited+=route.expanded();
                    if(!route.reached()||route.steps().isEmpty()||route.steps().size()>19)return ++f.failedPlans<4;
                    f.failedPlans=0;
                    takeRoute(floor,route,f.nextPlan);
                    closing=true;
                }
                walk(.19);return true;
            }
            face(f.body);clearPath();goal=null;
            if(!stable()||!upright())return true;
            // Step in until the far shoulder is within reach. On a ledge
            // stay on the last supported foothold and reach from there.
            if(gap>1.15&&stepTo(f.body,Math.min(.106,gap-1.10)))return true;
            if(gap<.98){
                Vec3 away=gap<.01?getLookAngle():delta;
                if(groundedStep(away.multiply(1,0,1).normalize().scale(-.106)))return true;
                if(gap<.68)return false;
            }
            if(age<14||Math.abs(Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(-delta.x,delta.z))-yBodyRot))>13)return true;
            f.started=tickCount;act(DEVOUR,LastMeal.END);
            entityData.set(MEAL_TIME,(int)level.getGameTime());
            entityData.set(MORSEL,delta.toVector3f());
            return true;
        }
        if(!reach||gap<.56||!stable()||action()!=DEVOUR)return false;
        if(t%4==0&&t<=LastMeal.LAST){
            Vec3 focus=t>=72?f.head(this).subtract(position()):delta;
            if(focus.distanceToSqr(morsel())>.018)entityData.set(MORSEL,focus.toVector3f());
        }
        face(position().add(morsel()));
        if(bite){
            ServerPlayer victim=t==LastMeal.TEAR||t==LastMeal.LAST?f.tear(level,this,t==LastMeal.LAST):null;
            level.broadcastEntityEvent(this,FED);
            if(!isSilent())level.playSound(victim,f.body.x,f.body.y+.18,f.body.z,Vorax.BITE.get(),
                SoundSource.HOSTILE,t==LastMeal.TEAR?1.95f:1.62f,t==LastMeal.TEAR?.76f:.85f+random.nextFloat()*.11f);
        }
        return true;
    }
    protected void customServerAiStep(){
        ServerLevel l=(ServerLevel)level();
        intent=Vec3.ZERO;nextPullMark=0;phaseAge++;
        if(biteTarget!=null){bite();return;}
        if(phase()==Phase.HUNT&&valid(prey)&&getTarget()==prey&&held==null&&jump==null&&
            side()==Direction.DOWN&&!Wading.swimming(prey)&&distanceToSqr(prey)<1.98*1.98&&
            action()!=RELEASE&&action()!=HOLD&&!isStrike(action())&&visible)
            closeTicks=Math.min(CLOSE_TICKS,closeTicks+1);
        else if(!isStrike(action())||prey==null||distanceToSqr(prey)>=1.98*1.98)closeTicks=0;
        if(jump!=null&&advanceLeap())return;
        if(tickCount<landAt){lookAtPrey(valid(prey)&&see(prey));return;}
        if(tickCount>=slopeUntil)entityData.set(GRADE,0);
        int climbing=mantleAge();
        if(climbing>=0&&advanceMantle(climbing))return;
        if(tickCount<blockedUntil&&phase()==Phase.HUNT&&(action()==ROARING||block!=null)){
            if(block!=null){
                face(Vec3.atCenterOf(block));
                if(tickCount%5==0&&valid(prey)){
                    var clue=recent(Encounter.of(l).trails.get(prey.getUUID()),Math.max(heardAt,scentAt));
                    if(clue!=null)remember(clue);
                }
            }
            else {
                boolean track=valid(prey)&&see(prey);
                lookAtPrey(track);
                if(track){lastKnown=prey.position();face(prey.getEyePosition());if(stable())makeRoom();}
                else if(getTarget()!=null)setTarget(null);
            }
            return;
        }
        if(action()!=IDLE&&tickCount>=actionUntil)act(IDLE,0);
        if(watchFor<=0)watchFor=(Vorax.WATCH.get()+random.nextInt(13))*20;
        if(held!=null){hold();return;}
        if(action()==SNAP){
            ServerPlayer victim=strikeTarget;
            boolean clear=valid(victim)&&victim==prey&&engaged(victim)&&!Wading.swimming(victim)&&see(victim);
            if(victim!=null)lookAtPrey(clear);
            if(tickCount<hitAt&&clear)followStrike(victim,SNAP);
            if(tickCount>=hitAt&&victim!=null){
                strikeTarget=null;
                if(clear&&!exhibition&&!victim.isCreative()&&lowPosture()&&inReach(victim,1.98)&&
                    victim.position().subtract(commitment).horizontalDistanceSqr()<1.03*1.03&&
                    (side()!=Direction.DOWN||getViewVector(1).dot(victim.position().subtract(position()).normalize())>.1)&&
                    Encounter.clear(level(),getEyePosition(),victim.position().add(0,Math.min(.67,victim.getEyeHeight()*.64),0),this)
                    &&doHurtTarget(victim)&&!isSilent())
                    level().playSound(null,getX(),getEyeY(),getZ(),Vorax.BITE.get(),SoundSource.HOSTILE,1.14f,.96f);
            }
            return;
        }
        if(isStrike(action())){
            advanceStrike();
            return;
        }
        strikeTarget=null;
        if(action()==BITE)return;
        if(action()==RELEASE&&tickCount<actionUntil-10){
            boolean track=valid(prey)&&see(prey);
            lookAtPrey(track);
            if(track&&tickCount>=actionUntil-12)face(prey.position());
            return;
        }
        if(meal!=null){
            if(feedAtBody(l))return;
            leaveBody();
        }
        restoreTrail(l);
        if(phase()==Phase.FLEE){
            if(phaseAge%8==0){
                if(quietExit){
                    // Let a quiet departure finish, even with a noisy miner
                    // behind us. Being followed into reach breaks the truce.
                    if(valid(prey)&&distanceToSqr(prey)<STARE_RANGE*STARE_RANGE&&see(prey)){
                        visible=hasSeen=true;lastKnown=prey.position();lastEvidence=tickCount;
                        lookAtPrey(true);challenge();return;
                    }
                }else if(phaseAge>=24){
                    if(!valid(prey))scan(l);
                    if(valid(prey)&&!Wading.swimming(prey)){
                        visible=see(prey);
                        if(visible){
                            lastKnown=prey.position();hasSeen=true;lastEvidence=tickCount;
                            lookAtPrey(true);resumeContact();return;
                        }
                        var trail=Encounter.of(l).trails.get(prey.getUUID());
                        if(listenFor(recent(trail,Math.max(heardAt,scentAt)))||lastEvidence==tickCount&&heardAt>=0){
                            resumeContact();return;
                        }
                    }
                }
                if(!natural()&&phaseAge>=100){waitForPrey();quietUntil=tickCount+160;return;}
                hiddenTicks=observed(l)?0:hiddenTicks+8;
                if(natural()&&hiddenTicks>=240){discard();return;}
            }
            if(phaseAge<11||tickCount<withdrawUntil)return;
            if(tickCount>=nextChoice)shade(true);
            walk(quietExit?.204:.30);return;
        }
        if(tickCount<quietUntil){
            // A dismissed command spawn can rest, but a fresh sighting
            // or sound must be able to wake it during the cooldown.
            if(tickCount<nextScan)return;
            scan(l);
            if(!valid(prey))return;
            quietUntil=0;
        }
        // Don't change victims while listening in cover unless the original one leaves.
        // The first invalid tick should not spend the rest of an eight-tick
        // scan window following a spectator or a disconnected witness.
        if(prey!=null&&noPrey==0&&!valid(prey)||
            tickCount>=nextScan&&(phase()!=Phase.RETREAT||!valid(prey)))scan(l);
        if(!valid(prey)){
            if(!natural()&&prey==null&&savedPrey==null){
                patrol(l);
                return;
            }
            if(roaming!=null)endRoam();
            closeTicks=0;lookAtPrey(false);
            if(prey==null)phaseAge=0;
            if(noPrey==0){forgetTactic();clearPath();stopMining();setTarget(null);}
            if(++noPrey>=(natural()?Math.max(200,20*Vorax.MEMORY.get()):20)){
                if(natural())stage(Phase.FLEE);
                else waitForPrey();
            }
            return;
        }
        noPrey=0;
        double alert=Awareness.alert(this,prey);
        visible=recognizes(prey,alert);if(roaming==null)lookAtPrey(visible&&phase()!=Phase.RETREAT);if(!visible)closeTicks=0;
        if(visible){
            if(hasSeen&&lost>=7)reacquiredAt=tickCount;
            habits.observe(tickCount,prey.position(),prey.getLookAngle(),position());
            if(prey.isSprinting())habits.alarm(tickCount);
            obstacle=null;
            if(habits.turned(tickCount))forgetAim();
        }else if(lead!=null||flank!=null)forgetAim();
        // Track a patch of ground, not the velocity field of a remote player.
        // Small steps and turning in place still count as standing one's ground.
        if(!visible||phase()!=Phase.HUNT||Wading.swimming(prey)||distanceToSqr(prey)>100){
            stationary=0;anchor=null;
        }else if(anchor==null||prey.position().distanceToSqr(anchor)>.32*.32){
            stationary=0;anchor=prey.position();
        }else stationary=Math.min(20,stationary+1);
        if(visible){
            if(phase()==Phase.STALK&&lost>=12&&tickCount>=nextGlimpse&&
                roaming==null&&corner==null)glimpseUntil=tickCount+13;
            if(exit!=null){
                nextChoice=nextCover=nextPlan=tickCount;
                if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
                attention=null;clearPath();goal=null;
            }
            drift=prey.position().subtract(lastKnown).scale(1.0/Math.max(1,lost+1));
            if(drift.lengthSqr()>1)drift=Vec3.ZERO;
            lastKnown=prey.position();lastEvidence=tickCount;lost=0;hasSeen=true;exit=null;checkExit=0;
            scentAt=l.getGameTime();
            if(atOpening())return;
            breachSettle=0;
            if(waitingForSight&&phase()==Phase.HUNT&&!opening()){stage(Phase.ROAR);return;}
            if((phase()==Phase.HUNT||phase()==Phase.BANK)&&getTarget()!=prey&&tickCount>=nextLock){
                // A sprint covers several blocks between ordinary checks.
                // Retry briefly at contact distance, respecting every veto.
                setTarget(prey);
                nextLock=tickCount+(tickCount<cornerLeapUntil?1:distanceToSqr(prey)<25?3:10);
            }
        }else{
            breachSettle=0;
            if((++lost>=12||phase()==Phase.ROAR)&&getTarget()!=null)setTarget(null);
            if(phase()!=Phase.RETREAT&&alert>=60&&alert<90&&tickCount%10==0&&sightLine(prey)&&block==null){
                // A silhouette warrants turning toward a sector, without a combat lock.
                Vec3 bearing=prey.position().subtract(position()).normalize();
                face(position().add(bearing));
                if(!hasSeen&&phase()==Phase.STALK)lastKnown=position().add(bearing.scale(12));
            }
        }
        if(!visible&&tickCount%5==0&&(phase()==Phase.HUNT||phase()==Phase.STALK||phase()==Phase.BANK)){
            var trail=Encounter.of(l).trails.get(prey.getUUID());
            var clue=recent(trail,Math.max(heardAt,scentAt));
            if(clue!=null){
                if(phase()==Phase.HUNT&&block==null)listenFor(clue);
                else remember(clue);
            }else if(lost>=5&&trail!=null&&block==null&&phase()!=Phase.BANK&&
                (inspectWork(l,trail)||(position().distanceToSqr(lastKnown)<16||unreachable>0||exit!=null)&&followPrint(trail))){
                if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            }
        }
        double gap=position().distanceTo(lastKnown);
        if(phase()==Phase.RETREAT){retreat(l,gap,alert);return;}
        if(phase()==Phase.STANDOFF){standoff(gap);return;}
        if(phase()==Phase.STALK){stalk(l,gap);return;}
        if(phase()==Phase.ROAR){
            face(lastKnown);
            if(action()==ROARING&&(!visible||gap>=6||phaseAge<5))return;
            if(action()==ROARING)act(IDLE,0);
            stage(Phase.HUNT);
        }
        boolean swimming=Wading.swimming(prey);
        if(cornerLeapUntil!=0){
            if(!visible||swimming||tickCount>=cornerLeapUntil||gap<BUFFER+.44||gap>STARE_RANGE+.15){
                cancelCornerLeap();
            }else{
                face(lastKnown);
                if(getTarget()==prey){
                    cancelCornerLeap();
                    if(springAtPrey(0))return;
                    vocal(SHRIEK);
                }else if(stepTo(lastKnown,.245)){
                    // Finish the run even if another mod defers the target.
                    // No permission means no launch, bite or camera effect.
                    return;
                }else cancelCornerLeap();
            }
        }
        if(visible&&swimming&&phase()!=Phase.BANK)stage(Phase.BANK);
        if(phase()==Phase.BANK){
            if(visible&&!swimming){
                if(++dryTicks>=3){stage(Phase.HUNT);patience=0;}
            }else dryTicks=0;
            if(phase()==Phase.BANK){
                if(++patience>=20*Vorax.SHORE.get()||lost>=100&&tickCount-lastEvidence>=100){
                    stage(Phase.FLEE);
                    if(visible){act(ROARING,21);vocal(ANGER);}
                    return;
                }
                if(tickCount>=nextChoice)bank();
                walk(.28);
                if(intent.lengthSqr()<.001)face(lastKnown);
                if(phaseAge%64==0&&tickCount>=voiceBusy)
                    murmur(lastWhisper==SNARL?GROWL:SNARL,lastWhisper==SNARL?54:103);
                return;
            }
        }
        int memory=20*Vorax.MEMORY.get();
        boolean followingRoute=connected&&edge!=null&&tickCount-lastWalk<=2&&stalls==0&&exit==null;
        if(lost>memory&&tickCount-lastEvidence>memory&&block==null&&tickCount>=breachUntil&&
            !(followingRoute&&tickCount-lastEvidence<memory+100)){
            if(hasSeen)habits.history.learn(prey,ESCAPED);
            stage(Phase.FLEE);return;
        }
        // Recover from the last two-handed blow before moving into the gap.
        if(action()==POUND&&block==null&&tickCount<breachUntil)return;
        if(!visible&&lost>=24&&tickCount-lastEvidence>24&&block==null&&tickCount>=breachUntil&&
            (edge==null&&path.isEmpty()||action()==LISTEN||action()==SNIFF)&&sense(l))return;
        if(visible&&(action()==LISTEN||action()==SNIFF))act(IDLE,0);
        if(hits>=3&&!feinted&&tickCount<=hitUntil&&visible&&action()==IDLE&&block==null&&stable()){
            hits=0;
            if(beginRetreat(gap))return;
        }
        if(visible&&getTarget()==prey&&!swimming&&startLeap())return;
        if((turnBack!=null||!visible||gap>3.5)&&cutOffLoop(gap))return;
        if(visible&&getTarget()==prey&&gap>=2.04&&gap<4.3&&highContact(prey)!=null){
            stopMining();clearPath();face(lastKnown);
            if(action()==IDLE&&tickCount>=attackAt){
                beginStrike(MAUL);ledgeStrike=true;
            }
            return;
        }
        // A fleeing player moves again between our stop at BUFFER and the
        // next attack check. Allow the hook to start across that last step.
        // Keep the regular grip range and recheck contact at impact.
        boolean fleeing=visible&&gap<2.16&&Math.abs(lastKnown.y-getY())<.55&&
            drift.dot(lastKnown.subtract(position()).multiply(1,0,1))>.09*gap;
        if(fleeing&&gap>=2.04&&!swimming&&engaged(prey)&&tickCount>=attackAt&&
            action()==IDLE&&stable()&&upright()){
            stopMining();clearPath();face(lastKnown);
            beginStrike(lastStrike==REEL?SWIPE:REEL);
            return;
        }
        // A downward grip is already in bite range before the next
        // waypoint on the cave floor. Stop on the wall instead of
        // descending into the player who is standing under the shaft.
        boolean braced=visible&&gap<1.93&&side()!=Direction.DOWN&&body()==LOW&&
            entry()==0&&sturdy(blockPosition().relative(side()),side().getOpposite());
        if(braced&&side().getAxis().isHorizontal()&&action()==IDLE&&ambush==null){
            // Release a low wall only over a dry, clear landing. Retain
            // the grip for a bite above a shaft or a flooded floor.
            double drop=getY()-lastKnown.y;
            if(drop>0&&drop<=1.1&&space(getBoundingBox().expandTowards(0,-drop,0))&&
                !GameAccess.clear(level(),this,getBoundingBox().deflate(.18,0,.18).move(0,-drop-.06,0))){
                clearPath();entityData.set(SIDE,Direction.DOWN.ordinal());
                return;
            }
        }
        if(visible&&(stable()||braced)&&gap<(lowPosture()?(fleeing?2.02:1.93):2.04)&&
            (!lowPosture()||Encounter.clear(level(),getEyePosition(),prey.position().add(0,Math.min(.67,prey.getEyeHeight()*.64),0),this))&&
            Math.abs(Math.min(getEyeY(),getY()+2.34)-prey.getEyeY())<1.85){
            stopMining();clearPath();face(prey.position());
            if(action()==IDLE&&stable()&&makeRoom())return;
            if(tickCount>=attackAt&&!swimming&&engaged(prey)&&action()==IDLE)attack();
            return;
        }
        // Carry the chase through short blind turns. Never start another
        // scream after losing the trail or while waiting at a barricade.
        if(!waitingForSight&&(visible&&getTarget()==prey||lost<18&&followingRoute)&&
            action()==IDLE&&block==null&&!opening()&&phaseAge>=3&&tickCount>=nextCry&&
            tickCount-lastWalk<=2&&hasRunway(gap))vocal(CHASE);
        if(tickCount>=styleUntil){
            styleUntil=tickCount+70+random.nextInt(76);
            ambush=!opening()&&visible&&gap>9&&stable()&&upright()&&random.nextFloat()<.22f&&canAmbush()?highRoute():null;
            cling=ambush!=null;
            nextPlan=0;
        }
        // The final foothold on a wall can be less than five blocks from
        // the player. Finish the ascent unless a ground attack is imminent.
        if(ambush!=null&&(position().distanceToSqr(Vec3.atBottomCenterOf(ambush))<.22||
            gap<2.9&&stable()||lost>3||unreachable>1)){
            ambush=null;cling=false;nextPlan=0;
        }
        // Stay committed to an actual way through. A placement sound from
        // the same barrier must not keep turning us back into its near face.
        // A brief glimpse while ducking under the lintel isn't a reason to
        // abandon a passage. Turn back only if the prey doubles back too.
        if(bypass!=null&&(!connected||edge==null&&path.isEmpty()||!bypass.equals(planned)||
           visible&&Vec3.atBottomCenterOf(bypass).subtract(position()).dot(lastKnown.subtract(position()))<-.5))
            bypass=null;
        if(!visible&&bypass==null&&tickCount%5==0){
            BlockPos prior=obstacle;
            listen(l);
            // Take the turn while the junction is still ahead. Recheck
            // from the face if the first, more distant search fell short.
            if(obstacle!=null&&!obstacle.equals(prior)&&block==null&&
               obstacle.distToCenterSqr(position())>4&&stable())
                goAround(l,obstacle,obstacleFace.getOpposite());
        }
        // A blind extrapolation across a bend frequently points into stone.
        // Keep the last confirmed ground cell until another clue advances it.
        goal=bypass!=null?bypass:block!=null&&!visible?block:obstacle!=null?obstacle:ambush!=null?ambush:chasePoint(gap);
        if(bypass==null&&(!visible||!connected)&&(block!=null||tickCount%4==0)&&mine(l))return;
        if(block!=null)stopMining();
        if(!visible&&bypass==null&&lost>20&&tickCount-lastEvidence>20&&tickCount>=breachUntil&&obstacle==null){
            // Reach the turn before searching. Cutting this short by two
            // blocks hides the next stretch of tunnel behind the inside wall.
            if(tickCount>=checkExit&&(gap<.95||unreachable>1||exit!=null||edge==null&&path.isEmpty()&&gap<2.25))
                sweep();
            if(exit!=null)goal=exit;
        }
        boolean open=visible&&side()==Direction.DOWN&&!lowPosture()&&block==null&&ambush==null&&
            action()==IDLE&&!bracing()&&entry()==0&&grade()==0;
        if(open&&body()==LOOM&&gap>9&&stable()&&phaseAge>=9&&tickCount>=nextBound){
            // A short gallop on a clear straightaway. Reconsider only
            // after a cooldown, never reroll for each path cell.
            nextBound=tickCount+62+random.nextInt(51);
            if(random.nextFloat()<.64f)untilBound=tickCount+25+random.nextInt(18);
        }
        boolean gallop=open&&gap>4.8&&tickCount<untilBound;
        boolean rush=open&&gap>3.9&&tickCount<burstUntil&&getTarget()==prey;
        boolean searching=!visible&&lost>24&&tickCount-lastEvidence>24;
        walk(searching?(followingRoute&&gap>2.25?.32:.207):open?(gallop?BOUND_SPEED:rush?.495:RUN_SPEED):cling?.31:.365);
        if(visible&&stable()&&Math.abs(lastKnown.y-getY())<.68&&gap<2.7&&intent.y==0&&
            (!lowPosture()||Encounter.clear(level(),getEyePosition(),prey.position().add(0,.65,0),this))){
            double spare=Math.max(0,position().subtract(lastKnown).horizontalDistance()-BUFFER);
            if(intent.horizontalDistance()>spare&&intent.dot(lastKnown.subtract(position()))>0)
                intent=intent.normalize().scale(spare);
        }
    }
    // A repeat call needs a few strides before the next attack, or the
    // first syllable gets cut off by a bite. The initial roar is independent.
    private boolean hasRunway(double gap){
        return gap>4.8&&position().subtract(lastKnown).horizontalDistanceSqr()>4*4;
    }
    private boolean ledgeStrike;
    // A player's feet can be two blocks above ours while their torso
    // is level with our mouth. Never grab across a ledge. A standing
    // side bite must still reach exposed flesh, both now and on contact.
    private Vec3 highContact(ServerPlayer p){
        double rise=p.getY()-getY();
        if(rise<1.1||p.getY()>getEyeY()+.16||side()!=Direction.DOWN||
            !upright()||!stable()||Wading.swimming(p))return null;
        double y=Mth.clamp(getEyeY()-.16,p.getY()+p.getBbHeight()*.26,p.getEyeY());
        Vec3 point=new Vec3(p.getX(),y,p.getZ());
        Vec3 eye=getEyePosition();
        if(eye.distanceToSqr(point)>1.98*1.98||!Encounter.clear(level(),eye,point,this))return null;
        return point;
    }
    // Step back under our own power. A wall, liquid or a drop can prevent
    // recovery. In that case a grip is unavailable until there is room.
    private boolean makeRoom(){
        Vec3 delta=position().subtract(prey.position()).multiply(1,0,1);
        double distance=delta.length();
        if(distance>=BUFFER-.002)return false;
        Vec3 back=distance>.01?delta.scale(1/distance):getViewVector(1).multiply(-1,0,-1).normalize();
        return groundedStep(back.scale(Math.min(.18,BUFFER-distance)));
    }
    private boolean groundedStep(Vec3 move){
        AABB feet=getBoundingBox().move(move);
        if(!level().getWorldBorder().isWithinBounds(feet)||!space(getBoundingBox().expandTowards(move))||
            GameAccess.clear(level(),this,feet.deflate(.22,0,.22).move(0,-.08,0))||
            Wading.blocked(level(),feet.move(0,-.08,0)))return false;
        intent=move;
        return true;
    }
    private void cancelCornerLeap(){
        if(cornerDrive()!=0)entityData.set(CORNER_DRIVE,0);
        cornerLeapUntil=0;
    }
    private boolean springAtPrey(){return springAtPrey(8);}
    private boolean springAtPrey(int coil){
        if(!stable()||!upright()||!visible||tickCount<nextLeap||Wading.swimming(prey)||
            !Encounter.clear(level(),getEyePosition(),prey.getEyePosition(),this))return false;
        Pounce plan=Pounce.spring(this,prey.position());
        if(plan==null)return false;
        stage(Phase.HUNT);
        if(getTarget()!=prey)return false;
        clearPath();
        spring=true;jump=plan;launchAt=tickCount+coil;airTick=0;
        entityData.set(FANG_TIME,(int)level().getGameTime()+coil+plan.ticks()-1);
        entityData.set(AIM,0);entityData.set(GRADE,0);
        face(prey.position());lookAtPrey(true);
        if(coil>0){act(COIL,coil);return true;}
        // The last running footfall is the spring. The plan was built at
        // this exact position this tick, after sight and collision checks.
        springEye=prey.getEyePosition();
        takeOff();
        return flight(true);
    }
    private boolean startLeap(){
        if(side()==Direction.DOWN||tickCount<nextLeap||action()!=IDLE||block!=null)return false;
        // Route edges advertise their destination surface. Until we arrive it
        // may be a whole cell away, so never release the route on that alone.
        BlockPos contact=blockPosition().relative(side());
        if(!level().getBlockState(contact).isFaceSturdy(level(),contact,side().getOpposite()))return false;
        if(edge!=null&&position().distanceToSqr(edge.feet())>.004)return false;
        double height=getY()-lastKnown.y;
        if(height<1.35||height>9||position().subtract(lastKnown).horizontalDistanceSqr()>38)return false;
        // Finish a deliberate roof approach before leaving the wall.
        if(side()!=Direction.UP&&ambush!=null&&position().distanceToSqr(Vec3.atBottomCenterOf(ambush))>.22)return false;
        nextLeap=tickCount+7;
        spring=false;entityData.set(FANG_TIME,0);jump=Pounce.find(this,lastKnown,drift);
        if(jump==null)return false;
        clearPath();ambush=null;cling=false;
        airTick=0;launchAt=tickCount+COIL_TIME;
        entityData.set(GRADE,0);entityData.set(AIM,0);
        face(jump.end());act(COIL,COIL_TIME);return true;
    }
    private boolean advanceLeap(){
        boolean watching=valid(prey)&&see(prey);
        lookAtPrey(watching);
        if(airTick==0){
            boolean supported=spring?onGround():side()!=Direction.DOWN&&
                level().getBlockState(blockPosition().relative(side())).isFaceSturdy(level(),blockPosition().relative(side()),side().getOpposite());
            if(!watching||Wading.swimming(prey)||getTarget()!=prey||!supported){
                jump=null;act(IDLE,0);nextLeap=tickCount+22;return false;
            }
            face(jump.end());
            if(tickCount<launchAt)return true;
            if(spring){
                // A player can close in during the crouch. Commit only at takeoff.
                jump=Pounce.spring(this,prey.position());
                if(jump==null){act(IDLE,0);nextLeap=tickCount+20;return false;}
                springEye=prey.getEyePosition();
                face(springEye);
                entityData.set(FANG_TIME,(int)level().getGameTime()+jump.ticks()-1);
            }
            // Recheck after the wind-up, including blocks placed by the player.
            for(int i=1;i<=jump.ticks();i++)if(!Pounce.clear(this,jump.at(i-1),jump.at(i))){
                jump=null;act(IDLE,0);nextLeap=tickCount+18;return false;
            }
            takeOff();
        }
        return flight(watching);
    }
    private void takeOff(){
        act(LEAP,jump.ticks());vocal(SHRIEK);leaps++;nextLeap=tickCount+100;
        entityData.set(SIDE,Direction.DOWN.ordinal());
    }
    private boolean flight(boolean watching){
        if(airTick>=jump.ticks()){
            jump=null;falling=0;clearPath();
            // Only the jaw has a hit window. Landing never deals a second hit.
            springEye=null;attackAt=Math.max(attackAt,tickCount+(spring?26:10));
            landAt=tickCount+9;act(LAND,10);return true;
        }
        Vec3 next=jump.at(airTick+1);
        if(position().distanceToSqr(jump.at(airTick))>.044||!Pounce.clear(this,position(),next)||spring&&!Pounce.headRoom(this,position(),next)){
            jump=null;falling=-.09;act(IDLE,0);clearPath();return true;
        }
        // A step into the arc can stop the feet, but not prevent the bite
        // if the head is already between the jaws. Keep a tolerance at rest.
        if(spring&&airTick==jump.ticks()-1&&watching)closeFangs();
        if(watching&&Math.abs(next.y-prey.getY())<1.95&&
            next.subtract(prey.position()).horizontalDistanceSqr()<BUFFER*BUFFER-.00001&&
            position().subtract(prey.position()).horizontalDistanceSqr()>next.subtract(prey.position()).horizontalDistanceSqr()){
            // Avoid passing through a player who rushed the committed arc.
            jump=null;springEye=null;falling=-.08;act(LAND,10);landAt=tickCount+9;
            attackAt=Math.max(attackAt,tickCount+(spring?26:10));return true;
        }
        intent=next.subtract(position());airTick++;return true;
    }
    private void closeFangs(){
        if(springEye==null||prey!=getTarget()||prey.isCreative()||Wading.swimming(prey)||Impact.downed(prey))return;
        Vec3 eyes=prey.getEyePosition();
        Vec3 miss=eyes.subtract(springEye);
        Vec3 approach=jump.end().subtract(jump.start()).normalize();
        double reach=eyes.subtract(position()).dot(approach);
        // The bite crosses the committed head position once. A player can
        // sidestep or put cover in the jaw's path after launch.
        if(miss.horizontalDistanceSqr()>.61*.61||Math.abs(miss.y)>.60||reach<1.42||reach>2.52||
            !Encounter.clear(level(),position().add(0,1.34,0),eyes,this))return;
        float power=(float)getAttributeValue(Attributes.ATTACK_DAMAGE);
        if(!prey.hurt(damageSources().mobAttack(this),power*1.28f))return;
        springHits++;
        if(!isSilent())level().playSound(null,eyes.x,eyes.y,eyes.z,Vorax.BITE.get(),SoundSource.HOSTILE,2.4f,.81f);
    }
    // Check a dry branch of the cave near the last clue, biased toward the direction of travel.
    private void sweep(){
        // Inspect only footprints newer than the last confirmed sight or
        // sound, and only on exposed ground immediately around the corner.
        var trail=Encounter.of((ServerLevel)level()).trails.get(prey.getUUID());
        if(trail!=null&&followPrint(trail)){
            goal=BlockPos.containing(lastKnown);
            return;
        }
        checkExit=tickCount+40+random.nextInt(24);
        if(exit!=null)habits.checked(exit);
        exit=nextBranch();
        if(exit!=null)nextPlan=0;
    }
    private BlockPos obstacle;
    private Direction obstacleFace;
    private void listen(ServerLevel l){
        // A barricade is an intermediate goal. Preserve mining and footfall
        // evidence on its far side while finishing all four strikes.
        obstacle=null;
        if(!hasSeen||visible||block!=null||!Vorax.BREAK.get()||
           !l.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING))return;
        var state=Encounter.of(l);
        if(state.plugs.isEmpty())return;
        Vec3 from=position().add(0,.43,0);
        Vec3 toward=lastKnown.subtract(position());
        var trail=state.trails.get(prey.getUUID());
        if(trail==null)return;
        int rays=0;
        double nearest=64;
        var edits=trail.edits.descendingIterator();
        while(edits.hasNext()){
            var e=edits.next();
            if(!e.placed())continue;
            var q=e.pos();
            if(q.getY()!=blockPosition().getY())continue;
            double d=q.distToCenterSqr(position());
            if(d>=nearest||!l.hasChunkAt(q))continue;
            var plug=state.plugs.get(q);
            if(plug==null||!plug.owner().equals(prey.getUUID())||!l.getBlockState(q).is(e.state().getBlock()))continue;
            Vec3 offset=q.getCenter().subtract(from);
            if(offset.dot(toward)<.55*offset.length()*toward.length()&&q.distToCenterSqr(lastKnown)>4)continue;
            if(++rays>4)break;
            var hit=l.clip(new ClipContext(from,q.getCenter(),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
            if(hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(q))continue;
            if(!breakable(l,q,l.getBlockState(q)))continue;
            obstacle=q;obstacleFace=hit.getDirection();nearest=d;
            habits.change(e.time(),q,true,position());
        }
        if(obstacle!=null){exit=null;breachUntil=tickCount+10;}
    }
    private boolean stable(){
        if(side()!=Direction.DOWN||grade()!=0||entry()!=0||bracing())return false;
        if(edge!=null&&(edge.face()!=Direction.DOWN||edge.grade()!=0))return false;
        return onGround()||tickCount<=2&&!GameAccess.clear(level(),this,getBoundingBox().move(0,-.04,0));
    }
    private boolean eyeContact(double gap){
        return visible&&gap<=24&&inView(.962,.966);
    }
    private boolean inView(double headDot,double chestDot){
        Vec3 eye=prey.getEyePosition(),look=prey.getLookAngle(),focus=watchEyes();
        if(look.dot(focus.subtract(eye).normalize())>headDot&&Encounter.clear(level(),focus,eye,this))return true;
        // In first person a crosshair on the chest also counts. Keep a
        // peeking hunter hidden until its head actually clears the corner.
        Vec3 chest=getBoundingBox().getCenter();
        return corner==null&&post==null&&look.dot(chest.subtract(eye).normalize())>chestDot&&Encounter.clear(level(),chest,eye,this);
    }
    private void challenge(){
        waitingForSight=!visible;
        stage(visible?Phase.ROAR:Phase.HUNT);
    }
    private void resumeContact(){
        if(leavingCombat){challenge();return;}
        stage(Phase.STALK);
        habits.alarm(tickCount);
        nextSense=tickCount+60;
    }
    private Vec3 watchEyes(){
        int age=mantleAge();
        if(age>=0&&age<=Mantle.ACROSS){
            // A crawling hitbox at the base of the lip can still be
            // occluded when the eyes have already cleared it.
            float drive=Mantle.rise(age),over=Mantle.across(age);
            Vec3 eyes=mantleLip().relative(mantleFace(),-.93+.54*drive+1.12*over)
                .add(0,.265+.59*drive+.64*over,0);
            if(Encounter.clear(level(),getEyePosition(),eyes,this))return eyes;
        }
        if(post!=null&&settledAt!=0){
            double drop=duckAt==0?0:WatchPost.DIP*smooth((tickCount-duckAt)/10.);
            return post.eyes(position(),drop);
        }
        return corner!=null&&peekSide()!=0&&tickCount>=exposeAt+13?corner.eyes(getEyePosition(),peekLean()):getEyePosition();
    }
    private void faceCover(){
        if(corner!=null){
            face(position().relative(corner.forward(),2));
            if(peekSide()!=0&&tickCount%5==0&&wrapsCorner()&&!space(new AABB(entityData.get(GRIP_BLOCK).relative(corner.forward()))))
                plantAtCorner();
            else if(peekSide()!=0&&visible&&tickCount%2==0)setPeek(wrapsCorner());
        }
        else face(lastKnown);
    }
    private void tuckAway(){
        if(corner!=null)lastCorner=corner.feet();
        if(peekSide()!=0)withdrawUntil=tickCount+24;
        corner=null;exposeAt=0;entityData.set(PEEK,0);
    }
    // Incoming paths end on the actual tread, which can be inside
    // a slab. Resolve its height only when already beside the spot.
    private boolean atRestPoint(BlockPos cell,double limit){
        double dx=getX()-cell.getX()-.5,dz=getZ()-cell.getZ()-.5;
        double horizontal=dx*dx+dz*dz;
        if(horizontal>limit)return false;
        double dy=getY()-cell.getY();
        if(dy<-.001&&dy>=-1.01){
            double top=Surface.tread(level(),cell.below());
            if(top>0)dy+=1-top;
        }
        return horizontal+dy*dy<=limit;
    }

    private static final EntityDataAccessor<Integer> POSTURE=data();
    public int watchSignal(){return entityData.get(POSTURE);}
    private WatchPost post;
    private int settledAt,duckAt,postUntil,nextLip,hiddenUntil;
    private BlockPos intercept,turnBack;
    private Corner returnEdge;
    private int interceptUntil,waitAtExit,heardReturn,reverseAt,reverseUntil,burstUntil;
    private Vec3 backTrail;
    private long lastRest=-1;

    private void releasePost(){
        if(post!=null)lastCorner=post.feet();
        post=null;settledAt=duckAt=postUntil=0;
        if(watchSignal()!=0)entityData.set(POSTURE,0);
    }
    private void forgetTactic(){
        retreatDelay=0;
        conceding=false;
        if(entityData.get(UNHOOK)!=Integer.MIN_VALUE)entityData.set(UNHOOK,Integer.MIN_VALUE);
        entityData.set(CORNER_STEP,0);
        releasePost();intercept=turnBack=null;backTrail=null;returnEdge=null;
        reveal=null;holdDoorUntil=0;overstep=0;
        waitAtExit=reverseAt=reverseUntil=burstUntil=hiddenUntil=pickPause=0;
    }
    private void shadowAgain(){
        // The retreat buys real quiet. A hit, pursuit of the bluff, or
        // walking within reach still interrupts it.
        hiddenUntil=tickCount+148+random.nextInt(189);
        nextSense=Math.max(nextSense,hiddenUntil);
        noiseAt=Math.max(noiseAt,hiddenUntil);
        openingTicks=0;
        habits.alarm(tickCount);
    }
    private void takeRoute(BlockPos destination,Surface.Route route,int until){
        clearPath();forgetAim();
        nextPlan=until;goal=planned=destination;connected=true;unreachable=0;
        path=route.steps();closing=cling=false;
        shelter=null;glimpseUntil=pauseUntil=0;
        if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
    }
    private boolean findPost(Surface map,Vec3 focus){
        WatchPost spot=WatchPost.find(this,map,focus.add(0,1.54,0),lastCorner,orbit);
        if(spot==null&&tickCount>=nextLip&&position().distanceToSqr(focus)>12*12&&tickCount>=withdrawUntil){
            nextLip=tickCount+115;
            spot=WatchPost.underLip(this,map,focus.add(0,1.54,0),orbit);
        }
        if(spot==null)return false;
        var route=map.find(blockPosition(),spot.feet(),spot.hanging(),Math.min(128,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>15)return false;
        if(spot.hanging()&&(route.steps().isEmpty()||route.steps().getLast().face()!=Direction.UP))return false;
        double buffer=Math.min(10.65,position().distanceTo(lastKnown)-.38);
        for(var step:route.steps()){
            if(!spot.hanging()&&step.face()!=Direction.DOWN||step.feet().distanceTo(lastKnown)<buffer||
                map.spikes(step.pos())&&step.face()!=Direction.DOWN)return false;
        }
        post=spot;postUntil=tickCount+155;settledAt=duckAt=eyeTicks=openingTicks=0;
        coverFocus=focus;
        takeRoute(spot.feet(),route,postUntil);
        cling=spot.hanging();
        return true;
    }
    private void leavePost(){
        releasePost();clearPath();goal=null;cling=false;eyeTicks=0;
        nextCover=tickCount+66;nextChoice=tickCount+7;
    }
    private boolean watchPost(double gap){
        if(post==null)return false;
        boolean high=post.hanging();
        if(tickCount>=postUntil||gap>26||unreachable>0||!post.feet().equals(goal)||
           coverFocus.distanceToSqr(lastKnown)>8*8||tickCount%8==0&&!post.intact(this)){
            leavePost();return false;
        }
        if(settledAt==0){
            if(visible&&gap<9.4){leavePost();return false;}
            double miss=position().distanceToSqr(post.base());
            if(miss>(high?.06:.012)){
                if(!high&&miss<.49&&stable()&&stepTo(post.base(),.113))return true;
                if(edge==null&&path.isEmpty()){leavePost();return false;}
                walk(high?.19:.156);return true;
            }
            if(high?side()!=Direction.UP:!stable()){
                if(edge!=null||!path.isEmpty())walk(.12);
                else if(high)leavePost();
                return true;
            }
            clearPath();goal=post.feet();settledAt=tickCount;
            postUntil=tickCount+78+random.nextInt(64);
            entityData.set(POSTURE,high?WatchPost.HANG:WatchPost.LOOK);
            if(nearWork())studyUntil=Math.max(studyUntil,tickCount+46);
        }
        face(lastKnown);
        if(high&&side()!=Direction.UP||!high&&!stable()||
           !high&&duckAt==0&&tickCount%10==0&&!post.conceals(this,coverFocus.add(0,1.54,0))){
            leavePost();return false;
        }
        if(duckAt!=0){
            // Stay under the rim while a curious player investigates.
            // Only a real clue can end the wait early.
            if(visible&&gap<8||heardAt>=level().getGameTime()-5&&gap<6.7){
                leavePost();challenge();return true;
            }
            if(tickCount-duckAt>=20&&!high&&tickCount-duckAt<28)
                groundedStep(post.toward().scale(-.084));
            return true;
        }
        eyeTicks=eyeContact(gap)?eyeTicks+1:0;
        if(gap<8.4&&visible){
            leavePost();
            if(high||!springAtPrey(3))challenge();
            return true;
        }
        if(eyeTicks>=7||!high&&tickCount>=postUntil-27){
            bluffOrigin=position();checkBluffUntil=tickCount+155;
            if(high){
                leavePost();shadowAgain();
                closing=true;return true;
            }
            duckAt=tickCount;postUntil=tickCount+34+random.nextInt(21);
            entityData.set(POSTURE,WatchPost.DUCK);
            if(eyeTicks>=7)shadowAgain();
            lookAtPrey(false);
        }
        return true;
    }


    // Slip back toward a real, witnessed entrance. The route has to stay
    // on the far side of the player and have cover along the approach.
    private void abandonReturn(){
        if(returnEdge!=null&&corner==returnEdge)tuckAway();
        returnEdge=null;intercept=null;backTrail=null;waitAtExit=0;
        entityData.set(POSTURE,0);
        clearPath();goal=null;
        nextCover=nextChoice=tickCount+7;
    }
    private boolean guardReturn(ServerLevel level,double gap,boolean caught){
        if(intercept!=null){
            if(returnEdge==null){abandonReturn();return false;}
            // Anchor the ambush to evidence: a returning footstep or a
            // glimpse much nearer the entrance than the original work site.
            boolean returning=waitAtExit!=0&&(visible||tickCount-lastEvidence<14)&&
                position().distanceTo(lastKnown)+2.35<position().distanceTo(backTrail);
            if(returning&&watchSignal()!=WatchPost.READY){
                heardReturn=tickCount;
                interceptUntil=HuntingTrail.extendWait(waitAtExit,interceptUntil,tickCount);
            }
            // He only gets to read a reaction through an actual eye line.
            // Someone stopping to aim can spoil even a prepared ambush.
            if(waitAtExit!=0&&peekSide()!=0&&!provoked){
                eyeTicks=caught&&tickCount>=exposeAt+13?eyeTicks+1:0;
                if(eyeTicks>=7&&(eyeTicks-7)%6==0){
                    var response=readCorner(level,gap);
                    if(response!=Corner.Response.BREAK){hideAtCorner(response);return true;}
                }
            }
            boolean exposed=returning&&caught&&gap<13&&tickCount-heardReturn>=7;
            boolean heardNear=returning&&heardAt>=level.getGameTime()-5&&
                lastKnown.distanceToSqr(Vec3.atBottomCenterOf(returnEdge.mouth()))<5.6*5.6;
            if(waitAtExit!=0&&(visible&&(gap<7.5||returning&&gap<9.65||exposed)||heardNear)&&
                (!visible||!Wading.swimming(prey))){
                // Release the grip, clear the jamb and only then test the
                // leap. A sound can draw him out, never authorize a hit.
                if(visible)habits.history.learn(prey,RETURNED);
                Corner screen=returnEdge;
                retreatFromCombat=false;
                stage(Phase.RETREAT);
                blindCorner=screen;withdrawUntil=0;seenWithdrawing=false;pillar=false;
                burstAt=tickCount;goal=screen.mouth();nextPlan=0;
                entityData.set(CORNER_DRIVE,screen.side());
                face(Vec3.atBottomCenterOf(goal));
                return true;
            }
            if(waitAtExit!=0&&lastEvidence==tickCount&&heardAt>=level.getGameTime()-4&&nearWork())
                interceptUntil=HuntingTrail.extendWait(waitAtExit,interceptUntil,tickCount);
            if(provoked||caught&&!returning&&waitAtExit==0||gap<7.5||gap>27||!intercept.equals(goal)||tickCount>=interceptUntil||
               lastKnown.distanceToSqr(backTrail)>13*13||tickCount-lastEvidence>124||
               !level.hasChunkAt(intercept)||unreachable>0){
                abandonReturn();return false;
            }
            if(waitAtExit==0){
                if(!atRestPoint(intercept,.014)){
                    if(stable()&&atRestPoint(intercept,.60)&&stepTo(Vec3.atBottomCenterOf(intercept),.116))return true;
                    if(edge==null&&path.isEmpty()){abandonReturn();return false;}
                    walk(.207);return true;
                }
                if(!stable()||!upright()){abandonReturn();return false;}
                clearPath();waitAtExit=tickCount;
                interceptUntil=tickCount+126+random.nextInt(84);
                corner=returnEdge;exposeAt=tickCount+10;
            }
            if((tickCount-waitAtExit)%12==0&&!returnEdge.returnWall(new Surface(level))){
                abandonReturn();return false;
            }
            entityData.set(POSTURE,returning?WatchPost.READY:WatchPost.GUARD);
            faceCover();
            if(peekSide()==0&&tickCount>=waitAtExit+3)plantAtCorner();
            return true;
        }
        boolean circling=tickCount<habits.flankAfterBluff;
        boolean branch=terrain==FORK||terrain==POCKET;
        if(caught||gap<10||gap>23||!stable()||tickCount-lastEvidence>48||!hasSeen||
           !upright()||visible&&(habits.watching()||habits.running())||roaming!=null||pacingPick||
           corner!=null||crossing!=null||shelter!=null||action()!=IDLE||
           !circling&&!nearWork()&&tickCount>=hiddenUntil&&(!visible||openingTicks<(branch?7:14)))return false;
        var memory=habits.trail;
        if(!memory.mayDivert(tickCount))return false;
        Vec3 threshold=habits.cave.entrance(tickCount,lastKnown);
        Vec3 way=threshold!=null?threshold:memory.wayBack(tickCount,lastKnown);
        if(way==null)return false;
        memory.defer(tickCount+74);
        float chance=.48f+(branch||threshold!=null?.23f:0)+
            .11f*habits.history.strength(RETURNED)+.09f*habits.history.strength(ESCAPED);
        if(!circling&&tickCount>=hiddenUntil&&random.nextFloat()>Math.min(.91f,chance))return false;
        var map=new Surface(level);
        Corner wall=Corner.onReturn(this,map,way,lastKnown,orbit);
        if(wall==null)return false;
        BlockPos choice=wall.feet();
        var route=map.find(blockPosition(),choice,false,Math.min(124,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>20||route.steps().isEmpty())return false;
        for(var step:route.steps()){
            if(step.face()!=Direction.DOWN||step.feet().distanceToSqr(lastKnown)<(threshold==null?9.85*9.85:8.45*8.45)||
                !map.open(step.pos().above()))return false;
        }
        returnEdge=wall;intercept=choice;backTrail=lastKnown;waitAtExit=openingTicks=0;
        habits.flankAfterBluff=0;
        interceptUntil=tickCount+159;
        memory.defer(tickCount+460);
        takeRoute(choice,route,interceptUntil);
        return true;
    }

    // A moving player can kite a charging hunter in circles. Wait for
    // the next contact, then run back along a proven shorter reverse arc.
    private boolean cutOffLoop(double gap){
        if(turnBack!=null){
            if(tickCount>=reverseUntil||visible&&gap<3.25||unreachable>0||
               !turnBack.equals(goal)||gap>12||atRestPoint(turnBack,.23)){
                turnBack=null;goal=null;clearPath();return false;
            }
            if(tickCount<reverseAt&&(heardAt<level().getGameTime()-1||tickCount<reverseAt-4)){
                face(Vec3.atBottomCenterOf(turnBack));return true;
            }
            if(edge==null&&path.isEmpty()){turnBack=null;clearPath();goal=null;return false;}
            walk(.437);return true;
        }
        if(gap<2.8||gap>11||!stable()||block!=null||ambush!=null||opening()||
            action()!=IDLE||tickCount-lastEvidence>16)return false;
        var loop=habits.trail.takeLoop(tickCount);
        if(loop==null||lastKnown.distanceToSqr(loop.exit())>5*5)return false;
        var map=new Surface(level());
        var center=BlockPos.containing(loop.center()).above();
        boolean pillar=false;
        for(var dir:Surface.SIDES)if(map.cell(center.relative(dir))==Surface.SOLID)pillar=true;
        if(!pillar&&map.cell(center)!=Surface.SOLID)return false;
        var end=map.nearFloor(BlockPos.containing(loop.ahead()),2);
        if(end==null||!map.open(end.above())||end.distToCenterSqr(position())<2.3)return false;
        var route=map.find(blockPosition(),end,false,Math.min(72,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().isEmpty()||route.steps().size()>12)return false;
        // Do not reverse into the same route or climb over the obstruction.
        Vec3 first=route.steps().getFirst().feet().subtract(position()).multiply(1,0,1).normalize();
        if(first.dot(lastKnown.subtract(position()).normalize())>.76)return false;
        for(var step:route.steps())if(step.face()!=Direction.DOWN||!map.open(step.pos().above()))return false;
        turnBack=end;reverseAt=tickCount+7;
        reverseUntil=reverseAt+Math.clamp(route.steps().size()*3+4,15,38);
        takeRoute(end,route,reverseUntil);
        face(Vec3.atBottomCenterOf(turnBack));return true;
    }

    // Hearing the missing beat also works behind cover. One stop per
    // real mining rhythm. Do not take a new step just to play a sound.
    private int pickPause;
    private boolean stopAtSilence(ServerLevel l,double gap){
        long now=l.getGameTime();
        int left=habits.listeningTime(now,lastKnown);
        if(pickPause>tickCount&&action()==LISTEN){
            if(left>0&&nearWork()&&gap>9&&!eyeContact(gap)&&(!visible||!habits.running())){
                face(workSite);return true;
            }
            pickPause=0;
            if(action()==LISTEN)act(IDLE,0);
        }
        if(left<9||!nearWork()||gap<10||gap>24||!stable()||tickCount-lastWalk>(pacingPick?42:12)||
           action()!=IDLE||!upright()||lastRest==habits.lastBlow()||eyeContact(gap)||
           visible&&habits.running()||tickCount<withdrawUntil||crossing!=null)return false;
        lastRest=habits.lastBlow();
        pickPause=tickCount+Math.min(27,left);
        pointEar(workSite);act(LISTEN,pickPause-tickCount);
        nextSense=Math.max(nextSense,pickPause+40);
        face(workSite);return true;
    }


    private int nextJamb;
    // The spawn route may already run beside the opening. Catch that
    // opportunity before rounding the bend, without planning another route.
    private void passingCorner(){
        if(tickCount<nextJamb||!upright()||entry()!=0||bracing())return;
        nextJamb=tickCount+7;
        Vec3 bearing=lastKnown.subtract(position());
        Direction front=Direction.getNearest(bearing.x,0,bearing.z);
        if(!sturdy(blockPosition().relative(front,2).above(),front.getOpposite()))return;
        var map=new Surface(level());
        var here=Corner.find(this,map,lastKnown,lastCorner,orbit,heardAt<0,nearWork(),0);
        if(here==null||!atRestPoint(here.feet(),.54))return;
        clearPath();goal=planned=here.feet();corner=here;coverFocus=lastKnown;
        closing=cling=false;unreachable=eyeTicks=creepUntil=0;
        coverUntil=tickCount+162;nextCover=tickCount+66;
    }

    private boolean seekCover(){
        nextCover=tickCount+54+random.nextInt(22);
        Surface s=new Surface(level());
        // A block event already reports its centre. The corner finder
        // normally receives foot coordinates and projects up to eye level.
        Vec3 focus=!visible&&nearWork()&&lastKnown.equals(workSite)
            ?workSite.add(0,Math.clamp(getY()+1.5-workSite.y,-1,1)-1.54,0):lastKnown;
        boolean work=!visible&&workSite!=null&&workSite.equals(lastKnown);
        boolean overlook=visible&&getY()-focus.y>2.4&&stable();
        if(overlook&&findPost(s,focus))return true;
        Corner choice=Corner.find(this,s,focus,lastCorner,orbit,!hasSeen&&heardAt<0,work);
        if(choice==null)return !overlook&&findPost(s,focus);
        var route=s.find(blockPosition(),choice.feet(),false,Math.min(128,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>16)return !overlook&&findPost(s,focus);
        double floor=Math.min(11.7,position().distanceTo(lastKnown)-.25);
        var shadow=s.inShade(route,blockPosition(),lastKnown,orbit,floor);
        if(shadow.steps().size()<=16)route=shadow;
        for(var step:route.steps())if(step.face()!=Direction.DOWN||step.feet().distanceTo(lastKnown)<floor)return !overlook&&findPost(s,focus);
        clearPath();corner=choice;coverFocus=focus;cling=false;unreachable=0;connected=true;
        goal=planned=choice.feet();path=route.steps();nextPlan=tickCount+30;
        coverUntil=tickCount+162;eyeTicks=0;creepUntil=0;
        return true;
    }
    // Settle upright, move only the head and shoulders out, and retract
    // before changing direction. Lose the gaze as soon as the sockets hide.
    private boolean watchCorner(double gap){
        if(corner==null)return false;
        if(tickCount>coverUntil||gap>25||visible&&gap<10.8||unreachable>0||
            tickCount%10==0&&!corner.intact(new Surface(level()))){
            tuckAway();goal=null;clearPath();nextChoice=tickCount+2;return true;
        }
        if(!atRestPoint(corner.feet(),.055)){
            // A graph path ends at the cell boundary. A watcher can be
            // inside the right cell with its shoulder still in plain view.
            // Finish the last half-step before planting the hand.
            if(stable()&&atRestPoint(corner.feet(),.54)){
                faceCover();
                if(stepTo(Vec3.atBottomCenterOf(corner.feet()),.116))return true;
            }
            walk(gap<12?.195:.134);return true;
        }
        clearPath();faceCover();
        if(!stable()||body()!=LOOM&&body()!=TALL)return true;
        if(exposeAt==0){
            exposeAt=tickCount+17+random.nextInt(10);
            coverUntil=exposeAt+72+random.nextInt(45);
            if(nearWork())studyUntil=Math.max(studyUntil,exposeAt+54);
        }
        if(tickCount>=exposeAt-10&&peekSide()==0)plantAtCorner();
        if(tickCount==exposeAt+36&&tickCount>=noiseAt&&!habits.wary(tickCount))murmur(INHALE,33);
        return true;
    }
    private void beginStare(double gap){
        // They held their ground through a full stare and caught us in
        // the same place again. Do not loop the same call and idle pose.
        if(habits.sameStare(tickCount,position(),lastKnown)){
            if(habits.watchUntil>0&&natural()&&gap>9){
                stage(Phase.FLEE);quietExit=true;
            }else if(!beginRetreat(gap))challenge();
            return;
        }
        habits.stares=++stares;stareFor=gap<11.6?69+random.nextInt(36):53+random.nextInt(42);
        // A player who keeps turning to confront it is easier to lure.
        bluff=!feinted&&random.nextFloat()<(habits.pressing()||habits.history.strength(FOLLOWED)>0?.88f:habits.watchful()?.74f:.43f);
        stage(Phase.STANDOFF);
        stareLimit=STARE_RANGE;
        rushOnBreak=random.nextInt(4)==0;
        faceCover();
    }
    private void endRoam(){
        if(roaming!=null&&roaming.meal!=null){
            // Avoid immediately selecting the same unreachable victim.
            nextMeal=Math.max(nextMeal,tickCount+55);
            if(gazeId()==roaming.meal.getId())lookAtPrey(false);
        }
        roaming=null;
        if(action()==FEED)act(IDLE,0);
        goal=null;clearPath();nextChoice=nextCover=tickCount+9;
        nextSense=tickCount+47;
        lookAtPrey(visible);
    }
    // Give a bored watcher another chance to notice a late arrival.
    // A mining rhythm or a corner already in use takes precedence.
    private boolean considerMeal(ServerLevel level,double gap){
        if(!hungry()||tickCount<nextForage||nearWork()||tickCount<creepUntil||tickCount<hiddenUntil||
            crossing!=null||pacingPick||provoked||block!=null||!stable()||!upright()||
            watchFor-observing<TAKE+RELEASE_MEAL+88||gap<12||gap>26||
            action()!=IDLE&&action()!=SNIFF)return false;
        if(visible?(habits.watching()||habits.pressing()||habits.running()||gap>19):
            (lost<32||tickCount-lastEvidence<32))return false;
        nextForage=tickCount+36+random.nextInt(27);
        var meal=Forage.find(this,level,lastKnown);
        if(meal==null)return false;
        if(action()==SNIFF)act(IDLE,0);
        goal=null;clearPath();closing=false;beginRoam();roaming.meal=meal;
        return true;
    }
    // A manual spawn has no warning sequence or guaranteed quarry. Share the
    // ordinary forage route, without inventing a player or a remembered position.
    private void patrol(ServerLevel level){
        phaseAge=0;
        if(roaming==null){
            if(phase()!=Phase.STALK)waitForPrey();
            if(tickCount<nextPatrol||!stable())return;
            beginRoam();
        }
        if(roam(level,Double.POSITIVE_INFINITY))return;
        endRoam();
        nextPatrol=tickCount+18+random.nextInt(23);
    }
    // During an encounter the stalking clock, distance and darkness rules
    // still apply. A present player always takes precedence over a patrol.
    private boolean roam(ServerLevel l,double gap){
        Forage f=roaming;
        boolean patrol=prey==null;
        if(!patrol&&(visible&&gap<6.25||f.biteAt==0&&watchFor-observing<=45||tickCount<withdrawUntil))return false;
        if(f.biteAt!=0){
            int beat=tickCount-f.biteAt;
            if(beat<0){
                if(!stable()||!upright()||!f.contact(this,l))return false;
                var z=f.meal;
                face(z.position());
                z.getNavigation().stop();
                if(beat%4==0)z.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,6,7,false,false,false),this);
                return f.lift(l,beat+TAKE);
            }
            if(beat==0){
                if(!stable()||!upright()||!f.contact(this,l))return false;
                var z=f.meal;
                if(!f.raised())return false;
                var body=Remains.plan(l,this,z,f.start.y);
                if(body==null||!z.hurt(damageSources().mobAttack(this),Math.max(80,z.getMaxHealth()*4))||!z.isDeadOrDying())return false;
                // Vanilla damage, death hooks and loot have run. Replace only the death pose.
                if(l.addFreshEntity(body))z.discard();
                l.broadcastEntityEvent(this,FED);
                f.meal=null;
                nextMeal=tickCount+600+random.nextInt(301);
                lookAtPrey(false);
                if(!isSilent())l.playSound(null,body.blockPosition(),Vorax.BITE.get(),SoundSource.HOSTILE,1.42f,.83f+.08f*random.nextFloat());
            }
            // Body stays facing the kill. Only a perceived witness gets the delayed look.
            if(beat>=f.stillAt){
                if(!patrol&&visible&&f.noticedAt==0&&gap<=24){
                    // Allow one full turn even when someone arrives just as
                    // the body would have risen. Never extend on every glance.
                    f.noticedAt=tickCount;
                    f.leaveAt=Math.max(f.leaveAt,beat+44+random.nextInt(19));
                    actionUntil=f.biteAt+f.leaveAt+1;
                }
                lookAtPrey(!patrol&&visible&&f.noticedAt!=0);
            }
            if(beat<f.leaveAt)return true;
            habits.orbit=orbit=-orbit;
            if(visible&&random.nextBoolean()&&beginRetreat(gap))return true;
            return false;
        }
        // A feeding detour must not leave the player walking out of
        // the encounter. A committed bite above still finishes normally.
        if(tickCount>=f.until||!patrol&&(visible&&(gap<10||gap>20&&habits.running())||
            !visible&&(f.meal==null?lost>=24:lost>=Vorax.MEMORY.get()*20)||
            eyeContact(gap)&&f.meal==null&&goal!=null))return false;
        if(!patrol&&tickCount%6==0){
            var trail=Encounter.of(l).trails.get(prey.getUUID());
            if(listenFor(recent(trail,Math.max(heardAt,scentAt))))return false;
        }
        if(tickCount<f.wait)return true;
        if(f.meal!=null){
            if(!f.pursuing(this,l))return false;
            if(distanceToSqr(f.meal)<1.42*1.42&&stable()&&upright()&&action()==IDLE){
                if(!f.contact(this,l)||!patrol&&watchFor-observing<TAKE+RELEASE_MEAL+46)return false;
                face(f.meal.position());goal=null;clearPath();
                if(getViewVector(1).dot(f.meal.position().subtract(position()).normalize())<.88)return true;
                if(!f.lift(l,0))return false;
                f.biteAt=tickCount+TAKE;
                f.stillAt=CHEW+4+random.nextInt(10);
                f.leaveAt=RELEASE_MEAL+random.nextInt(16);
                entityData.set(STRIKE_TICK,(int)l.getGameTime()+TAKE);
                entityData.set(GAZE,f.meal.getId());
                act(FEED,TAKE+f.leaveAt+1);return true;
            }
        }
        if(f.meal!=null&&goal!=null&&edge==null&&path.isEmpty()&&!goal.equals(f.meal.blockPosition())){
            // When the zombie moves off the endpoint, wait for the next
            // allowed replan instead of abandoning a viable pursuit.
            if(tickCount<f.nextLook){face(f.meal.position());return true;}
        }
        if(tickCount>=f.nextLook&&(patrol||goal==null||f.meal!=null&&!goal.equals(f.meal.blockPosition()))){
            BlockPos q=f.choose(this,l,patrol?null:lastKnown,patrol?goal:null);
            if(!patrol&&q!=null&&f.meal==null&&eyeContact(gap))return false;
            if(q!=null&&(goal==null||!goal.equals(q))){
                var r=new Surface(l).find(blockPosition(),q,false,Math.min(112,Vorax.BUDGET.get()));
                visited+=r.expanded();searches++;
                if(!r.reached()||r.steps().size()>19)return false;
                for(var step:r.steps()){
                    if(step.face()!=Direction.DOWN||!patrol&&(!Forage.dark(l,step.pos())||
                        step.feet().distanceToSqr(lastKnown)<81))return false;
                }
                clearPath();goal=planned=q;path=r.steps();connected=true;unreachable=0;
                nextPlan=f.until+1;
            }
        }
        if(goal==null)return false;
        if(atRestPoint(goal,.13)){
            if(f.meal!=null)return false;
            goal=null;clearPath();f.wait=tickCount+17+random.nextInt(20);
            f.nextLook=f.wait;return true;
        }
        if(edge==null&&path.isEmpty()||!patrol&&edge!=null&&!Forage.dark(l,edge.pos()))return false;
        walk(f.meal==null?.104:.138);return true;
    }
    // At the last clue, watch a junction before committing to the next
    // passage. A quiet turn can send us down the wrong tunnel. Fresh
    // sight, a real footprint or a sound ends this search immediately.
    private boolean investigate(double gap){
        if(visible||lost<18||tickCount-lastEvidence<18||roaming!=null||corner!=null)return false;
        if(exit==null&&gap>trailRadius()&&unreachable<3)return false;
        if(tickCount>=checkExit){
            sweep();
            if(exit==null){
                if(visible||lastEvidence==tickCount)return false;
                clearPath();goal=null;closing=false;
            }else{
                // A point on another passage is a hypothesis, never a
                // fresh sighting. Do not reset the encounter's timeout.
                if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
                if(stable()&&action()==IDLE&&gap<2.5){
                    attention=Vec3.atBottomCenterOf(exit);
                    entityData.set(EAR,orbit);
                    act(LISTEN,habits.watchful()?16:8);
                }
            }
        }
        if(exit!=null){
            closing=false;goal=exit;cling=false;
            Vec3 toward=Vec3.atBottomCenterOf(exit);
            if(action()==LISTEN||position().distanceToSqr(toward)<.55){
                if(action()==LISTEN)face(toward);
                else if(edge!=null)clearPath();
                return true;
            }
            walk(habits.watchful()?.127:.16);
            return true;
        }
        if(gap<2.25||unreachable>=3){if(!sense((ServerLevel)level()))face(lastKnown);return true;}
        return false;
    }

    // Let a second set of real footsteps fall in behind a steady walker.
    // A stop leaves time for the last foot to come down. The client still
    // plays only the material under a planted foot. No timed sound cues.
    private int tailUntil,tailAt,stoppedAt;
    private double trailingSpeed;
    private boolean trailOnFoot(ServerLevel level,double gap,boolean caught){
        if(tailAt!=tickCount-1||tickCount>=tailUntil)tailUntil=0;
        if(tailUntil==0&&(tickCount<habits.nextTail||gap<13.6||gap>19.8||
                drift.horizontalDistanceSqr()<.063*.063||!habits.walkingAway(tickCount,position())))return false;
        if(!visible||caught||gap<(overstep>0&&tailUntil!=0?10.95:12.15)||gap>21||corner!=null||shelter!=null||crossing!=null||
            exit!=null||tickCount<pauseUntil||unreachable!=0||action()!=IDLE||!stable()||!upright()||
            Wading.swimming(prey)||prey.isCrouching()||prey.isSprinting()||
            Math.abs(lastKnown.y-getY())>1.1||
            prey.getLookAngle().dot(position().subtract(lastKnown))>-.54*gap){
            tailUntil=0;return false;
        }
        if(tailUntil==0){
            tailUntil=tickCount+62+random.nextInt(24);
            habits.nextTail=tailUntil+220+random.nextInt(140);
            forgetAim();clearPath();closing=true;cling=false;
            stoppedAt=overstep=0;trailingSpeed=.119;
        }
        tailAt=tickCount;
        Vec3 step=habits.walkingStep(tickCount);
        if(step==Vec3.ZERO){tailUntil=0;return false;}
        if(drift.horizontalDistanceSqr()<.063*.063){
            if(stoppedAt==0){
                stoppedAt=tickCount;
            }
            int settle=tickCount-stoppedAt;
            if(settle==2){
                tailUntil=tickCount+23+random.nextInt(17);
                int stops=habits.history.strength(STOPPED);
                if(stops>0&&!habits.offeredStride&&gap>13&&goal!=null&&connected&&
                   (edge!=null||!path.isEmpty())){
                    habits.offeredStride=true;
                    if(random.nextInt(10)<2+2*stops)overstep=13+random.nextInt(7);
                }
            }
            if(settle<overstep&&gap>11.32&&goal!=null&&connected&&(edge!=null||!path.isEmpty())){
                if(settle==8)habits.history.spend(prey,STOPPED);
                walk(trailingSpeed*(1-.85*smooth((settle-5.)/(overstep-5.))));return true;
            }
            if(settle>=6||gap<12.45||goal==null){
                if(settle==10&&overstep==0)habits.history.learn(prey,STOPPED);
                face(lastKnown);return true;
            }
            walk(trailingSpeed*(1-settle*settle/36.0));return true;
        }
        // Client input can arrive in groups of two or three. Compare
        // direction with the observed walk even during catch-up. A turn
        // or a sustained sprint cancels the approach immediately.
        double pace=step.horizontalDistance();
        if(stoppedAt!=0&&tickCount-stoppedAt<=2)stoppedAt=overstep=0;
        if(stoppedAt!=0||pace>.272||pace<.069||step.dot(drift)<.57*pace*drift.horizontalDistance()){
            tailUntil=0;return false;
        }
        if(goal==null||tickCount>=nextPlan||goal.distToCenterSqr(position())<4){
            // Follow just off their line, through a real patch of shadow.
            // The existing path and light budgets apply to this approach.
            Vec3 away=step.normalize();
            Vec3 behind=lastKnown.subtract(away.scale(4.6));
            BlockPos q=BlockPos.containing(behind.add(-orbit*2.85*away.z,0,orbit*2.85*away.x));
            Surface s=new Surface(level);
            BlockPos foot=s.nearFloor(q,1);
            boolean clear=foot!=null&&s.open(foot.above())&&s.open(foot.above(2))&&
                    !level.canSeeSky(foot)&&Encounter.clear(level(),watchEyes(),s.feet(foot).add(0,1.45,0),this);
            goal=flank=clear?foot:BlockPos.containing(lastKnown);
            flankUntil=tickCount+14;
        }
        double desired=Mth.clamp(pace+(gap-13.42)*.059,.106,.344);
        trailingSpeed+=Mth.clamp(desired-trailingSpeed,-.041,.034);
        walk(trailingSpeed);
        return true;
    }


    // A wary caver can find it already standing still on the next
    // glance. Let a different cadence catch it mid-stride. Don't freeze
    // a climb, a real search, or an attack to pose for the player.
    private boolean expectingLook;
    private boolean holdStep(boolean caught,double gap){
        expectingLook=visible&&!caught&&gap>=11.65&&gap<=20.5&&habits.aboutToLook(tickCount)&&
            corner==null&&shelter==null&&crossing==null&&exit==null&&tickCount>=pauseUntil&&
            stable()&&upright()&&action()==IDLE&&!Wading.swimming(prey)&&
            (expectingLook||tickCount-lastWalk<=2&&strideTick>0||pacingPick);
        if(!expectingLook)return false;
        face(lastKnown);
        return true;
    }
    private Corner.Crossing crossing;
    private Vec3 crossingFrom;
    private int crossUntil,stillUntil,crossWait,listenAcross;
    private boolean emerging;
    private long crossingSound;

    private void dropCrossing(){
        crossing=null;
        if(action()==LISTEN)act(IDLE,0);
        clearPath();goal=null;
        nextChoice=tickCount+5;
    }

    // Once they look away, slip behind real cover and watch the last
    // sight line from its other edge. The route is allowed to be wrong.
    // No query of the quarry while screened, even for the pause length.
    private boolean passBehind(ServerLevel level,double gap,boolean caught){
        if(listenAcross!=0){
            if(tickCount<listenAcross&&!visible&&heardAt==crossingSound&&action()==LISTEN){
                face(lastKnown);return true;
            }
            listenAcross=0;
            if(action()==LISTEN)act(IDLE,0);
        }
        if(crossing==null){
            if(!visible||caught||tickCount<habits.nextCrossing||gap<12.65||gap>19.75||
                shelter!=null||corner!=null||pacingPick||closing||exit!=null||
                !stable()||!upright()||action()!=IDLE||Wading.swimming(prey)||
                habits.working(level.getGameTime(),lastKnown)||openingTicks>18)return false;
            boolean turned=tickCount<creepUntil;
            if(!turned&&(tickCount<nextChoice||observing<65||tickCount<pauseUntil||
                terrain!=FORK&&!habits.watchful()&&!habits.running()))return false;
            habits.nextCrossing=tickCount+55;
            crossing=Corner.crossing(this,new Surface(level),prey.getEyePosition(),prey.getLookAngle(),
                habits.heading(),orbit);
            if(crossing==null)return false;
            clearPath();forgetAim();cling=false;unreachable=0;
            crossUntil=tickCount+137;
            habits.nextCrossing=tickCount+240+random.nextInt(141);
            crossingFrom=lastKnown;crossingSound=heardAt;
            crossWait=habits.running()?4+random.nextInt(6):12+random.nextInt(15)+(habits.watchful()?12:0);
            pauseUntil=glimpseUntil=stillUntil=creepUntil=0;emerging=false;
            goal=planned=crossing.recess();connected=true;
            path=crossing.enter().steps();
        }
        if(caught||goal==null||gap<11.6||tickCount>=crossUntil||!connected||unreachable>0||
                crossingFrom.distanceToSqr(lastKnown)>16||visible&&Wading.swimming(prey)){
            dropCrossing();
            return false;
        }
        if(!atRestPoint(goal,.046)||!stable()){
            if(edge==null&&path.isEmpty()){
                dropCrossing();
                return false;
            }
            nextPlan=crossUntil;
            walk(emerging?.131:.169);
            return true;
        }
        face(lastKnown);
        if(emerging){
            dropCrossing();lastPerch=position();
            nextCover=nextChoice=tickCount+24;
            // Give the open side a real look even if the quarry silently
            // left. The old sighting is a question, not a fresh clue.
            if(!visible&&heardAt==crossingSound&&action()==IDLE){
                attention=lastKnown;entityData.set(EAR,orbit);act(LISTEN,19);
                listenAcross=tickCount+19;
            }else{
                pauseUntil=tickCount+29+random.nextInt(30);
                nextGlimpse=pauseUntil+30;
            }
            return true;
        }
        if(stillUntil==0){
            stillUntil=tickCount+crossWait;
            if(habits.hasRhythm(tickCount+crossWait))stillUntil+=12;
            if(!visible&&crossWait>=12){
                attention=lastKnown;entityData.set(EAR,orbit);act(LISTEN,stillUntil-tickCount);
            }
        }
        // A real nearby noise can break the silence. A new distant clue
        // or a moved quarry already invalidates this route above.
        if(!visible&&tickCount<stillUntil&&heardAt==crossingSound)return true;
        if(action()==LISTEN)act(IDLE,0);
        clearPath();emerging=true;
        path=crossing.leave().steps();goal=planned=crossing.lip();connected=true;
        return true;
    }


    private boolean pacingPick;
    private long checkedBreak=-1;
    private void noticeMining(ServerLevel level){
        if(!visible||phase()!=Phase.STALK)return;
        var trail=Encounter.of(level).trails.get(prey.getUUID());
        if(trail==null||trail.work==null||!trail.work.digging())return;
        var sound=trail.work;
        if(checkedBreak>=sound.time()||level.getGameTime()-sound.time()>3)return;
        checkedBreak=sound.time();
        if(!audible(sound))return;
        habits.breakHeard(sound.time(),sound.point());
        hearWork(sound);
    }
    private boolean listenAtWork(double gap){
        if(tickCount>=listenToPickUntil||action()!=LISTEN)return false;
        if(!nearWork()||eyeContact(gap)||visible&&gap<10.8){
            listenToPickUntil=0;act(IDLE,0);return false;
        }
        face(workSite);return true;
    }
    // Look for an edge along the way, not just when standing against a
    // wall at the instant the noise arrived. Only one bounded search per
    // interval; no repeated path search for the same stationary listener.
    private void screenWork(double gap){
        if(corner!=null||!nearWork()||gap<10.8||gap>26||tickCount<nextScreen||
            !stable()||tickCount<withdrawUntil||crossing!=null||
            visible&&(habits.watching()||habits.running()||Wading.swimming(prey)))return;
        nextScreen=tickCount+34;
        if(action()!=IDLE&&action()!=SNIFF&&action()!=LISTEN)return;
        if(!seekCover())return;
        if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
        pacingPick=false;closing=false;glimpseUntil=pauseUntil=0;
        // A long approach still gets time for the hand, then the eye,
        // to appear before a visible miner becomes a possible opening.
        studyUntil=Math.max(studyUntil,tickCount+72);
    }
    private boolean canPace(long now){
        return visible&&(habits.working(now,lastKnown)||pacingPick&&habits.listeningTime(now,lastKnown)>0)&&
            !habits.watching()&&
            !habits.running()&&!habits.turned(tickCount)&&stable()&&upright()&&
            !Wading.swimming(prey)&&prey.getLookAngle().dot(position().subtract(lastKnown).normalize())<=-.13;
    }
    private void leavePick(){
        if(!pacingPick)return;
        pacingPick=false;
        goal=null;clearPath();
        closing=false;forgetAim();
        nextChoice=tickCount+5;
        if(action()==LISTEN)act(IDLE,0);
    }
    // Only use an ordinary walkable approach on this side of a sight
    // line. Never interrupt climbing, opening a barrier, or folding to fit.
    // Keep the planned steps while pausing. No extra search per impact.
    private boolean pacePick(ServerLevel level,double gap,boolean caught){
        long now=level.getGameTime();
        if(caught||corner!=null||shelter!=null||gap<11.7||gap>26||!canPace(now)){
            leavePick();
            return false;
        }
        if(!pacingPick){
            if(tickCount<nextPick||gap<13||action()!=IDLE&&action()!=LISTEN&&action()!=SNIFF)return false;
            nextPick=tickCount+39;
            Surface map=new Surface(level);
            Vec3 axis=lastKnown.subtract(position()).multiply(1,0,1).normalize();
            Vec3 sideways=new Vec3(-axis.z,0,axis.x);
            Vec3 near=lastKnown.subtract(axis.scale(habits.watchful()?14.25:12.45));
            BlockPos pick=null;
            double best=-Double.MAX_VALUE;
            for(int hand:new int[]{orbit,-orbit,0}){
                BlockPos q=map.nearFloor(BlockPos.containing(near.add(sideways.scale(hand*2.8))),1);
                if(q==null||!map.open(q.above())||!map.open(q.above(2))||level.canSeeSky(q))continue;
                Vec3 at=map.feet(q);
                if(at.distanceToSqr(lastKnown)<11.8*11.8||at.distanceToSqr(position())<1.1||
                    !Encounter.clear(level,watchEyes(),at.add(0,1.6,0),this))continue;
                double score=(hand==0?0:hand==orbit?2:1)-level.getBrightness(LightLayer.BLOCK,q)*1.3;
                if(score>best){best=score;pick=q;}
            }
            if(pick==null)return false;
            var route=map.find(blockPosition(),pick,false,Math.min(Vorax.BUDGET.get(),68));
            visited+=route.expanded();searches++;
            if(!route.reached()||route.steps().isEmpty()||route.steps().size()>16)return false;
            for(var step:route.steps()){
                if(step.face()!=Direction.DOWN||step.grade()!=0||step.offset()!=null||
                    step.feet().distanceToSqr(lastKnown)<11.7*11.7||!map.open(step.pos().above())||
                    !map.open(step.pos().above(2))||!map.open(step.pos().above(3)))return false;
            }
            if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
            pauseUntil=glimpseUntil=0;
            forgetAim();clearPath();pacingPick=true;closing=cling=false;
            path=route.steps();goal=planned=pick;connected=true;unreachable=0;
        }
        if(goal==null||goal.distToCenterSqr(lastKnown)<11.55*11.55||unreachable>0){
            leavePick();return false;
        }
        double speed=habits.approachSpeed(now);
        if(speed>0&&(edge!=null||!path.isEmpty())){
            if(action()==LISTEN)act(IDLE,0);
            nextPlan=tickCount+1;
            walk(speed);
        }else{
            face(lastKnown);
            if(habits.missedBeat(now)&&action()==IDLE&&lastRest!=habits.lastBlow()){
                lastRest=habits.lastBlow();
                attention=lastKnown;entityData.set(EAR,orbit);
                act(LISTEN,habits.listeningTime(now,lastKnown));
            }
        }
        return true;
    }
    private int nextPick;

    private CaveReading.Shape terrain=CaveReading.Shape.UNKNOWN;
    private Vec3 reveal,stepFrom;
    private int revealAt,overstep,holdDoorUntil;

    // Let the head remain in sight as the outside foot takes the weight.
    // The hand releases only once the shoulders have started clearing the
    // return wall. An obstructed or unsupported step cancels the bluff.
    private boolean stepIntoView(double gap){
        if(reveal==null){
            if(habits.offeredReveal||gap<11.8||gap>20||!stable()||!upright()||
               Wading.swimming(prey)||habits.pressing())return false;
            int hid=habits.history.strength(HID);
            if(hid==0)return false;
            habits.offeredReveal=true;
            if(random.nextInt(10)>=2+2*hid)return false;
            var outside=corner.feet().relative(corner.openSide());
            Vec3 dest=Vec3.atBottomCenterOf(outside).relative(corner.forward(),.23);
            Vec3 step=dest.subtract(position());
            if(Math.abs(step.y)>.05||!space(getBoundingBox().expandTowards(step))||
               !Encounter.clear(level(),dest.add(0,getEyeHeight(),0),prey.getEyePosition(),this)||
               !groundedStep(step))return false;
            intent=Vec3.ZERO;
            stepFrom=position();reveal=dest;revealAt=tickCount;
            plantStep(corner,step,false);
        }
        int age=tickCount-revealAt;
        // stepTo follows the floor. A small difference in tread height
        // must not keep the horizontal step waiting for a vertical move.
        double left=CornerStep.remaining(position(),reveal);
        if(!visible||gap<8.8||gap>23||!stable()||age>40||!inView(.87,.87)){
            entityData.set(CORNER_STEP,0);
            reveal=null;return false;
        }
        if(corner!=null){
            faceCover();
            if(left<.35&&Encounter.clear(level(),getEyePosition(),prey.getEyePosition(),this)){
                tuckAway();withdrawUntil=0;
            }
        }else face(lastKnown);
        if(left<.00025){
            reveal=null;
            habits.history.spend(prey,HID);
            if(corner!=null){tuckAway();withdrawUntil=0;}
            beginStare(gap);
            return true;
        }
        // Load the inside knee, cross the gap and brake over the outside
        // foot. Moving by a fraction of this particular opening also works
        // when path following stopped a little short of the corner.
        double travel=smooth((age-2)/22.);
        if(age<3)return true;
        Vec3 next=stepFrom.lerp(reveal,travel);
        if(CornerStep.remaining(position(),next)<.00016||stepTo(next,.112))return true;
        entityData.set(CORNER_STEP,0);reveal=null;return false;
    }

    // A caver at the end of a cut can still dig out or turn and confront
    // us. Hold only an approach we can see, once, and abandon the guess
    // as soon as the geometry, sound or direction of travel changes.
    private boolean holdApproach(double gap){
        if(holdDoorUntil!=0){
            if(tickCount<holdDoorUntil&&visible&&terrain==POCKET&&gap>7.6&&gap<17&&
               !habits.running()&&!eyeContact(gap)&&stable()){
                face(lastKnown);return true;
            }
            holdDoorUntil=0;
            if(action()==LISTEN)act(IDLE,0);
        }
        if(terrain!=POCKET||!visible||gap<9||gap>16||habits.nextPause>tickCount||
           !habits.cave.onWayOut(position())||
           !stable()||roaming!=null||post!=null||corner!=null||intercept!=null||
           crossing!=null||pacingPick||action()!=IDLE||openingTicks<12||
           habits.running()||!habits.unguarded(tickCount))return false;
        habits.nextPause=tickCount+420;
        holdDoorUntil=tickCount+52+random.nextInt(55);
        clearPath();goal=null;closing=false;openingTicks=0;
        pointEar(lastKnown);act(LISTEN,25);face(lastKnown);return true;
    }

    private boolean readyToHunt(double gap){
        // The stalking clock only grants permission to attack. Require a
        // separate, uninterrupted opportunity witnessed with this quarry.
        if(tickCount<hiddenUntil||!visible||gap>22||roaming!=null||!habits.unguarded(tickCount)||
            tickCount<studyUntil&&nearWork()){
            openingTicks=0;return false;
        }
        double away=prey.getLookAngle().dot(watchEyes().subtract(prey.getEyePosition()).normalize());
        boolean distracted=habits.working(level().getGameTime(),lastKnown);
        boolean exposed=away<(distracted?.32:.14)&&!prey.isSprinting()&&
            (!prey.isCrouching()||distracted||gap<12);
        if(exposed&&openingTicks==0)openingDelay=random.nextInt(27);
        openingTicks=exposed?Math.min(180,openingTicks+1):0;
        boolean poised=post!=null&&post.hanging()&&settledAt!=0&&side()==Direction.UP;
        if(observing<20*Vorax.WATCH.get()||!poised&&!stable()||tickCount<withdrawUntil)return false;
        // A picked-up mining rhythm is a better opening than a glance
        // away. The patience roll varies the decision between encounters.
        int wait=openingDelay+(distracted?48:away<-.38?74:110);
        if(habits.watchful())wait+=24;
        if(terrain==PASSAGE)wait-=14;
        if(terrain==HALL||terrain==DROP)wait+=17;
        if(openingTicks<Math.min(180,wait)||observing<watchFor&&!(distracted&&openingTicks>=80))return false;
        // Roll only once, on a real opportunity, never once a tick.
        if(!habits.checkedOpening){
            habits.checkedOpening=true;
            if(natural()&&!prey.isCreative()&&random.nextInt(8)==0){
                habits.watchUntil=observing+1600+random.nextInt(1001);
                shadowAgain();nextChoice=nextCover=tickCount;
            }else if(gap>=11&&!habits.pressing()&&random.nextInt(4)==0){
                shadowAgain();nextChoice=nextCover=tickCount;return false;
            }
        }
        return habits.watchUntil==0;
    }
    // Once a caver follows a bluff back to the place they last saw us,
    // hold the approach. Repeated close passes around the same obstruction
    // count only on real reacquisition, never while the target is hidden.
    private boolean pressedAtCover(double gap){
        if(!visible||!stable()||gap>11.5||corner!=null||Wading.swimming(prey))return false;
        boolean repeated=reacquiredAt==tickCount&&gap<10.5&&habits.trail.repeatedPass(tickCount,lastKnown);
        boolean followed=bluffOrigin!=null&&tickCount<checkBluffUntil&&
            lastKnown.distanceToSqr(bluffOrigin)<7*7;
        if(!followed&&!repeated)return false;
        if(followed)habits.history.learn(prey,FOLLOWED);
        habits.trail.clearPass();checkBluffUntil=0;bluffOrigin=null;
        if(gap>STARE_RANGE||!springAtPrey())challenge();
        return true;
    }
    private void stalk(ServerLevel level,double gap){
        // Time spent at a shelf, listening, or approaching an old bend
        // counts once. These branches can return before readyToHunt.
        habits.observing=++observing;
        terrain=visible&&roaming==null&&gap<27&&prey.onGround()
            ?habits.cave.observe(level,tickCount,prey.blockPosition(),lastKnown)
            :habits.cave.recent(tickCount);
        if(!visible||!habits.unguarded(tickCount)||roaming!=null)openingTicks=0;
        // Dropping to the floor can reveal the player for the first time.
        // Finish getting under the lip before stopping to watch or roaring.
        // Aborting here raises the eyes behind the same block every time.
        // A braced peek is a bluff, unlike an open-ground standoff. Give
        // the visible eye a few frames before breaking contact. A nearby
        // footfall also gives the game away while the hand is still moving.
        if(intercept!=null&&guardReturn(level,gap,eyeContact(gap)))return;
        if(!provoked&&reveal!=null){
            if(stepIntoView(gap))return;
            if(corner!=null){hideAtCorner();return;}
        }
        if(!provoked&&corner!=null&&peekSide()!=0){
            boolean spotted=tickCount>=exposeAt+13&&eyeContact(gap);
            eyeTicks=spotted?eyeTicks+1:0;
            if(eyeTicks>=11||gap<=10.8&&(visible||heardAt>=level.getGameTime()-6)){
                var response=eyeTicks>=7?readCorner(level,gap):Corner.Response.BREAK;
                // Don't spend a learned bluff into a drawn bow or a group.
                if(eyeTicks>=11&&response!=Corner.Response.YIELD&&stepIntoView(gap))return;
                hideAtCorner(response);return;
            }
            if(spotted){faceCover();return;}
        }
        boolean entering=visible&&closing&&entry()!=0&&lowPosture()&&edge!=null;
        if(!entering&&visible&&gap<=STARE_RANGE&&(phaseAge>=12||stares>0)&&roaming==null&&!Wading.swimming(prey)&&
           (gap<3.25||habits.watching()||drift.dot(position().subtract(lastKnown))>.05*gap)){
            if(!springAtPrey())challenge();
            return;
        }
        if(!entering&&roaming==null&&pressedAtCover(gap))return;
        noticeMining(level);
        if(provoked){challenge();return;}
        if(habits.watchUntil>0&&!natural())habits.watchUntil=0;
        if(habits.watchUntil>0&&observing>=habits.watchUntil&&gap>9&&stable()&&
           roaming==null&&corner==null&&post==null&&natural()){
            stage(Phase.FLEE);quietExit=true;return;
        }
        if(!entering&&holdApproach(gap))return;
        if(!entering&&listenAtWork(gap))return;
        if(post!=null){
            if(settledAt!=0&&duckAt==0&&tickCount-settledAt>=36&&!eyeContact(gap)&&readyToHunt(gap)){
                leavePost();challenge();return;
            }
            if(watchPost(gap))return;
            openingTicks=0;
        }
        // A new glimpse can end an approach midway through a climb.
        // Finish this supported section before deciding where to watch.
        if(side().getAxis().isHorizontal()&&goal!=null&&(edge!=null||!path.isEmpty())&&
           action()==IDLE&&corner==null&&post==null&&roaming==null){
            closing=true;walk(.195);return;
        }
        if(!entering&&corner==null&&roaming==null&&stopAtSilence(level,gap))return;
        if(readyToHunt(gap)){challenge();return;}
        if(entering){
            walk(.137);
            return;
        }
        // A miner behind a recently sealed passage can be heard settling
        // back into work. Only commit if the actual plug is in reach of a
        // clear ray. Keep the last sound, never query the hidden player.
        if(habits.watchUntil==0&&!visible&&hasSeen&&observing>=watchFor&&tickCount>=studyUntil&&tickCount>=hiddenUntil&&corner==null&&tickCount%10==0&&
           !habits.wary(tickCount)&&habits.working(level.getGameTime(),lastKnown)){
            listen(level);
            if(obstacle!=null){challenge();return;}
        }
        int memory=20*Vorax.MEMORY.get();
        if(!visible&&observing>=watchFor&&tickCount-lastEvidence>memory&&
            !(closing&&tickCount-lastWalk<=2&&stalls==0&&tickCount-lastEvidence<memory+100)){
            stage(Phase.FLEE);return;
        }
        if(tickCount<withdrawUntil)return;
        if(roaming!=null){
            if(roam(level,gap))return;
            endRoam();
        }
        // Eye contact preempts sniffing, changing cover and retreating.
        // The normal six-block warning distance still takes priority.
        boolean caught=corner==null&&eyeContact(gap)&&stable();
        if(pacingPick&&(caught||!visible))leavePick();
        if(caught){
            expectingLook=false;
            if(crossing!=null)dropCrossing();
        }
        if(caught&&upright()&&tickCount>=nextStare){
            if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            if(action()==IDLE){
                closing=false;clearPath();goal=null;nextChoice=tickCount+8;
                faceCover();
                if(++eyeTicks>=9&&phaseAge>=10)beginStare(gap);
                return;
            }
        }
        if(caughtAgain(caught,gap))return;
        if(corner==null)eyeTicks=0;
        // A regular, audible run of impacts gives a watcher time to
        // release its grip. Let the existing withdrawal finish before
        // moving, then require a fresh sight line for the timed approach.
        if(corner!=null&&peekSide()!=0&&tickCount>=exposeAt+13&&
           !caught&&gap>=13&&tickCount>=studyUntil&&canPace(level.getGameTime())){
            tuckAway();clearPath();goal=null;
            nextChoice=nextCover=tickCount+80;
            pauseUntil=glimpseUntil=0;
            closing=true;return;
        }
        // Check the entrance before committing to a new screen. A path
        // already being followed and an established grip take precedence.
        if(!caught&&guardReturn(level,gap,false))return;
        if(!caught)screenWork(gap);
        // If we are already screened by a return wall, try the edge before
        // taking even one step into view. The clue is approximate until the
        // exposed eye has an actual sightline.
        if(!visible&&!hasSeen&&corner==null&&gap>=10.8&&gap<=21&&
            tickCount>=nextCover&&tickCount>=nextChoice&&action()==IDLE&&stable()){
            if(closing)passingCorner();
            else{
                Vec3 bearing=lastKnown.subtract(position());
                Direction front=Direction.getNearest(bearing.x,0,bearing.z);
                if(sturdy(blockPosition().relative(front,2).above(),front.getOpposite()))seekCover();
            }
        }
        if(watchCorner(gap))return;
        if(post!=null&&watchPost(gap))return;
        if(!caught&&considerMeal(level,gap))return;
        if(caught&&tickCount<creepUntil){
            clearPath();goal=null;faceCover();return;
        }

        // In winding caves a fixed radius can keep both parties on
        // opposite sides of a wall. Approach the last clue until there
        // is a view, then return to the usual stalking distance.
        if(!visible&&closing&&gap>7&&stable()&&exposure.containsKey(prey.getId())){
            // Hold the first clear sightline while recognition builds.
            face(lastKnown);return;
        }
        // Follow a recent audible turn before choosing a perch. Stop at
        // the last actual contact, even if the player went quiet there.
        if(!visible&&stable()&&gap<=11.6&&gap>5.5&&crossing==null&&
           (tickCount<hiddenUntil||nearWork()&&tickCount<studyUntil)){
            // The quarry is on the other side of real cover. Keep the
            // separation after a bluff, but let a receding trail pull us on.
            if(!path.isEmpty()||edge!=null)clearPath();
            closing=false;goal=null;face(lastKnown);
            return;
        }
        if(!visible&&heardAt>=0&&level.getGameTime()-heardAt<=32&&gap>trailRadius()&&unreachable<3){
            if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            closing=true;cling=false;goal=BlockPos.containing(lastKnown);
            walk(nearWork()?(gap>18?.214:.158):gap>12?.31:.226);
            return;
        }
        if(holdStep(caught,gap)||slippingAway(gap)||passBehind(level,gap,caught)||pacePick(level,gap,caught)||
            watchFromCover(gap)||investigate(gap))return;
        if(trailOnFoot(level,gap,caught))return;
        // Match a walking caver through a bend before stopping to sniff.
        // Ease off as soon as the player comes back into view. Keep the
        // destination on the last confirmed footprint when sight is broken.
        // A wary caver gets a wider berth. Keep initiative while the
        // player looks away instead of mirroring their movement.
        boolean cautious=habits.wary(tickCount);
        boolean tight=terrain==PASSAGE&&!cautious;
        boolean wide=terrain==HALL||terrain==DROP;
        boolean lagging=visible&&(gap>(tight?15:wide?21:cautious?20:19)||
            closing&&gap>(tight?12.25:wide?18:cautious?17:15.5))&&!caught;
        if((lagging||!visible&&gap>trailRadius()&&(closing||!hasSeen||lost>16))&&unreachable<3){
            if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            closing=true;cling=false;goal=shadowPoint(level,gap);
            walk(gap>24?.316:gap>19?.278:gap>13?.218:.137);
            return;
        }
        if(closing){
            closing=false;forgetAim();clearPath();goal=null;
            nextCover=nextChoice=tickCount+12;
        }
        if(habits.watchUntil==0&&visible&&openingTicks>20&&watchFor-observing<=80&&gap>=11.6&&gap<=20&&stable()){
            faceCover();return;
        }
        boolean creeping=tickCount<creepUntil;
        if(action()==IDLE&&gap<25&&tickCount>=nextCover&&tickCount>=nextChoice&&stable()&&seekCover())return;
        if(visible&&gap<11.6){
            if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
            if(goal!=null&&goal.distToCenterSqr(lastKnown)<12*12){
                goal=null;clearPath();
            }
            // A null goal may be deliberate. Do not let it bypass the
            // decision timer and repeat the same failed search every tick.
            if(tickCount>=nextChoice&&stable())yieldGround(level,gap);
            if(goal!=null)walk(.166);else face(lastKnown);
            return;
        }
        if(!creeping&&!cautious&&gap>8&&tickCount>=hiddenUntil&&sense(level))return;
        if(!creeping&&!cautious&&tickCount>=hiddenUntil&&watchFor-observing>165)stalkVoice(gap);
        if(tickCount>=nextChoice)shade(false);
        if(tickCount>=hesitate||gap>22||creeping)walk(creeping?.157:gap>22?.188:caught?.078:.107);
        if(intent.lengthSqr()<.0001)face(lastKnown);
    }
    private void standoff(double gap){
        faceCover();
        if(provoked){challenge();return;}
        // A lost sightline is not proof the player turned away. Follow
        // the last sight or sound, never their current hidden position.
        if(!visible){
            if(lost>=3){
                stage(Phase.STALK);
                nextStare=tickCount+40;
                closing=true;
                var trail=Encounter.of((ServerLevel)level()).trails.get(prey.getUUID());
                var clue=recent(trail,Math.max(heardAt,scentAt));
                if(clue!=null)remember(clue);
            }
            return;
        }
        if(Wading.swimming(prey)){challenge();return;}
        // Walking up to a stationary hunter still provokes the six-block
        // pounce. Its own silent strides must not trip that threshold.
        if(gap<=stareLimit){
            if(!springAtPrey())challenge();
            return;
        }
        // It takes sustained attention to start a stare. A glance back
        // at the head or torso is enough to stop an approach.
        if(!inView(.88,.88)){
            if(++lookAway<3)return;
            if(habits.watchUntil>0){
                // This stare was a warning. Do not turn a cautious glance
                // away into an attack after choosing to let the caver go.
                stage(Phase.STALK);shadowAgain();nextStare=tickCount+160;
                return;
            }
            // One decision per broken stare. Looking away for longer
            // never multiplies the chance of a full charge every tick.
            if(rushOnBreak||gap<=2.85||lookAway>=100||unreachable>=3){
                // The stare already supplied the windup. Start the call
                // on the run. The normal target event still gates contact.
                waitingForSight=false;
                stage(Phase.HUNT);
                vocal(CHASE);
                return;
            }
            closing=true;
            habits.observing=++observing;
            goal=BlockPos.containing(lastKnown);
            walk(Math.min(.40,.155+.055*(lookAway-3)));
            // Capture the distance after our step, leaving a little
            // room for a player to turn in place on uneven ground.
            stareLimit=Math.min(STARE_RANGE,Math.max(1.95,position().add(intent).distanceTo(lastKnown)-.55));
            return;
        }
        if(lookAway>=3){
            clearPath();goal=null;closing=false;
            stareFor=phaseAge+45+random.nextInt(36);
            rushOnBreak=random.nextInt(4)==0;
        }
        lookAway=0;
        if(phaseAge==17)murmur(INHALE,33);
        if(phaseAge==53&&stareFor>=80)murmur(GROWL,40);
        if(phaseAge<stareFor)return;
        habits.finishedStare(tickCount,position(),lastKnown);
        if(bluff&&beginRetreat(gap))return;
        stage(Phase.STALK);
        nextStare=tickCount+135;habits.orbit=orbit=-orbit;hesitate=tickCount+8;
    }

    // One committed feint per quarry. Score a short fan of dry landings,
    // favoring occlusion. Validate only the winner and reuse the resulting path.
    private boolean beginRetreat(double gap){
        if(feinted||!stable()||gap>20.5||Wading.swimming(prey))return false;
        Surface surface=new Surface(level());
        double bearing=Math.atan2(getZ()-lastKnown.z,getX()-lastKnown.x);
        BlockPos cover=null;
        double best=Double.NEGATIVE_INFINITY;
        for(int i=0;i<13;i++){
            double angle=bearing+orbit*(i%2==0?1:-1)*((i+1)/2)*.225;
            double d=5+random.nextInt(4);
            BlockPos q=surface.nearFloor(BlockPos.containing(position().add(d*Math.cos(angle),0,d*Math.sin(angle))),2);
            if(q==null||level().canSeeSky(q))continue;
            Vec3 at=surface.feet(q);
            double away=at.distanceTo(lastKnown);
            if(away<gap+2.35||away>27)continue;
            if(!surface.clearPose(q,4))continue;
            boolean hidden=Surface.cover(this,at.add(0,1.52,0),prey.getEyePosition());
            double score=(hidden?10:0)-level().getBrightness(LightLayer.BLOCK,q)*.8-Math.abs(away-9)*.45+random.nextDouble();
            if(score>best){best=score;cover=q;}
        }
        if(cover==null)return false;
        var route=surface.find(blockPosition(),cover,false,Math.min(Vorax.BUDGET.get(),112));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>13)return false;
        for(var step:route.steps())if(step.feet().distanceTo(lastKnown)<gap-.5)return false;
        retreatFromCombat=phase()==Phase.HUNT;
        stage(Phase.RETREAT);
        habits.feinted=feinted=true;retreatStart=position();listenUntil=0;
        if(!retreatFromCombat){
            bluffOrigin=retreatStart;
            checkBluffUntil=tickCount+204;
        }
        goal=planned=cover;connected=true;unreachable=0;
        path=route.steps();nextPlan=tickCount+16;
        return true;
    }
    private boolean stepTo(Vec3 point,double pace){
        Vec3 stride=point.subtract(position()).multiply(1,0,1);
        double distance=stride.length();
        return distance>.012&&groundedStep(distance>pace?stride.scale(pace/distance):stride);
    }
    private int breathAfter;
    private boolean pillar,seenWithdrawing;
    // A stare from a safe distance is different from a player rushing the
    // opening. Wounds and visible support make a charge less attractive.
    // A player who has followed him before can also be lured out again.
    private Corner.Response readCorner(ServerLevel level,double gap){
        if(!visible||provoked||gap<7.65||peekSide()==0||corner==null)return Corner.Response.BREAK;
        boolean closingIn=drift.dot(position().subtract(lastKnown))>.057*gap;
        boolean covered=prey.isBlocking()||prey.isUsingItem()&&
            prey.getUseItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem||
            net.minecraft.world.item.CrossbowItem.isCharged(prey.getMainHandItem())||
            net.minecraft.world.item.CrossbowItem.isCharged(prey.getOffhandItem());
        boolean hurt=getHealth()<getMaxHealth()*.48f;
        if(!covered&&!hurt)for(ServerPlayer other:level.players()){
            if(other!=prey&&other.distanceToSqr(prey)<8*8&&valid(other)&&see(other)){
                covered=true;break;
            }
        }
        return Corner.assess(gap,closingIn,covered,hurt,habits.history.strength(FOLLOWED)>0);
    }
    private void hideAtCorner(){hideAtCorner(Corner.Response.BREAK);}
    private void hideAtCorner(Corner.Response response){
        Corner screen=corner;
        boolean careful=response!=Corner.Response.BREAK;
        seenWithdrawing=eyeTicks>=11||careful;
        var flank=screen.feet().relative(screen.forward(),2).relative(screen.openSide().getOpposite());
        pillar=!sturdy(flank.above(),screen.forward())||!sturdy(flank.above(2),screen.forward());
        retreatFromCombat=false;
        stage(Phase.RETREAT);
        blindCorner=screen;
        retreatStart=position();
        Vec3 back=Vec3.atLowerCornerOf(screen.forward().getOpposite().getNormal());
        Vec3 inside=Vec3.atLowerCornerOf(screen.openSide().getOpposite().getNormal());
        double shift=pillar?-screen.pillarOffset(lastKnown,1.04):.81;
        Vec3 step=back.scale(1.04).add(inside.scale(shift));
        // Prefer a single sound footing. An obstructed recess can still
        // take the shorter, individually checked steps in stepBehind.
        if(!pillar&&Encounter.clear(level(),getEyePosition().add(inside.scale(.12)),lastKnown.add(0,1.45,0),this))
            step=back.scale(1.04);
        retreatFooting=null;
        boolean supported=groundedStep(step);
        if(!supported&&step.dot(inside)!=0){step=back.scale(1.04);supported=groundedStep(step);}
        if(supported){
            retreatFooting=retreatStart.add(step);
            intent=Vec3.ZERO;plantStep(screen,step,true);
        }
        hideGap=lastKnown.distanceTo(Vec3.atBottomCenterOf(screen.mouth()));
        // Let the claw clear the stone before moving the weight off the
        // leading foot. A short, committed break keeps the original pace.
        if(careful){
            retreatDelay=Corner.BACK_STEP_DELAY;
            conceding=response==Corner.Response.YIELD;
            entityData.set(UNHOOK,(int)level().getGameTime());
        }
        withdrawUntil=tickCount+6+retreatDelay;
        listenUntil=tickCount+166+retreatDelay+random.nextInt(65);
        breathAfter=!conceding&&random.nextInt(3)==0?16+random.nextInt(15):0;
        heardAt=scentAt=level().getGameTime();
        nextStare=listenUntil+40;
        nextCover=listenUntil;
        entityData.set(EAR,screen.side());
    }
    // Back away while facing the gap. Test the swept body and the footing
    // before every step. An alcove may have room only to slip sideways.
    private void stepBehind(Corner screen){
        if(retreatFooting!=null){
            // Braking is important on a single column. Let the supporting
            // leg catch the weight before preparing to spring back.
            Vec3 at=retreatStart.lerp(retreatFooting,smooth((phaseAge-retreatDelay-5)/8.));
            if(at.distanceToSqr(position())<.00016||stepTo(at,.255))return;
            retreatFooting=null;
            entityData.set(CORNER_STEP,0);
        }
        Vec3 back=Vec3.atLowerCornerOf(screen.forward().getOpposite().getNormal());
        Vec3 inside=Vec3.atLowerCornerOf(screen.openSide().getOpposite().getNormal());
        Vec3 moved=position().subtract(retreatStart);
        double pace=phaseAge-retreatDelay<9?.196:.135;
        Vec3 a=back.scale(Math.clamp(1.04-moved.dot(back),0,pace));
        double shift=pillar?-screen.pillarOffset(lastKnown,moved.add(a).dot(back)):.81;
        Vec3 b=inside.scale(Math.clamp(shift-moved.dot(inside),pillar?-pace*.78:0,pace*.78));
        if(b.lengthSqr()>.0001&&(pillar||!Encounter.clear(level(),getEyePosition().add(b),lastKnown.add(0,1.45,0),this))){
            if(groundedStep(a.add(b))||groundedStep(b))return;
        }
        if(a.lengthSqr()>.0001)groundedStep(a);
    }
    // A second, slower step only makes sense if both shoulders will stay
    // hidden. Test the shape of the sight line from the last observation,
    // never the current position of a player behind rock. Once per retreat.
    private void deeperCover(Corner screen){
        retreatFooting=null;
        if(!stable()||!upright())return;
        Vec3 back=Vec3.atLowerCornerOf(screen.forward().getOpposite().getNormal());
        Vec3 out=Vec3.atLowerCornerOf(screen.openSide().getNormal());
        Vec3 origin=Vec3.atBottomCenterOf(screen.feet());
        Vec3 offset=position().subtract(origin);
        double depth=offset.dot(back)+.92;
        double side=pillar?Math.clamp(screen.pillarOffset(lastKnown,depth)-offset.dot(out),-.34,.34):-.48;
        Vec3 step=back.scale(.92).add(out.scale(side));
        Vec3 eyes=lastKnown.add(0,1.55,0);
        for(int i=1;i<=2;i++){
            Vec3 at=position().add(step.scale(i*.5));
            if(Encounter.clear(level(),eyes,at.add(0,2.54,0),this)||
               Encounter.clear(level(),eyes,at.add(0,1.81,0).add(out.scale(.41)),this)||
               Encounter.clear(level(),eyes,at.add(0,1.81,0).add(out.scale(-.41)),this))return;
        }
        if(!groundedStep(step))return;
        intent=Vec3.ZERO;
        retreatStart=position();retreatFooting=retreatStart.add(step);
        plantStep(screen,step,true);
    }
    private void cornerRetreat(ServerLevel level,double gap,double alert){
        Corner screen=blindCorner;
        Vec3 mouth=Vec3.atBottomCenterOf(screen.mouth());
        if(provoked){challenge();return;}
        if(retreatDelay!=0&&burstAt==0&&visible&&gap<=6){
            if(!springAtPrey())challenge();
            return;
        }
        if(tickCount<withdrawUntil)return;
        int elapsedBack=phaseAge-retreatDelay;
        if(burstAt==0&&elapsedBack<14){
            if(retreatDelay!=0&&pillar&&cornerDrive()==0)entityData.set(CORNER_DRIVE,screen.side()*PILLAR);
            face(pillar?lastKnown:mouth);stepBehind(screen);return;
        }
        if(conceding&&elapsedBack<30)retreatFooting=null;
        boolean backing=conceding&&elapsedBack>=30&&elapsedBack<=42;
        if(cornerStep()!=0&&!backing)entityData.set(CORNER_STEP,0);
        if(!visible&&tickCount%2==0){
            var sound=recent(Encounter.of(level).trails.get(prey.getUUID()),heardAt);
            if(sound!=null)remember(sound);
        }
        if(burstAt==0){
            // Sink back onto the inside leg as soon as cover is regained.
            // Waiting until the first sidestep flashes the head into view.
            if(cornerDrive()==0)entityData.set(CORNER_DRIVE,screen.side()*(pillar?PILLAR:1));
            if(seenWithdrawing&&!visible){
                if(elapsedBack<24)habits.history.learn(prey,HID);
                seenWithdrawing=false;
            }
            boolean fresh=visible||heardAt>=level.getGameTime()-5;
            face(fresh||pillar?lastKnown:mouth);
            double distance=mouth.distanceTo(lastKnown);
            // Wait for a fresh approach to this particular opening. A
            // stationary spectator, a sound from another room or the
            // original sighting alone must never trigger a blind attack.
            boolean closer=distance<hideGap-1.15||distance<1.5;
            // Do not walk back into a shot when the eye line closes.
            // Wait for evidence that the player has changed position.
            if(backing){
                if(elapsedBack==30)deeperCover(screen);
                else if(retreatFooting!=null){
                    Vec3 at=retreatStart.lerp(retreatFooting,smooth((elapsedBack-30)/12.));
                    if(at.distanceToSqr(position())>.00016&&!stepTo(at,.15)){
                        retreatFooting=null;entityData.set(CORNER_STEP,0);
                    }
                }
            }
            if(conceding&&elapsedBack>42&&fresh&&Math.abs(distance-hideGap)>3.25){
                returnFromCover();nextChoice=tickCount;nextCover=tickCount+35;
                return;
            }
            if(closer&&distance<=5.65&&fresh&&!conceding){
                habits.history.learn(prey,FOLLOWED);
                burstAt=tickCount;goal=screen.mouth();nextPlan=0;
                if(action()==LISTEN)act(IDLE,0);
            }else if(tickCount>=listenUntil||visible&&distance>hideGap+4||
                     tickCount%10==0&&!screen.intact(new Surface(level()))){
                stage(Phase.STALK);nextChoice=nextCover=tickCount+35;
                shadowAgain();return;
            }else{
                if(elapsedBack==16)act(LISTEN,25);
                // A breath is a real risk for the hidden hunter. Emit at
                // the actual position and let the client's acoustics carry it.
                if(breathAfter>0&&elapsedBack>=42&&!visible&&gap<16&&level.getGameTime()-heardAt>=breathAfter&&
                   tickCount>=noiseAt&&tickCount>=voiceBusy&&lastWhisper!=INHALE&&action()==IDLE){
                    breathAfter=0;
                    murmur(INHALE,33);
                }
                return;
            }
        }
        int elapsed=tickCount-burstAt;
        if(visible)lookAtPrey(true);
        // Sidestep along the shadow line while acquiring the player. Give
        // stealth time to recognise an approaching caver *behind* the jamb.
        // The final stride starts before a target lock, never the attack.
        if(Math.abs(cornerDrive())==1){
            boolean winding=elapsed<4||Awareness.integrated()&&alert<90&&elapsed<19;
            if(winding&&stable()&&upright()&&(!visible||gap>3.35)){
                if(elapsed>0)face(lastKnown);
                Vec3 edgePoint=screen.shadowLine(position(),lastKnown);
                if(stepTo(edgePoint,.224))return;
            }
            entityData.set(CORNER_DRIVE,2*screen.side());
            burstAt=tickCount;elapsed=0;
        }
        if(visible&&!Wading.swimming(prey)&&gap<=STARE_RANGE){
            if(springAtPrey(0))return;
            if(phase()==Phase.HUNT){
                // A veto may clear during the next few strides. Always
                // recheck line of sight and the arc at the actual takeoff.
                cornerLeapUntil=tickCount+6;nextLock=tickCount+1;
                entityData.set(CORNER_DRIVE,2*screen.side());
                face(lastKnown);
                if(!stepTo(lastKnown,.245))cancelCornerLeap();
                return;
            }
        }
        if(visible)face(lastKnown);
        if(elapsed<9&&stable()&&upright()){
            // Round the jamb before crossing its plane. A diagonal aimed
            // straight at the mouth cuts the shoulder into the last block.
            Vec3 point=screen.turn(position());
            double pace=Math.min(.47,.26+.113*elapsed);
            if(position().distanceToSqr(mouth)>.088&&stepTo(point,pace))return;
        }
        // An eye can see past a rock before a shoulder can clear it.
        // Keep running for the lip until the arc fits, or commit on foot.
        if(visible&&gap<BUFFER+.44||goal==null||atRestPoint(goal,.08)||unreachable>0||tickCount-burstAt>24){
            // Low roofs and a changed opening still allow a running ambush.
            // If the sound was a decoy, reach its source before committing.
            if(!visible){returnFromCover();return;}
            stage(Phase.HUNT);face(lastKnown);lookAtPrey(true);
            if(!Wading.swimming(prey)&&getTarget()==prey)vocal(SHRIEK);
            return;
        }
        walk(BOUND_SPEED);
    }
    private void retreat(ServerLevel level,double gap,double alert){
        if(blindCorner!=null){cornerRetreat(level,gap,alert);return;}
        if(!retreatFromCombat&&phaseAge>14&&pressedAtCover(gap))return;
        if(provoked||visible&&(listenUntil>0?gap<4.5||
            gap<hideGap-2&&(retreatFromCombat||gap<=STARE_RANGE):phaseAge>14&&gap<3.25)){
            challenge();return;
        }
        if(tickCount<withdrawUntil)return;
        if(listenUntil==0){
            if(goal!=null&&atRestPoint(goal,.10)&&stable()){
                clearPath();goal=null;hideGap=gap;
                listenUntil=tickCount+93+random.nextInt(59);
                // The sound of the fight itself must never trip the ambush.
                heardAt=scentAt=level.getGameTime();
                entityData.set(EAR,orbit);act(LISTEN,25);
            }else if(phaseAge>85||unreachable>1){
                if(retreatFromCombat&&(visible||position().distanceToSqr(retreatStart)<16))challenge();
                else returnFromCover();
            }else walk(.285);
            return;
        }
        var trail=Encounter.of(level).trails.get(prey.getUUID());
        var clue=recent(trail,heardAt);
        if(listenFor(clue)){
            face(clue.point());
            if(retreatFromCombat)challenge();else returnFromCover();
            return;
        }
        if(tickCount>=listenUntil){
            if(visible&&retreatFromCombat)challenge();else returnFromCover();
        }
    }

    // Losing sight during a feint says nothing about the quarry leaving.
    // Check the last confirmed patch from cover once. A quiet escape still
    // works because this neither reads the player nor refreshes evidence.
    private void returnFromCover(){
        if(!hasSeen||tickCount-lastEvidence>=20*Vorax.MEMORY.get()){
            stage(Phase.FLEE);return;
        }
        habits.orbit=orbit=-orbit;
        if(retreatFromCombat){
            int since=lost;
            stage(Phase.HUNT);lost=since;
        }else{
            stage(Phase.STALK);
            shadowAgain();
            habits.flankAfterBluff=tickCount+144;
            closing=true;nextForage=tickCount+80;
            nextStare=tickCount+80;
        }
    }
    // Stalking destinations are optional. Test the dark spot and a
    // nearby alternative with a shared budget. Never spend a chase
    // repeatedly trying to get behind an inaccessible patch of rock.
    private BlockPos shadeSpot;
    private boolean shadePath(Surface map,BlockPos first,BlockPos near){
        BlockPos start=map.feetCell(blockPosition());
        if(!map.floor(start))return false;
        int budget=Math.min(72,Vorax.BUDGET.get());
        for(int i=0;i<2;i++){
            var target=i==0?first:near;
            if(target==null||target.equals(start)||i==1&&target.equals(first))continue;
            int cap=i==0&&near!=null?Math.min(48,budget):budget;
            var route=map.find(start,target,false,cap);
            route=map.inShade(route,start,lastKnown,orbit,11.75);
            searches++;visited+=route.expanded();budget-=route.expanded();
            if(!route.reached()||route.steps().isEmpty()||route.steps().size()>18)continue;
            boolean clear=true;
            for(var step:route.steps()){
                if(step.face()!=Direction.DOWN||step.feet().distanceToSqr(lastKnown)<11.55*11.55){
                    clear=false;break;
                }
            }
            if(!clear)continue;
            clearPath();path=route.steps();
            shadeSpot=planned=goal=target;
            connected=true;cling=false;unreachable=0;
            nextPlan=tickCount+12;
            return true;
        }
        return false;
    }

    private void shade(boolean fleeing){
        if(!fleeing&&!stable()&&(edge!=null||entry()!=0)){nextChoice=tickCount+6;return;}
        Surface s=new Surface(level());
        BlockPos near=null;
        double nearScore=Double.NEGATIVE_INFINITY;
        Vec3 anchor=lastKnown==null?position():lastKnown;
        double angle=Math.atan2(getZ()-anchor.z,getX()-anchor.x);
        double max=Double.NEGATIVE_INFINITY;
        BlockPos pick=null;
        boolean creeping=!fleeing&&tickCount<creepUntil;
        // Alternate between hiding the silhouette and showing it down a dark sight line.
        boolean cautious=!fleeing&&habits.wary(tickCount);
        boolean openHall=!fleeing&&terrain==HALL;
        boolean glimpse=!fleeing&&(lost>46||!hasSeen||!cautious&&(creeping||random.nextInt(openHall?3:4)==0));
        double radius=anchor.distanceTo(position());
        double distance=fleeing?(quietExit?Math.max(19,radius+6):19):creeping?Mth.clamp(radius-4,13,16):openHall?19:
            terrain==PASSAGE?13.5:glimpse?15:16+random.nextInt(3);
        nextChoice=creeping?creepUntil:tickCount+(fleeing?26:51+random.nextInt(44));
        if(!creeping&&!fleeing&&random.nextInt(4)==0)orbit=-orbit;
        habits.orbit=orbit;
        Vec3 line=habits.running()?habits.heading().normalize():Vec3.ZERO;
        for(int i=0;i<26;i++){
            // Include the straight passage in narrow caves where side steps aren't viable.
            double turn=i<3?0:(random.nextDouble()-.2)*orbit*(creeping?.92:1.94);
            double a=angle+(fleeing?(random.nextDouble()-.5)*1.95:turn);
            double d=distance+(creeping?random.nextInt(3)-1:random.nextInt(7)-2);
            if(!fleeing&&(d<12.4||d>20.5))continue;
            BlockPos q=s.nearFloor(BlockPos.containing(anchor.add(d*Math.cos(a),0,d*Math.sin(a))),fleeing?4:2);
            if(q==null||level().canSeeSky(q))continue;
            Vec3 to=s.feet(q).add(0,.5,0);
            double walk=position().distanceToSqr(to);
            if(fleeing&&quietExit&&(walk>16*16||to.distanceToSqr(anchor)<(radius+2)*(radius+2)))continue;
            if(!fleeing&&(walk>13*13||walk<1||!s.open(q.above())))continue;
            double score=-level().getBrightness(LightLayer.BLOCK,q)*1.36-position().distanceTo(to)*.31+random.nextDouble()*3;
            if(!fleeing&&lastPerch!=null&&tickCount<nextGlimpse+140&&
                to.distanceToSqr(lastPerch)<16)score-=6;
            if(fleeing)score+=to.distanceTo(anchor);
            else{
                double side=Math.sin(turn)*orbit;
                if(visible&&prey.getLookAngle().dot(to.subtract(anchor).normalize())>.65)score-=glimpse?1:6;
                boolean open=Encounter.clear(level(),to.add(0,.86,0),anchor.add(0,1.45,0),this);
                score+=open==glimpse?5:0;
                if(cautious&&open)score-=7;
                else if(habits.watchful()&&open&&!creeping)score-=4.3;
                if(visible&&line!=Vec3.ZERO){
                    // Trail a moving target behind a shoulder. A sharp
                    // reversal cancels this bias on the next observation.
                    Vec3 offset=to.subtract(anchor).normalize();
                    double behind=-offset.dot(line);
                    score-=Math.abs(behind-.74)*(habits.watchful()?6:3);
                }
                score+=side*(creeping?4:2.5);
                if(creeping)score-=Math.abs(d-distance)*1.25+position().distanceTo(to)*.55;
                else if(to.distanceToSqr(position())<5)score-=5;
            }
            if(score>max){max=score;pick=q;}
            if(!fleeing&&walk<64&&score-walk*.09>nearScore){
                near=q;nearScore=score-walk*.09;
            }
        }
        if(pick==null&&fleeing)pick=BlockPos.containing(position().add(position().subtract(anchor).normalize().scale(11)));
        if(pick==null&&!fleeing&&position().distanceTo(anchor)>21)pick=BlockPos.containing(anchor.lerp(position(),.5));
        if(pick==null&&!fleeing&&radius<12)pick=BlockPos.containing(position().add(position().subtract(anchor).normalize().scale(5)));
        if(fleeing){
            goal=pick;cling=random.nextFloat()<.32f;nextPlan=0;
        }else{
            hesitate=tickCount+(creeping?0:random.nextInt(26));
            if(side()!=Direction.DOWN){
                goal=pick;cling=false;nextPlan=0;
            }else if(!shadePath(s,pick,near)){
                habits.orbit=orbit=-orbit;
                if(shadeSpot==null||edge==null&&path.isEmpty()){
                    goal=null;clearPath();
                }
                nextChoice=tickCount+23;
            }
        }
    }
    private boolean canAmbush(){
        Surface s=new Surface(level());
        // A deliberate overhead ambush needs a cavern and a reason to
        // climb. Never reroll a ground chase into a crawl in a passage.
        if(side()!=Direction.DOWN)return false;
        Vec3 to=lastKnown.subtract(position());
        Direction flank=Math.abs(to.x)>Math.abs(to.z)?Direction.NORTH:Direction.EAST;
        boolean broken=false;
        for(int i=1;i<=5;i++){
            BlockPos along=BlockPos.containing(position().lerp(lastKnown,i/6.0));
            if(s.nearFloor(along,1)==null)broken=true;
            for(int y=1;y<=4;y++){
                BlockPos b=along.above(y);
                if(!s.open(b)||!s.open(b.relative(flank))||!s.open(b.relative(flank.getOpposite())))return false;
            }
        }
        return broken||Math.abs(to.y)>=2;
    }
    private BlockPos highRoute(){
        Surface s=new Surface(level());
        BlockPos wall=null;
        for(int h=4;h<=8;h++){
            for(double t:new double[]{.79,.53,.28}){
                BlockPos b=BlockPos.containing(position().lerp(lastKnown,t)).above(h-1);
                if((s.support(b)&(Surface.ROOF|Surface.FLOOR))==Surface.ROOF&&!s.spikes(b))return b;
                if(h==4)for(Direction d:Surface.SIDES)for(int j=0;j<4;j++){
                    BlockPos q=b.relative(d,j);
                    if((s.support(q)&Surface.WALLS)!=0&&!s.floor(q)&&wall==null&&!s.spikes(q))wall=q;
                }
            }
        }
        return wall;
    }
    private void bank(){
        // Score dry edge cells in the direction of travel and on either flank of the swimmer.
        var s=new Surface(level());
        Vec3 forecast=lastKnown.add(drift.scale(12));
        double around=Math.atan2(getZ()-lastKnown.z,getX()-lastKnown.x);
        double arc=(getId()%2==0?1:-1)*(.8+random.nextFloat()*.55);
        double min=Double.POSITIVE_INFINITY;
        BlockPos best=null;
        for(int i=0;i<20;i++){
            double a=around+arc+i*2.399963;
            for(int radius=1;radius<=11;radius++){
                BlockPos test=BlockPos.containing(lastKnown.add(Math.cos(a)*radius,0,Math.sin(a)*radius));
                BlockPos q=s.nearFloor(test,2);
                if(q==null)continue;
                boolean adjacent=false;
                for(var d:Surface.SIDES){
                    var edge=q.relative(d);
                    if(level().getFluidState(edge).is(FluidTags.WATER)||level().getFluidState(edge.below()).is(FluidTags.WATER)){adjacent=true;break;}
                }
                if(!adjacent)continue;
                Vec3 v=s.feet(q);
                double score=v.distanceTo(forecast)*1.6+v.distanceTo(position())*.23-3*Math.cos(a-around-arc);
                if(v.distanceTo(position())<1.6)score+=6;
                if(!Encounter.clear(level(),v.add(0,.74,0),lastKnown.add(0,1.4,0),this))score+=7;
                if(score<min){min=score;best=q;}
                break;
            }
        }
        goal=best;cling=false;nextChoice=tickCount+21+random.nextInt(10);nextPlan=0;
    }
    private void clearPath(){
        path.clear();edge=null;planned=shadeSpot=bypass=null;connected=false;nextPlan=0;
    }
    private BlockPos failedFrom,failedCell;
    private int retryAt;
    private void obstructed(){
        if(edge!=null){
            BlockPos here=blockPosition();
            if(edgeStarted!=null&&edgeStarted.distManhattan(here)<=2)here=edgeStarted;
            failedFrom=here;
            failedCell=edge.transfer()&&!path.isEmpty()?path.getFirst().pos():edge.pos();
            retryAt=tickCount+22;
        }
        forgetAim();
        ambush=null;cling=false;styleUntil=tickCount+80;
        clearPath();
    }
    private BlockPos edgeStarted;

    private static final EntityDataAccessor<BlockPos> LIP=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> LIP_INFO=data(), LIP_TIME=data();
    int mantleAge(){return entityData.get(LIP_INFO)<0?-1:(int)level().getGameTime()-entityData.get(LIP_TIME);}
    int mantleLead(){return (entityData.get(LIP_INFO)&4)==0?-1:1;}
    Direction mantleFace(){return Direction.from2DDataValue(entityData.get(LIP_INFO)&3);}
    BlockPos mantleBlock(){return entityData.get(LIP);}
    Vec3 mantleLip(){
        return Vec3.atBottomCenterOf(mantleBlock().above()).relative(mantleFace(),-.5);
    }
    boolean spread(int sign){return (entityData.get(LIP_INFO)&Mantle.sideBit(sign))!=0;}
    BlockPos palmBlock(int sign){
        return spread(sign)?mantleBlock().relative(mantleFace().getCounterClockWise(),sign):mantleBlock();
    }
    private boolean canSpread(BlockPos lip,Direction face,int sign){
        BlockPos beside=lip.relative(face.getCounterClockWise(),sign);
        if(!level().hasChunkAt(beside)||!sturdy(beside,Direction.UP))return false;
        // Include the approach arc and room for the heel of the palm.
        // A broken or obstructed side cannot take weight just because
        // the block on the other side of the body can.
        Vec3 area=Vec3.atBottomCenterOf(beside.above()).relative(face,-.21)
            .relative(face.getCounterClockWise(),-.22*sign);
        return space(new AABB(area.x-.24,area.y,area.z-.24,area.x+.24,area.y+.73,area.z+.24));
    }
    Vec3 mantlePalm(int sign){
        boolean lead=sign==mantleLead();
        boolean wide=spread(sign);
        return mantleLip().relative(mantleFace(),Mantle.reach(lead,wide))
            .relative(mantleFace().getCounterClockWise(),sign*Mantle.width(lead,wide)).add(0,PAD_LIFT,0);
    }
    float wallPhase(double y){return Mantle.wallPhase(y,getId()&1);}
    private void releaseLip(){entityData.set(LIP_INFO,-1);}

    // A vertical wall-to-floor edge is different from both a stair and
    // a tunnel exit. Only accept an actual supported top on our route.
    private boolean catchLip(){
        if(edge==null||!edge.transfer()||edge.grade()!=1||action()!=IDLE||path.isEmpty()||
           !edge.face().getAxis().isHorizontal()||side()!=edge.face()||jump!=null||bracing())return false;
        Surface.Step top=path.getFirst();
        if(top.face()!=Direction.DOWN||top.transfer()||top.offset()!=null||top.y()!=edge.y()||
           !edge.pos().relative(edge.face()).equals(top.pos())||!traversable(top))return false;
        BlockPos lip=top.pos().below();
        if(!sturdy(lip,Direction.UP)||!sturdy(lip,edge.face().getOpposite())||
           position().distanceToSqr(edge.feet().add(0,-1,0))>.0025)return false;
        entityData.set(LIP,lip);
        entityData.set(LIP_TIME,(int)level().getGameTime());
        // Finish the reaching arm's stroke instead of changing hands
        // arbitrarily on the last vertical step.
        int grips=edge.face().get2DDataValue()|(wallPhase(getY())<.5f?4:0);
        if(canSpread(lip,edge.face(),-1))grips|=Mantle.LEFT;
        if(canSpread(lip,edge.face(), 1))grips|=Mantle.RIGHT;
        entityData.set(LIP_INFO,grips);
        cancelEntry();
        // The attempt owns this tick even if a placement invalidated
        // the edge between finding the route and starting the pull.
        advanceMantle(0);
        return true;
    }

    private boolean advanceMantle(int age){
        Direction face=mantleFace();
        BlockPos landing=mantleBlock().above();
        Vec3 top=Vec3.atBottomCenterOf(landing);
        if(age>=Mantle.FINISH){releaseLip();return false;}
        // The heel is on the floor well before the hunter has its
        // balance back. Keep ownership of movement AND attacks through
        // the last push, even if the quarry is already in reach.
        if(age>Mantle.ACROSS){
            if(edge==null||edge.face()!=Direction.DOWN||!edge.pos().equals(landing)||
               side()!=Direction.DOWN||position().distanceToSqr(top)>.0025||
               action()!=IDLE||jump!=null||!level().hasChunkAt(landing)||
               !sturdy(mantleBlock(),Direction.UP)||!space(SIZE[LOW].makeBoundingBox(top))||
               age<=Mantle.RELEASE&&spread(-mantleLead())&&!canSpread(mantleBlock(),face,-mantleLead())){
                releaseLip();obstructed();return false;
            }
            watchFromLip();
            if(age>Mantle.RELEASE&&visible)face(prey.getEyePosition());
            lastWalk=tickCount;
            return true;
        }
        boolean lifting=age<=Mantle.CLEAR+1;
        boolean correctEdge=edge!=null&&(lifting?
            edge.face()==face&&edge.transfer()&&!path.isEmpty()&&path.getFirst().pos().equals(landing):
            edge.face()==Direction.DOWN&&edge.pos().equals(landing));
        boolean lostGrip=spread(-1)&&!canSpread(mantleBlock(),face,-1)||spread(1)&&!canSpread(mantleBlock(),face,1);
        if(lostGrip||!correctEdge||action()!=IDLE||jump!=null||!level().hasChunkAt(landing)||
           !sturdy(mantleBlock(),Direction.UP)||!sturdy(mantleBlock(),face.getOpposite())){
            releaseLip();obstructed();return false;
        }
        // Check both the planned height and the actual swept volume. A
        // block placed during the pull or a knockback cancels the grip.
        Vec3 next=top.relative(face,Mantle.across(age)-1).add(0,Mantle.rise(age)-1,0);
        Vec3 move=next.subtract(position());
        if(move.lengthSqr()>.48*.48||!space(SIZE[LOW].makeBoundingBox(top))||
            !space(SIZE[LOW].makeBoundingBox(position()).expandTowards(move))){
            releaseLip();obstructed();return false;
        }
        if(age==Mantle.CLEAR+1)takeStep();
        intent=move;lastWalk=tickCount;
        face(position().relative(face,1));
        slopeUntil=tickCount+2;entityData.set(GRADE,1);
        watchFromLip();
        return true;
    }

    // Entering the wall often breaks sight for a few ticks. Test it
    // again with every change in elevation, even after a blind approach.
    // Discovery updates memory without replacing a load-bearing route.
    private void watchFromLip(){
        visible=valid(prey)&&see(prey);
        lookAtPrey(visible&&phase()!=Phase.RETREAT);
        if(visible){
            if(hasSeen&&lost>=7)reacquiredAt=tickCount;
            lost=0;lastEvidence=tickCount;hasSeen=true;
            lastKnown=prey.position();scentAt=level().getGameTime();
        }else if(++lost>=12&&getTarget()!=null)setTarget(null);
    }

    private boolean traversable(Surface.Step next){
        if(!level().hasChunkAt(next.pos()))return false;
        var cell=level().getBlockState(next.pos());
        if(next.offset()!=null&&cell.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
            return next.offset()==Surface.doorLane(level(),next.pos(),cell);
        return Wading.allowed(level(),next.pos(),cell)&&cell.getCollisionShape(level(),next.pos()).isEmpty()&&
            (next.transfer()||contactValid(next));
    }
    // A transient stair or wall lip has no support of its own. Keep the
    // landing with it, including when the target changes direction midway.
    private boolean ready(Surface.Step step){
        if(!traversable(step))return false;
        return !step.transfer()||!path.isEmpty()&&traversable(path.getFirst());
    }
    private void takeStep(){
        var prev=edge;
        edge=path.removeFirst();
        if(prev==null||!prev.transfer())
            edgeStarted=prev==null?blockPosition():prev.pos();
    }
    // A sound updates the search origin immediately. A hunter still far
    // behind the player can run a few steps of the last verified route
    // before computing the last bend again. Keep validating the next
    // foothold every tick. A reversal or a nearby clue overrides the grace.
    private boolean keepApproach(){
        if(visible||exit!=null||block!=null||stalls>0||tickCount>=nextPlan+9||
            nextPlan<=0||unreachable!=0||tickCount-lastEvidence>10||
            edge.face()!=Direction.DOWN||path.size()<7||Math.abs(planned.getY()-goal.getY())>1)return false;
        double shift=planned.distSqr(goal);
        double remaining=position().distanceToSqr(lastKnown);
        if(remaining<81||shift>25||shift*8>remaining)return false;
        double x=planned.getX()+.5-getX(),z=planned.getZ()+.5-getZ();
        double back=(goal.getX()-planned.getX())*x+(goal.getZ()-planned.getZ())*z;
        return back>=0||back*back<2.25*(x*x+z*z);
    }

    // A caver can stand with the centre of both feet over empty space.
    // Prefer the actual supporting tread to the bottom of that column.
    // Only inspect a footprint while the player is in view.
    private BlockPos overhang(Surface graph,BlockPos centre){
        if(!visible||prey==null||lead!=null||!prey.onGround()||
           !centre.equals(BlockPos.containing(lastKnown)))return null;
        AABB box=prey.getBoundingBox();
        for(int i=0;i<4;i++){
            double x=(i&1)==0?box.minX+.0001:box.maxX-.0001;
            double z=(i&2)==0?box.minZ+.0001:box.maxZ-.0001;
            BlockPos p=BlockPos.containing(x,box.minY-.001,z).above();
            if(!p.equals(centre)&&graph.floor(p)&&Math.abs(graph.footY(p)-box.minY)<.025)return p;
        }
        return null;
    }
    private int turningUntil;
    // A clue can land directly behind a running hunter. Plant, turn to
    // the new bearing, then accelerate from rest instead of running
    // backwards at full speed. The feet are free to pivot in tight lanes.
    private boolean plant(Vec3 course){
        if(side()!=Direction.DOWN||entry()!=0||bracing()||lowPosture()||grade()!=0||
            !levelRun(edge)||action()!=IDLE||course.horizontalDistanceSqr()<.0001)return false;
        double bearing=Math.toDegrees(Math.atan2(-course.x,course.z));
        double error=Math.abs(Mth.wrapDegrees(bearing-getYRot()));
        if(strideTick==tickCount-1&&strideX*course.x+strideZ*course.z<-.38*course.horizontalDistance())
            turningUntil=tickCount+(phase()==Phase.STALK?9:5);
        if(turningUntil>tickCount&&error>53){
            momentum=0;
            face(position().add(course));
            return true;
        }
        turningUntil=0;
        return false;
    }
    private Surface.Sweep clearance;
    private double strideX,strideZ;
    private int strideTick=-10;
    private boolean levelRun(Surface.Step step){
        return step.face()==Direction.DOWN&&step.grade()==0&&!step.transfer()&&
            step.offset()==null&&Math.abs(step.y()-getY())<.00001;
    }
    // Steer by distance along the route, independently of block boundaries.
    // Keep the ordered contacts for a climb, a lip or a tunnel pull. Never
    // read an unseen player's current position to smooth a turn.
    private boolean bend(double speed,Vec3 toStep){
        if(path.isEmpty()||side()!=Direction.DOWN||body()==LOW||body()==BENT||
            grade()!=0||entry()!=0||bracing()&&rimAge()<LET_GO||block!=null||jump!=null||action()!=IDLE||
            stalls!=0||!levelRun(edge)||!levelRun(path.getFirst()))return false;
        double length=toStep.horizontalDistance();
        if(length>2.1||length<.001)return false;
        Vec3 now=position(),anchor=edge.feet(),aim=anchor;
        double remaining=2.1+speed*4.25-length;
        if(remaining<=0)return false;
        boolean watch=phase()==Phase.STALK&&lastKnown!=null&&!closing&&exit==null&&roaming==null;
        if(clearance==null)clearance=new Surface.Sweep();
        clearance.begin(getY(),GameAccess.height(SIZE[body()]));
        int ahead=0;
        for(var step:path){
            if(!levelRun(step)||++ahead>5)break;
            Vec3 p=step.feet();
            double segment=p.distanceTo(aim);
            if(segment<.001||segment>1.5)break;
            if(watch&&p.distanceToSqr(lastKnown)<11.55*11.55)break;
            Vec3 reach=remaining<segment?aim.lerp(p,remaining/segment):p;
            if(!clearance.line(level(),now,reach)){
                // A placed block can invalidate several steps before the
                // next contact is blocked. Keep the good leading step and
                // replan behind it while there is still room to turn.
                if(!traversable(step)){
                    planned=null;nextPlan=0;path.clear();connected=false;
                    return false;
                }
                break;
            }
            aim=reach;
            remaining-=segment;
            if(remaining<=.001)break;
        }
        if(aim==anchor)return false;
        if(remaining>=0&&visible&&phase()==Phase.HUNT&&lastKnown!=null&&ambush==null&&
            lead==null&&goal.equals(BlockPos.containing(lastKnown))&&goal.equals(path.getLast().pos())&&
            aim.distanceToSqr(path.getLast().feet())<.0001&&Math.abs(lastKnown.y-getY())<.06){
            Vec3 feet=new Vec3(lastKnown.x,getY(),lastKnown.z);
            if(clearance.line(level(),now,feet))aim=feet;
        }
        Vec3 desired=aim.subtract(now);
        double distance=desired.horizontalDistance();
        if(distance<speed+.015)return false;
        Vec3 next=path.getFirst().feet();
        Vec3 forward=next.subtract(anchor);
        // Release a waypoint as we draw level with it, only if the next
        // foothold is still directly reachable. Preserve order on replans.
        boolean pass=length<speed+.025||toStep.dot(forward)<.08;
        if(pass&&!clearance.line(level(),now,next))return false;
        Vec3 waypoint=pass?next:anchor;
        double dx=desired.x/distance,dz=desired.z/distance;
        if(plant(desired))return true;
        Vec3 trial=null;
        if(strideTick==tickCount-1){
            double along=strideX*dx+strideZ*dz;
            if(along<.99999){
                double turn=Math.atan2(strideX*dz-strideZ*dx,along);
                double limit=.12+Math.min(.21,speed*.48);
                double arc=Mth.clamp(turn*.55,-limit,limit);
                double c=Math.cos(arc),sn=Math.sin(arc);
                double push=speed*(.48+.52*Math.max(0,along));
                Vec3 eased=new Vec3((strideX*c-strideZ*sn)*push,0,(strideZ*c+strideX*sn)*push);
                if(eased.dot(desired)>0&&clearance.line(level(),now,now.add(eased))&&
                    clearance.line(level(),now.add(eased),waypoint))
                    trial=eased;
            }
        }
        if(trial==null){
            trial=new Vec3(dx*speed,0,dz*speed);
            if(!clearance.line(level(),now.add(trial),waypoint))return false;
        }
        Vec3 dest=now.add(trial);
        if(watch&&dest.distanceToSqr(lastKnown)<Math.min(now.distanceToSqr(lastKnown),11.55*11.55))return false;
        if(pass)takeStep();
        intent=trial;
        face(dest);
        return true;
    }
    // A placement can be the only sound left after a miner ducks away.
    // Its coordinates can even be the top course of a barricade. Inspect
    // the floor just past that face, never try to climb into the noise.
    private BlockPos placementLanding(Surface graph,BlockPos clue){
        if(prey==null||!clue.equals(BlockPos.containing(lastKnown))||!(level() instanceof ServerLevel l))return null;
        var plugs=Encounter.of(l).plugs;
        var plug=plugs.get(clue);
        if(plug==null||!plug.owner().equals(prey.getUUID())||!l.hasChunkAt(clue)||
           !l.getBlockState(clue).is(plug.block().getBlock()))return null;
        BlockPos base=clue;
        var below=plugs.get(clue.below());
        if(below!=null&&below.owner().equals(plug.owner())&&l.getBlockState(clue.below()).is(below.block().getBlock()))
            base=clue.below();
        // At range, approach on foot first. Only inspect the far side
        // once we can see the actual obstruction from nearby.
        Vec3 delta=position().subtract(base.getCenter());
        Direction face=Direction.getNearest(delta.x,0,delta.z);
        if(delta.lengthSqr()<=64){
            var hit=l.clip(new ClipContext(position().add(0,.43,0),base.getCenter(),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
            if(hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(base)&&hit.getDirection().getAxis().isHorizontal()){
                face=hit.getDirection();
                BlockPos far=graph.feetCell(base.relative(face.getOpposite()));
                if(graph.floor(far))return far;
            }
        }
        BlockPos near=graph.feetCell(base.relative(face));
        return graph.floor(near)?near:base;
    }
    private void walk(double speed){
        if(goal==null)return;
        boolean lip=false;
        if(edge!=null){
            lip=edge.transfer();
            if(!ready(edge))obstructed();
            else if(atNode(edge,edge.feet().subtract(position()))){
                if(lip)takeStep();
                else edge=null;
            }
        }
        if(edge==null&&!path.isEmpty()){
            takeStep();
            if(!ready(edge))obstructed();
        }
        lip=edge!=null&&(lip||edge.transfer()||edge.grade()!=0||edge.offset()!=null);
        if(shadeSpot!=null&&edge==null&&path.isEmpty()&&shadeSpot.equals(goal)&&!closing){
            lastPerch=position();
            goal=null;clearPath();return;
        }
        boolean changed=planned==null||!goal.equals(planned);
        boolean pursuing=phase()==Phase.HUNT;
        // Preserve a good prefix when a running player crosses a nearby
        // block. Reconsider immediately at the next junction or on reversal.
        boolean follow=changed&&planned!=null&&connected&&pursuing&&ambush==null&&edge!=null&&
            (visible?!habits.turned(tickCount)&&path.size()>=6&&planned.distSqr(goal)<=9&&
                edge.feet().subtract(position()).dot(lastKnown.subtract(position()))>0:
                keepApproach());
        if(!lip&&!follow&&tickCount>=nextPlan&&(changed||edge==null)){
            var graph=new Surface(level());
            BlockPos start=edge==null?blockPosition():edge.pos();
            BlockPos end=goal;
            int budget=Vorax.BUDGET.get();
            if(pursuing&&goal.equals(obstacle)&&obstacleFace!=null){
                // Approach the exposed face on solid footing. Searching for
                // a path into the block itself exhausts the search budget
                // and can strand us at a closer but unreachable corner.
                BlockPos approach=graph.feetCell(goal.relative(obstacleFace));
                if(graph.floor(approach))end=approach;
            }else if((pursuing||closing)&&!visible&&ambush==null&&!graph.open(goal)){
                var landing=placementLanding(graph,goal);
                if(landing!=null){end=landing;budget=Math.min(budget,56);}
            }else if((pursuing||closing)&&ambush==null&&graph.open(goal)&&!graph.floor(goal)){
                BlockPos landing=overhang(graph,goal);
                if(landing==null)landing=graph.nearFloor(goal,2);
                if(landing!=null)end=landing;
            }
            if(tickCount<retryAt&&failedCell!=null)
                graph.avoid(failedFrom,failedCell);
            Direction grip=edge==null?side():edge.face();
            Surface.Route route=graph.find(start,grip,end,cling,budget);
            if(phase()==Phase.STALK&&lastKnown!=null&&flank!=null&&flank.equals(end)&&grip==Direction.DOWN)
                route=graph.inShade(route,start,lastKnown,orbit,11.75);
            searches++;visited+=route.expanded();path=route.steps();connected=route.reached();
            unreachable=connected||!path.isEmpty()?0:unreachable+1;planned=goal;
            nextPlan=tickCount+(phase()==Phase.STALK?21:connected?5:10);
        }
        if(edge==null&&!path.isEmpty())takeStep();
        if(edge==null){
            if(pursuing&&planned!=null&&!planned.equals(goal))nextPlan=0;
            if(pursuing)face(lastKnown);
            return;
        }
        if(catchLip())return;
        // Gain the height over the approach to the lip. Keep the full swept
        // volume in open space and retain the ordered corner for low ceilings.
        if(edge.face()==Direction.DOWN&&!path.isEmpty()){
            Surface.Step after=path.getFirst();
            if(edge.offset()==null&&after.offset()==null&&after.face()==Direction.DOWN&&((edge.grade()==0&&after.grade()==1)||
                (edge.grade()==-1&&after.grade()==0&&!after.transfer()))){
                Vec3 reach=after.feet().subtract(position());
                if(reach.horizontalDistanceSqr()>.035&&reach.horizontalDistanceSqr()<=2.1&&
                    space(SIZE[LOW].makeBoundingBox(position()).expandTowards(reach))&&traversable(after)){
                    takeStep();
                    if(after.grade()!=1)edge=new Surface.Step(after.pos(),Direction.DOWN,-1,after.y());
                }
            }
        }
        // The stalking radius protects a live sight line. It cannot
        // invalidate the first step through a blind junction simply
        // because that step passes close to an old footprint.
        if(phase()==Phase.STALK&&lastKnown!=null&&!closing&&side()==Direction.DOWN&&!edge.transfer()&&grade()==0&&exit==null&&roaming==null&&corner==null&&post==null&&intercept==null&&edge.feet().distanceToSqr(lastKnown)<11.55*11.55&&
           edge.feet().distanceToSqr(lastKnown)<position().distanceToSqr(lastKnown)){
            clearPath();goal=shelter=null;nextChoice=tickCount+18;
            if(corner!=null)tuckAway();
            return;
        }
        Vec3 delta=edge.feet().subtract(position());
        if(atNode(edge,delta)){edge=null;return;}
        double approach=lowerForOpening(delta);
        speed*=Mth.clamp(getAttributeValue(Attributes.MOVEMENT_SPEED)/.34,0,1.5);
        // Shorten strides where a planted hand has to pull the whole body.
        // A low roof still requires a pull when a side wall opens up.
        // Use the same floor gait across windows and wider seams.
        boolean catching=entry()!=0&&entryAge()>=13;
        boolean underRoof=side()==Direction.DOWN&&(catching||
            (body()==LOW||body()==BENT)&&(hands()==3||roof(blockPosition())!=0));
        boolean confined=underRoof&&(catching?entry()==LOW:body()==LOW);
        if(body()==LOW)speed*=confined?.65:.92;
        else if(underRoof)speed*=.78;
        // Start under load. Carry pace across adjacent nodes, but never
        // carry velocity across a stop or push the collision box past a turn.
        if(tickCount-lastWalk>2)momentum=0;
        lastWalk=tickCount;
        boolean drive=phase()==Phase.HUNT&&tickCount<burstUntil&&speed>=RUN_SPEED&&
            body()!=LOW&&body()!=BENT&&edge.grade()==0&&edge.face()==Direction.DOWN&&!bracing();
        momentum=Math.min(speed,momentum+(drive?.089:body()==LOW?.042:.048));
        // A short drive followed by a loaded catch. On stairs leave the
        // continuous ascent alone so the trailing heel clears the lip.
        double pulse=edge.grade()==0&&grade()==0?Math.sin(tickCount*(body()==LOW?.86:.74)):.0;
        boolean hauling=underRoof&&(entry()==0||catching)&&action()==IDLE&&!bracing()&&
            side()==Direction.DOWN&&edge.face()==Direction.DOWN&&grade()==0&&edge.grade()==0&&
            delta.horizontalDistanceSqr()>.0001&&Math.abs(delta.y)<.01;
        if(hauling){
            Direction dir=Direction.getNearest(delta.x,0,delta.z);
            int mark=pullMark();
            nextPullMark=TunnelPull.redirect(mark,position(),dir,confined,catching?-firstHand():firstHand());
            speed=TunnelPull.drive(nextPullMark,position(),momentum/(.365*(confined?.65:.78)));
        }else if(delta.y>.001&&delta.horizontalDistanceSqr()<.0001&&edge.face().getAxis().isHorizontal()){
            speed=Math.min(.365,momentum*Mantle.drive(wallPhase(getY())));
        }else speed=momentum*(1+.106*pulse);
        if(approach<Double.POSITIVE_INFINITY){
            speed=Math.min(speed,approach);
            momentum=Math.min(momentum,approach);
        }
        if(action()==IDLE&&side()==Direction.DOWN&&edge.face()==Direction.DOWN&&edge.grade()==0&&!bracing()){
            // Stay in reach of the loaded arm. First the ribs clear the
            // floor, then the tucked foot takes over and drives the stride.
            int up=tickCount-riseAt;
            int elbows=tickCount-elbowsAt;
            if(up<16||elbows<9){
                double cap=elbows<9?.128+.008*elbows:
                    .152+.009*Math.min(up,6)+.030*Math.max(0,up-6);
                speed=Math.min(speed,cap);
                momentum=Math.min(momentum,cap);
            }
        }
        if(bracing()){
            // Catch the near edge, load both palms and accelerate out.
            int age=rimAge();
            double cap=age<PULL?.112+.024*Math.cos(age*Math.PI/PULL):
                age<LET_GO?.088+.012*(age-PULL):.16+.019*(age-LET_GO);
            speed=Math.min(speed,cap);
            momentum=Math.min(momentum,cap);
        }
        if(edge.grade()!=0){
            slopeUntil=tickCount+5;entityData.set(GRADE,edge.grade());
            // Shorten the downhill stride to let the trailing foot clear the
            // riser before transferring weight onto the lower tread.
            speed=Math.min(speed,.365)*(edge.grade()<0?1.08:1.24);
        }
        if(!hauling&&(bend(speed,delta)||plant(delta)))return;
        // Consume a sub-tick remainder on the incline itself. Stopping
        // 0.007 below the lip leaves the collision box inside the riser
        // on the next horizontal move, even though the target is close.
        double distance=delta.length();
        intent=distance<=speed+(edge.grade()!=0?.04:0)?delta:delta.scale(speed/distance);
        // Keep momentum through a bend only if the entire swept hull
        // clears the inside corner. A tight elbow still needs its centre.
        if((hauling||phase()==Phase.HUNT)&&speed>distance&&side()==Direction.DOWN&&
            edge.face()==Direction.DOWN&&edge.grade()==0&&!path.isEmpty()&&!bracing()&&entry()==0){
            Surface.Step next=path.getFirst();
            Vec3 line=Vec3.atLowerCornerOf(next.pos().subtract(edge.pos())).normalize();
            int height=body()==LOW||body()==BENT?body():0;
            if(edge.offset()==null&&next.offset()==null&&next.face()==Direction.DOWN&&next.grade()==0&&line.y==0&&Math.abs(next.y()-edge.y())<.001&&
                    line.dot(delta)>=(hauling?distance*.998:-.001)&&roof(next.pos())==height){
                Vec3 extra=delta.add(line.scale(speed-distance));
                if(space(getBoundingBox().expandTowards(extra))&&traversable(next)){
                    intent=extra;takeStep();
                }
            }
        }
        Vec3 heading=edge.pos().getCenter();
        if(!path.isEmpty()&&edge.face()==Direction.DOWN){
            double lead=Mth.clamp(1-delta.length(),0,.81);
            heading=heading.lerp(path.getFirst().pos().getCenter(),lead);
        }
        if(bracing()&&rimAge()<=LET_GO)face(position().add(Vec3.atLowerCornerOf(rimDirection().getNormal())));
        else face(heading);
    }
    // Only the cells in the actual route can initiate a change of gait.
    private int roof(BlockPos p){
        var state=level().getBlockState(p);
        if(!state.getCollisionShape(level(),p).isEmpty()){
            if(Surface.doorLane(level(),p,state)!=null)return BENT;
            double top=Surface.tread(level(),p);
            if(top<=0||top>=1)return 0;
            p=p.above();
        }
        if(!level().getBlockState(p.above()).getCollisionShape(level(),p.above()).isEmpty())return LOW;
        return level().getBlockState(p.above(2)).getCollisionShape(level(),p.above(2)).isEmpty()?0:BENT;
    }
    private double lowerForOpening(Vec3 delta){
        if(edge.face()!=Direction.DOWN||edge.grade()!=0||side()!=Direction.DOWN||
                Math.abs(delta.y)>.05||action()!=IDLE){
            cancelEntry();
            return Double.POSITIVE_INFINITY;
        }
        int under=roof(blockPosition());
        if(under!=0)findRim(under,delta);
        if(entryDepth!=0&&under>=entryDepth)cancelEntry();
        int current=entryDepth==0&&lowPosture()?Math.max(under,body()):under;
        if(current==LOW||bracing())return Double.POSITIVE_INFINITY;

        // Walk a short prefix of the verified floor path. Measure to the
        // leading face of the opening, including a diagonal last step.
        double distance=delta.horizontalDistance();
        double lip=distance-.5*distance/Math.max(.001,Math.max(Math.abs(delta.x),Math.abs(delta.z)));
        int ahead=roof(edge.pos());
        if(ahead<=current){
            BlockPos prev=edge.pos();
            int count=0;
            for(Surface.Step step:path){
                if(++count>5||distance>4.5||!levelRun(step))break;
                int x=step.pos().getX()-prev.getX(),z=step.pos().getZ()-prev.getZ();
                if(Math.abs(x)>1||Math.abs(z)>1)break;
                double length=x==0||z==0?1:Math.sqrt(2);
                lip=distance+.5*length;
                distance+=length;
                ahead=roof(step.pos());
                if(ahead>current)break;
                prev=step.pos();
            }
        }
        if(ahead<=current||lip>(ahead==LOW?4.46:3.52)){
            cancelEntry();
            return Double.POSITIVE_INFINITY;
        }
        if(entryDepth!=ahead){
            lowerUntil=tickCount+lowerTicks(ahead);
            entityData.set(ENTRY_TIME,(int)level().getGameTime());
            entryDepth=ahead;
            entityData.set(ENTRY,ahead);
        }
        // Fold through the approach instead of scheduling a stationary
        // animation. A late corner gets shorter steps, never an idle tick.
        int age=tickCount-(lowerUntil-lowerTicks(ahead));
        int ready=ahead==LOW?17:9;
        if(age>=ready&&age>=13)return Double.POSITIVE_INFINITY;
        double pace=ahead==LOW?.125+.136*Math.max(0,1-age/7.0):.158+.153*Math.max(0,1-age/7.0);
        if(age<ready)pace=Math.min(pace,(lip-(ahead==LOW?1.38:1.04))/(ready-age));
        return Math.max(.052,pace);
    }
    private void cancelEntry(){
        if(entryDepth!=0){lowerUntil=entryDepth=0;entityData.set(ENTRY,0);}
    }
    private boolean contactValid(Surface.Step step){
        if(step.face()!=Direction.DOWN)return sturdy(step.pos().relative(step.face()),step.face().getOpposite());
        double top=Surface.tread(level(),step.pos().below());
        return top>0&&Math.abs(step.pos().getY()-1+top-step.y())<.001;
    }
    private static boolean atNode(Surface.Step step,Vec3 delta){
        return delta.lengthSqr()<.000025&&(step.grade()==0||Math.abs(delta.y)<1e-7);
    }
    private boolean space(AABB box){
        AABB b=box.deflate(.001);
        return GameAccess.clear(level(),this,b)&&!Wading.blocked(level(),b);
    }
    // In a low passage a gap in the ceiling can be shorter than the
    // time to stand. Look only a few steps along this verified floor path.
    // Never initiate a crawl or keep a crouch in an open chamber.
    private boolean lowPassage(){
        if(edge==null||edge.face()!=Direction.DOWN||bracing()||action()!=IDLE)return false;
        if(roof(edge.pos())!=0)return true;
        int ahead=0;
        for(var step:path){
            if(++ahead>3||step.face()!=Direction.DOWN)return false;
            if(roof(step.pos())!=0)return true;
        }
        return false;
    }
    private void fit(Vec3 motion,Direction surface){
        // A leap has a tucked collision hull until it lands. Ground locomotion
        // only folds for genuine overhead clearance or a prepared entrance.
        boolean flight=jump!=null||action()==LAND;
        int posture=(surface!=Direction.DOWN||flight)?LOW:block!=null?BENT:LOOM;
        if(entry()!=0&&block==null&&surface==Direction.DOWN&&action()==IDLE&&tickCount>=lowerUntil-5)
            posture=entry();
        int climb=mantleAge();
        if(climb>=0&&climb<=Mantle.HEEL+1){
            posture=climb<Mantle.KNEE?LOW:BENT;
        }
        if(posture!=LOW){
            // An obstructed foot cell is a collision, not a tunnel. A
            // narrower hull must not trigger a crawl alongside a wall.
            AABB feet=SIZE[LOW].makeBoundingBox(position()).expandTowards(motion);
            if(!space(feet))motion=Vec3.ZERO;
            if(posture==LOOM&&!space(SIZE[LOOM].makeBoundingBox(position()).expandTowards(motion)))posture=TALL;
            if(posture==TALL&&!space(SIZE[TALL].makeBoundingBox(position()).expandTowards(motion)))posture=BENT;
            if(posture==TALL&&body()==BENT&&surface==Direction.DOWN&&lowPassage())posture=BENT;
            if(posture==BENT&&!space(SIZE[BENT].makeBoundingBox(position()).expandTowards(motion))&&
                space(SIZE[LOW].makeBoundingBox(position()).expandTowards(motion)))posture=LOW;
        }
        if(surface==Direction.DOWN&&side()==Direction.DOWN&&action()==IDLE&&!bracing()&&grade()==0){
            if(body()==LOW&&posture!=LOW)elbowsAt=tickCount;
            if(lowPosture()&&(posture==TALL||posture==LOOM))riseAt=tickCount;
        }
        entityData.set(BODY,posture);entityData.set(SIDE,surface.ordinal());
        int walls=0;
        if(posture==BENT||posture==LOW){
            Direction across=getDirection().getClockWise();
            BlockPos b=blockPosition().above(posture==BENT?1:0);
            if(level().getBlockState(b.relative(across)).isFaceSturdy(level(),b.relative(across),across.getOpposite()))walls|=1;
            if(level().getBlockState(b.relative(across.getOpposite())).isFaceSturdy(level(),b.relative(across.getOpposite()),across))walls|=2;
        }
        entityData.set(HANDS,walls);
    }
    private double clientDX,clientDZ;
    private int clientStride=-5,packetTick=-5;
    // Position packets normally arrive every other tick. Preserve a
    // little of the previous tangent on a level bend. Only change the
    // intermediate point. The last packet position and arrival tick
    // stay exact, and attacks and planted tunnel pulls use raw tracking.
    // A freshly placed block can arrive while a running body's old
    // client sample is still inside it. Normal collision resolution
    // assumes a clear start. Restrict this exception to an embedded
    // start and the last server heading on level, solid ground.
    private Vec3 clearPlacement(AABB box,Vec3 d,int steps){
        if(steps>3||clientStride!=tickCount-1||d.horizontalDistanceSqr()<.01||
                clientDX*d.x+clientDZ*d.z<=0||!Double.isFinite(d.x+d.z)||
                GameAccess.clear(level(),this,box))return null;
        Vec3 ahead=new Vec3(lerpX-getX(),0,lerpZ-getZ());
        double len=ahead.length();
        if(len<.1||len>2.25||Math.abs(lerpY-getY())>.0005||
                ahead.dot(d)<.95*len*d.length())return null;
        // At most one missing server tick between tracking packets.
        // No extension if the confirmed position itself is already free.
        if(!GameAccess.clear(level(),this,box.move(ahead))){
            ahead=ahead.scale(1+Math.min(.61,len/steps)/len);
            if(!GameAccess.clear(level(),this,box.move(ahead)))return null;
        }
        double lo=0,hi=1;
        for(int i=0;i<5;i++){
            double t=(lo+hi)*.5;
            if(GameAccess.clear(level(),this,box.move(ahead.scale(t))))hi=t;
            else lo=t;
        }
        Vec3 exit=ahead.scale(hi);
        AABB landing=box.move(exit);
        return !Wading.blocked(level(),landing)&&!GameAccess.clear(level(),this,landing.move(0,-.035,0))?exit:null;
    }
    @Override protected void lerpPositionAndRotationStep(int steps,double x,double y,double z,double yaw,double pitch){
        double x0=getX(),z0=getZ();
        boolean placed=false;
        boolean levelStride=level().isClientSide&&side()==Direction.DOWN&&!lowPosture()&&
            grade()==0&&entry()==0&&!bracing()&&action()==IDLE&&Math.abs(getY()-y)<.0005;
        if(levelStride&&steps>1&&steps<=3&&clientStride==tickCount-1){
            // A planted turn has several rotation-only packets. Finish
            // the last fraction of the incoming stride before reversing,
            // without changing the yaw interpolation or the endpoint.
            double turn=Math.abs(Mth.wrapDegrees(yaw-getYRot()));
            double small=distanceToSqr(x,y,z);
            if(turn>45&&small<.03&&small>1e-6&&
                    clientDX*(x-x0)+clientDZ*(z-z0)>0&&
                    small<=1.25*(clientDX*clientDX+clientDZ*clientDZ)){
                x=x0+(x-x0)*steps;z=z0+(z-z0)*steps;
            }
            double dx=(x-x0)/steps,dz=(z-z0)/steps;
            double d2=dx*dx+dz*dz,prev=clientDX*clientDX+clientDZ*clientDZ;
            if(turn<=45&&d2>.0004&&d2<.49&&prev>.0004&&prev<.49&&clientDX*dx+clientDZ*dz>0){
                double side=(clientDZ*dx-clientDX*dz)/Math.sqrt(d2*prev);
                if(Math.abs(side)>.012){
                    // Add only lateral motion. Keep the same progress
                    // toward the server sample, even while accelerating.
                    double scale=Mth.clamp(side*(steps==3?.51:.29),-.135/Math.sqrt(d2),.135/Math.sqrt(d2));
                    double bx=-dz*scale,bz=dx*scale;
                    Vec3 move=new Vec3(dx+bx,0,dz+bz);
                    if(clearance==null)clearance=new Surface.Sweep();
                    clearance.begin(getY(),getBbHeight());
                    Vec3 mid=position().add(move);
                    if(clearance.line(level(),position(),mid)&&clearance.line(level(),mid,new Vec3(x,y,z))){
                        x+=steps*bx;z+=steps*bz;
                    }
                }
            }
        }
        if(steps>0&&level().isClientSide&&action()==IDLE&&
            (x!=x0||y!=getY()||z!=z0)&&distanceToSqr(x,y,z)<6.25){
            // Interpolating between valid positions can still cut a corner
            // or descend through the tread before the trailing foot clears.
            // Check only the next client tick. Resolve contact along the
            // free axes, leaving the next authoritative sample untouched.
            Vec3 d=new Vec3((x-x0)/steps,(y-getY())/steps,(z-z0)/steps);
            AABB box=getBoundingBox().deflate(.0002);
            if(!GameAccess.clear(level(),this,box.move(d))){
                double up=y-getY();
                if(up>0&&up-d.y<=.18&&GameAccess.clear(level(),this,box.move(d.x,up,d.z)))
                    d=new Vec3(d.x,up,d.z);
                else {
                    Vec3 exit=levelStride?clearPlacement(box,d,steps):null;
                    if(exit!=null){d=exit;placed=true;}
                    else d=Entity.collideBoundingBox(this,d,box,level(),List.of());
                }
                x=x0+d.x*steps;y=getY()+d.y*steps;z=z0+d.z*steps;
            }
        }
        super.lerpPositionAndRotationStep(steps,x,y,z,yaw,pitch);
        if(placed){
            // Do not blend rendered frames back into the new stone.
            xo=xOld=getX();zo=zOld=getZ();clientStride=-5;
        }else if(levelStride){
            clientDX=getX()-x0;clientDZ=getZ()-z0;clientStride=tickCount;
        }else clientStride=-5;
    }
    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps){
        // A long server correction can cross several solid treads. Blending
        // through that stone would leave no space for a wrist or even a torso.
        if(level().isClientSide&&distanceToSqr(x,y,z)>36&&action()!=LEAP){
            moveTo(x,y,z,yaw,pitch);
            setOldPosAndRot();
            steps=0;
        }
        // A lag burst can deliver several motion samples in the same
        // client tick. Chasing an obsolete sample over three more ticks
        // would drag the body through the last turn. Catch up to a
        // confirmed destination inside one rendered tick in that case.
        if(level().isClientSide&&steps>0){
            double dx=x-lerpX,dy=y-lerpY,dz=z-lerpZ;
            if(packetTick==tickCount&&dx*dx+dy*dy+dz*dz>.01&&
                    distanceToSqr(x,y,z)>2.25&&action()==IDLE)steps=1;
            packetTick=tickCount;
        }
        // Two ticks between tracking packets. Preserve the loaded catch
        // instead of smoothing the next pull over the one before it.
        if(pullMark()!=0||distanceToSqr(x,y,z)<.03&&Math.abs(Mth.wrapDegrees(yaw-getYRot()))>35)
            steps=Math.min(steps,2);
        super.lerpTo(x,y,z,yaw,pitch,steps);
    }
    @Override public void travel(Vec3 input){
        if(level().isClientSide){calculateEntityAnimation(true);return;}
        Direction surface=edge==null?side():edge.face();
        // Keep the wall through the last unsupported fraction of a
        // crossing. Switching to upright on selection of the floor node
        // made the model stand on air before it reached the bank.
        if(surface==Direction.DOWN&&edge!=null&&side().getAxis().isHorizontal()&&edge.grade()==0&&
            GameAccess.clear(level(),this,getBoundingBox().move(0,-.04,0))&&
            sturdy(blockPosition().relative(side()),side().getOpposite()))surface=side();
        if(!isAlive()||isNoAi())intent=Vec3.ZERO;
        if(edge==null&&surface!=Direction.DOWN){
            var contact=blockPosition().relative(surface);
            if(!level().getBlockState(contact).isFaceSturdy(level(),contact,surface.getOpposite())||
                !GameAccess.clear(level(),this,getBoundingBox().deflate(.04,0,.04).move(0,-.035,0)))surface=Direction.DOWN;
        }
        if(jump==null&&surface==Direction.DOWN&&edge==null&&GameAccess.clear(level(),this,getBoundingBox().move(0,-.06,0))){
            falling=Math.max(-.72,falling-.08);intent=new Vec3(0,falling,0);
        }else falling=0;
        if(edge==null||jump!=null||block!=null||tickCount>lowerUntil+18)cancelEntry();
        if(entityData.get(RIM_INFO)>=0&&(!bracing()||surface!=Direction.DOWN||grade()!=0||
                (rimAge()<=LET_GO+STAGGER&&(!sturdy(rimBlock(rimLead()),rimDirection())||!sturdy(rimBlock(-rimLead()),Direction.UP)||
                intent.dot(Vec3.atLowerCornerOf(rimDirection().getNormal()))<-.001))))entityData.set(RIM_INFO,-1);
        fit(intent,surface);
        boolean surge=phase()==Phase.HUNT&&action()==IDLE&&visible&&tickCount<untilBound&&
            body()==LOOM&&entry()==0&&!bracing()&&grade()==0&&surface==Direction.DOWN&&
            intent.horizontalDistanceSqr()>.027&&position().distanceToSqr(lastKnown)>4.8*4.8;
        if(bounding()!=surge)entityData.set(BOUND,surge?1:0);
        if(!surge&&tickCount<untilBound)untilBound=0;
        if(jump!=null||action()==LAND)uprightAfter=tickCount+12;
        else if(lowPosture())uprightAfter=tickCount+(mantleAge()>=0?9:body()==LOW?44:23);
        else if(bracing())uprightAfter=Math.max(uprightAfter,tickCount+12);
        if(surface.getAxis().isHorizontal()){
            int pitch=intent.y>.01?1:intent.y<-.01?-1:
                mantleAge()>=0?1:intent.horizontalDistanceSqr()<.0001?aim():0;
            entityData.set(AIM,pitch);
        }else entityData.set(AIM,0);
        if(intent.lengthSqr()>0){
            Vec3 origin=position();
            Vec3 step=intent;
            if(Wading.blocked(level(),getBoundingBox().expandTowards(step).deflate(.001))){
                // The bounding rectangle of a diagonal can touch a liquid
                // corner even though both endpoints are dry. Centre on the
                // safe axis first, then resume the same route next tick.
                step=Vec3.ZERO;
                if(edge!=null&&jump==null&&intent.x!=0&&intent.z!=0){
                    Vec3 x=new Vec3(intent.x,0,0),z=new Vec3(0,0,intent.z);
                    if(space(getBoundingBox().expandTowards(x)))step=x;
                    else if(space(getBoundingBox().expandTowards(z)))step=z;
                }
            }
            if(step.lengthSqr()>0&&level().hasChunkAt(BlockPos.containing(origin.add(step)))){
                move(MoverType.SELF,step);
            }
            if(origin.distanceToSqr(position())<.00005){
                nextPullMark=0;
                if(++stalls>3){
                    if(edge!=null)obstructed();
                    stalls=0;unreachable++;if(unreachable>=3)nextChoice=0;
                }
            }else{
                stalls=0;
                if(jump==null&&surface==Direction.DOWN&&action()==IDLE){
                    double dx=getX()-origin.x,dz=getZ()-origin.z;
                    double d=Math.sqrt(dx*dx+dz*dz);
                    if(d>.001){
                        strideX=dx/d;strideZ=dz/d;strideTick=tickCount;
                    }
                }
            }
        }
        int mark=intent.lengthSqr()>0&&action()==IDLE&&!bracing()&&surface==Direction.DOWN?nextPullMark:0;
        // A route refresh can pause motion for a tick. Hold the loaded
        // limb at the same phase instead of starting a fresh catch.
        if(mark==0&&pullMark()!=0&&action()==IDLE&&!bracing()&&surface==Direction.DOWN&&
            tickCount-lastWalk<=3&&intent.lengthSqr()==0&&grade()==0&&
            (body()==LOW||body()==BENT)&&roof(blockPosition())!=0)mark=pullMark();
        if(mark!=pullMark())entityData.set(PULL_MARK,mark);
        resetFallDistance();setDeltaMovement(Vec3.ZERO);intent=Vec3.ZERO;
        setOnGround(surface==Direction.DOWN&&!GameAccess.clear(level(),this,getBoundingBox().move(0,-.04,0)));
    }
    private void stopMining(){
        if(block!=null){entityData.set(CONTACT,new org.joml.Vector3f());level().destroyBlockProgress(getId(),block,-1);block=null;barricade=null;strikes=0;}
    }
    public void remove(RemovalReason reason){if(biteTarget!=null)abortBite();stopMining();held=null;super.remove(reason);}
    private boolean breakable(ServerLevel l,BlockPos pos,BlockState state){
        if(prey!=null&&prey.isCreative())return false;
        if(!Vorax.BREAK.get()||!l.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)||!GameAccess.canGrief(l,this))return false;
        if(state.isAir()||state.is(Blocks.POINTED_DRIPSTONE)||state.hasBlockEntity()||!state.getFluidState().isEmpty()||state.getDestroySpeed(l,pos)<0||
            state.is(BlockTags.DRAGON_IMMUNE)||state.is(BlockTags.WITHER_IMMUNE)||!state.canEntityDestroy(l,pos,this))return false;
        var record=Encounter.of(l).plugs.get(pos);
        boolean door=state.getBlock() instanceof DoorBlock&&!state.getValue(DoorBlock.OPEN);
        return door||record!=null&&record.block().getBlock()==state.getBlock();
    }
    // Reuse the existing collision ray and failed route count. A long
    // barricade gets one reaction, never a scream at every strike or cell.
    private boolean frustrated(){
        if(tickCount<nextRage){nextRage=tickCount+180;return false;}
        nextRage=tickCount+180;
        loudBreach=phase()==Phase.HUNT&&hasSeen&&random.nextInt(4)==0;
        if(!loudBreach||action()!=IDLE)return false;
        blockedUntil=tickCount+18;
        nextSense=Math.max(nextSense,blockedUntil+24);
        // A breakable obstruction gets a warning snarl. Save the full
        // scream and the wide jaw for the far face of the opening.
        vocal(SNARL);
        frustrations++;
        return true;
    }
    private BlockPos bypass;
    private long checkedOpening;

    // A ray can hit a plug even when the next column has room for a crawl.
    // Require a complete short route to the far side, using only physical
    // terrain and the last piece of evidence. Never route to an unseen player.
    private boolean goAround(ServerLevel l,BlockPos pos,Direction through){
        if(!through.getAxis().isHorizontal())return false;
        var map=new Surface(l);
        if(tickCount<retryAt&&failedCell!=null)map.avoid(failedFrom,failedCell);
        var far=map.feetCell(pos.relative(through));
        if(!map.floor(far)){
            if(map.floor(far.above()))far=far.above();
            else if(map.open(far)&&map.floor(far.below()))far=far.below();
            else {
                // A staggered or double barrier may cover the first landing.
                var clue=map.feetCell(BlockPos.containing(lastKnown));
                if(clue.distManhattan(pos)>6||!map.floor(clue)||
                   clue.subtract(pos).get(through.getAxis())*through.getAxisDirection().getStep()<=0)return false;
                far=clue;
            }
        }
        // Spend the last wind-up's normal search on the walls and overhead
        // supports. This replaces a repeat query, never delays the fourth blow.
        boolean overhead=strikes==BLOWS-1&&pos.equals(block)&&nextHit-tickCount==DRAW;
        var route=map.find(blockPosition(),side(),far,overhead,Math.min(overhead?92:56,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().isEmpty()||route.steps().size()>(overhead?15:12)||
           route.cost()>(overhead?24:16))return false;
        stopMining();
        if(action()==POUND)act(IDLE,0);
        clearPath();
        obstacle=ambush=exit=null;cling=false;unreachable=0;
        path=route.steps();goal=planned=bypass=far;connected=true;
        nextPlan=tickCount+(overhead?66:5);
        return true;
    }
    private boolean mine(ServerLevel l){
        if(!Vorax.BREAK.get()||goal==null||connected&&edge!=null)return false;
        Vec3 from=position().add(0,.43,0),to=Vec3.atCenterOf(goal);
        if(from.distanceToSqr(to)<.04)return false;
        var hit=l.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        if(hit.getType()!=HitResult.Type.BLOCK||hit.getLocation().distanceTo(from)>1.23)return false;
        var pos=hit.getBlockPos();var state=l.getBlockState(pos);
        if(!breakable(l,pos,state))return false;
        boolean starting=!pos.equals(block)||state!=barricade;
        // Check once before committing, then only if a nearby edit has
        // changed the opening while the hands are winding up.
        var trail=Encounter.of(l).trails.get(prey.getUUID());
        var edit=trail==null?null:trail.edits.peekLast();
        // Re-evaluate between blows too. Water can recede and another
        // player or a piston can open a way without leaving a prey trace.
        if(starting||strikes>0&&nextHit-tickCount==DRAW||
           edit!=null&&edit.time()>checkedOpening&&edit.pos().distSqr(pos)<=25){
            checkedOpening=l.getGameTime();
            if(goAround(l,pos,hit.getDirection().getOpposite()))return false;
        }
        if(starting){
            stopMining();openedUntil=breachSettle=0;
            block=pos.immutable();barricade=state;nextHit=tickCount+17;clearPath();
            Vec3 plane=hit.getLocation(),center=Vec3.atCenterOf(pos);
            Direction.Axis axis=hit.getDirection().getAxis();
            Vec3 offset=new Vec3(axis==Direction.Axis.X?plane.x:center.x,
                axis==Direction.Axis.Y?plane.y:center.y,axis==Direction.Axis.Z?plane.z:center.z).subtract(position());
            entityData.set(PLUG,block);
            entityData.set(CONTACT,offset.toVector3f());
            if(frustrated())nextHit+=18;
        }
        face(Vec3.atCenterOf(pos));
        if(nextHit-tickCount==DRAW){
            entityData.set(STRIKE_TICK,(int)l.getGameTime()+DRAW);
            act(POUND,20);
        }
        if(tickCount>=nextHit){
            if(!GameAccess.mayBreak(this,pos,state)){stopMining();return false;}
            nextHit=tickCount+BEAT;strikes++;
            var v=hit.getLocation();
            // Carry the impulse through the face. The last heard clue
            // can be the barricade itself, so use the entry face of the
            // physical hit rather than the current tracking waypoint.
            Direction out=hit.getDirection().getOpposite();
            l.broadcastEntityEvent(this,(byte)(CHIP-6*(strikes-1)-out.get3DDataValue()));
            l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,state),v.x,v.y,v.z,5+strikes,.19,.18,.19,.10);
            if(!isSilent()){
                boolean last=strikes==BLOWS;
                var boom=GameAccess.impact(last);
                l.playSound(null,v.x,v.y,v.z,boom,SoundSource.HOSTILE,last?2.95f:2.24f,.87f-.046f*strikes);
                if(!last)l.playSound(null,v.x,v.y,v.z,state.getSoundType(l,pos,this).getBreakSound(),
                    SoundSource.HOSTILE,.68f+.14f*strikes,.72f);
            }
            if(strikes==BLOWS){
                stopMining();
                if(l.getBlockState(pos)==state&&l.destroyBlock(pos,true,this)){
                    Encounter.of(l).plugs.remove(pos);breachUntil=tickCount+26;listen(l);
                    // Replacing the plug or breaking another one supersedes this lip.
                    if(out.getAxis().isHorizontal()){
                        breachOut=out;openedUntil=tickCount+140;breachSettle=0;
                        ambush=null;cling=false;nextCry=Math.max(nextCry,tickCount+35);
                    }
                }
                clearPath();
            }else l.destroyBlockProgress(getId(),block,(10*strikes-1)/(BLOWS-1));
        }
        return true;
    }
    private boolean lowPosture(){
        return body()==LOW||body()==BENT||side()!=Direction.DOWN;
    }
    private boolean upright(){
        return !lowPosture()&&!bracing()&&entry()==0&&tickCount>=uprightAfter;
    }
    private boolean windBite(){
        if(!upright())return false;
        if(!valid(prey)||prey.position().subtract(position()).horizontalDistance()<BUFFER-.01||!see(prey)||Wading.swimming(prey)||Impact.busy(prey)||getTarget()!=prey||
            side()!=Direction.DOWN||Math.abs(prey.getY()-getY())>.38||
            !space(SIZE[TALL].makeBoundingBox(position())))return false;
        biteStart=tickCount;biteTarget=prey;clamped=false;
        entityData.set(ARM,random.nextBoolean()?1:-1);
        nextBite=tickCount+360;closeTicks=0;clearPath();cling=false;
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+CHOMP);
        act(BITE,CHOMP+9);attackAt=tickCount+CHOMP+34;
        face(prey.position());vocal(GROWL);return true;
    }
    private void abortBite(){
        lastGrip=null;
        if(clamped&&biteTarget!=null&&biteTarget.isAlive()){
            var effect=biteTarget.getEffect(Vorax.stun());
            if(effect!=null&&!effect.isAmbient()&&effect.getDuration()<=CHOMP-CLASP+2)biteTarget.removeEffect(Vorax.stun());
        }
        biteTarget=null;clamped=false;act(IDLE,0);closeTicks=0;attackAt=tickCount+26;
        lookAtPrey(false);
    }
    private void bite(){
        ServerPlayer p=biteTarget;
        int t=tickCount-biteStart;
        if(!valid(p)||p.isCreative()||p!=prey||p.isPassenger()||Wading.swimming(p)||getTarget()!=p||!see(p)||
            (!clamped&&(distanceToSqr(p)>2.04*2.04||Impact.busy(p)))||
            (clamped&&p.position().distanceToSqr(lastGrip)>1.44)){
            abortBite();return;
        }
        lookAtPrey(true);
        if(t<CLASP){face(p.position());if(stable())makeRoom();return;}
        if(!clamped&&p.position().subtract(position()).horizontalDistance()<BUFFER-.01){abortBite();return;}
        if(!clamped){
            gripStart=p.position();
            forward=gripStart.subtract(position()).multiply(1,0,1).normalize();
            if(forward.lengthSqr()<.5){abortBite();return;}
            lastGrip=gripStart;
            biteHeight=0;
            // Keep the player outside the snout while lifting. Reserve the
            // full swept volume, including the final draw into the mouth.
            gripEnd=position().add(forward.scale(1.16));
            for(double y:new double[]{1.41,1.14,.91,.68}){
                Vec3 apex=position().add(forward.scale(GRASP)).add(0,y,0);
                if(space(p.getBoundingBox().expandTowards(apex.subtract(gripStart))
                    .minmax(p.getBoundingBox().move(gripEnd.add(0,y,0).subtract(gripStart))))){
                    biteHeight=y;break;
                }
            }
            if(biteHeight==0){abortBite();return;}
            if(Vorax.FOCUS.get()>0)entityData.set(CAPTIVE,p.getId());
            clamped=true;Impact.stun(p,CHOMP-CLASP+2);vocal(SNATCH);
        }
        face(position().add(forward));
        double thrust=smooth((t-CRUSH)/4.);
        double y=Mth.lerp(hoist(t),gripStart.y,getY()+biteHeight);
        Vec3 target=gripEnd.add(forward.scale((GRASP-1.16)*(1-thrust)));
        Vec3 to=gripStart.lerp(target,smooth((t-CLASP)/8.)).with(Direction.Axis.Y,y);
        if(!space(p.getBoundingBox().expandTowards(to.subtract(p.position())))){abortBite();return;}
        lastGrip=to;
        carry(p,to);
        if(t<CHOMP)return;
        entityData.set(CAPTIVE,-1);
        biteTarget=null;lastGrip=null;clamped=false;lookAtPrey(false);
        // A completed execution has one death, without a normal swipe, a
        // secondary impact roll, or a held status carrying into respawn.
        p.removeEffect(Vorax.stun());
        p.setHealth(0);
        Impact.consumeHead(p);
        p.die(damageSources().mobAttack(this));
        ServerPlayer victim=notifyHeadBite(p);
        if(!isSilent())level().playSound(victim,p.getX(),p.getEyeY(),p.getZ(),Vorax.BITE.get(),SoundSource.HOSTILE,2.65f,.74f);
        setTarget(null);
    }
    static boolean wounded(float health,float maximum){
        return health>0&&health<=maximum*.30f;
    }
    private void attack(){
        if(lowPosture()){
            if(entry()!=0||bracing())return;
            // Jaws only while folded or gripping a wall. This is a normal hit.
            setAim(SNAP);hitAt=tickCount+BITE_CONTACT;
            entityData.set(STRIKE_TICK,(int)level().getGameTime()+BITE_CONTACT);
            act(SNAP,SNAP_TIME);attackAt=tickCount+SNAP_TIME;
            return;
        }
        if(!upright())return;
        if(prey.isCreative()){beginStrike(selectStrike());return;}
        if(wounded(prey.getHealth(),prey.getMaxHealth())){
            // One coin flip at contact, never per frame. No second roll
            // if a wall, invulnerability or a dodge blocks that choice.
            if(tickCount>=nextGrab&&Vorax.GRABS.get()>0&&side()==Direction.DOWN&&
               !Impact.busy(prey)&&!prey.isPassenger()&&!Wading.swimming(prey)){
                nextGrab=tickCount+190;
                if(random.nextBoolean()?windBite():lift(random.nextInt(Impact.Style.values().length)))return;
            }
            beginStrike(selectStrike());return;
        }
        if(closeTicks>=CLOSE_TICKS&&tickCount>=nextBite&&random.nextInt(100)<7&&windBite())return;
        if(tickCount>=nextGrab&&side()==Direction.DOWN&&random.nextInt(100)<Vorax.GRABS.get()&&!Impact.busy(prey)&&lift(random.nextInt(Impact.Style.values().length))){
            nextGrab=tickCount+190;return;
        }
        beginStrike(selectStrike());
    }

    private int selectStrike(){
        // Sweep a guard aside with a full cross-body rake. The quicker
        // scratch also stays in the mix when a caver stands their ground.
        boolean planted=stationary>=7||prey.isBlocking();
        if(prey.isBlocking()&&lastStrike!=RAKE)return RAKE;
        if(!planted&&lastStrike!=REEL&&recedingSpeed()>.18)return REEL;
        int rake=lastStrike==RAKE?0:planted?5:2;
        int bite=lastStrike==MAUL?0:planted?4:2;
        int hook=lastStrike==REEL?0:planted?2:4;
        int swipe=lastStrike==SWIPE?0:4;
        int pick=random.nextInt(rake+bite+hook+swipe);
        if(pick<rake)return RAKE;
        if(pick<rake+bite)return MAUL;
        return pick<rake+bite+hook?REEL:SWIPE;
    }
    private double recedingSpeed(){
        return habits.recedingSpeed(tickCount,position());
    }
    private void beginStrike(int move){
        lastStrike=move;
        // Hooks, bites and throws have their own lead hand. They must
        // never advance or reset the alternating claw pair.
        if(move==SWIPE||move==RAKE){
            lastClaw=lastClaw!=0?-lastClaw:random.nextBoolean()?1:-1;
            entityData.set(ARM,lastClaw);
        }else entityData.set(ARM,-swingSide());
        setAim(move);
        int draw=windup(move),duration=draw+recovery(move);
        hitAt=tickCount+draw;
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+draw);
        // Recovery already includes the plant for the next blow.
        act(move,duration);attackAt=tickCount+duration;
        vocal(switch(move){case RAKE->ANGER;case REEL->SNARL;case MAUL->SNATCH;default->GROWL;});
    }
    private void setAim(int move){
        ledgeStrike=false;strikeTarget=prey;exhibition=prey.isCreative();
        commitment=lastStrikeSample=prey.position();
        if(move==REEL){
            // Carry some of the run into a hook against a receding player.
            // Choose the stride once from nine observed ticks. A late dodge
            // cannot buy extra steps, range, or a new direction at impact.
            hookPace=Mth.clamp(recedingSpeed()+.04,.26,.345);
            stepLeft=hookPace*(windup(REEL)-2);
        }else stepLeft=switch(move){case RAKE->.64;case SNAP->1.52;default->1.64;};
    }
    // Pay for each step out of one stride. Lead a steady runner briefly,
    // then commit the shoulders. Breaking sight never updates the aim.
    private void followStrike(ServerPlayer p,int move){
        int left=hitAt-tickCount;
        int plant=switch(move){case RAKE->5;case MAUL->4;default->3;};
        Vec3 here=p.position();
        if(left>plant){
            Vec3 drift=here.subtract(lastStrikeSample).multiply(1,0,1);
            commitment=drift.lengthSqr()<=.36*.36&&move!=RAKE?
                here.add(drift.scale(Math.min(left-1,2))):here;
            lastStrikeSample=here;
        }
        face(commitment);
        if(!stable())return;
        double spare=here.subtract(position()).horizontalDistance()-BUFFER;
        if(spare<0){
            if(!ledgeStrike||spare<1.2-BUFFER)makeRoom();
            return;
        }
        if(ledgeStrike||stepLeft<=0||left<=1||move==RAKE&&left<=plant)return;
        Vec3 toward=commitment.subtract(position()).multiply(1,0,1);
        double pace=switch(move){case RAKE->.13;case SNAP->.16;case MAUL->.22;case REEL->hookPace;default->.26;};
        double step=Math.min(Math.min(spare,toward.length()-BUFFER),Math.min(stepLeft,pace));
        if(step>.002&&groundedStep(toward.normalize().scale(step)))stepLeft-=step;
    }
    private boolean inReach(ServerPlayer p,double reach){
        // Hands can graze the near edge of a moving body. A change in
        // elevation still costs reach and the actual contact ray must clear.
        AABB box=p.getBoundingBox();
        double dx=getX()-Mth.clamp(getX(),box.minX,box.maxX);
        double dz=getZ()-Mth.clamp(getZ(),box.minZ,box.maxZ);
        double dy=getY()-p.getY();
        return dx*dx+dy*dy+dz*dz<=reach*reach;
    }
    private void advanceStrike(){
        if(!upright()){act(IDLE,0);strikeTarget=null;return;}
        boolean sight=valid(prey)&&see(prey);
        lookAtPrey(sight);
        if(!sight||Wading.swimming(prey))closeTicks=0;
        else if(getTarget()==prey&&distanceToSqr(prey)<1.98*1.98)closeTicks=Math.min(CLOSE_TICKS,closeTicks+1);
        else closeTicks=0;
        ServerPlayer p=strikeTarget;
        if(p==null)return;
        int move=action();
        boolean exposed=sight&&p==prey&&engaged(p)&&!Wading.swimming(p);
        if(tickCount<hitAt){
            if(exposed)followStrike(p,move);
            else face(commitment);
            return;
        }
        strikeTarget=null; // Spend the attempt, including misses, exactly once.
        if(!exposed||exhibition||p.isCreative())return;
        double reach=move==REEL?2.58:move==RAKE?2.22:2.04;
        double radius=move==RAKE?.91:move==MAUL?1.03:1.42;
        Vec3 aim=ledgeStrike?highContact(p):
            p.position().add(0,Math.min(p.getEyeHeight(),move==REEL?.78:1.34),0);
        if(aim==null||p.position().subtract(commitment).horizontalDistanceSqr()>radius*radius||
            getViewVector(1).dot(p.position().subtract(position()).normalize())<-.05)return;
        if(!ledgeStrike&&(!inReach(p,reach)||
            !Encounter.clear(level(),getEyePosition(),aim,this)))return;
        if(move==SWIPE){doHurtTarget(p);return;}
        DamageSource source=damageSources().mobAttack(this);
        boolean shield=move==RAKE&&p.isBlocking()&&p.isDamageSourceBlocked(source);
        float power=(float)getAttributeValue(Attributes.ATTACK_DAMAGE);
        boolean landed=p.hurt(source,power*(move==RAKE?1.5f:move==MAUL?1.28f:1));
        if(shield&&p.isBlocking())GameAccess.disableShield(p);
        if(!landed&&!shield)return;
        if(!isSilent())level().playSound(null,aim.x,aim.y,aim.z,
            move==MAUL?Vorax.BITE.get():Vorax.CRACK.get(),
            SoundSource.HOSTILE,1.94f,move==REEL?1.06f:move==SWIPE?.95f:.79f);
        if(!landed||!p.isAlive())return;
        Vec3 away=p.position().subtract(position()).multiply(1,0,1);
        if(move==REEL){
            // Pull short of our own collider. A successful hook sets up the
            // next strike, but never teleports the player or locks movement.
            double pull=Mth.clamp((away.length()-BUFFER)*.32,0,.42)*(1-.6*p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
            if(pull>0){
                p.setDeltaMovement(away.normalize().scale(-pull).add(0,.135,0));
                p.hurtMarked=true;
            }
        }else if(move==MAUL){
            p.knockback(1.24,-swingSide()*away.z,swingSide()*away.x);
            p.hurtMarked=true;
        }else{
            // Carry the shield-breaking scratch across the body.
            p.knockback(.9,-away.x+.72*swingSide()*away.z,-away.z-.72*swingSide()*away.x);
            p.hurtMarked=true;
        }
    }
    private boolean lift(int roll){
        if(!upright())return false;
        Vec3 d=prey.position().subtract(position()).multiply(1,0,1).normalize();
        if(prey.position().subtract(position()).horizontalDistance()<BUFFER-.01||d.lengthSqr()<.5||Math.abs(prey.getY()-getY())>.5||!space(SIZE[TALL].makeBoundingBox(position())))return false;
        gripStart=prey.position();forward=d;
        // Extend the grasp away from the snout before the body rises.
        // Decline the pickup rather than shorten it against a wall.
        Vec3 base=position().add(d.scale(GRASP));
        if(!see(prey))return false;
        choice=null;
        for(double rise:new double[]{1.10,.82}){
            gripEnd=base.add(0,rise,0);
            if(!space(prey.getBoundingBox().expandTowards(gripEnd.subtract(gripStart))))continue;
            choice=Impact.choose(prey,gripEnd,d,roll);
            if(choice!=null)break;
        }
        if(choice==null)return false;
        int sign=switch(choice.style()){
            case RIGHT->-1;case LEFT->1;default->random.nextBoolean()?1:-1;
        };
        entityData.set(ARM,sign);cast(choice.velocity());
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+LIFT);
        held=prey;heldTicks=0;act(HOLD,LIFT+1);Impact.stun(prey,LIFT+1);
        entityData.set(CAPTIVE,random.nextInt(100)<Vorax.FOCUS.get()?prey.getId():-1);
        face(prey.position());lookAtPrey(true);
        vocal(SNARL);return true;
    }
    private static void carry(ServerPlayer p,Vec3 to){
        // Send only a position correction. Relative rotations with the current
        // server angles encode *zero* mouse movement on the wire.
        p.resetFallDistance();p.setDeltaMovement(Vec3.ZERO);
        p.connection.teleport(to.x,to.y,to.z,p.getYRot(),p.getXRot(),RelativeMovement.ROTATION);
    }
    private void letGo(){
        // Only clear the short hold effect installed by this grab.
        var stun=held.getEffect(Vorax.stun());
        if(stun!=null&&!stun.isAmbient()&&stun.getDuration()<=LIFT+1)held.removeEffect(Vorax.stun());
        lookAtPrey(false);held=null;choice=null;act(IDLE,0);attackAt=tickCount+18;
    }
    static double windBack(double t){
        return smooth((t-21)/6.)*smooth((LIFT-t)/4.);
    }
    private void hold(){
        if(!valid(held)||held.isCreative()||Impact.downed(held)||held.isPassenger()||Wading.swimming(held)||distanceToSqr(held)>12||!see(held)){
            letGo();return;
        }
        heldTicks++;
        face(position().add(forward));
        // Plant, wrench the victim off their feet, then go still for a
        // moment. The backswing travels opposite the selected throw.
        double progress=smooth((heldTicks-5)/12.);
        Vec3 p=gripStart.lerp(gripEnd,smooth((heldTicks-1)/7.))
            .with(Direction.Axis.Y,Mth.lerp(progress,gripStart.y,gripEnd.y));
        double load=windBack(heldTicks);
        if(load>0){
            Vec3 aim=choice.velocity().multiply(1,0,1).normalize();
            Vec3 drawn=p.subtract(aim.scale(.148*load)).add(0,-.156*load,0);
            if(space(held.getBoundingBox().expandTowards(drawn.subtract(held.position()))))p=drawn;
        }
        if(!space(held.getBoundingBox().expandTowards(p.subtract(held.position())))){
            letGo();return;
        }
        carry(held,p);
        if(heldTicks<LIFT)return;
        var released=Impact.release(this,held,choice,forward);
        if(released==null){letGo();return;}
        cast(released.velocity());act(RELEASE,16);vocal(THROW);
        thrown=held.getUUID();spareUntil=tickCount+160;
        held=null;choice=null;closeTicks=hits=0;
        // Turn during the follow-through, then move as the arms recover.
        // If alone, pursue immediately but allow the victim to get up.
        scan((ServerLevel)level());
        attackAt=tickCount+(prey.getUUID().equals(thrown)?48:16);
    }
}
