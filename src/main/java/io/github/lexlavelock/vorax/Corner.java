package io.github.lexlavelock.vorax;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** Keep the spine behind the return wall. Only the outside socket has to clear it. */
record Corner(BlockPos feet, Direction forward, int side) {
    // A held stare can be a bluff. Distinguish a player covering the
    // opening from one who is simply waiting to see what happens next.
    enum Response { BREAK, WAIT, YIELD }
    static Response assess(double gap,boolean closing,boolean covered,boolean wounded,boolean followed){
        if(gap<7.65)return Response.BREAK;
        if(covered||wounded)return Response.YIELD;
        if(!closing&&(gap>=10.5||followed))return Response.WAIT;
        return Response.BREAK;
    }
    static final int RELEASE_TICKS=30, BACK_STEP_DELAY=RELEASE_TICKS-8;
    Direction openSide(){return side>0?forward.getCounterClockWise():forward.getClockWise();}
    BlockPos mouth(){return feet.relative(forward,2).relative(openSide());}
    private static final double SOCKET_DEPTH=.74, OUTER_EYE=.16;
    // Project the silhouette of the stone back to the plane of the eyes.
    // Seen from the open side the near edge hides the face. Seen from
    // behind the wall it is the far edge, including a thick return.
    double lean(Vec3 base,Vec3 focus,boolean wrapped){
        Vec3 center=Vec3.atBottomCenterOf(feet);
        Direction out=openSide();
        double dx=focus.x-center.x,dz=focus.z-center.z;
        double across=dx*out.getStepX()+dz*out.getStepZ();
        double along=dx*forward.getStepX()+dz*forward.getStepZ();
        double plane=across>.5?1.5:wrapped?2.5:3.5;
        double offsetX=center.x-base.x,offsetZ=center.z-base.z;
        double depth=SOCKET_DEPTH-offsetX*forward.getStepX()-offsetZ*forward.getStepZ();
        double edge=.5+offsetX*out.getStepX()+offsetZ*out.getStepZ();
        double slope=(.5-across)/Math.max(1,along-plane);
        // Keep the near socket visible against the edge. The pupil is
        // another third of a block ahead of the rotating skull pivot.
        return Math.clamp(edge+slope*(plane-depth+.33)+.138-OUTER_EYE,.23,.73);
    }
    Vec3 eyes(Vec3 center,double lean){
        return center.relative(openSide(),lean+OUTER_EYE).relative(forward,SOCKET_DEPTH).add(0,-.12,0);
    }
    // A single column has a second exposed edge. Project its centre back
    // from the last sighting onto the actual depth of the retreating feet.
    double pillarOffset(Vec3 focus,double back){
        Vec3 fromWall=focus.subtract(Vec3.atBottomCenterOf(feet.relative(forward,2)));
        Direction side=openSide();
        double across=fromWall.x*side.getStepX()+fromWall.z*side.getStepZ();
        double along=fromWall.x*forward.getStepX()+fromWall.z*forward.getStepZ();
        return Math.clamp(-across*(2+back)/Math.max(1,along),-.8,.8);
    }
    // Follow the tangent from the last sight or footfall to the corner.
    // Keep the shoulders on the dark side and move the feet under the
    // leading eye before committing to the opening.
    Vec3 shadowLine(Vec3 base,Vec3 clue){
        Vec3 center=Vec3.atBottomCenterOf(feet);
        Direction out=openSide();
        Vec3 target=clue.subtract(center),now=base.subtract(center);
        double across=target.x*out.getStepX()+target.z*out.getStepZ();
        double ahead=target.x*forward.getStepX()+target.z*forward.getStepZ();
        double depth=now.x*forward.getStepX()+now.z*forward.getStepZ();
        // Leave room behind the stone for the full length of the jaw.
        double next=Math.min(.22,depth+.032);
        double plane=across>.5?1.5:2.5;
        double tangent=.5+(.5-across)*(plane-next)/Math.max(1,ahead-plane);
        double offset=Math.clamp(tangent+.08,-.12,1.26);
        return center.relative(out,offset).relative(forward,next);
    }
    // Steer laterally first, then roll the tangent toward the passage.
    // The snout must clear the inside corner before the shoulders cross.
    Vec3 turn(Vec3 base){
        Vec3 exit=Vec3.atBottomCenterOf(mouth()),delta=exit.subtract(base);
        Direction out=openSide();
        double across=delta.x*out.getStepX()+delta.z*out.getStepZ();
        double ahead=delta.x*forward.getStepX()+delta.z*forward.getStepZ();
        double back=Math.min(ahead-.16,1.58+across);
        return across<=.055||back<=0?exit:exit.relative(forward.getOpposite(),back);
    }
    boolean intact(Surface s){
        var wall=feet.relative(forward,2);
        var open=wall.relative(openSide());
        return s.floor(feet)&&s.open(feet.above())&&s.open(feet.above(2))
            && s.cell(wall.above())==Surface.SOLID&&s.cell(wall.above(2))==Surface.SOLID
            && s.level.getBlockState(wall.above()).isFaceSturdy(s.level,wall.above(),openSide())
            && s.level.getBlockState(wall.above(2)).isFaceSturdy(s.level,wall.above(2),openSide())
            && s.open(open.above())&&s.open(open.above(2))
            && s.open(open.relative(forward).above())&&s.open(open.relative(forward).above(2));
    }

