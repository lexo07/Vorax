package io.github.lexlavelock.vorax;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Run on the development classpath with the release JAR first. */
public final class PullCheck {
    public static void main(String[] args){
        int cases=0, steps=0;
        for(Direction dir:new Direction[]{Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST}){
            Vec3 forward=Vec3.atLowerCornerOf(dir.getNormal());
            for(double pos:new double[]{-29999880.15,-221.0,-.0003,0,.5,51.39,29999845.75})
            for(boolean low:new boolean[]{false,true})for(int lead:new int[]{-1,1})
            for(double effort:new double[]{.35,.7,1.0,1.12}){
                Vec3 root=new Vec3(pos,-48,pos);
                int key=TunnelPull.begin(root,dir,low,lead);
                if(!TunnelPull.matches(key,dir,low)||TunnelPull.matches(key,dir,!low)
                    ||TunnelPull.matches(key,dir.getOpposite(),low))throw new AssertionError("turn");
                double start=TunnelPull.cycle(key,root);
                if(Math.abs(start-(lead>0?.5:0))>.001)throw new AssertionError("lead "+start);
                int catches=0;
                double peak=0, min=1;
                for(int t=0;t<160;t++){
                    double current=TunnelPull.cycle(key,root);
                    double step=TunnelPull.drive(key,root,effort);
                    if(!(step>.01&&step<.34))throw new AssertionError("step "+step);
                    Vec3 next=root.add(forward.scale(step));
                    double phase=TunnelPull.cycle(key,next);
                    // Neither a corner nor a change of roof height should
                    // reset the current pull to a new leading hand.
                    for(boolean nextLow:new boolean[]{false,true}){
                        var turn=dir.getClockWise();
                        int after=TunnelPull.redirect(key,next,turn,nextLow,lead);
                        double diff=TunnelPull.cycle(after,next)-phase;
                        if(!TunnelPull.matches(after,turn,nextLow)||Math.abs(diff-Math.rint(diff))>.0004)
                            throw new AssertionError("lost phase at corner");
                    }
                    if((phase<.5)!=(current<.5)){
                        catches++;
                    }else{
                        double travel=(phase-current)*2*TunnelPull.reach(low);
                        if(Math.abs(travel-step)>1e-7)throw new AssertionError("sliding support");
                    }
                    root=next;
                    peak=Math.max(peak,step);min=Math.min(min,step);steps++;
                }
                if(catches<6||peak<min*3)throw new AssertionError("pulls "+catches);
                cases++;
            }
        }
        System.out.println("PASS "+cases+" tunnel cases across four directions, both heights, both leading hands and four speeds, "+steps+" steps");
    }
}
