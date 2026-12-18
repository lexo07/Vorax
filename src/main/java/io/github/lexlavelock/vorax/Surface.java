package io.github.lexlavelock.vorax;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.*;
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
    final Long2IntOpenHashMap cells=new Long2IntOpenHashMap(256);
    // Bit 8 marks a resolved support mask. All stored values retain the open/solid distinction.
    public int expanded;
    public Surface(Level level){ this.level=level; cells.defaultReturnValue(-1); }

    int cell(BlockPos p){
        int c=cells.get(p.asLong());
        if(c!=-1) return c;
        if(!level.isInWorldBounds(p)||!level.hasChunkAt(p)||!level.getWorldBorder().isWithinBounds(p)) c=BAD;
        else {
            BlockState b=level.getBlockState(p);
            if(!b.getFluidState().isEmpty() || b.is(Blocks.FIRE)||b.is(Blocks.SOUL_FIRE)||b.is(Blocks.POWDER_SNOW)||b.is(Blocks.CACTUS)||b.is(Blocks.MAGMA_BLOCK)) c=BAD;
            else c=b.isAir()||b.getCollisionShape(level,p).isEmpty()?0:SOLID;
        }
        cells.put(p.asLong(),c);
        return c;
    }
    boolean open(BlockPos p){return (cell(p)&(BAD|SOLID))==0;}
    int support(BlockPos p){
        int flags=cell(p);
        if((flags&256)!=0)return flags&63;
        if(flags!=0)return 0;
        int m=0;
        for(Direction d:DIR){
            BlockPos n=p.relative(d);
            if(cell(n)==SOLID&&level.getBlockState(n).isFaceSturdy(level,n,d.getOpposite())) m|=1<<d.ordinal();
        }
        cells.put(p.asLong(),256|m);
        return m;
    }
    boolean floor(BlockPos p){return (support(p)&FLOOR)!=0;}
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
    public record Step(BlockPos pos, Direction face, int grade) {
        Step(BlockPos p,Direction face){this(p,face,0);}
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
    private final Long2DoubleOpenHashMap costs=new Long2DoubleOpenHashMap();
    private BlockPos goal;
    private boolean spider;
    private void offer(Node from,BlockPos dest,BlockPos via,double dist){
        double g=from.cost+dist;
        if(costs.get(dest.asLong())<=g)return;
        int mask=support(dest);
        if(mask==0)return;
        Direction side=face(mask,from.face,spider);
        // A switch from one side of a fissure to the other would roll
        // the entire rig 180 degrees in a single step. Turn a supported
        // corner instead, or pay for the longer continuous floor route.
        if(side!=from.face&&from.face!=Direction.DOWN&&side!=Direction.DOWN){
            if(side==from.face.getOpposite())return;
            g+=spider?.55:1.6;
        }
        if(via!=null&&(side!=Direction.DOWN||from.face!=Direction.DOWN)){
            Direction lip=Direction.fromDelta(dest.getX()-from.pos.getX(),0,dest.getZ()-from.pos.getZ());
            Direction contact=via.getY()>from.pos.getY()?lip:lip.getOpposite();
            if((support(via)&(1<<contact.ordinal()))==0||
               from.face==contact.getOpposite()||side==contact.getOpposite())return;
        }
        if(spider)g+=side==Direction.DOWN?.64:side==Direction.UP?0:.08;
        else if(side!=Direction.DOWN)g+=from.face==Direction.DOWN?2.8:.62;
        if(side==Direction.DOWN){
            // Pay for stopping to fold only on entry. A long, necessary
            // crawl still has to compete with a detour through the walls.
            if(!open(dest.above()))g+=open(from.pos.above())?2.3:.18;
            else if(!open(dest.above(2)))g+=open(from.pos.above(2))?.95:.06;
            if(from.from!=null&&from.face==side&&from.pos.getY()==dest.getY()&&
                !from.pos.subtract(from.from.pos).equals(dest.subtract(from.pos)))g+=.09;
        }
        if(g>=costs.get(dest.asLong()))return;
        costs.put(dest.asLong(),g);
        queue.add(new Node(dest,side,from,via,g,g+distance(dest,goal)*1.22));
    }
    public Route find(BlockPos start,BlockPos end,boolean preferCling,int budget){
        goal=end; spider=preferCling; expanded=0;
        costs.clear(); costs.defaultReturnValue(Double.POSITIVE_INFINITY);queue.clear();
        int mask=support(start);
        var best=new Node(start,mask==0?Direction.DOWN:face(mask,Direction.DOWN,spider),null,null,0,0);
        queue.add(best); costs.put(start.asLong(),0);
        double nearest=distance(start,goal);
        while(!queue.isEmpty()&&expanded<budget){
            Node a=queue.poll();BlockPos p=a.pos;
            if(costs.get(p.asLong())<a.cost)continue;
            expanded++;
            double d=distance(p,goal);
            if(d<nearest||d==nearest&&a.cost<best.cost){nearest=d;best=a;}
            if(d==0)break;
            offer(a,p.above(),null,1.04);
            offer(a,p.below(),null,1);
            for(Direction dir:SIDES){
                BlockPos q=p.relative(dir);
                if(open(q)){
                    offer(a,q,null,1);
                    if(open(q.below()))offer(a,q.below(),q,1.9);
                } else if(cell(q)==SOLID&&open(p.above()))offer(a,q.above(),p.above(),1.96);
            }
            for(int[] delta:DIAG){
                int x=delta[0],z=delta[1];
                BlockPos left=p.offset(x,0,0),right=p.offset(0,0,z);
                if(open(left)&&open(right)){
                    var next=p.offset(x,0,z);
                    // Both inside corners must admit the same shoulders as
                    // the endpoints. Otherwise take the two cardinal steps.
                    if(a.face==Direction.DOWN){
                        if(!floor(left)&&!floor(right))continue;
                        int head=open(p.above())&&open(next.above())?
                            (open(p.above(2))&&open(next.above(2))?2:1):0;
                        if(head>=1&&(!open(left.above())||!open(right.above())))continue;
                        if(head==2&&(!open(left.above(2))||!open(right.above(2))))continue;
                    }
                    // Keep contact across diagonals, including roof traversals.
                    if((support(next)&(1<<a.face.ordinal()))!=0)offer(a,next,null,1.414);
                }
            }
        }
        var path=new ArrayDeque<Step>();
        for(Node a=best;a.from!=null;a=a.from){
            boolean stair=a.via!=null&&a.from.face==Direction.DOWN&&a.face==Direction.DOWN;
            boolean up=stair&&a.via.getY()>a.from.pos.getY();
            path.addFirst(new Step(a.pos,a.face,stair&&!up?-1:0));
            if(a.via!=null){
                Direction lip=Direction.fromDelta(a.pos.getX()-a.from.pos.getX(),0,a.pos.getZ()-a.from.pos.getZ());
                path.addFirst(stair?new Step(a.via,Direction.DOWN,up?1:0):
                    new Step(a.via,a.via.getY()>a.from.pos.getY()?lip:lip.getOpposite()));
            }
        }
        return new Route(path,nearest==0,best.cost,expanded);
    }
}
