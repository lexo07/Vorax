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
        lastKnown=Vec3.atBottomCenterOf(path.getLast().pos());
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
        if(gap<=9&&distanceToSqr(prey)<=81&&tickCount>=nearAt&&lastWhisper!=NEARBY){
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
    private Vec3 anchor,commitment;
    private int stationary,lastStrike;
    int captive(){return entityData.get(CAPTIVE);}
    private int hitAt,lastWalk=-20;
    private double momentum;
    int cue,sequence;
    private void vocal(int sound){
        // Stride plays one vocal track per hunter. An incidental hit grunt
        // must not cut the pursuit scream off halfway through its first breath.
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
        if(event<=-91&&event>=-90-BREACH_CUE){cue=-90-event;sequence++;return;}
        int chip=CHIP-event;
        if(chip>=0&&chip<6*BLOWS){
            if(debris!=null)debris.emit(this,entityData.get(PLUG),Direction.from3DDataValue(chip%6),1+chip/6);
            return;
        }
        super.handleEntityEvent(event);
    }
    private int nextSense,nextRage,blockedUntil,frustrations;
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
    static final int BREACH_CUE=16,BREACH_HOLD=64;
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
    private int openingTicks,observing,attackerUntil;
    private boolean retreatFromCombat;
    private Vec3 retreatStart;
    private double hideGap;
    private long checkedNoise;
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
    private static final class Exposure { int first,last; }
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
    public int body(){int posture=entityData.get(BODY);return posture==4?LOOM:posture;}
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
        if(key.equals(BODY))refreshDimensions();
    }
    public boolean fudgePositionAfterSizeChange(EntityDimensions old){return false;}
    public boolean isPushable(){return false;}
    public boolean isPushedByFluid(){return false;}
    public boolean causeFallDamage(float distance,float mult,DamageSource source){return false;}
    public AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(1.5);}
    protected SoundEvent getHurtSound(DamageSource s){
        if(!level().isClientSide&&jump==null&&phase()!=Phase.ROAR)vocal(GROWL);
        return null;
    }
    @Override public boolean hurt(DamageSource source,float amount){
        float before=getHealth();
        boolean accepted=super.hurt(source,amount);
        if(accepted&&!level().isClientSide&&isAlive()&&getHealth()<before&&
            source.getEntity() instanceof ServerPlayer attacker&&valid(attacker)){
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
                nextScan=attackerUntil=tickCount+36;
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
        tag.putInt("MawTime",phaseAge);tag.putInt("Watch",watchFor);
        tag.putBoolean("Feinted",feinted);tag.putInt("Stares",stares);
        if(lastKnown!=null)tag.putLong("Trail",BlockPos.containing(lastKnown).asLong());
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
        entityData.set(MOOD,stare?Phase.STALK.ordinal():retreat?Phase.FLEE.ordinal():Mth.clamp(saved,0,4));
        phaseAge=stare||retreat?0:tag.getInt("MawTime");watchFor=tag.getInt("Watch");
        feinted=tag.getBoolean("Feinted");stares=tag.getInt("Stares");
        if(tag.contains("Trail"))lastKnown=Vec3.atBottomCenterOf(BlockPos.of(tag.getLong("Trail")));
        if(!level().isClientSide)fit(Vec3.ZERO,Direction.DOWN);
    }
    void prepare(ServerPlayer p){
        encounterSpawn=true;
        target(p);watchFor=(Vorax.WATCH.get()+random.nextInt(13))*20;
        fit(Vec3.ZERO,Direction.DOWN);face(lastKnown);
    }
    private void target(ServerPlayer p){
        if(roaming!=null)endRoam();
        if(phase()==Phase.STANDOFF||phase()==Phase.RETREAT)stage(Phase.STALK);
        tuckAway();lastCorner=null;nextCover=0;
        openingTicks=observing=attackerUntil=0;
        eyeTicks=lookAway=creepUntil=hits=0;provoked=false;orbit=random.nextBoolean()?1:-1;
        closeTicks=stationary=lastStrike=0;anchor=null;prey=p;
        // Stalking is private. Register aggression with other mods only on pursuit.
        visible=see(p);lookAtPrey(visible);
        if(phase()==Phase.HUNT||phase()==Phase.BANK)setTarget(visible&&!waitingForSight?p:null);
        // The encounter points us at a patch of cave, not the hidden player's position.
        lastKnown=visible?p.position():Vec3.atBottomCenterOf(p.blockPosition().offset(random.nextInt(7)-3,0,random.nextInt(7)-3));
        drift=Vec3.ZERO;lost=0;noPrey=0;exit=null;nextLock=checkExit=breachUntil=openedUntil=0;
        nextChoice=nextPlan=unreachable=patience=dryTicks=0;goal=ambush=null;
        hasSeen=visible;closing=detourConsidered=false;lastEvidence=tickCount;clearPath();stopMining();
        heardAt=scentAt=-1;attention=null;nextSense=tickCount+26;
        if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
    }
    private void stage(Phase phase){
        if(phase()==phase)return;
        if(phase!=Phase.HUNT)openedUntil=0;
        closing=false;
        if(roaming!=null)endRoam();
        if(phase!=Phase.STANDOFF)tuckAway();
        entityData.set(MOOD,phase.ordinal());phaseAge=0;nextChoice=nextPlan=styleUntil=0;
        goal=ambush=null;clearPath();stopMining();cling=false;
        eyeTicks=lookAway=creepUntil=openingTicks=0;
        provoked=false;
        if(phase!=Phase.HUNT&&phase!=Phase.BANK&&getTarget()!=null)setTarget(null);
        if(phase==Phase.RETREAT)lookAtPrey(false);
        if(phase==Phase.ROAR||phase==Phase.FLEE)act(ROARING,21);
        else if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
        if(phase==Phase.ROAR){
            waitingForSight=false;
            // Most charges start on the long, ragged hunting call. Short
            // challenges hand off to it as soon as that recording finishes.
            vocal(switch(random.nextInt(5)){case 0->SCREAM;case 1->ROAR_CUE;default->CHASE;});
        }
        if(phase==Phase.FLEE){hiddenTicks=0;lookAtPrey(false);vocal(ANGER);held=null;setTarget(null);}
        if(phase==Phase.HUNT){
            if(prey!=null&&getTarget()!=prey&&see(prey)&&!waitingForSight)setTarget(prey);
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
        boolean following=p==prey&&hasSeen&&phase()==Phase.HUNT&&lost<60;
        boolean immediate=(p==prey&&tickCount<attackerUntil)||(p.isInvisible()?d<=4:
            p.isCrouching()?d<=9||alert>=(following?45:75):
            alert>=(following?16:p.isSprinting()?32:75)||
            d<=(following?32*32:p.isSprinting()?22*22:3.5*3.5));
        // HnS suspicion may stay at zero if the observer is looking away.
        // Give unhidden players time to cross an opening, but do not ignore
        // someone standing in it. Each player builds exposure independently.
        boolean exposed=!p.isInvisible()&&!p.isCrouching()&&d<=32*32;
        int id=p.getId();
        if(!(immediate||exposed)||!sightLine(p)){
            exposure.remove(id);
            return false;
        }
        if(immediate)return true;
        Exposure e=exposure.computeIfAbsent(id,k->new Exposure());
        if(e.last==0||tickCount-e.last>15)e.first=tickCount;
        e.last=tickCount;
        return tickCount-e.first>=(d<=16*16?12:d<=24*24?20:32);
    }
    private boolean sightLine(ServerPlayer p){
        if(corner!=null&&exposeAt>0)return Encounter.clear(level(),watchEyes(),p.getEyePosition(),this);
        return Encounter.clear(level(),getEyePosition(),p.getEyePosition(),this)||
            Encounter.clear(level(),getEyePosition(),p.position().add(0,.28,0),this)||
            getEyeHeight()>1.5&&Encounter.clear(level(),position().add(0,1.32,0),p.position().add(0,p.getEyeHeight()*.65,0),this);
    }
    private boolean audible(Encounter.Noise sound){
        if(sound==null||level().getGameTime()-sound.time()>24)return false;
        double d=position().distanceToSqr(sound.point()),r=sound.range();
        return d<=r*r&&(d<=.36*r*r||Encounter.clear(level(),getEyePosition(),sound.point(),this));
    }
    private boolean listenFor(Encounter.Noise sound){
        if(sound==null||sound.time()<=heardAt||!audible(sound))return false;
        heardAt=sound.time();
        Vec3 delta=sound.point().subtract(position());
        double yaw=Math.toRadians(getYRot());
        entityData.set(EAR,delta.x*Math.cos(yaw)+delta.z*Math.sin(yaw)<0?-1:1);
        // Follow the actual contact cell. Rounding a footfall into the wall
        // beside it is enough to lose a whole one-wide bend.
        attention=sound.point();
        if(!visible){
            lastKnown=attention;drift=Vec3.ZERO;exit=null;checkExit=tickCount+38;
            lastEvidence=tickCount;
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
        if(!level().isClientSide&&isAlive()&&action()==SNIFF){
            int remaining=actionUntil-tickCount;
            if(remaining==BREATH_TICKS||remaining==2*BREATH_TICKS)vocal(SNIFF_CUE);
        }
    }
    private boolean followPrint(Encounter.Trail trail){
        var it=trail.marks.descendingIterator();
        while(it.hasNext()){
            var mark=it.next();
            if(mark.time()<=Math.max(scentAt,heardAt)||level().getGameTime()-mark.time()>160)break;
            if(position().distanceToSqr(mark.point())>36||
                !Encounter.clear(level(),position().add(0,.26,0),mark.point().add(0,.26,0),this))continue;
            attention=lastKnown=mark.point();drift=Vec3.ZERO;scentAt=mark.time();
            lastEvidence=tickCount;exit=null;checkExit=tickCount+18;clearPath();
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
            if(!listenFor(trail==null?null:trail.sound)){
                if(!visible){
                    for(var entry:trails.entrySet()){
                        if(entry.getValue()==trail)continue;
                        if(listenFor(entry.getValue().sound))return true;
                    }
                }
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
        return p!=null&&p.level()==level()&&Encounter.eligible(p)&&distanceToSqr(p)<62*62;
    }
    private void scan(ServerLevel l){
        nextScan=tickCount+14;
        if(!exposure.isEmpty())exposure.values().removeIf(e->tickCount-e.last>15);
        choose(l,l.players());
    }
    private void choose(ServerLevel l,List<ServerPlayer> candidates){
        var shortlist=new ArrayList<ServerPlayer>();
        var sounds=new HashMap<ServerPlayer,Encounter.Noise>();
        for(ServerPlayer p:candidates)if(valid(p)){
            if(p!=prey&&!see(p)){
                var trail=Encounter.of(l).trails.get(p.getUUID());
                if(trail==null||!audible(trail.sound))continue;
                sounds.put(p,trail.sound);
            }
            shortlist.add(p);
        }
        shortlist.sort(Comparator.comparingDouble(this::distanceToSqr));
        if(shortlist.size()>3)shortlist.subList(3,shortlist.size()).clear();
        if(valid(prey)&&!shortlist.contains(prey))shortlist.add(prey);
        if(shortlist.size()==1&&shortlist.getFirst()==prey)return;
        ServerPlayer pick=null;double best=Double.POSITIVE_INFINITY;
        Surface s=new Surface(l);
        for(ServerPlayer p:shortlist){
            boolean sight=see(p);
            Vec3 evidence=sight?p.position():sounds.containsKey(p)?sounds.get(p).point():lastKnown;
            double range=position().distanceTo(evidence);
            boolean wet=sight&&p.isInWater();
            double score=range+(sight?0:9)+(wet?19:0)-(p==prey?4:0);
            if(shortlist.size()>1&&!wet){
                var route=s.find(blockPosition(),BlockPos.containing(evidence),false,64);
                score+=route.reached()?Math.max(0,route.cost()-range):13;
                visited+=route.expanded();searches++;
            }
            if(p==prey)score+=Math.min(12,unreachable*2);
            if(score<best){best=score;pick=p;}
        }
        if(pick!=null&&pick!=prey){
            target(pick);
            if(!visible)listenFor(sounds.get(pick));
        }
    }
    private boolean natural(){return encounterSpawn&&!isPersistenceRequired()&&!hasCustomName();}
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
        prey=null;lastKnown=null;goal=ambush=null;hasSeen=visible=waitingForSight=false;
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
            if(block!=null)face(Vec3.atCenterOf(block));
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
            boolean clear=valid(victim)&&victim==prey&&getTarget()==victim&&!victim.isInWater()&&see(victim);
            if(victim!=null)lookAtPrey(clear);
            if(tickCount<hitAt&&clear)face(victim.position());
            if(tickCount>=hitAt&&victim!=null){
                strikeTarget=null;
                if(clear&&lowPosture()&&distanceToSqr(victim)<1.98*1.98&&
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
        if(phase()==Phase.FLEE){
            if(phaseAge%8==0){
                if(!valid(prey)&&phaseAge>=80)scan(l);
                if(phaseAge>=80&&valid(prey)&&!prey.isInWater()&&see(prey)){
                    target(prey);challenge();return;
                }
                if(!natural()&&phaseAge>=100){waitForPrey();quietUntil=tickCount+160;return;}
                hiddenTicks=observed(l)?0:hiddenTicks+8;
                if(natural()&&hiddenTicks>=56){discard();return;}
            }
            if(phaseAge<11||tickCount<withdrawUntil)return;
            if(tickCount>=nextChoice)shade(true);
            walk(.30);return;
        }
        if(tickCount<quietUntil)return;
        // Don't change victims while listening in cover unless the original one leaves.
        if(tickCount>=nextScan&&(phase()!=Phase.RETREAT||!valid(prey)))scan(l);
        if(!valid(prey)){
            if(roaming!=null)endRoam();
            closeTicks=0;lookAtPrey(false);
            if(prey==null)phaseAge=0;
            if(noPrey==0){clearPath();stopMining();setTarget(null);}
            if(++noPrey>=(natural()?200:20)){
                if(natural())stage(Phase.FLEE);
                else if(prey!=null)waitForPrey();
            }
            return;
        }
        noPrey=0;
        double alert=Awareness.alert(this,prey);
        visible=recognizes(prey,alert);if(roaming==null)lookAtPrey(visible&&phase()!=Phase.RETREAT);if(!visible)closeTicks=0;
        // Track a patch of ground, not the velocity field of a remote player.
        // Small steps and turning in place still count as standing one's ground.
        if(!visible||phase()!=Phase.HUNT||prey.isInWater()||distanceToSqr(prey)>100){
            stationary=0;anchor=null;
        }else if(anchor==null||prey.position().distanceToSqr(anchor)>.32*.32){
            stationary=0;anchor=prey.position();
        }else stationary=Math.min(20,stationary+1);
        if(visible){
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
        if(!visible&&phase()==Phase.HUNT&&tickCount%5==0&&block==null){
            var trail=Encounter.of(l).trails.get(prey.getUUID());
            if(trail!=null)listenFor(trail.sound);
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
                if(++patience>=20*Vorax.SHORE.get()||lost>=44){stage(Phase.FLEE);return;}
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
        // An upright hunter strikes down with its hands. Keep the existing
        // reach even when its eyes are high above a crouching player.
        if(visible&&gap<(lowPosture()?1.93:2.04)&&Math.abs(Math.min(getEyeY(),getY()+2.34)-prey.getEyeY())<1.85){
            stopMining();clearPath();face(prey.position());
            if(action()==IDLE&&stable()&&makeRoom())return;
            if(tickCount>=attackAt&&!swimming&&getTarget()==prey&&action()==IDLE)attack();
            return;
        }
        // Carry the chase through short blind turns. Never start another
        // scream after losing the trail or while waiting at a barricade.
        if(!waitingForSight&&(visible&&getTarget()==prey||lost<18&&followingRoute)&&
            action()==IDLE&&block==null&&!opening()&&phaseAge>=3&&tickCount>=nextCry&&
            tickCount-lastWalk<=2&&hasRunway(gap))vocal(CHASE);
        // A breath can betray a close, searching hunter without giving it a target.
        if(!visible&&lost>10&&gap<9&&distanceToSqr(prey)<81&&block==null&&tickCount>=nearAt)
            murmur(NEARBY,162);
        if(tickCount>=styleUntil){
            styleUntil=tickCount+70+random.nextInt(76);
            ambush=!opening()&&visible&&gap>9&&stable()&&upright()&&random.nextFloat()<.22f?highRoute():null;
            cling=ambush!=null;
            nextPlan=0;
        }
        if(ambush!=null&&(position().distanceToSqr(Vec3.atBottomCenterOf(ambush))<.22||gap<3.25||lost>18||unreachable>1)){
            ambush=null;cling=false;nextPlan=0;
        }
        if(!visible&&tickCount%5==0)listen(l);
        goal=ambush!=null?ambush:BlockPos.containing(lastKnown.add(visible?Vec3.ZERO:drift.scale(Math.min(lost,7))));
        if((!visible||!connected)&&(block!=null||tickCount%4==0)&&mine(l))return;
        if(block!=null)stopMining();
        if(!visible&&lost>20&&tickCount-lastEvidence>20&&tickCount>=breachUntil){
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
        if(visible&&side()==Direction.DOWN&&Math.abs(lastKnown.y-getY())<.68&&gap<2.7&&intent.y==0){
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
    // Step back under our own power. A wall, liquid or a drop can prevent
    // recovery. In that case a grip is unavailable until there is room.
    private boolean makeRoom(){
        Vec3 delta=position().subtract(prey.position()).multiply(1,0,1);
        double distance=delta.length();
        if(distance>=BUFFER-.002)return false;
        Vec3 back=distance>.01?delta.scale(1/distance):getViewVector(1).multiply(-1,0,-1).normalize();
        Vec3 retreat=back.scale(Math.min(.18,BUFFER-distance));
        AABB feet=getBoundingBox().move(retreat);
        if(!space(getBoundingBox().expandTowards(retreat))||
            level().noBlockCollision(this,feet.deflate(.22,0,.22).move(0,-.08,0))||
            level().containsAnyLiquid(feet.move(0,-.08,0)))return false;
        intent=retreat;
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
        if(edge!=null&&position().distanceToSqr(Vec3.atBottomCenterOf(edge.pos()))>.004)return false;
        double height=getY()-lastKnown.y;
        if(height<1.35||height>9||position().subtract(lastKnown).horizontalDistanceSqr()>38)return false;
        // Finish a deliberate roof approach before leaving the wall.
        if(side()!=Direction.UP&&ambush!=null&&ambush.getY()>getY()+.35)return false;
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
        if(springEye==null||prey!=getTarget()||prey.isInWater()||Impact.downed(prey))return;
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
        Surface s=new Surface(level());
        double heading=drift.horizontalDistanceSqr()>.001?Math.atan2(drift.z,drift.x):random.nextDouble()*Math.PI*2;
        BlockPos previous=exit;exit=null;
        for(int i=0;i<10;i++){
            double a=heading+i*2.399963;
            int d=3+random.nextInt(4);
            BlockPos q=s.nearFloor(BlockPos.containing(lastKnown.add(Math.cos(a)*d,0,Math.sin(a)*d)),2);
            if(q==null||level().canSeeSky(q)||q.distManhattan(blockPosition())<3||previous!=null&&q.distManhattan(previous)<3)continue;
            exit=q;nextPlan=0;return;
        }
    }
    private void listen(ServerLevel l){
        // Placing blocks carries a few blocks through stone. It never resets the escape timer.
        if(!hasSeen)return;
        double nearest=64;BlockPos here=null;
        for(var e:Encounter.of(l).plugs.entrySet()){
            BlockPos q=e.getKey();
            if(!e.getValue().owner().equals(prey.getUUID())||e.getValue().expiry()-l.getGameTime()<820)continue;
            double d=position().distanceToSqr(Vec3.atCenterOf(q));
            // Prefer a floor plug over an overhead remnant left after crawling underneath.
            if(q.getY()==blockPosition().getY()&&d<nearest&&l.getBlockState(q).is(e.getValue().block().getBlock())){nearest=d;here=q;}
        }
        if(here!=null){lastKnown=Vec3.atBottomCenterOf(here);drift=Vec3.ZERO;exit=null;breachUntil=tickCount+10;}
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
    private boolean seekCover(){
        nextCover=tickCount+54+random.nextInt(22);
        Surface s=new Surface(level());
        Corner choice=Corner.find(this,s,lastKnown,lastCorner,orbit,!hasSeen);
        if(choice==null)return false;
        var route=s.find(blockPosition(),choice.feet(),false,Math.min(128,Vorax.BUDGET.get()));
        searches++;visited+=route.expanded();
        if(!route.reached()||route.steps().size()>16)return false;
        double floor=Math.min(11.7,position().distanceTo(lastKnown)-.25);
        for(var step:route.steps())if(step.face()!=Direction.DOWN||Vec3.atBottomCenterOf(step.pos()).distanceTo(lastKnown)<floor)return false;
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
        if(position().distanceToSqr(Vec3.atBottomCenterOf(corner.feet()))>.055){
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
        else if(tickCount==exposeAt+36&&tickCount>=noiseAt)murmur(INHALE,33);
        return true;
    }
    private void beginStare(double gap){
        watchFor-=phaseAge;
        stares++;stareFor=gap<11.6?69+random.nextInt(36):53+random.nextInt(42);
        bluff=!feinted&&random.nextFloat()<.55f;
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
    // One opening detour, still on the stalking clock. Never take a shortcut
    // through a lit camp or use the target selector to grant player awareness.
    private boolean roam(ServerLevel l,double gap){
        Forage f=roaming;
        if(visible&&gap<6.25||watchFor-phaseAge<=45||tickCount<withdrawUntil)return false;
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
            orbit=-orbit;
            if(visible&&random.nextBoolean()&&beginRetreat(gap))return true;
            return false;
        }
        if(tickCount>=f.until||visible&&gap<10||eyeContact(gap)&&f.meal==null&&goal!=null)return false;
        if(tickCount%6==0){
            var trail=Encounter.of(l).trails.get(prey.getUUID());
            if(trail!=null&&listenFor(trail.sound))return false;
        }
        if(tickCount<f.wait)return true;
        if(f.meal!=null){
            if(!f.meal.isAlive()||f.meal.level()!=l||distanceToSqr(f.meal)>144||
                !Encounter.clear(l,getEyePosition(),f.meal.getEyePosition(),this))return false;
            if(distanceToSqr(f.meal)<1.42*1.42&&stable()&&upright()&&action()==IDLE){
                if(!f.contact(this,l)||watchFor-phaseAge<TAKE+RELEASE_MEAL+60)return false;
                face(f.meal.position());goal=null;clearPath();
                if(getViewVector(1).dot(f.meal.position().subtract(position()).normalize())<.88)return true;
                f.biteAt=tickCount+TAKE;
                f.stillAt=CHEW+4+random.nextInt(10);
                f.leaveAt=RELEASE_MEAL+random.nextInt(16);
                entityData.set(STRIKE_TICK,(int)l.getGameTime()+TAKE);
                entityData.set(GAZE,f.meal.getId());
                act(FEED,TAKE+f.leaveAt+1);return true;
            }
        }
        if(tickCount>=f.nextLook&&(goal==null||f.meal!=null&&!goal.equals(f.meal.blockPosition()))){
            BlockPos q=f.choose(this,l,lastKnown);
            if(q!=null&&f.meal==null&&eyeContact(gap))return false;
            if(q!=null&&(goal==null||!goal.equals(q))){
                var r=new Surface(l).find(blockPosition(),q,false,Math.min(112,Vorax.BUDGET.get()));
                visited+=r.expanded();searches++;
                if(!r.reached()||r.steps().size()>15)return false;
                for(var step:r.steps()){
                    if(step.face()!=Direction.DOWN||!Forage.dark(l,step.pos())||
                        Vec3.atBottomCenterOf(step.pos()).distanceToSqr(lastKnown)<81)return false;
                }
                clearPath();goal=planned=q;path=r.steps();connected=true;unreachable=0;
                nextPlan=f.until+1;
            }
        }
        if(goal==null)return false;
        if(position().distanceToSqr(Vec3.atBottomCenterOf(goal))<.13){
            if(f.meal!=null)return false;
            goal=null;clearPath();f.wait=tickCount+17+random.nextInt(20);
            f.nextLook=f.wait;return true;
        }
        if(edge==null&&path.isEmpty()||edge!=null&&!Forage.dark(l,edge.pos()))return false;
        walk(f.meal==null?.104:.138);return true;
    }
    private boolean readyToHunt(double gap){
        // Standoffs don't reset patience. A sustained opening can end
        // the random extra wait, but a single frame at a bend cannot.
        observing++;
        if(visible&&prey.isInWater()){
            openingTicks=0;
            return phaseAge>=watchFor&&observing>=20*Vorax.WATCH.get();
        }
        if(!visible||gap>24||roaming!=null){
            openingTicks=0;return false;
        }
        double away=prey.getLookAngle().dot(watchEyes().subtract(prey.getEyePosition()).normalize());
        boolean exposed=gap<=18&&away<-.20&&!prey.isCrouching();
        openingTicks=exposed?Math.min(30,openingTicks+1):0;
        if(observing<20*Vorax.WATCH.get())return false;
        if(openingTicks>=18)return true;
        return phaseAge>=watchFor&&lost==0&&stable()&&
            (gap<=14||phaseAge>=watchFor+65);
    }
    private void stalk(ServerLevel level,double gap){
        if(visible&&gap<=STARE_RANGE&&(phaseAge>=12||stares>0)&&roaming==null&&!prey.isInWater()){
            if(!springAtPrey())challenge();
            return;
        }
        if(provoked||readyToHunt(gap)){challenge();return;}
        int memory=20*Vorax.MEMORY.get();
        if(!visible&&phaseAge>=watchFor&&tickCount-lastEvidence>memory&&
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
        if(corner==null)eyeTicks=0;
        if(watchCorner(gap))return;
        if(caught&&tickCount<creepUntil){
            clearPath();goal=null;faceCover();return;
        }

        if(!visible&&tickCount%5==0){
            var trail=Encounter.of(level).trails.get(prey.getUUID());
            if(trail!=null&&trail.sound!=null&&trail.sound.time()>heardAt&&audible(trail.sound)){
                heardAt=trail.sound.time();lastKnown=trail.sound.point();drift=Vec3.ZERO;
                lastEvidence=tickCount;gap=position().distanceTo(lastKnown);
            }
        }
        // In winding caves a fixed radius can keep both parties on
        // opposite sides of a wall. Approach the last clue until there
        // is a view, then return to the usual stalking distance.
        if(!visible&&closing&&gap>7&&stable()&&exposure.containsKey(prey.getId())){
            // Hold the first clear sightline while recognition builds.
            face(lastKnown);return;
        }
        // Match a walking caver through a bend before stopping to sniff.
        // Ease off as soon as the player comes back into view. Keep the
        // destination on the last confirmed footprint when sight is broken.
        boolean lagging=visible&&(gap>19||closing&&gap>15.5)&&!caught;
        if((lagging||!visible&&gap>3.5&&(closing||!hasSeen||lost>16))&&unreachable<3){
            if(action()==SNIFF||action()==LISTEN)act(IDLE,0);
            closing=true;cling=false;goal=BlockPos.containing(lastKnown);
            walk(gap>19?.265:gap>13?.218:.137);
            return;
        }
        if(closing){
            closing=false;clearPath();goal=null;
            nextCover=nextChoice=tickCount+12;
        }
        if(!detourConsidered&&hasSeen){
            detourConsidered=true;
            if(gap>15&&!caught&&Vorax.FEED.get()&&random.nextInt(4)==0){
                beginRoam();return;
            }
        }
        if(watchFor-phaseAge<=42&&visible&&gap<=18&&stable()){faceCover();return;}
        boolean creeping=tickCount<creepUntil;
        if(action()==IDLE&&gap<25&&tickCount>=nextCover&&tickCount>=nextChoice&&stable()&&seekCover())return;
        if(visible&&gap<11.6){
            if(action()==LISTEN||action()==SNIFF)act(IDLE,0);
            if(tickCount>=nextChoice||goal==null||Vec3.atBottomCenterOf(goal).distanceTo(lastKnown)<12){
                shade(false);nextChoice=tickCount+28;
            }
            walk(.177);return;
        }
        if(!creeping&&gap>8&&sense(level))return;
        if(!creeping&&watchFor-phaseAge>165)stalkVoice(gap);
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
            nextSense=creepUntil+14;orbit=-orbit;
            return;
        }
        if(phaseAge==17)murmur(INHALE,33);
        if(phaseAge==53&&stareFor>=80)murmur(GROWL,40);
        if(phaseAge<stareFor||lookAway!=0)return;
        if(bluff&&beginRetreat(gap))return;
        if(observing<20*Vorax.WATCH.get()||stares==1&&watchFor>120&&random.nextBoolean()){
            stage(Phase.STALK);
            nextStare=tickCount+135;orbit=-orbit;hesitate=tickCount+8;
        }else challenge();
    }

    // One committed feint per encounter. Score a short fan of dry landings,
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
            Vec3 at=Vec3.atBottomCenterOf(q);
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
        for(var step:route.steps())if(Vec3.atBottomCenterOf(step.pos()).distanceTo(lastKnown)<gap-.5)return false;
        retreatFromCombat=phase()==Phase.HUNT;
        stage(Phase.RETREAT);
        feinted=true;retreatStart=position();listenUntil=0;
        goal=planned=cover;connected=true;unreachable=0;
        path=route.steps();nextPlan=tickCount+16;
        return true;
    }
    private void retreat(ServerLevel level,double gap){
        if(provoked||visible&&(listenUntil>0?gap<hideGap-2||gap<4.5:phaseAge>14&&gap<3.25)){
            challenge();return;
        }
        if(tickCount<withdrawUntil)return;
        if(listenUntil==0){
            if(goal!=null&&position().distanceToSqr(Vec3.atBottomCenterOf(goal))<.10&&stable()){
                clearPath();goal=null;hideGap=gap;
                listenUntil=tickCount+93+random.nextInt(59);
                // The sound of the fight itself must never trip the ambush.
                heardAt=checkedNoise=scentAt=level.getGameTime();
                entityData.set(EAR,orbit);act(LISTEN,25);
            }else if(phaseAge>85||unreachable>1){
                if(visible||position().distanceToSqr(retreatStart)<16)challenge();
                else stage(Phase.FLEE);
            }else walk(.285);
            return;
        }
        var trail=Encounter.of(level).trails.get(prey.getUUID());
        var noise=trail==null?null:trail.sound;
        if(noise!=null&&noise.time()>checkedNoise){
            checkedNoise=noise.time();
            if(listenFor(noise)){
                face(attention);
                challenge();return;
            }
        }
        if(tickCount>=listenUntil){
            if(visible&&observing<20*Vorax.WATCH.get()&&!retreatFromCombat){
                stage(Phase.STALK);nextStare=tickCount+80;
            }else if(visible)challenge();else stage(Phase.FLEE);
        }
    }
    private void shade(boolean fleeing){
        Surface s=new Surface(level());
        Vec3 anchor=lastKnown==null?position():lastKnown;
        double angle=Math.atan2(getZ()-anchor.z,getX()-anchor.x);
        double max=Double.NEGATIVE_INFINITY;
        BlockPos pick=null;
        boolean creeping=!fleeing&&tickCount<creepUntil;
        // Alternate between hiding the silhouette and showing it down a dark sight line.
        boolean glimpse=!fleeing&&(creeping||lost>46||!hasSeen||random.nextInt(4)==0);
        double radius=anchor.distanceTo(position());
        double distance=fleeing?19:creeping?Mth.clamp(radius-4,13,16):glimpse?15:16+random.nextInt(3);
        nextChoice=creeping?creepUntil:tickCount+(fleeing?26:51+random.nextInt(44));
        if(!creeping&&!fleeing&&random.nextInt(4)==0)orbit=-orbit;
        for(int i=0;i<26;i++){
            // Include the straight passage in narrow caves where side steps aren't viable.
            double turn=i<3?0:(random.nextDouble()-.2)*orbit*(creeping?.92:1.94);
            double a=angle+(fleeing?(random.nextDouble()-.5)*1.95:turn);
            double d=distance+(creeping?random.nextInt(3)-1:random.nextInt(7)-2);
            if(!fleeing&&(d<12.4||d>20.5))continue;
            BlockPos q=s.nearFloor(BlockPos.containing(anchor.add(d*Math.cos(a),0,d*Math.sin(a))),4);
            if(q==null||level().canSeeSky(q))continue;
            Vec3 to=Vec3.atCenterOf(q);
            double score=-level().getBrightness(LightLayer.BLOCK,q)*1.36-position().distanceTo(to)*.31+random.nextDouble()*3;
            if(fleeing)score+=to.distanceTo(anchor);
            else{
                double side=Math.sin(turn)*orbit;
                if(visible&&prey.getLookAngle().dot(to.subtract(anchor).normalize())>.65)score-=glimpse?1:6;
                boolean open=Encounter.clear(level(),to.add(0,.86,0),anchor.add(0,1.45,0),this);
                score+=open==glimpse?5:0;
                score+=side*(creeping?4:2.5);
                if(creeping)score-=Math.abs(d-distance)*1.25+position().distanceTo(to)*.55;
                else if(to.distanceToSqr(position())<5)score-=5;
            }
            if(score>max){max=score;pick=q;}
        }
        if(pick==null&&fleeing)pick=BlockPos.containing(position().add(position().subtract(anchor).normalize().scale(11)));
        if(pick==null&&!fleeing&&position().distanceTo(anchor)>21)pick=BlockPos.containing(anchor.lerp(position(),.5));
        if(pick==null&&!fleeing&&radius<12)pick=BlockPos.containing(position().add(position().subtract(anchor).normalize().scale(5)));
        goal=pick;cling=fleeing&&random.nextFloat()<.32f;
        if(!fleeing)hesitate=tickCount+(creeping?0:random.nextInt(26));
        nextPlan=0;
    }
    private BlockPos highRoute(){
        Surface s=new Surface(level());
        BlockPos wall=null;
        for(int h=3;h<=8;h++){
            for(double t:new double[]{.79,.53,.28}){
                BlockPos b=BlockPos.containing(position().lerp(lastKnown,t)).above(h-1);
                if((s.support(b)&(Surface.ROOF|Surface.FLOOR))==Surface.ROOF)return b;
                if(h==3)for(Direction d:Surface.SIDES)for(int j=0;j<4;j++){
                    BlockPos q=b.relative(d,j);
                    if((s.support(q)&Surface.WALLS)!=0&&!s.floor(q)&&wall==null)wall=q;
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
                Vec3 v=Vec3.atBottomCenterOf(q);
                double score=v.distanceTo(forecast)*1.6+v.distanceTo(position())*.23-3*Math.cos(a-around-arc);
                if(v.distanceTo(position())<1.6)score+=6;
                if(!Encounter.clear(level(),v.add(0,.74,0),lastKnown.add(0,1.4,0),this))score+=7;
                if(score<min){min=score;best=q;}
                break;
            }
        }
        goal=best;cling=false;nextChoice=tickCount+21+random.nextInt(10);nextPlan=0;
    }
    private void clearPath(){path.clear();edge=null;planned=null;nextPlan=0;}
    private void walk(double speed){
        if(goal==null)return;
        if(edge!=null&&atNode(edge,Vec3.atBottomCenterOf(edge.pos()).subtract(position())))edge=null;
        // A stair has a transient, unsupported lip. Keep its landing
        // together with it when the target changes direction mid-stride.
        boolean lip=edge!=null&&!path.isEmpty()&&(edge.grade()==1||path.getFirst().grade()==-1);
        // A budget-limited route can still advance dozens of cells. Don't
        // discard those steps, or count a failure, just because time passed.
        if(!lip&&tickCount>=nextPlan&&(planned==null||edge==null&&path.isEmpty()||!planned.equals(goal))){
            // Finish the current edge first to avoid diagonal collisions on frequent retargets.
            BlockPos start=edge==null?blockPosition():edge.pos();
            if(edge!=null&&!new Surface(level()).open(start)){edge=null;start=blockPosition();}
            Surface graph=new Surface(level());
            BlockPos end=goal;
            if((phase()==Phase.HUNT||closing)&&ambush==null&&graph.open(goal)&&!graph.floor(goal)){
                // A jumping player's feet, or a sound above a step, need
                // a walkable destination rather than a wall attachment.
                BlockPos landing=graph.nearFloor(goal,2);
                if(landing!=null)end=landing;
            }
            Surface.Route route=graph.find(start,end,cling,Vorax.BUDGET.get());
            searches++;visited+=route.expanded();path=route.steps();connected=route.reached();
            unreachable=connected||!path.isEmpty()?0:unreachable+1;planned=goal;
            nextPlan=tickCount+(phase()==Phase.STALK?21:connected?5:10);
        }
        if(edge==null&&!path.isEmpty())edge=path.removeFirst();
        // A cached route may have lost its floor, or gained a barricade.
        // Check only the immediate destination. Stair lips have no floor.
        if(edge!=null&&edge.grade()==0&&(path.isEmpty()||path.getFirst().grade()!=-1)){
            var cell=level().getBlockState(edge.pos());
            if(!cell.getFluidState().isEmpty()||!cell.getCollisionShape(level(),edge.pos()).isEmpty()||
                !sturdy(edge.pos().relative(edge.face()),edge.face().getOpposite())){
                clearPath();return;
            }
        }
        if(edge==null){
            if(phase()==Phase.HUNT&&connected&&planned!=null&&!planned.equals(goal))nextPlan=0;
            if(phase()==Phase.HUNT){
                face(lastKnown);
                if(!connected&&unreachable>=2&&lost>0&&lost<90)frustrated();
            }
            return;
        }
        // Gain the height over the approach to the lip. Keep the full swept
        // volume in open space and retain the ordered corner for low ceilings.
        if(edge.face()==Direction.DOWN&&!path.isEmpty()){
            Surface.Step after=path.getFirst();
            if((edge.grade()==0&&after.grade()==1)||(edge.grade()==-1&&after.grade()==0&&after.face()==Direction.DOWN)){
                Vec3 reach=Vec3.atBottomCenterOf(after.pos()).subtract(position());
                if(reach.horizontalDistanceSqr()>.035&&reach.horizontalDistanceSqr()<=2.1&&
                    space(SIZE[LOW].makeBoundingBox(position()).expandTowards(reach))){
                    edge=new Surface.Step(path.removeFirst().pos(),Direction.DOWN,after.grade()==1?1:-1);
                }
            }
        }
        if(phase()==Phase.STALK&&!closing&&roaming==null&&Vec3.atBottomCenterOf(edge.pos()).distanceToSqr(lastKnown)<11.55*11.55&&
           Vec3.atBottomCenterOf(edge.pos()).distanceToSqr(lastKnown)<position().distanceToSqr(lastKnown)){
            clearPath();goal=null;nextChoice=Math.min(nextChoice,tickCount+13);
            if(corner!=null)tuckAway();
            return;
        }
        Vec3 delta=Vec3.atBottomCenterOf(edge.pos()).subtract(position());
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
            speed=Math.min(speed,.365)*1.24;
        }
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
            if(next.face()==Direction.DOWN&&next.grade()==0&&line.y==0&&
                    line.dot(delta)>=(hauling?distance*.998:-.001)&&roof(next.pos())==height){
                Vec3 extra=delta.add(line.scale(speed-distance));
                if(space(getBoundingBox().expandTowards(extra))){
                    intent=extra;edge=path.removeFirst();
                }
            }
        }
        Vec3 heading=edge.pos().getCenter();
        if(!path.isEmpty()&&edge.face()==Direction.DOWN){
            double lead=Mth.clamp(1-delta.length(),0,.81);
            heading=heading.lerp(path.getFirst().pos().getCenter(),lead);
        }
        face(heading);
    }
    // Inspect only the next two floor cells. No extra path searches while
    // kneeling. A continuous roof costs one stop, not one stop per block.
    private int roof(BlockPos p){
        if(!level().getBlockState(p).getCollisionShape(level(),p).isEmpty())return 0;
        if(!level().getBlockState(p.above()).getCollisionShape(level(),p.above()).isEmpty())return LOW;
        return level().getBlockState(p.above(2)).getCollisionShape(level(),p.above(2)).isEmpty()?0:BENT;
    }
    private boolean lowerForOpening(Vec3 delta){
        if(edge.face()!=Direction.DOWN||edge.grade()!=0||side()!=Direction.DOWN||Math.abs(delta.y)>.05){
            cancelEntry();return false;
        }
        int ahead=roof(edge.pos());
        if(!path.isEmpty()&&delta.horizontalDistanceSqr()<.45*.45){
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
        if(ahead>Math.max(under,entryDepth)){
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
    private static boolean atNode(Surface.Step step,Vec3 delta){
        return delta.lengthSqr()<.000025&&(step.grade()==0||Math.abs(delta.y)<1e-7);
    }
    private boolean space(AABB box){
        AABB b=box.deflate(.001);
        return level().noBlockCollision(this,b)&&!level().containsAnyLiquid(b);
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
    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps){
        // A long server correction can cross several solid treads. Blending
        // through that stone would leave no space for a wrist or even a torso.
        if(level().isClientSide&&distanceToSqr(x,y,z)>36&&action()!=LEAP){
            moveTo(x,y,z,yaw,pitch);
            setOldPosAndRot();
            steps=0;
        }
        // Two ticks between tracking packets. Preserve the loaded catch
        // instead of smoothing the next pull over the one before it.
        if(pullMark()!=0)steps=Math.min(steps,2);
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
                if(++stalls>3){clearPath();stalls=0;unreachable++;if(unreachable>=3)nextChoice=0;}
            }else stalls=0;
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
        if(phase()!=Phase.HUNT||!hasSeen||tickCount<nextRage||action()!=IDLE)return false;
        nextRage=tickCount+180;blockedUntil=tickCount+18;
        nextSense=Math.max(nextSense,blockedUntil+24);
        // A breakable obstruction gets a warning snarl. Save the full
        // scream and the wide jaw for the far face of the opening.
        if(block!=null)vocal(SNARL);
        else{act(ROARING,18);vocal(ANGER);}
        frustrations++;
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
        if(!pos.equals(block)||state!=barricade){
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
        if(!valid(p)||p!=prey||p.isPassenger()||p.isInWater()||getTarget()!=p||!see(p)||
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
            // Grounded jaws only. This is a normal hit, distinct from the rare lift and execution.
            strikeTarget=prey;hitAt=tickCount+BITE_CONTACT;
            entityData.set(STRIKE_TICK,(int)level().getGameTime()+BITE_CONTACT);
            act(SNAP,SNAP_TIME);attackAt=tickCount+39;
            return;
        }
        if(!upright())return;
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
        strikeTarget=prey;commitment=prey.position();
        int draw=windup(move),duration=draw+recovery(move);
        hitAt=tickCount+draw;
        entityData.set(STRIKE_TICK,(int)level().getGameTime()+draw);
        act(move,duration);attackAt=tickCount+duration+(move==REEL?3:9);
        vocal(switch(move){case HAMMER->ANGER;case REEL->SNARL;case MAUL->SNATCH;default->GROWL;});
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
        boolean exposed=sight&&p==prey&&getTarget()==p&&!p.isInWater();
        if(tickCount<hitAt){
            // The shoulders commit first. The eyes can still follow a dodge.
            if(exposed&&hitAt-tickCount>(move==HAMMER?9:move==MAUL?6:4))commitment=p.position();
            face(commitment);
            if(exposed&&stable())makeRoom();
            return;
        }
        strikeTarget=null; // Spend the attempt, including misses, exactly once.
        if(!exposed)return;
        double reach=move==REEL?2.58:move==HAMMER?2.22:2.04;
        double radius=move==HAMMER?.91:move==MAUL?1.03:1.42;
        Vec3 aim=p.position().add(0,Math.min(p.getEyeHeight(),move==REEL?.78:1.34),0);
        if(distanceToSqr(p)>reach*reach||p.position().subtract(commitment).horizontalDistanceSqr()>radius*radius||
            getViewVector(1).dot(p.position().subtract(position()).normalize())<-.05||
            !Encounter.clear(level(),getEyePosition(),aim,this))return;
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
        if(!valid(held)||Impact.downed(held)||held.isPassenger()||held.isInWater()||distanceToSqr(held)>12||!see(held)){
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