    // A hiding place seen from the end of a passage may be completely
    // exposed halfway back. Check the angle of the actual return line.
    boolean facesLane(Vec3 base,Vec3 approach){
        Vec3 delta=approach.subtract(base);
        double along=delta.dot(Vec3.atLowerCornerOf(forward.getNormal()));
        double out=delta.dot(Vec3.atLowerCornerOf(openSide().getNormal()));
        // The socket can clear the outside edge without exposing the
        // spine. Keep the other shoulder behind a continuation of the wall.
        return along>=4&&out>=-.15&&out<=.5+.184*(along-1.5);
    }

    boolean returnWall(Surface s){
        Direction out=openSide();
        BlockPos wall=feet.relative(forward,2),inside=wall.relative(out.getOpposite());
        BlockPos first=feet.relative(out),second=first.relative(forward),gap=second.relative(forward);
        if(!intact(s)||!s.floor(first)||!s.floor(second)||!s.floor(gap)||
            !s.open(first.above())||!s.open(first.above(2))||!s.open(second.above())||!s.open(second.above(2))||
            !s.open(feet.relative(forward).above(2))||!s.open(feet.relative(forward).above())||
            !s.open(gap.relative(forward))||!s.clearPose(feet,4)||!s.clearPose(gap,4))return false;
        for(int y=0;y<=2;y++){
            var p=wall.above(y);
            if(!s.level.getBlockState(p).isFaceSturdy(s.level,p,forward))return false;
        }
        return s.cell(inside.above())==Surface.SOLID&&s.cell(inside.above(2))==Surface.SOLID;
    }

    // Search near the witnessed entrance, never for an arbitrary dark
    // square. Both a safe side step and a sightline past the jamb matter.
    static Corner onReturn(Hunter h,Surface s,Vec3 way,Vec3 clue,int orbit){
        if(!(s.level instanceof net.minecraft.server.level.ServerLevel level))return null;
        Vec3 axis=clue.subtract(way).multiply(1,0,1);
        if(axis.horizontalDistanceSqr()<49)return null;
        Direction forward=Direction.getNearest(axis.x,0,axis.z);
        BlockPos opening=BlockPos.containing(way);
        Vec3 approach=way.lerp(clue,Math.min(.77,6/axis.horizontalDistance())).add(0,1.5,0);
        Corner best=null;
        double score=-Double.MAX_VALUE;
        int rays=0;
        int[] sides={orbit,-orbit};
        for(int depth=-3;depth<=2;depth++)for(int across=1;across<=3;across++)for(int sign:sides){
            var out=sign>0?forward.getCounterClockWise():forward.getClockWise();
            var cell=opening.relative(forward,depth).relative(out,-across);
            var edge=cell.relative(forward,2);
            if(s.open(edge.above())&&s.open(edge.above(2)))continue;
            var q=s.nearFloor(cell,1);
            if(q==null)continue;
            var c=new Corner(q,forward,sign);
            var at=s.feet(q);
            double span=at.distanceTo(h.position());
            if(span<2.2||span>18||at.distanceToSqr(clue)<9*9||!c.facesLane(at,approach)||
                !Forage.dark(level,q)||!c.returnWall(s))continue;
            double height=s.open(q.above(3))?3.42:2.44;
            Vec3 head=at.add(0,height,0);
            boolean thin=s.open(q.relative(forward,3).above(height>3?2:1));
            if(++rays>8)return best;
            if(!Surface.cover(h,at.add(0,1.5,0),approach)||!Surface.cover(h,head,approach)||
                !Surface.cover(h,at.add(0,1.5,0),clue.add(0,1.5,0))||
                !Encounter.clear(s.level,c.eyes(head,c.lean(at,approach,thin)),approach,h))continue;
            double value=-span*.38-s.level.getBrightness(LightLayer.BLOCK,q)-.55*Math.abs(depth+2)-.38*across;
            if(value>score){best=c;score=value;}
        }
        return best;
    }

