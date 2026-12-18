package io.github.lexlavelock.vorax;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** A fixed point on the tunnel floor defines both the server's drive
 * and the rendered hand plants. Only starts, turns and stops need sync.
 * Each half-cycle is the distance that one planted wrist can draw back. */
final class TunnelPull {
    private static final int UNITS=1024;
    private TunnelPull(){}
    static double reach(boolean low){return low?.75:1.0;}
    static double front(boolean low){return low?2.16:2.01;}
    private static double coordinate(Vec3 p, Direction dir){
        return p.x*dir.getStepX()+p.z*dir.getStepZ();
    }
    static int begin(Vec3 pos, Direction dir, boolean low, int lead){
        int period=(int)(2*reach(low)*UNITS);
        int origin=Math.floorMod((long)Math.floor(coordinate(pos,dir)*UNITS),period);
        if(lead>0)origin=(origin+period/2)%period;
        // The high bits store only the phase within two pulls, even at
        // the world border. Zero means normal locomotion.
        return ((origin+1)<<3)|(low?4:0)|dir.get2DDataValue();
    }
    // Rebase at corners instead of striking again with the same hand.
    static int redirect(int key, Vec3 pos, Direction dir, boolean low, int lead){
        if(key==0)return begin(pos,dir,low,lead);
        if(matches(key,dir,low))return key;
        int period=(int)(2*reach(low)*UNITS);
        long offset=Math.round(coordinate(pos,dir)*UNITS-cycle(key,pos)*period);
        return ((Math.floorMod(offset,period)+1)<<3)|(low?4:0)|dir.get2DDataValue();
    }
    static boolean matches(int key,Direction dir,boolean low){
        return key!=0&&(key&7)==((low?4:0)|dir.get2DDataValue());
    }
    static boolean low(int key){return (key&4)!=0;}
    static double cycle(int key,Vec3 pos){
        double distance=coordinate(pos,Direction.from2DDataValue(key&3))-((key>>>3)-1)/(double)UNITS;
        double t=distance/(2*reach(low(key)));
        return t-Math.floor(t);
    }
    static double drive(int key,Vec3 pos,double effort){
        double q=cycle(key,pos)*2;
        q-=Math.floor(q);
        // Load, drive hardest midway through the pull, then brake as the
        // opposite wrist catches. A small creep gets the next pull started.
        return reach(low(key))*(.045+1.02*q*(1-q))*Mth.clamp(effort,0,1.12);
    }
}
