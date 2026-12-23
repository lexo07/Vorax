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
import net.neoforged.neoforge.event.EventHooks;

public final class Hunter extends Monster {
    public enum Phase { STALK, ROAR, HUNT, BANK, FLEE, STANDOFF, RETREAT }
    public static final int TALL=0,BENT=1,LOW=2,LOOM=3;
    public static final int IDLE=0,SWIPE=1,POUND=2,HOLD=3,RELEASE=4,SNIFF=5,LISTEN=6,ROARING=7;
    public static final int COIL=8,LEAP=9,LAND=10,BITE=11,SNAP=12,FEED=13;
    public static final int HAMMER=14,REEL=15,MAUL=16;
    static boolean isStrike(int move){return move==SWIPE||move==HAMMER||move==REEL||move==MAUL;}
    static int windup(int move){
        return switch(move){case HAMMER->18;case REEL->10;case MAUL->14;default->STRIKE;};
    }
    static int recovery(int move){
        return switch(move){case HAMMER->20;case REEL->12;case MAUL->16;default->SWING-STRIKE;};
    }
    static final int TAKE=39, CHEW=22, RELEASE_MEAL=69;
    private Forage roaming;
    void beginRoam(){roaming=new Forage(this);lookAtPrey(false);}
    private boolean closing,detourConsidered;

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
        return b.isFaceSturdy(level(),pos,out)&&b.getFluidState().isEmpty();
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
        voiceBusy=tickCount+duration;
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
    static final int BREATH_TICKS=16, STRIKE=11, SWING=24, LIFT=25, SLAM_LIFT=39;
    static final int BLOWS=4, BEAT=21, DRAW=12, COIL_TIME=10;
    static final EntityDataAccessor<org.joml.Vector3f> CAST=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.VECTOR3);
    private Impact.Cast choice;
    private int nextCry,shoutingUntil,lowerUntil,entryDepth,heldFor;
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
    private double stepLeft;
    private boolean exhibition;
    private int stationary,lastStrike;
    int captive(){return entityData.get(CAPTIVE);}
    private int hitAt,lastWalk=-20;
    private double momentum;
    int cue,sequence,hurtSequence;
    private void vocal(int sound){
        if(tickCount<breachVoiceUntil&&(sound==GROWL||sound==CHASE))return;
        if(tickCount<shoutingUntil&&(sound==GROWL||sound==CHASE||sound==SNIFF_CUE))return;
        int length=switch(sound){
            case CHASE->140;
            case ROAR_CUE->76;
            case SCREAM->91;
            case BREACH_CUE->128;
            case SHRIEK->57;
            default->0;
        };
        if(length>0){
            shoutingUntil=tickCount+length;
            nextCry=shoutingUntil+3+random.nextInt(8);
        }
        if(sound==BREACH_CUE)voiceBusy=breachVoiceUntil=tickCount+128;
        else if(sound==CHASE||sound==SCREAM||sound==ROAR_CUE||sound==SHRIEK||sound==ANGER)
            voiceBusy=tickCount+110;
        else voiceBusy=tickCount+36;
        voiceBusy=Math.max(voiceBusy,shoutingUntil);
        if(!isSilent())level().broadcastEntityEvent(this,(byte)(-90-sound));
    }
    @Override public void handleEntityEvent(byte event){
        if(event==-90-HURT_CUE){hurtSequence++;return;}
        if(event<=-91&&event>-90-HURT_CUE){cue=-90-event;sequence++;return;}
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
    private static final EntityDataAccessor<Integer> PEEK=data();
    private static final EntityDataAccessor<BlockPos> GRIP_BLOCK=SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.BLOCK_POS);
    private Corner corner;
    private BlockPos lastCorner;
    private int nextCover,exposeAt,coverUntil,withdrawUntil,uprightAfter;
    public static final int BITE_CONTACT=12, SNAP_TIME=25;
    public int peekSide(){return Integer.signum(entityData.get(PEEK));}
    private static final int WRAP=8;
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
        entityData.set(PEEK,corner.side()*((1+front.ordinal())|(wrap?WRAP:0)));
    }
    private boolean waitingForSight;
    // Watch time counts down only while stalking. A stare cannot restart it.
    private int eyeTicks,lookAway,stareFor,nextStare,stares,creepUntil,orbit;
    // Radii of the tall hunter and player total .79. Reserve the next
    // block for a visible wind-up and the full length of the extended arm.
    static final EntityDataAccessor<Integer> FANG_TIME=data(),BOUND=data();
    static final int BREACH_CUE=16,HURT_CUE=17,BREACH_HOLD=64;
    static final double STARE_RANGE=6.0, RUN_SPEED=.433, BOUND_SPEED=.555;
    private int nextBound, untilBound, breachVoiceUntil;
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
        if(!opening()||action()!=IDLE||block!=null||prey.isInWater()||phase()!=Phase.HUNT)return false;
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
    private boolean provoked,feinted,bluff;
    private int openingTicks,openingDelay,observing,attackerUntil;
    private boolean retreatFromCombat;
    private Vec3 retreatStart;
    private double hideGap;
    private UUID savedPrey;
    private long heardAt=-1,scentAt=-1;
    private Vec3 attention;
    static EntityDataAccessor<Integer> data(){return SynchedEntityData.defineId(Hunter.class,EntityDataSerializers.INT);}
    private static final EntityDimensions[] SIZE={
        EntityDimensions.scalable(.90f,2.94f).withEyeHeight(2.44f),
        EntityDimensions.scalable(.76f,1.79f).withEyeHeight(1.48f),
        EntityDimensions.scalable(.76f,.82f).withEyeHeight(.49f),
        EntityDimensions.scalable(.98f,3.95f).withEyeHeight(3.42f)};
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
    protected void defineSynchedData(SynchedEntityData.Builder b){
        super.defineSynchedData(b);
        b.define(FANG_TIME,0);b.define(BOUND,0);b.define(PULL_MARK,0);
        b.define(GRIP_BLOCK,BlockPos.ZERO);b.define(PEEK,0);b.define(RIM_TIME,0);b.define(RIM_INFO,-1);b.define(RIM,BlockPos.ZERO);
        b.define(PLUG,BlockPos.ZERO);b.define(CONTACT,new org.joml.Vector3f());b.define(STRIKE_TICK,0);b.define(ENTRY,0);b.define(ENTRY_TIME,0);b.define(CAST,new org.joml.Vector3f());
        b.define(BODY,TALL);b.define(SIDE,0);b.define(MOOD,0);b.define(ACT,0);b.define(HANDS,0);b.define(AIM,0);
        b.define(EAR,1);b.define(GAZE,-1);b.define(GRADE,0);b.define(CAPTIVE,-1);b.define(ARM,-1);
    }
    // Pose metadata can arrive before the position packet has finished
    // blending. Keep the lower pose until the standing box clears the rim.
    // The server's posture and collision dimensions remain authoritative.
    private int previousPose;
    private int reportedPose(){int posture=entityData.get(BODY);return posture==4?LOOM:posture;}
    public int body(){return previousPose!=0?previousPose-1:reportedPose();}
    private boolean roomForPose(int posture){
        return level().noBlockCollision(this,SIZE[posture].makeBoundingBox(position()).deflate(.0005));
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
                if(SIZE[pose].height()>getBbHeight()&&!roomForPose(pose)){
                    for(int i=0;i<SIZE.length;i++)
                        if(Math.abs(SIZE[i].height()-getBbHeight())<.001){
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
        // Leave space for the whole clip at the lowest pitch. Fire, poison
        // and other repeated environmental hits get a longer quiet interval.
        if(!isSilent()&&tickCount-lastInjury>=(source.getEntity()==null?24:9)){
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
    protected SoundEvent getDeathSound(){return Vorax.DEATH.get();}
    protected void playStepSound(BlockPos p,BlockState b){}
    @Override protected MovementEmission getMovementEmission(){return MovementEmission.EVENTS;}
    public void checkDespawn(){if(level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL)discard();}
    public void addAdditionalSaveData(CompoundTag tag){
        super.addAdditionalSaveData(tag);tag.putBoolean("EncounterSpawn",encounterSpawn);tag.putInt("MawAge",tickCount);tag.putInt("MawPhase",phase().ordinal());
        tag.putInt("MawTime",phaseAge);tag.putInt("Watch",watchFor);tag.putInt("Observed",observing);
        tag.putInt("Orbit",orbit);tag.putBoolean("Feinted",feinted);tag.putInt("Stares",stares);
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
    // Keep observations private to this encounter and separated by quarry.
    // Only the last few active players need a record. None is serialized.
    private final LinkedHashMap<UUID,PursuitMemory> memories=new LinkedHashMap<>();
    private PursuitMemory habits=new PursuitMemory();
    private BlockPos lead,flank;
    private int leadUntil,flankUntil,freezeAt,glimpseAt,nextSlip;
    // A second quick check can catch it moving while a full stare is
    // still on cooldown. It waits for the turn, then changes sides.
    private boolean caughtAgain(boolean caught,double gap){
        if(!visible||corner!=null||!habits.watchful()||!stable()||gap<11||gap>22||
           tickCount>=nextStare||tickCount<nextSlip||prey.isInWater()){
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
        habits.nextStare=nextStare;
        habits.window=watchFor;
        var key=player.getUUID();
        var selected=memories.remove(key);
        if(selected==null||tickCount-selected.lastActive>20*Vorax.MEMORY.get()){
            selected=new PursuitMemory();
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
            boolean cover=!Encounter.clear(level(),eyes,prey.getEyePosition(),this);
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
        if(roaming!=null)endRoam();
        if(phase()==Phase.STANDOFF||phase()==Phase.RETREAT)stage(Phase.STALK);
        tuckAway();lastCorner=null;nextCover=0;
        openingTicks=observing=attackerUntil=0;
        eyeTicks=lookAway=creepUntil=hits=0;provoked=false;orbit=random.nextBoolean()?1:-1;
        closeTicks=stationary=lastStrike=0;anchor=null;prey=p;savedPrey=null;hasSeen=false;selectMemory(p,false);
        // Stalking is private. Register aggression with other mods only on pursuit.
        visible=see(p);lookAtPrey(visible);
        if(phase()==Phase.HUNT||phase()==Phase.BANK)setTarget(visible&&!waitingForSight?p:null);
        // The encounter points us at a patch of cave, not the hidden player's position.
        lastKnown=visible?p.position():Vec3.atBottomCenterOf(p.blockPosition().offset(random.nextInt(7)-3,0,random.nextInt(7)-3));
        drift=Vec3.ZERO;lost=0;noPrey=0;exit=null;nextLock=checkExit=breachUntil=openedUntil=0;
        nextChoice=nextPlan=unreachable=patience=dryTicks=0;goal=ambush=obstacle=null;
        nextRage=0;loudBreach=false;
        hasSeen=visible;closing=detourConsidered=false;lastEvidence=tickCount;clearPath();stopMining();
        heardAt=scentAt=-1;attention=null;nextSense=tickCount+26;
        if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
    }
    private boolean leavingCombat;
    private void stage(Phase phase){
        if(phase()==phase)return;
        if(phase==Phase.FLEE)leavingCombat=phase()==Phase.HUNT||phase()==Phase.BANK||
            phase()==Phase.RETREAT&&retreatFromCombat;
        crossing=null;expectingLook=false;listenAcross=0;tailUntil=0;
        freezeAt=pauseUntil=glimpseUntil=0;forgetAim();shelter=null;pacingPick=false;
        if(phase!=Phase.HUNT)openedUntil=0;
        exit=null;checkExit=0;
        closing=false;
        if(roaming!=null)endRoam();
        if(phase!=Phase.STANDOFF)tuckAway();
        entityData.set(MOOD,phase.ordinal());phaseAge=0;nextChoice=nextPlan=styleUntil=0;
        goal=ambush=obstacle=null;clearPath();stopMining();cling=false;
        eyeTicks=lookAway=creepUntil=openingTicks=0;
        provoked=false;
        if(phase!=Phase.HUNT&&phase!=Phase.BANK&&getTarget()!=null)setTarget(null);
        if(phase==Phase.RETREAT)lookAtPrey(false);
        if(phase==Phase.ROAR)act(ROARING,21);
        else if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
        if(phase==Phase.ROAR){
            waitingForSight=false;
            // Most charges start on the long, ragged hunting call. Short
            // challenges hand off to it as soon as that recording finishes.
            vocal(switch(random.nextInt(5)){case 0->SCREAM;case 1->ROAR_CUE;default->CHASE;});
        }
        if(phase==Phase.FLEE){hiddenTicks=0;lookAtPrey(false);held=null;setTarget(null);}
        if(phase==Phase.HUNT){
            if(visible&&prey!=null&&getTarget()!=prey&&!waitingForSight&&see(prey))setTarget(prey);
            attackAt=Math.max(attackAt,tickCount+5);lost=0;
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
        boolean immediate=(p==prey&&tickCount<attackerUntil)||(p.isInvisible()?d<=4:
            p.isCrouching()?d<=(following?9*9:4*4)||alert>=(following?31:65):
            alert>=(following?12:p.isSprinting()?26:65)||
            d<=(following?60*60:p.isSprinting()?48*48:12*12));
        // HnS suspicion may stay at zero if the observer is looking away.
        // Give unhidden players time to cross an opening, but do not ignore
        // someone standing in it. Each player builds exposure independently.
        boolean exposed=!p.isInvisible()&&(!p.isCrouching()?d<=60*60:
            following&&d<=16*16&&alert>=20);
        int id=p.getId();
        if(!(immediate||exposed)||!sightLine(p)){
            exposure.remove(id);
            return false;
        }
        if(immediate)return true;
        Exposure e=exposure.computeIfAbsent(id,k->new Exposure());
        if(e.last<0||tickCount-e.last>15)e.first=tickCount;
        e.last=tickCount;
        return tickCount-e.first>=(p.isCrouching()?14:d<=16*16?2:d<=32*32?4:8);
    }
    private boolean sightLine(ServerPlayer p){
        Vec3 eyes=watchEyes(),chest=p.position().add(0,p.getEyeHeight()*.68,0);
        boolean peeking=corner!=null&&exposeAt>0;
        if(Encounter.clear(level(),eyes,p.getEyePosition(),this)||
            Encounter.clear(level(),eyes,chest,this))return true;
        if(!peeking&&(Encounter.clear(level(),eyes,p.position().add(0,.28,0),this)||
            getEyeHeight()>1.5&&Encounter.clear(level(),position().add(0,1.32,0),chest,this)))return true;
        // Check the gap at the bottom of a tunnel while tracking a known
        // quarry. A closed barricade still blocks every ray.
        if(!peeking&&p==prey&&getEyeHeight()>1&&side()==Direction.DOWN&&
           (hasSeen||heardAt>=0)&&distanceToSqr(p)<28*28&&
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
        if(sound==null||level().getGameTime()-sound.time()>(sound.digging()?48:32))return false;
        if(sound==lastProbe&&tickCount-probeTick<8&&blockPosition().equals(probeOrigin))return probeResult;
        lastProbe=sound;probeTick=tickCount;probeOrigin=blockPosition();
        return probeResult=Acoustics.reaches(this,sound);
    }
    private Encounter.Noise recent(Encounter.Trail trail,long after){
        if(trail==null)return null;
        Encounter.Noise a=trail.sound,b=trail.step;
        if(a==null||b!=null&&b.time()>a.time()){var tmp=a;a=b;b=tmp;}
        if(a!=null&&a.time()>after&&audible(a))return a;
        if(b!=null&&b.time()>after&&audible(b))return b;
        var work=trail.work;
        return work!=null&&work!=a&&work!=b&&work.time()>after&&audible(work)?work:null;
    }
    private void remember(Encounter.Noise sound){
        pauseUntil=glimpseUntil=0;
        habits.hear(sound.point(),sound.time());
        if(sound.digging()){
            habits.breakHeard(sound.time(),sound.point());
            habits.change(sound.time(),BlockPos.containing(sound.point()),false,position());
        }else if(sound.range()==Encounter.SPRINT_RANGE)habits.alarm(tickCount);
        else if(prey!=null){
            BlockPos pos=BlockPos.containing(sound.point());
            var plug=Encounter.of((ServerLevel)level()).plugs.get(pos);
            if(plug!=null&&plug.owner().equals(prey.getUUID())&&plug.expiry()==sound.time()+1000)
                habits.change(sound.time(),pos,true,position());
        }
        if(unreachable>0&&(sound.digging()||lastKnown.distanceToSqr(sound.point())>1)){
            unreachable=0;nextPlan=retryAt=0;
        }
        forgetAim();
        if(exit!=null){nextPlan=0;if(action()==LISTEN||action()==SNIFF)act(IDLE,0);}
        lastKnown=sound.point();drift=Vec3.ZERO;exit=null;checkExit=tickCount+20;
        heardAt=sound.time();lastEvidence=tickCount;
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
        Vec3 delta=sound.point().subtract(position());
        double yaw=Math.toRadians(getYRot());
        entityData.set(EAR,delta.x*Math.cos(yaw)+delta.z*Math.sin(yaw)<0?-1:1);
        // Follow the actual contact cell. Rounding a footfall into the wall
        // beside it is enough to lose a whole one-wide bend.
        attention=sound.point();
        if(!visible){
            remember(sound);
            if(phase()==Phase.HUNT){
                if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
                nextSense=tickCount+38;
                return true;
            }
        }
        act(LISTEN,26);nextSense=tickCount+74+random.nextInt(44);
        return true;
    }
    @Override public void tick(){
        super.tick();
        if(previousPose!=0&&roomForPose(reportedPose())){
            previousPose=0;refreshDimensions();
        }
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
        if(tickCount>=nextSense&&action()==IDLE){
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
        if(!exposure.isEmpty())exposure.values().removeIf(e->tickCount-e.last>15);
        choose(l,l.players());
    }
    private record Candidate(ServerPlayer player,Encounter.Noise sound,Vec3 point,
                             boolean wet,double minimum){}
    private void choose(ServerLevel l,List<ServerPlayer> candidates){
        if(candidates.size()==1&&candidates.getFirst()==prey&&valid(prey))return;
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
            boolean wet=seen&&player.isInWater();
            // Order by what was perceived. Using an unseen player's real
            // distance here would bias the choice through solid walls.
            double floor=position().distanceTo(clue)+(seen?0:9)+(wet?19:0);
            if(player==prey)floor+=Math.min(12,unreachable*2)-4;
            options.add(new Candidate(player,heard,clue,wet,floor));
        }
        if(options.size()>1&&options.stream().anyMatch(c->!c.player.isCreative()))
            options.removeIf(c->c.player.isCreative());
        if(options.isEmpty()||options.size()==1&&options.getFirst().player==prey)return;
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
                var route=map.find(blockPosition(),BlockPos.containing(c.point),false,64);
                score+=route.reached()?Math.max(0,route.cost()-position().distanceTo(c.point)):13;
                visited+=route.expanded();searches++;
            }
            if(score<best){best=score;pick=c;}
        }
        if(pick!=null&&pick.player!=prey){
            target(pick.player);
            if(!visible)listenFor(pick.sound);
        }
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
        stage(Phase.STALK);clearPath();stopMining();cancelEntry();setTarget(null);
        prey=null;savedPrey=null;lastKnown=null;goal=ambush=null;hasSeen=visible=waitingForSight=false;
        provoked=closing=cling=false;forgetAim();lookAtPrey(false);
        act(IDLE,0);phaseAge=noPrey=lost=watchFor=0;
    }
    protected void customServerAiStep(){
        ServerLevel l=(ServerLevel)level();
        intent=Vec3.ZERO;nextPullMark=0;phaseAge++;
        if(biteTarget!=null){bite();return;}
        if(phase()==Phase.HUNT&&valid(prey)&&getTarget()==prey&&held==null&&jump==null&&
            side()==Direction.DOWN&&!prey.isInWater()&&distanceToSqr(prey)<1.98*1.98&&
            action()!=RELEASE&&action()!=HOLD&&!isStrike(action())&&visible)
            closeTicks=Math.min(CLOSE_TICKS,closeTicks+1);
        else if(!isStrike(action())||prey==null||distanceToSqr(prey)>=1.98*1.98)closeTicks=0;
        if(jump!=null&&advanceLeap())return;
        if(tickCount<landAt){lookAtPrey(valid(prey)&&see(prey));return;}
        if(tickCount>=slopeUntil)entityData.set(GRADE,0);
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
            boolean clear=valid(victim)&&victim==prey&&engaged(victim)&&!victim.isInWater()&&see(victim);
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
        if(action()==RELEASE){lookAtPrey(valid(prey)&&see(prey));return;}
        restoreTrail(l);
        if(phase()==Phase.FLEE){
            if(phaseAge%8==0){
                if(phaseAge>=24){
                    if(!valid(prey))scan(l);
                    if(valid(prey)&&!prey.isInWater()){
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
            walk(.30);return;
        }
        if(tickCount<quietUntil)return;
        // Don't change victims while listening in cover unless the original one leaves.
        if(tickCount>=nextScan&&(phase()!=Phase.RETREAT||!valid(prey)))scan(l);
        if(!valid(prey)){
            if(!natural()&&prey==null&&savedPrey==null){
                patrol(l);
                return;
            }
            if(roaming!=null)endRoam();
            closeTicks=0;lookAtPrey(false);
            if(prey==null)phaseAge=0;
            if(noPrey==0){clearPath();stopMining();setTarget(null);}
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
            habits.observe(tickCount,prey.position(),prey.getLookAngle(),position());
            if(prey.isSprinting())habits.alarm(tickCount);
            obstacle=null;
            if(habits.turned(tickCount))forgetAim();
        }else if(lead!=null||flank!=null)forgetAim();
        // Track a patch of ground, not the velocity field of a remote player.
        // Small steps and turning in place still count as standing one's ground.
        if(!visible||phase()!=Phase.HUNT||prey.isInWater()||distanceToSqr(prey)>100){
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
                setTarget(prey);nextLock=tickCount+10;
            }
        }else{
            breachSettle=0;
            if(++lost>=12&&getTarget()!=null)setTarget(null);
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
        if(phase()==Phase.RETREAT){retreat(l,gap);return;}
        if(phase()==Phase.STANDOFF){standoff(gap);return;}
        if(phase()==Phase.STALK){stalk(l,gap);return;}
        if(phase()==Phase.ROAR){
            face(lastKnown);if(phaseAge>=21)stage(Phase.HUNT);return;
        }
        boolean swimming=prey.isInWater()&&level().containsAnyLiquid(prey.getBoundingBox().deflate(.001));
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
            !(followingRoute&&tickCount-lastEvidence<memory+100)){stage(Phase.FLEE);return;}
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
                !level().noBlockCollision(this,getBoundingBox().deflate(.18,0,.18).move(0,-drop-.06,0))){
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
        boolean searching=!visible&&lost>24&&tickCount-lastEvidence>24;
        walk(searching?(followingRoute&&gap>2.25?.32:.207):open?(gallop?BOUND_SPEED:RUN_SPEED):cling?.31:.365);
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
            !upright()||!stable()||p.isInWater())return null;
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
            level().noBlockCollision(this,feet.deflate(.22,0,.22).move(0,-.08,0))||
            level().containsAnyLiquid(feet.move(0,-.08,0)))return false;
        intent=move;
        return true;
    }
    private boolean springAtPrey(){
        if(!stable()||!upright()||!visible||tickCount<nextLeap||prey.isInWater()||
            !Encounter.clear(level(),getEyePosition(),prey.getEyePosition(),this))return false;
        Pounce plan=Pounce.spring(this,prey.position());
        if(plan==null)return false;
        stage(Phase.HUNT);
        if(getTarget()!=prey)return false;
        spring=true;jump=plan;launchAt=tickCount+8;airTick=0;
        entityData.set(FANG_TIME,(int)level().getGameTime()+8+plan.ticks()-1);
        entityData.set(AIM,0);entityData.set(GRADE,0);
        face(prey.position());lookAtPrey(true);act(COIL,8);return true;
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
            if(!watching||prey.isInWater()||getTarget()!=prey||!supported){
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
            act(LEAP,jump.ticks());vocal(SHRIEK);leaps++;nextLeap=tickCount+100;
            entityData.set(SIDE,Direction.DOWN.ordinal());
        }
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
        if(springEye==null||prey!=getTarget()||prey.isCreative()||prey.isInWater()||Impact.downed(prey))return;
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
        return onGround()||tickCount<=2&&!level().noBlockCollision(this,getBoundingBox().move(0,-.04,0));
    }
    private boolean eyeContact(double gap){
        if(!visible||gap>24)return false;
        Vec3 eye=prey.getEyePosition(),look=prey.getLookAngle(),focus=watchEyes();
        if(look.dot(focus.subtract(eye).normalize())>.962&&Encounter.clear(level(),focus,eye,this))return true;
        // In first person a crosshair on the chest also counts. Keep a
        // peeking hunter hidden until its head actually clears the corner.
        Vec3 chest=getBoundingBox().getCenter();
        return corner==null&&look.dot(chest.subtract(eye).normalize())>.966&&Encounter.clear(level(),chest,eye,this);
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
        return corner!=null&&peekSide()!=0&&tickCount>=exposeAt+13?corner.eyes(getEyePosition()):getEyePosition();
    }
    private void faceCover(){
        if(corner!=null){
            face(position().relative(corner.forward(),2));
            if(peekSide()!=0&&tickCount%5==0&&wrapsCorner()&&!space(new AABB(entityData.get(GRIP_BLOCK).relative(corner.forward()))))
                plantAtCorner();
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

    private boolean seekCover(){
        nextCover=tickCount+54+random.nextInt(22);
        Surface s=new Surface(level());
        Corner choice=Corner.find(this,s,lastKnown,lastCorner,orbit,!hasSeen);
        if(choice==null)return false;
        var route=s.find(blockPosition(),choice.feet(),false,Math.min(128,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>16)return false;
        double floor=Math.min(11.7,position().distanceTo(lastKnown)-.25);
        var shadow=s.inShade(route,blockPosition(),lastKnown,orbit,floor);
        if(shadow.steps().size()<=16)route=shadow;
        for(var step:route.steps())if(step.face()!=Direction.DOWN||step.feet().distanceTo(lastKnown)<floor)return false;
        clearPath();corner=choice;cling=false;unreachable=0;connected=true;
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
            walk(gap<12?.195:.134);return true;
        }
        clearPath();faceCover();
        if(!stable()||body()!=LOOM&&body()!=TALL)return true;
        if(exposeAt==0){
            exposeAt=tickCount+17+random.nextInt(10);
            coverUntil=exposeAt+72+random.nextInt(45);
        }
        if(tickCount>=exposeAt-10&&peekSide()==0)plantAtCorner();
        if(tickCount>=exposeAt+13&&eyeContact(gap))eyeTicks++;
        else eyeTicks=0;
        if(eyeTicks>=12&&tickCount>=nextStare&&stares<2)beginStare(gap);
        else if(tickCount==exposeAt+36&&tickCount>=noiseAt&&!habits.wary(tickCount))murmur(INHALE,33);
        return true;
    }
    private void beginStare(double gap){
        habits.stares=++stares;stareFor=gap<11.6?69+random.nextInt(36):53+random.nextInt(42);
        // A player who keeps turning to confront it is easier to lure.
        bluff=!feinted&&random.nextFloat()<(habits.pressing()?.88f:habits.watchful()?.74f:.43f);
        stage(Phase.STANDOFF);
        faceCover();
    }
    private void endRoam(){
        roaming=null;
        if(action()==FEED)act(IDLE,0);
        goal=null;clearPath();nextChoice=nextCover=tickCount+9;
        nextSense=tickCount+47;
        lookAtPrey(visible);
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
        if(!patrol&&(visible&&gap<6.25||watchFor-observing<=45||tickCount<withdrawUntil))return false;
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
                f.meal=null;
                lookAtPrey(false);
                if(!isSilent())l.playSound(null,body.blockPosition(),Vorax.BITE.get(),SoundSource.HOSTILE,1.42f,.83f+.08f*random.nextFloat());
            }
            // Body stays facing the kill. Only a perceived witness gets the delayed look.
            if(beat>=f.stillAt)lookAtPrey(visible);
            if(beat<f.leaveAt)return true;
            habits.orbit=orbit=-orbit;
            if(visible&&random.nextBoolean()&&beginRetreat(gap))return true;
            return false;
        }
        // A feeding detour must not leave the player walking out of
        // the encounter. A committed bite above still finishes normally.
        if(tickCount>=f.until||!patrol&&(visible&&(gap<10||gap>20&&habits.running())||
            !visible&&lost>=(f.meal==null?24:45)||
            eyeContact(gap)&&f.meal==null&&goal!=null))return false;
        if(!patrol&&tickCount%6==0){
            var trail=Encounter.of(l).trails.get(prey.getUUID());
            if(listenFor(recent(trail,Math.max(heardAt,scentAt))))return false;
        }
        if(tickCount<f.wait)return true;
        if(f.meal!=null){
            if(!f.meal.isAlive()||f.meal.level()!=l||distanceToSqr(f.meal)>144||
                !Encounter.clear(l,getEyePosition(),f.meal.getEyePosition(),this))return false;
            if(distanceToSqr(f.meal)<1.42*1.42&&stable()&&upright()&&action()==IDLE){
                if(!f.contact(this,l)||!patrol&&watchFor-observing<TAKE+RELEASE_MEAL+60)return false;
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
        if(tickCount>=f.nextLook&&(patrol||goal==null||f.meal!=null&&!goal.equals(f.meal.blockPosition()))){
            BlockPos q=f.choose(this,l,patrol?null:lastKnown,patrol?goal:null);
            if(!patrol&&q!=null&&f.meal==null&&eyeContact(gap))return false;
            if(q!=null&&(goal==null||!goal.equals(q))){
                var r=new Surface(l).find(blockPosition(),q,false,Math.min(112,Vorax.BUDGET.get()));
                visited+=r.expanded();searches++;
                if(!r.reached()||r.steps().size()>15)return false;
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
        if(!visible||caught||gap<12.15||gap>21||corner!=null||shelter!=null||crossing!=null||
            exit!=null||tickCount<pauseUntil||unreachable!=0||action()!=IDLE||!stable()||!upright()||
            prey.isInWater()||prey.isCrouching()||prey.isSprinting()||
            Math.abs(lastKnown.y-getY())>1.1||
            prey.getLookAngle().dot(position().subtract(lastKnown))>-.54*gap){
            tailUntil=0;return false;
        }
        if(tailUntil==0){
            tailUntil=tickCount+62+random.nextInt(24);
            habits.nextTail=tailUntil+220+random.nextInt(140);
            forgetAim();clearPath();closing=true;cling=false;
            stoppedAt=0;trailingSpeed=.119;
        }
        tailAt=tickCount;
        Vec3 step=habits.walkingStep(tickCount);
        if(step==Vec3.ZERO){tailUntil=0;return false;}
        if(drift.horizontalDistanceSqr()<.063*.063){
            if(stoppedAt==0){
                stoppedAt=tickCount;
            }
            int settle=tickCount-stoppedAt;
            if(settle==2)tailUntil=tickCount+23+random.nextInt(17);
            if(settle>=6||gap<12.45||goal==null){
                face(lastKnown);return true;
            }
            walk(trailingSpeed*(1-settle*settle/36.0));return true;
        }
        // Client input can arrive in groups of two or three. Compare
        // direction with the observed walk even during catch-up. A turn
        // or a sustained sprint cancels the approach immediately.
        double pace=step.horizontalDistance();
        if(stoppedAt!=0&&tickCount-stoppedAt<=2)stoppedAt=0;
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
            stable()&&upright()&&action()==IDLE&&!prey.isInWater()&&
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
                !stable()||!upright()||action()!=IDLE||prey.isInWater()||
                habits.working(level.getGameTime(),lastKnown)||openingTicks>18)return false;
            boolean turned=tickCount<creepUntil;
            if(!turned&&(tickCount<nextChoice||observing<65||tickCount<pauseUntil||
                !habits.watchful()&&!habits.running()))return false;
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
                crossingFrom.distanceToSqr(lastKnown)>16||visible&&prey.isInWater()){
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
        if(trail==null||trail.work==null)return;
        var sound=trail.work;
        if(checkedBreak>=sound.time()||level.getGameTime()-sound.time()>3)return;
        checkedBreak=sound.time();
        if(!audible(sound))return;
        habits.breakHeard(sound.time(),sound.point());
        // A repeated opportunity brings it back from an idle circling
        // detour. Do not interrupt a committed feeding animation.
        if(roaming!=null&&roaming.biteAt==0&&action()!=FEED&&
            habits.working(level.getGameTime(),lastKnown))endRoam();
    }
    private boolean canPace(long now){
        return visible&&(habits.working(now,lastKnown)||pacingPick&&habits.listeningTime(now,lastKnown)>0)&&
            !habits.watching()&&
            !habits.running()&&!habits.turned(tickCount)&&stable()&&upright()&&
            !prey.isInWater()&&prey.getLookAngle().dot(position().subtract(lastKnown).normalize())<=-.13;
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
            if(habits.missedBeat(now)&&action()==IDLE){
                attention=lastKnown;entityData.set(EAR,orbit);
                act(LISTEN,habits.listeningTime(now,lastKnown));
            }
        }
        return true;
    }
    private int nextPick;

    private boolean readyToHunt(double gap){
        // The stalking clock only grants permission to attack. Require a
        // separate, uninterrupted opportunity witnessed with this quarry.
        habits.observing=++observing;
        if(!visible||gap>22||roaming!=null||!habits.unguarded(tickCount)){
            openingTicks=0;return false;
        }
        double away=prey.getLookAngle().dot(watchEyes().subtract(prey.getEyePosition()).normalize());
        boolean distracted=habits.working(level().getGameTime(),lastKnown);
        boolean exposed=away<(distracted?.32:.14)&&!prey.isSprinting()&&
            (!prey.isCrouching()||distracted||gap<12);
        if(exposed&&openingTicks==0)openingDelay=random.nextInt(27);
        openingTicks=exposed?Math.min(180,openingTicks+1):0;
        if(observing<20*Vorax.WATCH.get()||!stable()||tickCount<withdrawUntil)return false;
        // A picked-up mining rhythm is a better opening than a glance
        // away. The patience roll varies the decision between encounters.
        int wait=openingDelay+(distracted?48:away<-.38?74:110);
        if(habits.watchful())wait+=24;
        return openingTicks>=wait&&(observing>=watchFor||distracted&&openingTicks>=80);
    }
    private void stalk(ServerLevel level,double gap){
        // Dropping to the floor can reveal the player for the first time.
        // Finish getting under the lip before stopping to watch or roaring.
        // Aborting here raises the eyes behind the same block every time.
        boolean entering=visible&&closing&&entry()!=0&&lowPosture()&&edge!=null;
        if(!entering&&visible&&gap<=STARE_RANGE&&(phaseAge>=12||stares>0)&&roaming==null&&!prey.isInWater()&&
           (gap<3.25||habits.watching()||drift.dot(position().subtract(lastKnown))>.05*gap)){
            if(!springAtPrey())challenge();
            return;
        }
        noticeMining(level);
        if(provoked||readyToHunt(gap)){challenge();return;}
        if(entering){
            walk(.137);
            return;
        }
        // A miner behind a recently sealed passage can be heard settling
        // back into work. Only commit if the actual plug is in reach of a
        // clear ray. Keep the last sound, never query the hidden player.
        if(!visible&&hasSeen&&observing>=watchFor&&tickCount%10==0&&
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
        boolean caught=eyeContact(gap)&&stable();
        if(pacingPick&&(caught||!visible))leavePick();
        if(caught){
            expectingLook=false;
            if(crossing!=null)dropCrossing();
        }
        if(caught&&upright()&&stares<2&&tickCount>=nextStare&&
            (corner==null||exposeAt==0||peekSide()!=0&&tickCount>=exposeAt+13)){
            if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            if(action()==IDLE){
                if(corner!=null&&exposeAt==0)tuckAway();
                if(corner==null){closing=false;clearPath();goal=null;nextChoice=tickCount+8;}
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
           !caught&&gap>=13&&canPace(level.getGameTime())){
            tuckAway();clearPath();goal=null;
            nextChoice=nextCover=tickCount+80;
            pauseUntil=glimpseUntil=0;
            closing=true;return;
        }
        // If we are already screened by a return wall, try the edge before
        // taking even one step into view. The clue is approximate until the
        // exposed eye has an actual sightline.
        if(!visible&&!hasSeen&&corner==null&&!closing&&gap>=10.8&&gap<=21&&
            tickCount>=nextCover&&tickCount>=nextChoice&&action()==IDLE&&stable()){
            Vec3 bearing=lastKnown.subtract(position());
            Direction front=Direction.getNearest(bearing.x,0,bearing.z);
            if(sturdy(blockPosition().relative(front,2).above(),front.getOpposite()))seekCover();
        }
        if(watchCorner(gap))return;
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
        if(holdStep(caught,gap)||slippingAway(gap)||passBehind(level,gap,caught)||pacePick(level,gap,caught)||
            watchFromCover(gap)||investigate(gap))return;
        if(trailOnFoot(level,gap,caught))return;
        // Match a walking caver through a bend before stopping to sniff.
        // Ease off as soon as the player comes back into view. Keep the
        // destination on the last confirmed footprint when sight is broken.
        // A wary caver gets a wider berth. Keep initiative while the
        // player looks away instead of mirroring their movement.
        boolean cautious=habits.wary(tickCount);
        boolean lagging=visible&&(gap>(cautious?20:19)||closing&&gap>(cautious?17:15.5))&&!caught;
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
        // An unseen player at the edge of cover is an opportunity to
        // peek. Do not roll for a feeding excursion behind that wall.
        if(!detourConsidered&&hasSeen&&visible){
            detourConsidered=true;
            if(gap>15&&!caught&&!habits.running()&&!habits.pressing()&&
                tickCount>=creepUntil&&Vorax.FEED.get()&&random.nextInt(4)==0){
                beginRoam();return;
            }
        }
        if(visible&&openingTicks>20&&watchFor-observing<=80&&gap>=11.6&&gap<=20&&stable()){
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
        if(!creeping&&!cautious&&gap>8&&sense(level))return;
        if(!creeping&&!cautious&&watchFor-observing>165)stalkVoice(gap);
        if(tickCount>=nextChoice)shade(false);
        if(tickCount>=hesitate||gap>22||creeping)walk(creeping?.157:gap>22?.188:caught?.078:.107);
        if(intent.lengthSqr()<.0001)face(lastKnown);
    }
    private void standoff(double gap){
        if(corner!=null&&tickCount%5==0&&!corner.intact(new Surface(level()))){
            stage(Phase.STALK);return;
        }
        faceCover();
        if(visible&&gap<=STARE_RANGE&&!prey.isInWater()){
            if(!springAtPrey())challenge();
            return;
        }
        if(provoked){challenge();return;}
        lookAway=eyeContact(gap)?0:lookAway+1;
        if(lookAway>=6){
            // Slip down one side of the remembered passage. No updates from an unseen player.
            stage(Phase.STALK);
            nextStare=tickCount+105;creepUntil=tickCount+28+random.nextInt(16);
            nextSense=creepUntil+14;habits.orbit=orbit=-orbit;
            return;
        }
        if(phaseAge==17)murmur(INHALE,33);
        if(phaseAge==53&&stareFor>=80)murmur(GROWL,40);
        if(phaseAge<stareFor||lookAway!=0)return;
        if(bluff&&beginRetreat(gap))return;
        stage(Phase.STALK);
        nextStare=tickCount+135;habits.orbit=orbit=-orbit;hesitate=tickCount+8;
    }

    // One committed feint per quarry. Score a short fan of dry landings,
    // favoring occlusion. Validate only the winner and reuse the resulting path.
    private boolean beginRetreat(double gap){
        if(feinted||!stable()||gap>20.5||prey.isInWater())return false;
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
            boolean hidden=!Encounter.clear(level(),at.add(0,1.52,0),prey.getEyePosition(),this);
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
        goal=planned=cover;connected=true;unreachable=0;
        path=route.steps();nextPlan=tickCount+16;
        return true;
    }
    private void retreat(ServerLevel level,double gap){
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
        if(listenFor(recent(trail,heardAt))){
            face(attention);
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
            closing=detourConsidered=true;
            nextStare=tickCount+80;
            nextSense=tickCount+32;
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
        boolean glimpse=!fleeing&&(lost>46||!hasSeen||!cautious&&(creeping||random.nextInt(4)==0));
        double radius=anchor.distanceTo(position());
        double distance=fleeing?19:creeping?Mth.clamp(radius-4,13,16):glimpse?15:16+random.nextInt(3);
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

    private boolean traversable(Surface.Step next){
        if(!level().hasChunkAt(next.pos()))return false;
        var cell=level().getBlockState(next.pos());
        if(next.offset()!=null&&cell.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
            return next.offset()==Surface.doorLane(level(),next.pos(),cell);
        return cell.getFluidState().isEmpty()&&cell.getCollisionShape(level(),next.pos()).isEmpty()&&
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
        boolean watch=phase()==Phase.STALK&&!closing&&exit==null&&roaming==null;
        if(clearance==null)clearance=new Surface.Sweep();
        clearance.begin(getY(),SIZE[body()].height());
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
            if(phase()==Phase.STALK&&flank!=null&&flank.equals(end)&&grip==Direction.DOWN)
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
        if(phase()==Phase.STALK&&!closing&&exit==null&&roaming==null&&edge.feet().distanceToSqr(lastKnown)<11.55*11.55&&
           edge.feet().distanceToSqr(lastKnown)<position().distanceToSqr(lastKnown)){
            clearPath();goal=shelter=null;nextChoice=tickCount+18;
            if(corner!=null)tuckAway();
            return;
        }
        Vec3 delta=edge.feet().subtract(position());
        if(atNode(edge,delta)){edge=null;return;}
        if(lowerForOpening(delta))return;
        speed*=Mth.clamp(getAttributeValue(Attributes.MOVEMENT_SPEED)/.34,0,1.5);
        // Shorten strides where a planted hand has to pull the whole body.
        // A low roof still requires a pull when a side wall opens up.
        // Use the same floor gait across windows and wider seams.
        boolean underRoof=side()==Direction.DOWN&&(body()==LOW||body()==BENT)&&
            (hands()==3||roof(blockPosition())!=0);
        boolean confined=underRoof&&body()==LOW;
        if(body()==LOW)speed*=confined?.65:.92;
        else if(underRoof)speed*=.78;
        // Start under load. Carry pace across adjacent nodes, but never
        // carry velocity across a stop or push the collision box past a turn.
        if(tickCount-lastWalk>2)momentum=0;
        lastWalk=tickCount;
        momentum=Math.min(speed,momentum+(body()==LOW?.042:.048));
        // A short drive followed by a loaded catch. On stairs leave the
        // continuous ascent alone so the trailing heel clears the lip.
        double pulse=edge.grade()==0&&grade()==0?Math.sin(tickCount*(body()==LOW?.86:.74)):.0;
        boolean hauling=underRoof&&action()==IDLE&&!bracing()&&
            side()==Direction.DOWN&&edge.face()==Direction.DOWN&&grade()==0&&edge.grade()==0&&
            delta.horizontalDistanceSqr()>.0001&&Math.abs(delta.y)<.01;
        if(hauling){
            Direction dir=Direction.getNearest(delta.x,0,delta.z);
            int mark=pullMark();
            nextPullMark=TunnelPull.redirect(mark,position(),dir,confined,firstHand());
            speed=TunnelPull.drive(nextPullMark,position(),momentum/(.365*(confined?.65:.78)));
        }else speed=momentum*(1+.106*pulse);
        if(bracing()){
            // Catch the near edge, load both palms and accelerate out.
            int age=rimAge();
            double cap=age<CATCH?.146:age<PULL?.042:age<LET_GO?.159:.168+.019*(age-LET_GO);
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
    // Inspect only the next two floor cells. No extra path searches while
    // kneeling. A continuous roof costs one stop, not one stop per block.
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
    private boolean lowerForOpening(Vec3 delta){
        if(edge.face()!=Direction.DOWN||edge.grade()!=0||side()!=Direction.DOWN||Math.abs(delta.y)>.05){
            cancelEntry();return false;
        }
        int ahead=roof(edge.pos());
        // Start folding one stride before the lip. On a diagonal approach
        // the snout reaches a hanging point before the foot cell does.
        if(!path.isEmpty()&&delta.horizontalDistanceSqr()<=1.46*1.46){
            Surface.Step next=path.getFirst();
            if(next.face()==Direction.DOWN&&next.grade()==0&&next.pos().getY()==edge.pos().getY()&&
                next.pos().distManhattan(edge.pos())==1&&
                Vec3.atLowerCornerOf(next.pos().subtract(edge.pos())).dot(delta)>0)
                ahead=Math.max(ahead,roof(next.pos()));
        }
        if(entryDepth!=0&&ahead<entryDepth)cancelEntry();
        if(tickCount<lowerUntil){face(edge.pos().getCenter());return true;}
        int under=roof(blockPosition());
        findRim(under,delta);
        // A short jog over a slab can change the centre cell while the
        // shoulders still touch the same lintel. Do not kneel twice.
        boolean crouched=ahead==BENT&&body()==BENT;
        if(!crouched&&ahead>Math.max(under,entryDepth)){
            lowerUntil=tickCount+lowerTicks(ahead);
            entityData.set(ENTRY_TIME,(int)level().getGameTime());
            entryDepth=ahead;entityData.set(ENTRY,ahead);momentum=0;
            face(edge.pos().getCenter());
            return true;
        }
        if(ahead==0||under>=entryDepth)cancelEntry();
        return false;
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
        return level().noBlockCollision(this,b)&&!level().containsAnyLiquid(b);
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
                level().noBlockCollision(this,box))return null;
        Vec3 ahead=new Vec3(lerpX-getX(),0,lerpZ-getZ());
        double len=ahead.length();
        if(len<.1||len>2.25||Math.abs(lerpY-getY())>.0005||
                ahead.dot(d)<.95*len*d.length())return null;
        // At most one missing server tick between tracking packets.
        // No extension if the confirmed position itself is already free.
        if(!level().noBlockCollision(this,box.move(ahead))){
            ahead=ahead.scale(1+Math.min(.61,len/steps)/len);
            if(!level().noBlockCollision(this,box.move(ahead)))return null;
        }
        double lo=0,hi=1;
        for(int i=0;i<5;i++){
            double t=(lo+hi)*.5;
            if(level().noBlockCollision(this,box.move(ahead.scale(t))))hi=t;
            else lo=t;
        }
        Vec3 exit=ahead.scale(hi);
        AABB landing=box.move(exit);
        return !level().containsAnyLiquid(landing)&&!level().noBlockCollision(this,landing.move(0,-.035,0))?exit:null;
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
            if(!level().noBlockCollision(this,box.move(d))){
                double up=y-getY();
                if(up>0&&up-d.y<=.18&&level().noBlockCollision(this,box.move(d.x,up,d.z)))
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
            level().noBlockCollision(this,getBoundingBox().move(0,-.04,0))&&
            sturdy(blockPosition().relative(side()),side().getOpposite()))surface=side();
        if(!isAlive()||isNoAi())intent=Vec3.ZERO;
        if(edge==null&&surface!=Direction.DOWN){
            var contact=blockPosition().relative(surface);
            if(!level().getBlockState(contact).isFaceSturdy(level(),contact,surface.getOpposite())||
                !level().noBlockCollision(this,getBoundingBox().deflate(.04,0,.04).move(0,-.035,0)))surface=Direction.DOWN;
        }
        if(jump==null&&surface==Direction.DOWN&&edge==null&&level().noBlockCollision(this,getBoundingBox().move(0,-.06,0))){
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
        else if(lowPosture())uprightAfter=tickCount+(body()==LOW?44:23);
        else if(bracing())uprightAfter=Math.max(uprightAfter,tickCount+12);
        if(surface.getAxis().isHorizontal()){
            int pitch=intent.y>.01?1:intent.y<-.01?-1:0;
            entityData.set(AIM,pitch);
        }else entityData.set(AIM,0);
        if(intent.lengthSqr()>0){
            Vec3 origin=position();
            Vec3 step=intent;
            if(level().containsAnyLiquid(getBoundingBox().expandTowards(step).deflate(.001))){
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
        setOnGround(surface==Direction.DOWN&&!level().noBlockCollision(this,getBoundingBox().move(0,-.04,0)));
    }
    private void stopMining(){
        if(block!=null){entityData.set(CONTACT,new org.joml.Vector3f());level().destroyBlockProgress(getId(),block,-1);block=null;barricade=null;strikes=0;}
    }
    public void remove(RemovalReason reason){if(biteTarget!=null)abortBite();stopMining();held=null;super.remove(reason);}
    private boolean breakable(ServerLevel l,BlockPos pos,BlockState state){
        if(prey!=null&&prey.isCreative())return false;
        if(!Vorax.BREAK.get()||!l.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)||!EventHooks.canEntityGrief(l,this))return false;
        if(state.isAir()||state.hasBlockEntity()||!state.getFluidState().isEmpty()||state.getDestroySpeed(l,pos)<0||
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
        var route=map.find(blockPosition(),side(),far,false,Math.min(56,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().isEmpty()||route.steps().size()>12||route.cost()>16)return false;
        stopMining();
        if(action()==POUND)act(IDLE,0);
        clearPath();
        obstacle=ambush=exit=null;cling=false;unreachable=0;
        path=route.steps();goal=planned=bypass=far;connected=true;
        nextPlan=tickCount+5;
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
            if(!EventHooks.onEntityDestroyBlock(this,pos,state)){stopMining();return false;}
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
                var boom=last?SoundEvents.MACE_SMASH_GROUND_HEAVY:SoundEvents.MACE_SMASH_GROUND;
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
        if(!valid(prey)||prey.position().subtract(position()).horizontalDistance()<BUFFER-.01||!see(prey)||prey.isInWater()||Impact.busy(prey)||getTarget()!=prey||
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
            var effect=biteTarget.getEffect(Vorax.STUN);
            if(effect!=null&&!effect.isAmbient()&&effect.getDuration()<=CHOMP-CLASP+2)biteTarget.removeEffect(Vorax.STUN);
        }
        biteTarget=null;clamped=false;act(IDLE,0);closeTicks=0;attackAt=tickCount+26;
        lookAtPrey(false);
    }
    private void bite(){
        ServerPlayer p=biteTarget;
        int t=tickCount-biteStart;
        if(!valid(p)||p.isCreative()||p!=prey||p.isPassenger()||p.isInWater()||getTarget()!=p||!see(p)||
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
        if(!isSilent())level().playSound(null,p.getX(),p.getEyeY(),p.getZ(),Vorax.BITE.get(),SoundSource.HOSTILE,2.65f,.74f);
        // A completed execution has one death, without a normal swipe, a
        // secondary impact roll, or a held status carrying into respawn.
        p.removeEffect(Vorax.STUN);
        p.setHealth(0);
        Impact.consumeHead(p);
        p.die(damageSources().mobAttack(this));
        setTarget(null);
    }
    private void attack(){
        if(lowPosture()){
            if(entry()!=0||bracing())return;
            // Jaws only while folded or gripping a wall. This is a normal hit.
            setAim(SNAP);hitAt=tickCount+BITE_CONTACT;
            entityData.set(STRIKE_TICK,(int)level().getGameTime()+BITE_CONTACT);
            act(SNAP,SNAP_TIME);attackAt=tickCount+39;
            return;
        }
        if(!upright())return;
        if(prey.isCreative()){beginStrike(selectStrike());return;}
        if(closeTicks>=CLOSE_TICKS&&tickCount>=nextBite&&random.nextInt(100)<7&&windBite())return;
        if(tickCount>=nextGrab&&side()==Direction.DOWN&&random.nextInt(100)<Vorax.GRABS.get()&&!Impact.busy(prey)&&lift(random.nextInt(Impact.Style.values().length))){
            nextGrab=tickCount+190;return;
        }
        beginStrike(selectStrike());
    }

    private int selectStrike(){
        // A planted target gives enough time for a committed high blow or a
        // sideways bite. A runner is easier to catch with an extended hook.
        boolean planted=stationary>=7||hits>0&&tickCount<=hitUntil||prey.isBlocking();
        if(prey.isBlocking()&&lastStrike!=HAMMER)return HAMMER;
        int hammer=planted&&lastStrike!=HAMMER?5:0;
        int bite=lastStrike==MAUL?0:planted?4:2;
        int hook=lastStrike==REEL?0:planted?2:4;
        int rake=planted||lastStrike==SWIPE?0:4;
        int pick=random.nextInt(hammer+bite+hook+rake);
        if(pick<hammer)return HAMMER;
        if(pick<hammer+bite)return MAUL;
        return pick<hammer+bite+hook?REEL:SWIPE;
    }
    private void beginStrike(int move){
        lastStrike=move;
        entityData.set(ARM,-swingSide());
        setAim(move);
        int draw=windup(move),duration=draw+recovery(move);
        hitAt=tickCount+draw;
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+draw);
        act(move,duration);attackAt=tickCount+duration+(move==REEL?3:9);
        vocal(switch(move){case HAMMER->ANGER;case REEL->SNARL;case MAUL->SNATCH;default->GROWL;});
    }
    private void setAim(int move){
        ledgeStrike=false;strikeTarget=prey;exhibition=prey.isCreative();
        commitment=lastStrikeSample=prey.position();
        stepLeft=switch(move){case HAMMER->.64;case REEL->2.1;case SNAP->1.52;default->1.64;};
    }
    // Pay for each step out of one stride. Lead a steady runner briefly,
    // then commit the shoulders. Breaking sight never updates the aim.
    private void followStrike(ServerPlayer p,int move){
        int left=hitAt-tickCount;
        int plant=switch(move){case HAMMER->8;case MAUL->4;default->3;};
        Vec3 here=p.position();
        if(left>plant){
            Vec3 drift=here.subtract(lastStrikeSample).multiply(1,0,1);
            commitment=drift.lengthSqr()<=.36*.36&&move!=HAMMER?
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
        if(ledgeStrike||stepLeft<=0||left<=1||move==HAMMER&&left<=plant)return;
        Vec3 toward=commitment.subtract(position()).multiply(1,0,1);
        double pace=switch(move){case HAMMER->.13;case SNAP->.16;case MAUL->.22;default->.26;};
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
        if(!sight||prey.isInWater())closeTicks=0;
        else if(getTarget()==prey&&distanceToSqr(prey)<1.98*1.98)closeTicks=Math.min(CLOSE_TICKS,closeTicks+1);
        else closeTicks=0;
        ServerPlayer p=strikeTarget;
        if(p==null)return;
        int move=action();
        boolean exposed=sight&&p==prey&&engaged(p)&&!p.isInWater();
        if(tickCount<hitAt){
            if(exposed)followStrike(p,move);
            else face(commitment);
            return;
        }
        strikeTarget=null; // Spend the attempt, including misses, exactly once.
        if(!exposed||exhibition||p.isCreative())return;
        double reach=move==REEL?2.58:move==HAMMER?2.22:2.04;
        double radius=move==HAMMER?.91:move==MAUL?1.03:1.42;
        Vec3 aim=ledgeStrike?highContact(p):
            p.position().add(0,Math.min(p.getEyeHeight(),move==REEL?.78:1.34),0);
        if(aim==null||p.position().subtract(commitment).horizontalDistanceSqr()>radius*radius||
            getViewVector(1).dot(p.position().subtract(position()).normalize())<-.05)return;
        if(!ledgeStrike&&(!inReach(p,reach)||
            !Encounter.clear(level(),getEyePosition(),aim,this)))return;
        if(move==SWIPE){doHurtTarget(p);return;}
        DamageSource source=damageSources().mobAttack(this);
        boolean shield=move==HAMMER&&p.isBlocking()&&p.isDamageSourceBlocked(source);
        float power=(float)getAttributeValue(Attributes.ATTACK_DAMAGE);
        boolean landed=p.hurt(source,power*(move==HAMMER?1.5f:move==MAUL?1.28f:1));
        if(shield&&p.isBlocking())p.disableShield();
        if(!landed&&!shield)return;
        if(!isSilent())level().playSound(null,aim.x,aim.y,aim.z,
            move==MAUL?Vorax.BITE.get():move==HAMMER?Vorax.CRACK.get():Vorax.GRIP.get(),
            SoundSource.HOSTILE,1.55f,move==REEL?.92f:.79f);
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
            p.knockback(.9,-away.x,-away.z);
            p.hurtMarked=true;
        }
    }
    private boolean lift(int roll){
        if(!upright())return false;
        Vec3 d=prey.position().subtract(position()).multiply(1,0,1).normalize();
        if(prey.position().subtract(position()).horizontalDistance()<BUFFER-.01||d.lengthSqr()<.5||Math.abs(prey.getY()-getY())>.5||!space(SIZE[TALL].makeBoundingBox(position())))return false;
        gripStart=prey.position();forward=d;
        int sign=roll==Impact.Style.RIGHT.ordinal()?-1:roll==Impact.Style.LEFT.ordinal()?1:random.nextBoolean()?1:-1;
        // Extend the grasp away from the snout before the body rises.
        // Decline the pickup rather than shorten it against a wall.
        Vec3 base=position().add(d.scale(GRASP));
        gripEnd=base.add(0,.82,0);
        if(!space(prey.getBoundingBox().expandTowards(gripEnd.subtract(gripStart)))||!see(prey))return false;
        choice=Impact.choose(prey,gripEnd,d,roll);
        boolean slam=choice.style()==Impact.Style.SLAM;
        if(slam){
            for(double high:new double[]{2.16,1.88,1.46,1.14,1.0}){
                Vec3 raised=base.add(0,high,0);
                if(space(prey.getBoundingBox().expandTowards(raised.subtract(gripStart)))){gripEnd=raised;break;}
            }
        }
        entityData.set(ARM,sign);cast(choice.velocity());
        heldFor=slam?SLAM_LIFT:LIFT;
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+heldFor);
        held=prey;heldTicks=0;act(HOLD,heldFor+1);Impact.stun(prey,heldFor+1);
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
    private void hold(){
        if(!valid(held)||held.isCreative()||Impact.downed(held)||held.isPassenger()||held.isInWater()||distanceToSqr(held)>12||!see(held)){
            lookAtPrey(false);held=null;act(IDLE,0);attackAt=tickCount+20;return;
        }
        heldTicks++;
        face(position().add(forward));
        double progress=smooth((heldTicks-7)/12.);
        Vec3 p=gripStart.lerp(gripEnd,smooth((heldTicks-1)/7.))
            .with(Direction.Axis.Y,Mth.lerp(progress,gripStart.y,gripEnd.y));
        if(!space(held.getBoundingBox().expandTowards(p.subtract(held.position())))){
            held=null;attackAt=tickCount+18;act(IDLE,0);return;
        }
        carry(held,p);
        if(heldTicks>=heldFor){
            act(RELEASE,16);vocal(THROW);attackAt=tickCount+58;
            cast(Impact.throwPlayer(this,held,choice));held=null;choice=null;
        }
    }
}
