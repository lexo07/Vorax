package io.github.lexlavelock.vorax;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.*;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.util.*;

/** One search, one cache. The graph represents foot cells, each attached to a solid face.
 * A transition over a lip has two ordered moves, so vertical corners never get cut. */
public final class Surface {
    static final Direction[] DIR = Direction.values();
    static final Direction[] SIDES = {Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    static final int FLOOR=1, ROOF=2, WALLS=60, SOLID=64, BAD=128;
    static final int[][] DIAG={{1,1},{1,-1},{-1,1},{-1,-1}};
    final Level level;
    final Long2IntOpenHashMap cells=new Long2IntOpenHashMap(112);
    // The node is the cell above a tread. Only non-integral supports need
    // an extra entry, shared by all visits to the node during this search.
    private final Long2DoubleOpenHashMap drops=new Long2DoubleOpenHashMap();
    // Floor checks dominate a pursuit. Resolve the other five faces only
    // when there is no footing or the hunter is deliberately climbing.
    private static final int PROBED=256, CHECKED_FLOOR=512;
    public int expanded;
    public Surface(Level level){ this.level=level; cells.defaultReturnValue(-1); }

    // A Surface belongs to one synchronous decision. All probes stay
    // in loaded chunks, and the next decision gets a fresh view.
    // Adjacent lanes often straddle a chunk seam. The four parity
    // slots retain both sides, including the corner of four chunks.
    private final net.minecraft.world.level.chunk.LevelChunk[] chunks=
        new net.minecraft.world.level.chunk.LevelChunk[4];
    private BlockState loaded(BlockPos p){
        int x=p.getX()>>4,z=p.getZ()>>4;
        int slot=(x&1)|((z&1)<<1);
        var chunk=chunks[slot];
        if(chunk==null||chunk.getPos().x!=x||chunk.getPos().z!=z){
            chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk==null)return null;
            chunks[slot]=chunk;
        }
        return chunk.getBlockState(p);
    }
    // An open hinged door still occupies three sixteenths of the cell.
    // The low hull fits off-centre. Only admit two matching, thin, dry
    // panels over level ground. Do not infer passability from OPEN alone.
    private static final int DOOR=1<<14;
    private boolean hasDoors;
    static Direction doorLane(Level level,BlockPos p,BlockState state){
        if(!(state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)||
            !state.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)||
            state.getValue(net.minecraft.world.level.block.DoorBlock.HALF)!=
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER||
            !state.getFluidState().isEmpty())return null;
        BlockPos head=p.above();
        BlockState upper=level.getBlockState(head);
        if(!upper.is(state.getBlock())||!upper.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)||
            upper.getValue(net.minecraft.world.level.block.DoorBlock.HALF)!=
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER||
            !upper.getFluidState().isEmpty()||tread(level,p.below())!=1)return null;
        var a=state.getCollisionShape(level,p);
        var b=upper.getCollisionShape(level,head);
        if(a.isEmpty()||b.isEmpty())return null;
        var bounds=a.bounds().minmax(b.bounds());
        if(bounds.maxX<=.1875)return Direction.EAST;
        if(bounds.minX>=.8125)return Direction.WEST;
        if(bounds.maxZ<=.1875)return Direction.SOUTH;
        if(bounds.minZ>=.8125)return Direction.NORTH;
        return null;
    }
    private Direction lane(BlockPos p){
        if(!hasDoors)return null;
        int v=cells.get(p.asLong());
        return v<0||(v&DOOR)==0?null:DIR[(v>>15)&7];
    }
    int cell(BlockPos p){
        int c=cells.get(p.asLong());
        if(c!=-1) return c;
        if(!level.isInWorldBounds(p)||!level.getWorldBorder().isWithinBounds(p)) c=BAD;
        else {
            BlockState b=loaded(p);
            if(b==null||!Wading.allowed(level,p,b) || b.is(Blocks.FIRE)||b.is(Blocks.SOUL_FIRE)||b.is(Blocks.POWDER_SNOW)||b.is(Blocks.CACTUS)||b.is(Blocks.MAGMA_BLOCK)) c=BAD;
            else if(b.isAir()||b.getCollisionShape(level,p).isEmpty())c=0;
            else if(b.getBlock() instanceof net.minecraft.world.level.block.DoorBlock){
                Direction d=doorLane(level,p,b);
                c=SOLID;
                if(d!=null){
                    hasDoors=true;
                    c=DOOR|PROBED|CHECKED_FLOOR|FLOOR|d.ordinal()<<15;
                }
            }else c=SOLID;
        }
        cells.put(p.asLong(),c);
        return c;
    }
    // The planner owns the route. Steering may only bend it across a
    // supported strip with room for the full upright collision box.
    // This scratch space lives with one hunter. Cache columns within a
    // single move only, never whole chunks or results from another tick.
    static final class Sweep {
        private final byte[] cells=new byte[256];
        private final BlockPos.MutableBlockPos p=new BlockPos.MutableBlockPos();
        private int y,top;
        private double base;
        void begin(double feet,double height){
            java.util.Arrays.fill(cells,(byte)0);
            y=Mth.ceil(feet-.0001);
            base=feet-y+1;
            top=Mth.ceil(feet+height-.0001);
        }
        private boolean clear(Level level,int x,int z){
            // Candidate lines stay within six blocks of this tick's origin.
            int i=(x&15)|((z&15)<<4);
            if(cells[i]!=0)return cells[i]==1;
            cells[i]=-1;
            p.set(x,y-1,z);
            if(!level.isInWorldBounds(p)||!level.getWorldBorder().isWithinBounds(p))return false;
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            if(chunk==null)return false;
            var b=chunk.getBlockState(p);
            if(b.is(Blocks.MAGMA_BLOCK)||b.is(Blocks.CACTUS)||b.is(Blocks.POWDER_SNOW)||
               Math.abs(tread(level,p,b)-base)>.0001)return false;
            for(int k=y;k<top;k++){
                p.setY(k);
                b=chunk.getBlockState(p);
                if(!b.isAir()&&(!Wading.allowed(level,p,b)||b.is(Blocks.FIRE)||b.is(Blocks.SOUL_FIRE)||
                     b.is(Blocks.POWDER_SNOW)||!b.getCollisionShape(level,p).isEmpty()))return false;
            }
            cells[i]=1;
            return true;
        }
        // Separating axes for a swept square and a block column. Check
        // the complete diagonal, including corners between samples.
        boolean line(Level level,Vec3 a,Vec3 b){
            double dx=b.x-a.x,dz=b.z-a.z;
            double r=.49,limit=(r+.5)*(Math.abs(dx)+Math.abs(dz));
            int x0=Mth.floor(Math.min(a.x,b.x)-r),x1=Mth.floor(Math.max(a.x,b.x)+r);
            int z0=Mth.floor(Math.min(a.z,b.z)-r),z1=Mth.floor(Math.max(a.z,b.z)+r);
            for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++){
                if(Math.abs((x+.5-a.x)*dz-(z+.5-a.z)*dx)>limit+1e-8)continue;
                if(!clear(level,x,z))return false;
            }
            return true;
        }
    }
    private BlockPos blockedFrom,blockedTo;
    void avoid(BlockPos origin,BlockPos destination){
        blockedFrom=origin;blockedTo=destination;
    }
    private boolean blocked(BlockPos a,BlockPos b) {
        return blockedFrom!=null&&blockedFrom.equals(a)&&blockedTo.equals(b);
    }

    // A slab's top may be inside its block. Do not grant side or roof
    // contact to that empty half, or allow balancing on a fence or spike.
    static double tread(Level level,BlockPos below){
        return tread(level,below,level.getBlockState(below));
    }
    private static double tread(Level level,BlockPos below,BlockState state){
        if(state==null)return 0;
        if(state.is(Blocks.POINTED_DRIPSTONE)||!state.getFluidState().isEmpty()&&
            !state.getFluidState().is(net.minecraft.tags.FluidTags.WATER))return 0;
        if(state.isFaceSturdy(level,below,Direction.UP))return 1;
        var shape=state.getCollisionShape(level,below);
        if(shape.isEmpty())return 0;
        AABB box=shape.bounds();
        if(box.maxY>1||box.minX>.12||box.minZ>.12||box.maxX<.88||box.maxZ<.88)return 0;
        // Stairs use their upper tread. At cell centre the feet straddle
        // the riser. Never put the collision box in the upper half.
        if(!state.is(net.minecraft.tags.BlockTags.STAIRS)&&
            shape.max(Direction.Axis.Y,.5,.5)<box.maxY-.001)return 0;
        return box.maxY;
    }
    double footY(BlockPos pos){
        floor(pos);
        return pos.getY()-drops.get(pos.asLong());
    }
    Vec3 feet(BlockPos p){
        return new Vec3(p.getX()+.5,footY(p),p.getZ()+.5);
    }
    BlockPos feetCell(BlockPos raw){
        if(cell(raw)==SOLID&&floor(raw.above())&&drops.containsKey(raw.above().asLong()))return raw.above();
        return raw;
    }
    boolean spikes(BlockPos p){
        for(Direction d:DIR){
            BlockPos q=p.relative(d);
            if(cell(q)==SOLID&&level.getBlockState(q).is(Blocks.POINTED_DRIPSTONE))return true;
        }
        return false;
    }
    // Resting poses extend past the collision box. This is only for
    // selecting a post, never a surcharge on each pathfinding node.
    boolean clearPose(BlockPos feet,int height){
        var at=new BlockPos.MutableBlockPos();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)for(int y=0;y<height;y++){
            BlockState state=loaded(at.setWithOffset(feet,x,y,z));
            if(state==null||state.is(Blocks.POINTED_DRIPSTONE))return false;
        }
        return true;
    }
    // A ray hitting a spike, chain or fence does not conceal a silhouette.
    static boolean cover(Hunter h,Vec3 from,Vec3 to){
        Level l=h.level();
        var hit=l.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,h));
        if(hit.getType()!=HitResult.Type.BLOCK)return false;
        BlockPos pos=hit.getBlockPos();
        BlockState state=l.getBlockState(pos);
        return !state.is(Blocks.POINTED_DRIPSTONE)&&state.isFaceSturdy(l,pos,hit.getDirection());
    }
    boolean open(BlockPos p){return (cell(p)&(BAD|SOLID))==0;}
    boolean floor(BlockPos p){
        int flags=cell(p);
        if(flags!=0)return (flags&FLOOR)!=0;
        BlockPos below=p.below();
        double h=cell(below)==SOLID?tread(level,below,loaded(below)):0;
        long id=p.asLong();
        cells.put(id,h>0?CHECKED_FLOOR|FLOOR:CHECKED_FLOOR);
        if(h>0&&h<1)drops.put(id,1-h);
        return h>0;
    }
    int support(BlockPos p){
        int flags=cell(p);
        if((flags&PROBED)!=0)return flags&63;
        if((flags&(BAD|SOLID))!=0)return 0;
        int m=floor(p)?FLOOR:0;
        for(Direction d:DIR){
            if(d==Direction.DOWN)continue;
            BlockPos n=p.relative(d);
            if(cell(n)!=SOLID)continue;
            BlockState state=loaded(n);
            if(state!=null&&!state.is(Blocks.POINTED_DRIPSTONE)&&state.isFaceSturdy(level,n,d.getOpposite()))m|=1<<d.ordinal();
        }
        cells.put(p.asLong(),CHECKED_FLOOR|PROBED|m);
        return m;
    }
    BlockPos nearFloor(BlockPos p,int span){
        for(int i=0;i<=span;i++){
            if(floor(p.below(i)))return p.below(i);
            if(i>0&&floor(p.above(i)))return p.above(i);
        }
        return null;
    }
    static Direction face(int mask,Direction last,boolean spider){
        // Walking next to a wall is still a floor route. Mount the face
        // at the first unsupported cell of the climb.
        if((mask&FLOOR)!=0)return Direction.DOWN;
        if(last!=Direction.DOWN&&(mask&(1<<last.ordinal()))!=0)return last;
        if((mask&ROOF)!=0&&(spider||last.getAxis().isHorizontal()))return Direction.UP;
        for(Direction d:SIDES)if(d!=last.getOpposite()&&(mask&(1<<d.ordinal()))!=0)return d;
        if((mask&WALLS)!=0)return last.getOpposite();
        return (mask&FLOOR)!=0?Direction.DOWN:Direction.UP;
    }
    public record Step(BlockPos pos, Direction face, int grade,double y,boolean transfer,Direction offset) {
        public Step(BlockPos p,Direction face,int grade,double y,boolean transfer){this(p,face,grade,y,transfer,null);}
        public Step(BlockPos p,Direction face,int grade,double y){this(p,face,grade,y,false);}
        Step(BlockPos p,Direction face,int grade){this(p,face,grade,p.getY());}
        Step(BlockPos p,Direction face){this(p,face,0);}
        public Vec3 feet(){
            double x=pos.getX()+.5,z=pos.getZ()+.5;
            if(offset!=null){x+=offset.getStepX()*.09375;z+=offset.getStepZ()*.09375;}
            return new Vec3(x,y,z);
        }
    }
    public record Route(ArrayDeque<Step> steps,boolean reached,double cost,int expanded){}
    private record Node(BlockPos pos,Direction face,Node from,BlockPos via,double cost,double rank) implements Comparable<Node> {
        public int compareTo(Node other){int order=Double.compare(rank,other.rank);
            return order!=0?order:Double.compare(other.cost,cost);}
    }
    static double distance(BlockPos a,BlockPos b){
        int x=Math.abs(a.getX()-b.getX()),z=Math.abs(a.getZ()-b.getZ());
        return Math.max(x,z)+.414*Math.min(x,z)+Math.abs(a.getY()-b.getY());
    }
    private final PriorityQueue<Node> queue=new PriorityQueue<>();
    // Two arrivals at a corner may have different legal exits. Keep a
    // separate cost per occupied face, without allocating wall maps on a walk.
    private final Long2DoubleOpenHashMap[] costs=new Long2DoubleOpenHashMap[6];
    private Long2DoubleOpenHashMap prices(Direction side){
        int i=side.ordinal();
        if(costs[i]==null){
            costs[i]=new Long2DoubleOpenHashMap(side==Direction.DOWN?64:16);
            costs[i].defaultReturnValue(Double.POSITIVE_INFINITY);
        }
        return costs[i];
    }
    private BlockPos goal;
    private boolean spider,groundRoute,climbing;

    private double priority(BlockPos pos,Direction face,double cost){
        double distance=distance(pos,goal);
        if(climbing)return cost+distance*3.1;
        return cost+distance*(spider?1.8:1.33)+(face==Direction.DOWN||!groundRoute?0:18);
    }
    // One floor frontier has run dry. Reuse the existing contact
    // frontier and price an ascent against the remaining distance,
    // without paying a second search budget or forcing a climb.
    private void considerClimb(){
        climbing=true;
        var pending=queue.toArray(Node[]::new);
        queue.clear();
        for(var a:pending)if(prices(a.face).get(a.pos.asLong())>=a.cost)
            queue.add(new Node(a.pos,a.face,a.from,a.via,a.cost,priority(a.pos,a.face,a.cost)));
    }

    private void offer(Node from,BlockPos dest,BlockPos via,double dist){
        if(blocked(from.pos,dest)||!open(dest))return;
        if(hasDoors){
            Direction in=lane(from.pos),out=lane(dest);
            if(via!=null&&lane(via)!=null)return;
            if(in!=null||out!=null){
                Direction shift=in!=null?in:out;
                if(via!=null||from.face!=Direction.DOWN||!floor(dest)||!floor(from.pos)||
                   from.pos.distManhattan(dest)!=1||from.pos.getY()!=dest.getY()||
                   from.pos.get(shift.getAxis())!=dest.get(shift.getAxis())||
                   in!=null&&out!=null&&in!=out||
                   drops.containsKey(from.pos.asLong())||drops.containsKey(dest.asLong()))return;
            }
        }
        double g=from.cost+dist;
        if(floor(dest)){
            attach(from,dest,via,Direction.DOWN,g);
            return;
        }
        // Only an unsupported cell needs a grip. A ceiling cannot be
        // reached by flipping straight up from the floor.
        int mask=support(dest);
        if(mask==0)return;
        if(from.face!=Direction.DOWN&&(mask&(1<<from.face.ordinal()))!=0)
            attach(from,dest,via,from.face,g);
        for(Direction side:DIR){
            if(side==Direction.DOWN||side==from.face||side==from.face.getOpposite())continue;
            if((mask&(1<<side.ordinal()))!=0)attach(from,dest,via,side,g);
        }
    }
    private void attach(Node from,BlockPos dest,BlockPos via,Direction side,double g){
        var price=prices(side);
        long id=dest.asLong();
        if(g>=price.get(id))return;
        if(side!=from.face&&from.face!=Direction.DOWN&&side!=Direction.DOWN)
            g+=spider?.55:1.6;
        if(via!=null&&(side!=Direction.DOWN||from.face!=Direction.DOWN)){
            // The only unsupported part of cresting a wall is the turn
            // around its solid top edge. Verify both ends of that edge.
            Direction lip=Direction.fromDelta(dest.getX()-from.pos.getX(),0,dest.getZ()-from.pos.getZ());
            if(via.getY()>from.pos.getY()){
                if(from.face!=lip||side!=Direction.DOWN||drops.containsKey(id))return;
            }else if(from.face!=Direction.DOWN||side!=lip.getOpposite()||drops.containsKey(from.pos.asLong()))return;
        }
        if(side==Direction.DOWN&&from.face==Direction.UP)return;
        if(side==Direction.DOWN&&from.face==Direction.DOWN){
            double rise=dest.getY()-from.pos.getY()+drops.get(from.pos.asLong())-drops.get(dest.asLong());
            // Vertical moves through unsupported space belong to a climb.
            if(Math.abs(rise)>1.001)return;
            if(via==null&&Math.abs(rise)>.001)g+=.42*Math.abs(rise);
        }
        if(spider)g+=side==Direction.DOWN?.64:side==Direction.UP?0:.08;
        else if(side!=Direction.DOWN){
            // Mounting loads the whole body. In a low corridor, walking a few
            // extra cells is faster than rolling onto the ceiling and back.
            if(from.face==Direction.DOWN)g+=groundRoute?9.5:2.8;
            else g+=groundRoute?1.12:.62;
        }
        if(side==Direction.DOWN){
            // Pay for stopping to fold only on entry. A long, necessary
            // crawl still has to compete with a detour through the walls.
            if(!open(dest.above()))g+=open(from.pos.above())?2.3:.18;
            else if(!open(dest.above(2)))g+=open(from.pos.above(2))?.95:.06;
            if(from.from!=null&&from.face==side&&from.pos.getY()==dest.getY()&&
                !from.pos.subtract(from.from.pos).equals(dest.subtract(from.pos)))g+=.09;
        }
        // Prefer room for the full body over mounting a wall beside a
        // stalactite. Keep a narrow passage legal when it is the only way.
        if(side!=Direction.DOWN&&spikes(dest))g+=4;
        else if(side==Direction.DOWN&&cell(dest.above())==SOLID&&level.getBlockState(dest.above()).is(Blocks.POINTED_DRIPSTONE))g+=2;
        if(g>=price.get(id))return;
        price.put(id,g);
        queue.add(new Node(dest,side,from,via,g,priority(dest,side,g)));
    }
    private boolean touchesWall(BlockPos p){
        for(Direction side:SIDES)if(cell(p.relative(side))==SOLID)return true;
        return false;
    }


    // On a dry, level stretch, the useful turns occur at an opening, a
    // blocked run or the target's row or column. Scan to those points
    // instead of flooding the area between two turns. The ordinary
    // contact search still handles climbs, steps and changes of posture.
    private int clearance,remaining;
    private static final int FLAT_CHECK=1024, CLEARANCE_SHIFT=11;
    private boolean mixed;
    private double flatDrop;
    private int clearance(BlockPos p){
        return !open(p.above())?0:open(p.above(2))?2:1;
    }
    private boolean levelGround(BlockPos p){
        int old=cell(p);
        // Keep the straight-run shortcuts on unshifted centres. A door
        // needs the explicit approach and exit waypoints below.
        if((old&DOOR)!=0){mixed=true;return false;}
        if((old&FLAT_CHECK)==0){
            if(!floor(p)){
                if(!mixed&&old==SOLID&&open(p.above())&&floor(p.above()))mixed=true;
                return false;
            }
            old=cell(p)|FLAT_CHECK|(clearance(p)<<CLEARANCE_SHIFT);
            cells.put(p.asLong(),old);
        }
        // Cache the terrain, never its match with this particular start.
        // Slabs, paths or carpet can form a continuous level passage.
        if((old>>CLEARANCE_SHIFT)==clearance&&
           (drops.isEmpty()||drops.get(p.asLong())==flatDrop))return true;
        mixed=true;
        return false;
    }
    private boolean arc(BlockPos a,BlockPos b,ArrayDeque<Step> output){
        int dx=b.getX()-a.getX(),dz=b.getZ()-a.getZ();
        int width=Math.abs(dx),depth=Math.abs(dz),n=Math.max(width,depth);
        BlockPos last=a;
        for(int i=1;i<=n;i++){
            BlockPos p=a.offset(Integer.signum(dx)*((width*i+n/2)/n),0,Integer.signum(dz)*((depth*i+n/2)/n));
            if(!levelGround(p)||blocked(last,p))return false;
            if(p.getX()!=last.getX()&&p.getZ()!=last.getZ()&&
                (!levelGround(new BlockPos(last.getX(),p.getY(),p.getZ()))||
                 !levelGround(new BlockPos(p.getX(),p.getY(),last.getZ()))))return false;
            if(output!=null)output.addLast(new Step(p,Direction.DOWN,0,p.getY()-flatDrop));
            last=p;
        }
        return true;
    }
    private void scan(Node here,Direction dir,Long2DoubleOpenHashMap price){
        BlockPos p=here.pos;
        if(here.from!=null&&Direction.getNearest(here.from.pos.getX()-p.getX(),0,here.from.pos.getZ()-p.getZ())==dir)return;
        Direction left=dir.getCounterClockWise(),right=dir.getClockWise();
        boolean a=false,b=false;
        int steps=0;
        while(remaining-->0&&steps<24){
            BlockPos next=p.relative(dir);
            if(!levelGround(next)||blocked(p,next))break;
            if(steps==0){
                a=levelGround(p.relative(left));b=levelGround(p.relative(right));
            }
            ++steps;
            p=next;
            if(p.get(dir.getAxis())==goal.get(dir.getAxis()))break;
            boolean l=levelGround(p.relative(left)),r=levelGround(p.relative(right));
            if(l&&!a||r&&!b)break;
            a=l;b=r;
        }
        if(steps==0)return;
        double cost=here.cost+steps;
        if(price.get(p.asLong())<=cost)return;
        price.put(p.asLong(),cost);
        queue.add(new Node(p,Direction.DOWN,here,null,cost,cost+p.distManhattan(goal)*2.0));
    }
    // Try a shallow sidestep around a single outcrop along an otherwise
    // straight corridor. Both shoulders, both bends and the far end must
    // be clear at the same height. Leave longer detours to the search.
    private Route detour(BlockPos start,BlockPos before){
        int length=before.distManhattan(goal);
        if(length<2||length>36)return null;
        Direction along=Direction.getNearest(goal.getX()-before.getX(),0,goal.getZ()-before.getZ());
        Direction left=along.getCounterClockWise();
        BlockPos first=before.relative(along);
        BlockPos after=null;
        for(int i=1;i<=4;i++){
            int offset=(i+1)/2*(i%2==0?1:-1);
            if(!levelGround(first.relative(left,offset)))continue;
            if(after==null){
                after=goal;
                while(after.distManhattan(first)>1&&levelGround(after.relative(along,-1)))
                    after=after.relative(along,-1);
            }
            var enter=before.relative(left,offset);
            var leave=after.relative(left,offset);
            if(!levelGround(enter)||!levelGround(leave))continue;
            var steps=new ArrayDeque<Step>();
            if(!arc(start,enter,steps)||!arc(enter,leave,steps)||
               !arc(leave,goal,steps))continue;
            expanded=3;
            double cost=distance(start,enter)+distance(enter,leave)+distance(leave,goal);
            return new Route(steps,true,cost*(clearance==2?1:clearance==1?1.06:1.18),expanded);
        }
        return null;
    }
    // A straight scan can find a valid L around a pillar or a pool,
    // even though most of both long legs cross an open chamber. Pull
    // the bend inward and check both swept diagonals. Limit attempts
    // to the first few bends, and keep a tight passage exactly as found.
    private BlockPos nearCorner(BlockPos a,BlockPos p,BlockPos b){
        int x=b.getX()+a.getX()-2*p.getX(),z=b.getZ()+a.getZ()-2*p.getZ();
        for(int i=3;i>0;i--){
            BlockPos q=p.offset((int)Math.round(x*i*.125),0,(int)Math.round(z*i*.125));
            if(!q.equals(p)&&arc(a,q,null)&&arc(q,b,null))return q;
        }
        return p;
    }
    // Compare the walk, not just the destination. Ordinary chases never
    // pay for this. For an optional stalking move, test the two shoulders
    // of a bright patch without opening a new path search. Either valid
    // lane must keep headroom, footing and the current stand-off distance.
    Route inShade(Route direct,BlockPos from,Vec3 quarry,int hand,double margin){
        var line=direct.steps();
        if(!direct.reached()||line.size()<6||line.size()>18||quarry==null)return direct;
        int peak=0;
        double exposure=0;
        BlockPos hot=null;
        for(var step:line){
            if(step.face()!=Direction.DOWN||step.grade()!=0||step.transfer()||step.offset()!=null)
                return direct;
            int light=glare(step.pos());
            if(light>peak){peak=light;hot=step.pos();}
            exposure+=light*light;
        }
        if(peak<4||exposure<36)return direct;
        BlockPos start=feetCell(from),end=line.getLast().pos();
        if(start.getY()!=end.getY()||!floor(start)||clearance(start)!=2||
            Math.max(glare(start),glare(end))>peak-2)return direct;
        double x=end.getX()-start.getX(),z=end.getZ()-start.getZ();
        double length=Math.sqrt(x*x+z*z);
        if(length<5||length>19)return direct;
        double when=Mth.clamp(((hot.getX()-start.getX())*x+(hot.getZ()-start.getZ())*z)/
                (length*length),.32,.68);
        double reach=Math.min(4.2,length*.39)/length;
        Route best=direct;
        double ceiling=exposure*.69;
        clearance=2;flatDrop=drops.get(start.asLong());
        for(int i=0;i<2;i++){
            int sign=(hand<0?-1:1)*(i==0?1:-1);
            int dx=(int)Math.round(when*x-sign*z*reach),dz=(int)Math.round(when*z+sign*x*reach);
            BlockPos through=start.offset(dx,0,dz);
            var steps=new ArrayDeque<Step>();
            if(!arc(start,through,steps)||!arc(through,end,steps)||steps.size()>18)continue;
            double cost=0,risk=0;
            BlockPos p=start;
            for(var step:steps){
                BlockPos pos=step.pos();
                cost+=p.getX()!=pos.getX()&&p.getZ()!=pos.getZ()?1.414214:1;
                // Stay within the same monitoring band. A detour that
                // pulls us out of it would force an immediate about-face.
                double gap=step.feet().distanceToSqr(quarry);
                if(gap<margin*margin||gap>18.95*18.95||level.canSeeSky(pos)){
                    risk=Double.MAX_VALUE;break;
                }
                int light=glare(pos);
                risk+=light*light;
                p=pos;
                if(risk>=ceiling)break;
            }
            if(cost>direct.cost()+4.3||cost>direct.cost()*1.48)continue;
            risk+=Math.max(0,cost-direct.cost())*4;
            if(risk>=ceiling)continue;
            best=new Route(steps,true,cost,direct.expanded());
            ceiling=risk;
        }
        return best;
    }
    private int glare(BlockPos pos){
        return Math.max(0,level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos.above())-6);
    }



    private Route flat(BlockPos start,int budget){
        clearance=clearance(start);
        flatDrop=drops.get(start.asLong());
        mixed=false;
        if(!levelGround(start)||!levelGround(goal))return null;
        var steps=new ArrayDeque<Step>();
        if(arc(start,goal,steps)){
            expanded=1;
            return new Route(steps,true,distance(start,goal)*(clearance==2?1:clearance==1?1.06:1.18),expanded);
        }
        if(mixed)return null;
        if(budget>=48&&steps.size()>0&&
           (goal.getX()==start.getX()||goal.getZ()==start.getZ())){
            Route shortcut=detour(start,steps.getLast().pos());
            if(shortcut!=null)return shortcut;
        }
        int limit=Math.min(64,budget/3);
        remaining=Math.min(budget*3,800);
        var price=prices(Direction.DOWN);
        price.clear();queue.clear();
        price.put(start.asLong(),0);
        queue.add(new Node(start,Direction.DOWN,null,null,0,0));
        while(!queue.isEmpty()&&expanded<limit&&remaining>0){
            Node node=queue.poll();
            if(price.get(node.pos.asLong())<node.cost)continue;
            ++expanded;
            if(node.pos.equals(goal)){
                if(mixed&&node.cost>distance(start,goal)*1.4)return null;
                var points=new ArrayDeque<BlockPos>();
                for(Node k=node;k.from!=null;k=k.from)points.addFirst(k.pos);
                // Cut across open turns only if BOTH shoulders fit.
                int bends=2;
                steps.clear();BlockPos last=start;double cost=0;
                while(!points.isEmpty()){
                    BlockPos p=points.removeFirst();
                    if(!points.isEmpty()){
                        BlockPos q=points.getFirst();
                        if(last.getX()!=q.getX()&&last.getZ()!=q.getZ()){
                            if(arc(last,q,null))p=points.removeFirst();
                            else if(bends>0&&clearance==2&&last.distManhattan(p)>=4&&
                                    p.distManhattan(q)>=4&&last.distManhattan(q)<=48&&
                                    (last.getX()==p.getX()||last.getZ()==p.getZ())){
                                p=nearCorner(last,p,q);
                                bends--;
                            }
                        }
                    }
                    if(!arc(last,p,steps))return null;
                    cost+=distance(last,p);last=p;
                }
                return new Route(steps,true,cost*(clearance==2?1:clearance==1?1.06:1.18),expanded);
            }
            price.put(node.pos.asLong(),-1);
            for(Direction dir:SIDES)scan(node,dir,price);
        }
        return null;
    }


    // Two ground frontiers head toward the opposite endpoint. One may
    // discover the only exit from a dead end while the other is in open
    // space. A meeting has to match the exact height, not just the column.
    private static final class Front {
        final BlockPos target;
        final Long2ObjectOpenHashMap<Node> seen=new Long2ObjectOpenHashMap<>(64);
        final PriorityQueue<Node> open=new PriorityQueue<>();
        final boolean reverse;
        int count;
        Front(BlockPos start,BlockPos goal,boolean back){
            reverse=back;target=goal;
            var root=new Node(start,Direction.DOWN,null,null,0,0);
            seen.put(start.asLong(),root);open.add(root);
        }
        Node poll(){
            while(!open.isEmpty()){
                Node n=open.poll();
                if(seen.get(n.pos.asLong())==n)return n;
            }
            return null;
        }
    }
    private Route join(Node a,Node b){
        var list=new ArrayDeque<BlockPos>();
        for(Node n=a;n!=null;n=n.from)list.addFirst(n.pos);
        for(Node n=b.from;n!=null;n=n.from)list.addLast(n.pos);
        // Leave every grade, doorway and tunnel contact in order.
        // If two searches met at the mouth of a passage, straighten
        // the remaining open run only once, when accepting the route.
        BlockPos end=list.getLast(),start=end;
        int n=0;
        if(clearance(end)==2){
            double drop=drops.get(end.asLong());
            var it=list.descendingIterator();
            it.next();
            while(it.hasNext()&&n<20){
                var cell=it.next();
                if(cell.getY()!=end.getY()||clearance(cell)!=2||drops.get(cell.asLong())!=drop)break;
                n++;start=cell;
            }
            if(n>=5&&start.getX()!=end.getX()&&start.getZ()!=end.getZ()&&distance(start,end)<n-.5){
                clearance=2;flatDrop=drop;
                if(arc(start,end,null)){
                    for(int i=0;i<n;i++)list.removeLast();
                    var prefix=alongGround(list,a.cost+b.cost-n);
                    arc(start,end,prefix.steps());
                    return new Route(prefix.steps(),true,prefix.cost()+distance(start,end),expanded);
                }
            }
        }
        return alongGround(list,a.cost+b.cost);
    }

    // The caller has already tested each consecutive pair with move().
    // Keep the same corner and step clearance rules for short retreats.
    Route alongGround(ArrayDeque<BlockPos> list,double cost){
        var steps=new ArrayDeque<Step>();
        BlockPos prev=list.removeFirst();
        while(!list.isEmpty()){
            BlockPos p=list.removeFirst();
            if(!list.isEmpty()){
                BlockPos q=list.getFirst();
                if(q.getY()==prev.getY()&&q.getY()==p.getY()&&q.getX()!=prev.getX()&&q.getZ()!=prev.getZ()
                   &&!blocked(prev,q)&&clearance(prev)==clearance(q)&&
                   (drops.isEmpty()||drops.get(prev.asLong())==drops.get(q.asLong())&&
                       drops.get(prev.asLong())==drops.get(p.asLong()))){
                    BlockPos other=prev.offset(q.getX()-p.getX(),0,q.getZ()-p.getZ());
                    if(floor(other)&&lane(other)==null&&
                       (drops.isEmpty()||drops.get(other.asLong())==drops.get(prev.asLong()))&&
                       clearance(p)>=clearance(q)&&clearance(other)>=clearance(q)){
                        p=list.removeFirst();cost-=.586;
                    }
                }
            }
            double from=footY(prev),to=footY(p);
            if(Math.abs(from-to)>.001)
                steps.addLast(new Step(from<to?prev:p,Direction.DOWN,from<to?1:0,Math.max(from,to),true));
            steps.addLast(new Step(p,Direction.DOWN,to<from-.001?-1:0,to));prev=p;
        }
        return new Route(steps,true,cost,expanded);
    }

    BlockPos move(BlockPos p,Direction dir,boolean reverse){
        BlockPos q=p.relative(dir);
        if(!floor(q)){
            if(cell(q)==SOLID&&open(p.above())&&floor(q.above()))q=q.above();
            else if(open(q)&&floor(q.below()))q=q.below();
            else return null;
        }
        if(hasDoors&&(lane(p)!=null||lane(q)!=null))return null;
        if(reverse?blocked(q,p):blocked(p,q))return null;
        if(!drops.isEmpty()&&Math.abs(q.getY()-p.getY()+drops.get(p.asLong())-drops.get(q.asLong()))>1.001)return null;
        return q;
    }
    // Trace a straight run until a side opens, a wall intervenes or
    // we can turn toward the target. There are two independent limits:
    // the normal node budget, and a cap on the length of all scans.
    private int probe;
    private Route ray(Front a,Front b,Node here,Direction dir){
        if(here.from!=null&&here.from.pos.getX()-here.pos.getX()==dir.getStepX()&&
           here.from.pos.getZ()-here.pos.getZ()==dir.getStepZ())return null;
        Direction left=dir.getCounterClockWise(),right=dir.getClockWise();
        BlockPos p=here.pos;
        Node first=here;
        int high=clearance(p);
        boolean l=false,r=false;
        for(int steps=0;steps<16&&probe-->0;steps++){
            BlockPos q=move(p,dir,a.reverse);
            if(q==null)break;
            long id=q.asLong();
            var previous=a.seen.get(id);
            double g=here.cost+1;
            if(previous!=null&&previous.cost<=g)break;
            if(steps==0){l=move(p,left,a.reverse)!=null;r=move(p,right,a.reverse)!=null;}
            int room=clearance(q);
            g+=.86*Math.abs(q.getY()-p.getY()+drops.get(p.asLong())-drops.get(q.asLong()));
            if(room==0)g+=high==0?.18:2.3;
            else if(room==1)g+=high==2?.95:.06;
            if(previous!=null&&previous.cost<=g)break;
            double rank=g+WEIGHT*(q.distManhattan(a.target)+Math.abs(q.getY()-a.target.getY())*.2);
            here=new Node(q,Direction.DOWN,here,null,g,rank);
            var join=b.seen.get(id);
            if(join!=null)return a.reverse?join(join,here):join(here,join);
            a.seen.put(id,here);
            p=q;
            high=room;
            if(q.get(dir.getAxis())==a.target.get(dir.getAxis()))break;
            boolean nl=move(p,left,a.reverse)!=null,nr=move(p,right,a.reverse)!=null;
            if(nl&&!l||nr&&!r)break;
            l=nl;r=nr;
        }
        if(here!=first)a.open.add(here);
        return null;
    }
    private Route bridge(BlockPos start,int limit){
        Front out=new Front(start,goal,false),in=new Front(goal,start,true);
        probe=Math.min(1050,(limit-expanded)*7);
        while(expanded<limit && probe>0){
            Front a=out.open.size()+out.count*BALANCE<=in.open.size()+in.count*BALANCE?out:in;
            Front b=a==out?in:out;
            Node here=a.poll();
            if(here==null){
                considerClimb();
                return null;
            }
            ++expanded;++a.count;
            for(Direction dir:SIDES){
                var result=ray(a,b,here,dir);if(result!=null)return result;
            }
        }
        return null;
    }

    private static final double WEIGHT=1.6;
    private static final int BALANCE=6;

    public Route find(BlockPos start,BlockPos end,boolean preferCling,int budget){
        return find(start,Direction.DOWN,end,preferCling,budget);
    }
    Route find(BlockPos start,Direction grip,BlockPos end,boolean preferCling,int budget){
        start=feetCell(start);end=feetCell(end);
        goal=end;spider=preferCling;expanded=0;climbing=false;
        groundRoute=!spider&&floor(start)&&Math.abs(start.getY()-end.getY())<=2&&floor(end);
        if(groundRoute&&start.getY()==end.getY()&&start.distManhattan(end)>0&&start.distManhattan(end)<budget){
            Route fast=flat(start,budget);
            if(fast!=null)return fast;
        }
        for(var price:costs)if(price!=null)price.clear();
        queue.clear();
        int mask=floor(start)?FLOOR:support(start);
        Direction side=mask==0?Direction.DOWN:face(mask,grip,spider);
        var best=new Node(start,side,null,null,0,0);
        queue.add(best);prices(side).put(start.asLong(),0);
        double nearest=distance(start,goal);
        // Most paths finish in a few expansions. If we instead keep
        // opening cells around a dividing wall, look for a way around
        // from both ends. Keep the existing frontier for a climb if
        // the two searches don't meet, with a single shared budget.
        boolean tried=false;
        int split=Math.min(42,Math.max(10,budget/6));
        while(!queue.isEmpty()&&expanded<budget){
            if(!tried&&expanded>=split&&budget>=64){
                tried=true;
                if(!preferCling&&floor(start)&&floor(end)&&Math.abs(start.getY()-end.getY())<=6){
                    Route alt=bridge(start,Math.min(expanded+172,budget-Math.min(24,budget/10)));
                    if(alt!=null)return alt;
                }
            }
            Node a=queue.poll();BlockPos p=a.pos;
            var price=prices(a.face);
            if(price.get(p.asLong())<a.cost)continue;
            // Never spend a second expansion on the same contact.
            price.put(p.asLong(),-1);
            expanded++;
            double d=distance(p,goal);
            if(d<nearest||d==nearest&&a.cost<best.cost){nearest=d;best=a;}
            if(d==0)break;
            if(a.face!=Direction.DOWN||open(p.above())&&touchesWall(p.above()))
                offer(a,p.above(),null,1.04);
            if(a.face!=Direction.DOWN)offer(a,p.below(),null,1);
            for(Direction dir:SIDES){
                BlockPos q=p.relative(dir);
                if(open(q)){
                    offer(a,q,null,1);
                    if(!floor(q)&&open(q.below()))offer(a,q.below(),q,1.9);
                } else if(cell(q)==SOLID&&open(p.above()))offer(a,q.above(),p.above(),1.96);
            }
            for(int[] delta:DIAG){
                int x=delta[0],z=delta[1];
                BlockPos left=p.offset(x,0,0),right=p.offset(0,0,z);
                if(open(left)&&open(right)){
                    if(hasDoors&&(lane(left)!=null||lane(right)!=null))continue;
                    var next=p.offset(x,0,z);
                    // Both inside corners must admit the same shoulders as
                    // the endpoints. Otherwise take the two cardinal steps.
                    if(a.face==Direction.DOWN){
                        if(!floor(left)&&!floor(right))continue;
                        if(!floor(next))continue;
                        if(!drops.isEmpty()){
                            double high=Math.max(footY(p),footY(next));
                            if(floor(left)&&footY(left)>high+.001||floor(right)&&footY(right)>high+.001)continue;
                        }
                        int head=open(p.above())&&open(next.above())?
                            (open(p.above(2))&&open(next.above(2))?2:1):0;
                        if(head>=1&&(!open(left.above())||!open(right.above())))continue;
                        if(head==2&&(!open(left.above(2))||!open(right.above(2))))continue;
                    }
                    // Keep contact across diagonals, including roof traversals.
                    if(a.face==Direction.DOWN||(support(next)&(1<<a.face.ordinal()))!=0&&
                        ((support(left)|support(right))&(1<<a.face.ordinal()))!=0)
                        offer(a,next,null,1.414);
                }
            }
        }
        var path=new ArrayDeque<Step>();
        for(Node a=best;a.from!=null;a=a.from){
            double y=a.face==Direction.DOWN?footY(a.pos):a.pos.getY();
            double last=a.from.face==Direction.DOWN?footY(a.from.pos):a.from.pos.getY();
            boolean ground=a.from.face==Direction.DOWN&&a.face==Direction.DOWN;
            boolean up=y>last+.001,down=y<last-.001;
            Direction enter=lane(a.pos),leave=lane(a.from.pos);
            path.addFirst(new Step(a.pos,a.face,ground&&down?-1:0,y,false,enter));
            // Shift one cell early, hold the same line through the doorway
            // and centre only when the trailing edge is clear of the panel.
            if(enter!=null&&leave==null)
                path.addFirst(new Step(a.from.pos,Direction.DOWN,0,last,false,enter));
            else if(leave!=null&&enter==null)
                path.addFirst(new Step(a.pos,Direction.DOWN,0,y,false,leave));
            if(ground&&(up||down)){
                // Rise before crossing the lip, descend only after clearing it.
                // The two waypoints may share a BlockPos on a half step.
                BlockPos lip=a.via!=null?a.via:up?a.from.pos:a.pos;
                path.addFirst(new Step(lip,Direction.DOWN,up?1:0,Math.max(last,y),true));
            }else if(a.via!=null){
                Direction lip=Direction.fromDelta(a.pos.getX()-a.from.pos.getX(),0,a.pos.getZ()-a.from.pos.getZ());
                boolean climbing=a.via.getY()>a.from.pos.getY();
                path.addFirst(new Step(a.via,climbing?lip:lip.getOpposite(),climbing?1:-1,a.via.getY(),true));
            }
        }
        return new Route(path,nearest==0,best.cost,expanded);
    }
}