    // Called only on a change of stalking destination. The 13 x 13 neighborhood
    // uses cached block masks. Ray-check at most ten plausible edges.
    static Corner find(Hunter h,Surface s,Vec3 anchor,BlockPos previous,int orbit,boolean uncertain,boolean work){
        return find(h,s,anchor,previous,orbit,uncertain,work,6);
    }
    static Corner find(Hunter h,Surface s,Vec3 anchor,BlockPos previous,int orbit,boolean uncertain,boolean work,int radius){
        BlockPos origin=h.blockPosition();
        Corner pick=null;
        double best=-Double.MAX_VALUE;
        int rays=0;
        Vec3 focus=anchor.add(0,1.54,0);
        for(int r=0;r<=radius;r++)for(int i=-r;i<=r;i++)for(int j=-r;j<=r;j++){
            if(Math.max(Math.abs(i),Math.abs(j))!=r)continue;
            BlockPos base=origin.offset(i,0,j);
            double dx=focus.x-base.getX()-.5,dz=focus.z-base.getZ()-.5;
            double distance=Math.sqrt(dx*dx+dz*dz);
            // Work or an approximate clue can be closer than the miner.
            if(distance<(uncertain||work?10.8:12.4)||distance>20.25||previous!=null&&previous.distManhattan(base)<4)continue;
            Direction front=Direction.getNearest(dx,0,dz);
            BlockPos wall=base.relative(front,2);
            if(s.open(wall.above(2))&&s.open(wall.above()))continue;
            BlockPos q=s.nearFloor(base,2);
            if(q==null||h.level().canSeeSky(q)||!s.open(q.above(2))||!s.open(q.above()))continue;
            boolean tall=s.open(q.above(3));
            Vec3 center=s.feet(q).add(0,tall?3.42:2.44,0);
            for(int sign=-1;sign<=1;sign+=2){
                var candidate=new Corner(q,front,sign);
                if(!candidate.intact(s)||!s.clearPose(q,tall?4:3))continue;
                var side=candidate.openSide();
                BlockPos outside=q.relative(side),lip=outside.relative(front);
                if(!s.open(outside.above())||!s.open(outside.above(2))||
                    !s.open(lip.above(2))||!s.open(q.relative(front).above(2))||
                    tall&&(!s.open(outside.above(3))||!s.open(lip.above(3))||!s.open(q.relative(front).above(3))))continue;
                if(++rays>10)return pick;
                if(Encounter.clear(h.level(),center,focus,h))continue;
                boolean thin=s.open(q.relative(front,3).above(tall?2:1));
                Vec3 eye=candidate.eyes(center,candidate.lean(center,focus,thin));
                if(!Encounter.clear(h.level(),eye,focus,h)){
                    // A coarse spawn clue can be off by three blocks. At a
                    // known work site require a view of the block or its
                    // immediate neighbour. Seeing an unrelated corridor past
                    // a thick wall must not stop the investigation there.
                    if(!(uncertain||work)||!Encounter.clear(h.level(),eye,focus.relative(side,work?1:3),h))continue;
                }
                if(!s.clearPose(lip,tall?4:3))continue;
                double score=-r*.66-1.15*h.level().getBrightness(LightLayer.BLOCK,q)
                    -.32*Math.abs(distance-15)+(sign==orbit?.36:0);
                if(score>best){best=score;pick=candidate;}
            }
        }
        return pick;
    }

    // A standing pursuer can pass behind a pier of rock instead of
    // crossing the lit opening on the near side. Keep the actual walk
    // to both edges. A fresh shortest path would undo the concealment.
    record Crossing(BlockPos recess,BlockPos lip,Surface.Route enter,Surface.Route leave){}
    static Crossing crossing(Hunter h,Surface s,Vec3 eyes,Vec3 look,Vec3 motion,int bias){
        BlockPos start=s.feetCell(h.blockPosition());
        if(!s.floor(start))return null;
        Vec3 toward=eyes.subtract(h.position());
        Direction back=Direction.getNearest(-toward.x,0,-toward.z);
        Direction first=back.getClockWise();
        double pace=motion.x*first.getStepX()+motion.z*first.getStepZ();
        if(Math.abs(pace)>.066?pace<0:bias<0)first=first.getOpposite();
        double best=-Double.MAX_VALUE;
        Crossing result=null;
        int rays=32;
        // Two lateral lanes. Step back around a buttress only when the
        // near lane ends or is lit. Each scan includes the next opening.
        for(int hand=0;hand<2;hand++){
            Direction side=hand==0?first:first.getOpposite();
            var lead=new java.util.ArrayDeque<BlockPos>();
            lead.add(start);
            for(int depth=0;depth<=2&&rays>=5;depth++){
                if(depth>0){
                    BlockPos farther=s.move(lead.getLast(),back,false);
                    if(!standing(s,farther,eyes))break;
                    lead.add(farther);
                }
                BlockPos at=lead.getLast();
                var trail=new java.util.ArrayDeque<BlockPos>(lead);
                int veil=0;
                boolean obstructed=false;
                for(int i=1;i<=9&&rays>=4;i++){
                    at=s.move(at,side,false);
                    if(!standing(s,at,eyes)||s.level.getBrightness(LightLayer.BLOCK,at)>9){
                        obstructed=true;
                        break;
                    }
                    trail.add(at);
                    Vec3 foot=s.feet(at);
                    Vec3 head=foot.add(0,s.open(at.above(3))?3.46:2.45,0);
                    rays--;
                    boolean seen=Encounter.clear(s.level,head,eyes,h);
                    if(!seen){
                        rays--;
                        if(!Encounter.clear(s.level,foot.add(0,1.28,0),eyes,h)){
                            veil++;
                            continue;
                        }
                    }
                    if(seen&&veil>=2&&i>=4){
                        // A ray grazes the edge sooner than the shoulders.
                        // Leave room for the last stride to settle as well.
                        int extra=0;
                        if(!Encounter.clear(s.level,head.relative(side,-.43),eyes,h)){
                            BlockPos lip=s.move(at,side,false);
                            if(!standing(s,lip,eyes)||s.level.getBrightness(LightLayer.BLOCK,lip)>9)break;
                            head=s.feet(lip).add(0,s.open(lip.above(3))?3.46:2.45,0);
                            rays-=2;
                            if(!Encounter.clear(s.level,head.relative(side,-.29),eyes,h))break;
                            trail.add(lip);at=lip;extra=1;
                        }else rays--;
                        double front=look.dot(head.subtract(eyes).normalize());
                        double score=2*Math.min(4,veil)-.6*(i+depth)
                            -s.level.getBrightness(LightLayer.BLOCK,at)*1.12
                            -Math.max(0,front-.45)*5+(hand==0?(Math.abs(pace)>.066?4:1.25):0);
                        if(score>best){
                            var finish=new java.util.ArrayDeque<BlockPos>();
                            int n=1+extra+veil/2;
                            for(int j=0;j<n;j++)finish.addFirst(trail.removeLast());
                            BlockPos recess=trail.getLast();
                            finish.addFirst(recess);
                            best=score;
                            result=new Crossing(recess,at,s.alongGround(trail,trail.size()-1),
                                    s.alongGround(finish,n));
                        }
                        break;
                    }
                    veil=0;
                }
                if(!obstructed)break;
            }
        }
        return result;
    }
    private static boolean standing(Surface s,BlockPos p,Vec3 eyes){
        if(p==null||!s.open(p.above())||!s.open(p.above(2))||s.level.canSeeSky(p))return false;
        Vec3 foot=s.feet(p);
        double range=foot.add(0,1.5,0).distanceToSqr(eyes);
        return range>=12.2*12.2&&range<=22*22;
    }
}
